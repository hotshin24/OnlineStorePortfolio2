package com.shop.order.discount;

import com.shop.promotion.rule.DiscountRules;
import com.shop.promotion.rule.DiscountRules.Benefit;
import com.shop.promotion.rule.DiscountRules.Candidate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * 주문 한 건에 걸 할인을 고른다: 상품마다 즉시 할인 하나(PM-21 A), 고객이 고른 쿠폰, 등급 할인과 함께 쓸 수 없는 정책은 유리한 하나(PM-25 A, 확정설계 8-4의 6).
 * 정책의 기간·대상·회원 조건은 부르는 쪽이 이미 걸렀다.
 * 함께 구매 할인이 있으면 가능한 짝마다 쿠폰까지 모두 셈해 고객이 낼 돈이 가장 적은 안을 고른다(PM-196 A).
 * 결제 수단 행사(OC-392 B)는 고른 수단에 맞는 것 가운데 하나를, 다른 할인을 모두 뺀 금액에 마지막으로 건다.
 */
public final class DiscountResolver {

    /** @param gradeStackable 등급 할인과 함께 쓸 수 있는가 @param employeeStackable 임직원 할인과 함께 쓸 수 있는가 */
    public record Policy(long policyId, String policyNo, Benefit benefit, long minPurchaseAmt, boolean gradeStackable, boolean employeeStackable, LocalDateTime endAt) {
        public Policy(long policyId, String policyNo, Benefit benefit, long minPurchaseAmt, boolean gradeStackable, LocalDateTime endAt) { this(policyId, policyNo, benefit, minPurchaseAmt, gradeStackable, true, endAt); }
        boolean stackable(boolean employee) { return employee ? employeeStackable : gradeStackable; }
    }
    public record Coupon(long memberCouponId, Policy policy) {}

    /**
     * @param qty      주문 수량. 판매가 × 수량이 saleAmt다
     * @param gradeAmt 등급 할인. employee면 등급 대신 받는 임직원 할인이다 (PM-206 A)
     * @param instants 이 상품이 대상인 즉시 할인
     * @param coupon   이 상품에 쓰겠다고 고른 상품 쿠폰. 없으면 null
     * @param couponAllowed 상품의 쿠폰 제외가 N인가 (PM-17 A)
     */
    public record Line(long saleAmt, int qty, long gradeAmt, List<Policy> instants, Coupon coupon, boolean couponAllowed, boolean employee) {
        public Line(long saleAmt, int qty, long gradeAmt, List<Policy> instants, Coupon coupon, boolean couponAllowed) { this(saleAmt, qty, gradeAmt, instants, coupon, couponAllowed, false); }
        public Line(long saleAmt, long gradeAmt, List<Policy> instants, Coupon coupon, boolean couponAllowed) { this(saleAmt, 1, gradeAmt, instants, coupon, couponAllowed); }
    }

    /** @param targets 장바구니 쿠폰이 걸리는 상품의 자리. 쿠폰을 뺀 상품은 넣지 않는다 */
    public record CartCoupon(Coupon coupon, Set<Integer> targets) {}

    /** 고른 결제 수단에 맞는 결제 수단 행사 하나와 그 대상 상품의 자리 */
    public record PaymentOffer(Policy policy, Set<Integer> targets) {}

    /** 쿠폰을 쓰지 못한 까닭. 주문서에 보이고, 주문은 이 쿠폰 없이 다시 계산하게 거절한다 */
    public enum Unused { NOT_USABLE, NOT_TARGET, MIN_PURCHASE, BETTER_GRADE_DISCOUNT, NO_AMOUNT, ALREADY_FREE, BUDGET_EXHAUSTED }

    /** @param instantPolicyId 상품마다 건 즉시 할인이나 함께 구매. 없으면 null @param unused 회원 쿠폰 번호 → 쓰지 못한 까닭 @param exact 거짓이면 짝의 후보가 너무 많아 두 가지만 견주었다 @param paymentPolicyId 건 결제 수단 행사. 없으면 null */
    public record Resolved(OrderDiscounts.Result amounts, List<Long> instantPolicyId, Map<Long, Unused> unused, boolean exact, Long paymentPolicyId) {}

    private DiscountResolver() {}

    public static Resolved resolve(List<Line> lines, CartCoupon cart) { return resolve(lines, cart, List.of(), List.of()); }

    static Resolved resolve(List<Line> lines, CartCoupon cart, List<BundlePlanner.Bundle> bundles) { return resolve(lines, cart, bundles, List.of()); }

    /** @param offers 고른 결제 수단에 맞는 행사들. 수단을 고르지 않았으면 빈 목록 */
    static Resolved resolve(List<Line> lines, CartCoupon cart, List<BundlePlanner.Bundle> bundles, List<PaymentOffer> offers) {
        Resolved best = one(lines, cart, null, null, offers);
        List<BundlePlanner.Bundle> can = bundles.stream().filter(b -> DiscountRules.meetsMinimum(b.policy().minPurchaseAmt(),
                b.members().values().stream().flatMap(Set::stream).distinct().mapToLong(i -> lines.get(i).saleAmt()).sum())).toList();
        if (can.isEmpty()) return best;
        int n = lines.size();
        long[] unit = lines.stream().mapToLong(l -> l.saleAmt() / l.qty()).toArray(), other = new long[n];
        String[] same = new String[n];
        boolean stackable = can.stream().allMatch(b -> b.policy().gradeStackable() && b.policy().employeeStackable());
        for (int i = 0; i < n; i++) {
            Line l = lines.get(i);
            OrderDiscounts.LineResult x = best.amounts().lines().get(i);
            other[i] = (x.total() - x.gradeAmt()) / l.qty();
            int at = i;
            if (l.instants().isEmpty() && l.coupon() == null && (stackable || l.gradeAmt() == 0))
                same[i] = unit[i] + ":" + (l.gradeAmt() > 0) + l.employee() + ":" + (cart != null && cart.targets().contains(i)) + ":" + can.stream().map(b -> b.members().entrySet().stream()
                        .filter(e -> e.getValue().contains(at)).map(Map.Entry::getKey).sorted().toList()).toList();
        }
        BundlePlanner.Plans plans = BundlePlanner.plan(can, unit, lines.stream().mapToInt(Line::qty).toArray(), other, same);
        long most = -1;
        Resolved none = best;
        for (List<BundlePlanner.Pairing> plan : plans.plans()) {
            Policy[] paired = new Policy[n];
            long[] amt = new long[n], room = new long[n];
            for (BundlePlanner.Pairing p : plan) for (int i = 0; i < n; i++) if (p.qty()[i] > 0) paired[i] = p.bundle().policy();
            for (int i = 0; i < n; i++) room[i] = lines.get(i).saleAmt() - (paired[i] != null && !paired[i].stackable(lines.get(i).employee()) ? 0 : lines.get(i).gradeAmt());
            for (BundlePlanner.Pairing p : plan) {
                long[] d = BundlePlanner.amounts(p, unit, room);
                for (int i = 0; i < n; i++) amt[i] += d[i];
            }
            Resolved r = one(lines, cart, paired, amt, offers);
            if (r.amounts().total() > most) {
                most = r.amounts().total();
                best = r;
            }
        }
        if (most <= none.amounts().total()) best = none;   // 짝을 지어 더 싸지지 않으면 짓지 않는다
        return plans.exact() ? best : new Resolved(best.amounts(), best.instantPolicyId(), best.unused(), false, best.paymentPolicyId());
    }

    /** @param paired 함께 구매로 정한 상품의 정책, 아니면 null @param pairedAmt 그 상품에 나눈 함께 구매 할인액 */
    private static Resolved one(List<Line> lines, CartCoupon cart, Policy[] paired, long[] pairedAmt, List<PaymentOffer> offers) {
        int n = lines.size();
        long[] sale = lines.stream().mapToLong(Line::saleAmt).toArray(), grade = lines.stream().mapToLong(Line::gradeAmt).toArray();
        Policy[] instant = new Policy[n];
        Coupon[] coupon = new Coupon[n];
        Map<Long, Unused> unused = new java.util.LinkedHashMap<>();

        for (int i = 0; i < n; i++) {
            Line l = lines.get(i);
            Coupon c = l.coupon();
            if (c != null && !l.couponAllowed()) c = drop(unused, c, Unused.NOT_TARGET);
            if (c != null && !DiscountRules.meetsMinimum(c.policy().minPurchaseAmt(), sale[i])) c = drop(unused, c, Unused.MIN_PURCHASE);
            // 최소 구매 금액은 그 정책의 대상 상품을 모두 더해 본다 (PM-4 A)
            List<Policy> can = l.instants().stream().filter(p -> DiscountRules.meetsMinimum(p.minPurchaseAmt(), targetSum(lines, p))).toList();
            if (paired != null && paired[i] != null) {
                can = pairedAmt[i] == 0 ? List.of() : List.of(new Policy(paired[i].policyId(), paired[i].policyNo(), new Benefit.Fixed(pairedAmt[i]), 0, paired[i].gradeStackable(), paired[i].employeeStackable(), paired[i].endAt()));
                if (!paired[i].stackable(l.employee())) grade[i] = 0;   // 짝을 짓지 않고 등급 할인을 받는 안은 따로 견준다
            }
            Choice all = choose(can, c, sale[i]);
            long clash = all.nonStackableAmt(l.employee());
            if (grade[i] > 0 && clash > 0) {
                if (clash > grade[i]) grade[i] = 0;
                else {   // 등급 할인이 유리하거나 같으면 함께 쓸 수 있는 정책만 남긴다. 같으면 쿠폰을 아낀다
                    if (c != null && !c.policy().stackable(l.employee())) c = drop(unused, c, Unused.BETTER_GRADE_DISCOUNT);
                    all = choose(can.stream().filter(p -> p.stackable(l.employee())).toList(), c, sale[i]);
                }
            }
            instant[i] = all.instant;
            coupon[i] = c;
        }

        Coupon cc = cart == null ? null : cart.coupon();
        if (cc != null) {
            long base = cart.targets().stream().mapToLong(i -> sale[i]).sum();
            if (cart.targets().isEmpty()) cc = drop(unused, cc, Unused.NOT_TARGET);
            else if (!DiscountRules.meetsMinimum(cc.policy().minPurchaseAmt(), base)) cc = drop(unused, cc, Unused.MIN_PURCHASE);
            else {
                Policy p = cc.policy();
                List<Integer> clash = cart.targets().stream().filter(i -> !p.stackable(lines.get(i).employee())).toList();
                long g = clash.stream().mapToLong(i -> grade[i]).sum();
                if (g > 0) {
                    long[] without = grade.clone();
                    clash.forEach(i -> without[i] = 0);
                    if (calculate(sale, without, instant, coupon, cc, cart.targets(), null).cartCouponTotal() > g) clash.forEach(i -> grade[i] = 0);
                    else cc = drop(unused, cc, Unused.BETTER_GRADE_DISCOUNT);
                }
            }
        }

        Set<Integer> cartTargets = cart == null ? Set.of() : cart.targets();
        OrderDiscounts.Result r = calculate(sale, grade, instant, coupon, cc, cartTargets, null);
        PaymentOffer offer = null;
        // 가장 많이 깎이는 하나. 같으면 종료가 이른 것, 정책 번호가 작은 것 (즉시 할인과 같은 규칙)
        for (PaymentOffer o : offers.stream().sorted(java.util.Comparator.comparing((PaymentOffer x) -> x.policy().endAt()).thenComparing(x -> x.policy().policyNo())).toList()) {
            if (o.targets().isEmpty() || !DiscountRules.meetsMinimum(o.policy().minPurchaseAmt(), o.targets().stream().mapToLong(i -> sale[i]).sum())) continue;
            long[] g = grade.clone();
            for (int i : o.targets()) if (!o.policy().stackable(lines.get(i).employee())) g[i] = 0;   // 등급·임직원 할인을 내주고도 더 깎일 때만 고른다
            OrderDiscounts.Result with = calculate(sale, g, instant, coupon, cc, cartTargets, o);
            if (with.paymentMethodTotal() > 0 && with.total() > r.total()) {
                r = with;
                offer = o;
            }
        }
        List<Long> applied = new ArrayList<>(Collections.nCopies(n, null));
        for (int i = 0; i < n; i++) {
            OrderDiscounts.LineResult x = r.lines().get(i);
            if (x.promotionAmt() > 0) applied.set(i, instant[i].policyId());
            if (coupon[i] != null && x.couponAmt() == 0) drop(unused, coupon[i], Unused.NO_AMOUNT);
        }
        if (cc != null && r.cartCouponTotal() == 0) drop(unused, cc, Unused.NO_AMOUNT);
        return new Resolved(r, Collections.unmodifiableList(applied), unused, true, offer == null ? null : offer.policy().policyId());
    }

    private record Choice(Policy instant, long instantAmt, Coupon coupon, long couponAmt) {
        long nonStackableAmt(boolean employee) {
            return (instant != null && !instant.stackable(employee) ? instantAmt : 0) + (coupon != null && !coupon.policy().stackable(employee) ? couponAmt : 0);
        }
    }

    /** 깎이는 금액이 큰 즉시 할인, 같으면 종료가 이른 것, 정책 번호가 작은 것 */
    private static Choice choose(List<Policy> instants, Coupon coupon, long saleAmt) {
        Policy p = DiscountRules.best(instants.stream().map(x -> new Candidate(x.policyNo(), DiscountRules.discount(x.benefit(), saleAmt), x.endAt())).toList())
                .map(b -> instants.stream().filter(x -> x.policyNo().equals(b.policyNo())).findFirst().orElseThrow()).orElse(null);
        long a = p == null ? 0 : DiscountRules.discount(p.benefit(), saleAmt);
        return new Choice(p, a, coupon, coupon == null ? 0 : DiscountRules.discount(coupon.policy().benefit(), saleAmt - a));
    }

    private static long targetSum(List<Line> lines, Policy p) {
        return lines.stream().filter(l -> l.instants().stream().anyMatch(x -> x.policyId() == p.policyId())).mapToLong(Line::saleAmt).sum();
    }

    private static OrderDiscounts.Result calculate(long[] sale, long[] grade, Policy[] instant, Coupon[] coupon, Coupon cart, Set<Integer> targets, PaymentOffer offer) {
        List<OrderDiscounts.Line> in = IntStream.range(0, sale.length).mapToObj(i -> new OrderDiscounts.Line(sale[i], grade[i], 0,
                instant[i] == null ? null : instant[i].benefit(), coupon[i] == null ? null : coupon[i].policy().benefit())).toList();
        return OrderDiscounts.calculate(in, cart == null ? null : new OrderDiscounts.Shared(cart.policy().benefit(), targets),
                offer == null ? null : new OrderDiscounts.Shared(offer.policy().benefit(), offer.targets()));
    }

    private static Coupon drop(Map<Long, Unused> unused, Coupon c, Unused why) {
        unused.put(c.memberCouponId(), why);
        return null;
    }
}
