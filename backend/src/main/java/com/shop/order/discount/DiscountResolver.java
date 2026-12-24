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
 * 정책의 기간·대상·회원 조건은 부르는 쪽이 이미 걸렀다. 함께 구매 할인과 결제 수단 행사(OC-392)는 아직 없다.
 */
public final class DiscountResolver {

    /** @param gradeStackable 등급 할인과 함께 쓸 수 있는가 */
    public record Policy(long policyId, String policyNo, Benefit benefit, long minPurchaseAmt, boolean gradeStackable, LocalDateTime endAt) {}
    public record Coupon(long memberCouponId, Policy policy) {}

    /**
     * @param instants 이 상품이 대상인 즉시 할인
     * @param coupon   이 상품에 쓰겠다고 고른 상품 쿠폰. 없으면 null
     * @param couponAllowed 상품의 쿠폰 제외가 N인가 (PM-17 A)
     */
    public record Line(long saleAmt, long gradeAmt, List<Policy> instants, Coupon coupon, boolean couponAllowed) {}

    /** @param targets 장바구니 쿠폰이 걸리는 상품의 자리. 쿠폰을 뺀 상품은 넣지 않는다 */
    public record CartCoupon(Coupon coupon, Set<Integer> targets) {}

    /** 쿠폰을 쓰지 못한 까닭. 주문서에 보이고, 주문은 이 쿠폰 없이 다시 계산하게 거절한다 */
    public enum Unused { NOT_USABLE, NOT_TARGET, MIN_PURCHASE, BETTER_GRADE_DISCOUNT, NO_AMOUNT, ALREADY_FREE }

    /** @param instantPolicyId 상품마다 건 즉시 할인. 없으면 null @param unused 회원 쿠폰 번호 → 쓰지 못한 까닭 */
    public record Resolved(OrderDiscounts.Result amounts, List<Long> instantPolicyId, Map<Long, Unused> unused) {}

    private DiscountResolver() {}

    public static Resolved resolve(List<Line> lines, CartCoupon cart) {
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
            Choice all = choose(can, c, sale[i]);
            long clash = all.nonStackableAmt();
            if (grade[i] > 0 && clash > 0) {
                if (clash > grade[i]) grade[i] = 0;
                else {   // 등급 할인이 유리하거나 같으면 함께 쓸 수 있는 정책만 남긴다. 같으면 쿠폰을 아낀다
                    if (c != null && !c.policy().gradeStackable()) c = drop(unused, c, Unused.BETTER_GRADE_DISCOUNT);
                    all = choose(can.stream().filter(Policy::gradeStackable).toList(), c, sale[i]);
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
            else if (!cc.policy().gradeStackable()) {
                long g = cart.targets().stream().mapToLong(i -> grade[i]).sum();
                if (g > 0) {
                    long[] without = grade.clone();
                    cart.targets().forEach(i -> without[i] = 0);
                    if (calculate(sale, without, instant, coupon, cc, cart.targets()).cartCouponTotal() > g) cart.targets().forEach(i -> grade[i] = 0);
                    else cc = drop(unused, cc, Unused.BETTER_GRADE_DISCOUNT);
                }
            }
        }

        OrderDiscounts.Result r = calculate(sale, grade, instant, coupon, cc, cart == null ? Set.of() : cart.targets());
        List<Long> applied = new ArrayList<>(Collections.nCopies(n, null));
        for (int i = 0; i < n; i++) {
            OrderDiscounts.LineResult x = r.lines().get(i);
            if (x.promotionAmt() > 0) applied.set(i, instant[i].policyId());
            if (coupon[i] != null && x.couponAmt() == 0) drop(unused, coupon[i], Unused.NO_AMOUNT);
        }
        if (cc != null && r.cartCouponTotal() == 0) drop(unused, cc, Unused.NO_AMOUNT);
        return new Resolved(r, Collections.unmodifiableList(applied), unused);
    }

    private record Choice(Policy instant, long instantAmt, Coupon coupon, long couponAmt) {
        long nonStackableAmt() {
            return (instant != null && !instant.gradeStackable() ? instantAmt : 0) + (coupon != null && !coupon.policy().gradeStackable() ? couponAmt : 0);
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

    private static OrderDiscounts.Result calculate(long[] sale, long[] grade, Policy[] instant, Coupon[] coupon, Coupon cart, Set<Integer> targets) {
        List<OrderDiscounts.Line> in = IntStream.range(0, sale.length).mapToObj(i -> new OrderDiscounts.Line(sale[i], grade[i], 0,
                instant[i] == null ? null : instant[i].benefit(), coupon[i] == null ? null : coupon[i].policy().benefit())).toList();
        return OrderDiscounts.calculate(in, cart == null ? null : new OrderDiscounts.Shared(cart.policy().benefit(), targets), null);
    }

    private static Coupon drop(Map<Long, Unused> unused, Coupon c, Unused why) {
        unused.put(c.memberCouponId(), why);
        return null;
    }
}
