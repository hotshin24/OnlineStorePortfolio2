package com.shop.order.discount;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.domain.OrderMemberSnapshot;
import com.shop.order.discount.DiscountResolver.CartCoupon;
import com.shop.order.discount.DiscountResolver.Coupon;
import com.shop.order.discount.DiscountResolver.Line;
import com.shop.order.discount.DiscountResolver.Policy;
import com.shop.order.discount.DiscountResolver.Resolved;
import com.shop.order.discount.DiscountResolver.Unused;
import com.shop.order.discount.PolicyMatcher.Product;
import com.shop.order.discount.PolicyMatcher.Target;
import com.shop.order.discount.PolicyMatcher.TargetType;
import com.shop.order.mapper.OrderDiscountMapper;
import com.shop.order.mapper.OrderDiscountMapper.MemberFacts;
import com.shop.order.mapper.OrderDiscountMapper.PolicyRow;
import com.shop.order.mapper.OrderDiscountMapper.StyleKeys;
import com.shop.order.mapper.OrderDiscountMapper.TargetRow;
import com.shop.product.domain.OrderableSku;
import com.shop.promotion.domain.PromotionRows;
import com.shop.promotion.mapper.PromotionMapper;
import com.shop.promotion.rule.DiscountRules;
import com.shop.promotion.rule.DiscountRules.Benefit;
import com.shop.promotion.service.CouponWalletService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 이 회원의 이 상품들에 걸 할인을 준비한다. 주문서 미리 보기와 주문 생성이 같은 코드를 쓴다 (PM-192 A, OC-391 A).
 * 주문 생성은 정의(공유, 번호 순) → 쿠폰(배타, 번호 순)을 주문 행보다 먼저 잠근다. 주문 행이 배송비 쿠폰을 FK로 가리켜 순서가 뒤집히지 않게 하려는 것이다.
 */
@Service
public class OrderDiscountService {

    /** 고객이 고른 회원 쿠폰 번호. 상품 쿠폰은 SKU마다 한 장 */
    public record Selection(Map<Long, Long> productCouponBySku, Long cartCouponId, Long deliveryCouponId) {
        public static final Selection NONE = new Selection(Map.of(), null, null);

        public List<Long> all() {
            return Stream.concat(productCouponBySku.values().stream(), Stream.of(cartCouponId, deliveryCouponId)).filter(Objects::nonNull).toList();
        }
    }

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OrderDiscountService.class);

    private final OrderDiscountMapper mapper;
    private final PromotionMapper promotions;

    private final boolean paymentMethod;

    /** @param paymentMethod 결제 수단 할인. PG 계약과 지원 범위를 확인하고 매출 통계가 이 할인을 나눠 셀 때까지 끈다 (PYC-254 A, PYC-255 A) */
    public OrderDiscountService(OrderDiscountMapper mapper, PromotionMapper promotions,
                                @org.springframework.beans.factory.annotation.Value("${shop.order.payment-method-discount-enabled:false}") boolean paymentMethod) {
        this.paymentMethod = paymentMethod;
        this.mapper = mapper;
        this.promotions = promotions;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Prepared prepare(OrderMemberSnapshot m, List<OrderableSku> skus, Selection sel, LocalDateTime now, boolean lock, EmployeeLimits.State employee) {
        List<Long> chosen = sel.all();
        if (new HashSet<>(chosen).size() != chosen.size()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "같은 쿠폰을 두 번 넣었습니다.");
        Set<Long> skuIds = skus.stream().map(k -> k.skuId).collect(Collectors.toSet());
        if (!skuIds.containsAll(sel.productCouponBySku.keySet())) throw new BusinessException(ErrorCode.INVALID_REQUEST, "주문하지 않는 상품에 쿠폰을 골랐습니다.");

        MemberFacts who = mapper.findMemberFacts(m.memberId, now);
        boolean test = "Y".equals(m.testAccountYn);   // 테스트 계정은 할인 정책의 대상이 아니다 (PM-19 A)
        List<PolicyRow> instants = test ? List.of() : mapper.findOpenPolicies(now, employee.judged() && !employee.employee(), paymentMethod).stream().filter(p -> memberOk(p, who, now)).toList();
        Map<Long, PromotionRows.Coupon> coupons = new HashMap<>();
        Map<Long, PromotionRows.Policy> policies = new HashMap<>();
        if (!chosen.isEmpty()) {
            List<PromotionRows.Coupon> found = promotions.findCouponsByIds(new TreeSet<>(chosen));
            for (long id : new TreeSet<>(found.stream().map(c -> c.discountPolicyId).toList())) policies.put(id, lock ? promotions.lockPolicyShared(id) : promotions.findPolicy(id, now));
            (lock && !found.isEmpty() ? promotions.lockCouponsByIds(new TreeSet<>(chosen)) : found).forEach(c -> coupons.put(c.memberCouponId, c));
        }

        TreeSet<Long> ids = new TreeSet<>(policies.keySet());
        instants.forEach(p -> ids.add(p.discountPolicyId));
        Map<Long, List<Target>> targets = new HashMap<>();
        List<TargetRow> rows = ids.isEmpty() ? List.of() : mapper.findTargets(ids, now);
        for (TargetRow t : rows) {
            TargetType type = TARGET_TYPES.get(t.targetTypeCd);
            if (type != null) targets.computeIfAbsent(t.discountPolicyId, x -> new ArrayList<>())
                    .add(target(t, type));
        }
        Prepared p = new Prepared(skus, sel);
        if (ids.isEmpty()) return p;

        Map<Long, StyleKeys> keys = mapper.findStyleKeys(skus.stream().map(k -> k.styleId).collect(Collectors.toCollection(TreeSet::new))).stream().collect(Collectors.toMap(k -> k.styleId, k -> k));
        List<Product> products = skus.stream().map(k -> product(k, keys.get(k.styleId))).toList();
        TreeSet<Long> budgeted = new TreeSet<>();
        for (PolicyRow r : instants) {
            List<Target> ts = targets.getOrDefault(r.discountPolicyId, List.of());
            if (!PolicyMatcher.matchesGrade(ts, m.gradeCd)) continue;
            p.names.put(r.discountPolicyId, r.customerDisplayNm);
            if (r.budgeted) budgeted.add(r.discountPolicyId);
            Policy policy = new Policy(r.discountPolicyId, r.discountPolicyNo, benefit(r.benefitMethodCd, r.discountAmt, r.discountRt, r.maxDiscountAmt), r.minPurchaseAmt,
                    "Y".equals(r.gradeDiscountStackableYn), "Y".equals(r.employeeDiscountStackableYn), r.policyEndAt);
            if ("BUNDLE_DISCOUNT".equals(r.discountPolicyTypeCd)) {
                p.bundles.add(bundle(policy, rows.stream().filter(t -> t.discountPolicyId == r.discountPolicyId).toList(), products));
                continue;
            }
            if (r.conditionPaymentMethodCd != null) {
                Set<Integer> at = new TreeSet<>();
                for (int i = 0; i < skus.size(); i++) if (PolicyMatcher.matches(ts, products.get(i))) at.add(i);
                if (!at.isEmpty()) p.offers.add(new Offer(r, new PaymentChoice(r.conditionPaymentMethodCd, r.conditionEasyPayProviderCd, r.conditionCardCompanyCd), new DiscountResolver.PaymentOffer(policy, at)));
                continue;
            }
            for (int i = 0; i < skus.size(); i++) if (PolicyMatcher.matches(ts, products.get(i))) p.instants.get(i).add(policy);
        }
        for (int i = 0; i < skus.size(); i++) p.couponAllowed[i] = "N".equals(keys.get(skus.get(i).styleId).couponExcludedYn);
        for (long id : chosen) {
            PromotionRows.Coupon c = coupons.get(id);
            PromotionRows.Policy q = c == null ? null : policies.get(c.discountPolicyId);
            List<Target> ts = c == null ? List.of() : targets.getOrDefault(c.discountPolicyId, List.of());
            if (c == null || c.memberId != m.memberId || test || employee.employee() && "Y".equals(q.employeeExcludedYn) || !couponOk(c, q, who, now)) p.unused.put(id, Unused.NOT_USABLE);
            else if (!PolicyMatcher.matchesGrade(ts, m.gradeCd)) p.unused.put(id, Unused.NOT_TARGET);
            else {
                boolean free = "FREE_SHIPPING".equals(q.benefitMethodCd);
                Set<Integer> at = targetsOf(ts, products, p.couponAllowed);
                if (q.budgetAmt != null) budgeted.add(q.discountPolicyId);
                p.chosen.put(id, new Chosen(new Coupon(id, new Policy(q.discountPolicyId, q.discountPolicyNo, free ? null : benefit(q.benefitMethodCd, q.discountAmt, q.discountRt, q.maxDiscountAmt),
                        q.minPurchaseAmt, "Y".equals(q.gradeDiscountStackableYn), "Y".equals(q.employeeDiscountStackableYn), q.policyEndAt)), q.discountPolicyTypeCd, at));
            }
        }
        // 정의 → 쿠폰 → 규칙(예산) → 재고. 예산은 여러 주문이 함께 쓰는 행이라 주문이 끝날 때까지 줄을 선다
        if (!budgeted.isEmpty()) mapper.findBudgets(budgeted, lock).forEach(b -> p.left.put(b.discountPolicyId, b.leftAmt));
        return p;
    }

    /** 주문서에서 고를 수 있는 쿠폰 @param kind PRODUCT_COUPON(상품마다 한 장), CART_COUPON, DELIVERY_FEE_COUPON @param skuIds 이 쿠폰이 걸리는 상품. 최소 구매 금액은 이 상품들로 셈한다 */
    public record AvailableCoupon(long memberCouponId, String kind, String name, CouponWalletService.Benefit benefit, long minPurchaseAmt, LocalDateTime expiresAt, List<Long> skuIds) {}

    private static final int AVAILABLE_MAX = 100;

    /**
     * 이 상품들에 걸 수 있는 쿠폰. 판정은 {@link #prepare}와 같은 함수를 쓴다. 최소 구매 금액과 남은 예산은 여기서 거르지 않는다.
     * 다른 할인을 뺀 금액으로 셈하므로, 골라서 미리 보기를 부르면 까닭과 함께 알려 준다.
     */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public List<AvailableCoupon> available(OrderMemberSnapshot m, List<OrderableSku> skus, LocalDateTime now, boolean employee) {
        List<Long> ids = "Y".equals(m.testAccountYn) ? List.of() : mapper.findUsableCouponIds(m.memberId, now, AVAILABLE_MAX);
        if (ids.isEmpty()) return List.of();
        MemberFacts who = mapper.findMemberFacts(m.memberId, now);
        Map<Long, PromotionRows.Coupon> coupons = promotions.findCouponsByIds(new TreeSet<>(ids)).stream().collect(Collectors.toMap(c -> c.memberCouponId, c -> c));
        Map<Long, PromotionRows.Policy> policies = new HashMap<>();
        coupons.values().forEach(c -> policies.computeIfAbsent(c.discountPolicyId, id -> promotions.findPolicy(id, now)));
        Map<Long, List<Target>> targets = new HashMap<>();
        for (TargetRow t : mapper.findTargets(policies.keySet(), now)) {
            TargetType type = TARGET_TYPES.get(t.targetTypeCd);
            if (type != null) targets.computeIfAbsent(t.discountPolicyId, x -> new ArrayList<>()).add(target(t, type));
        }
        Map<Long, StyleKeys> keys = mapper.findStyleKeys(skus.stream().map(k -> k.styleId).collect(Collectors.toCollection(TreeSet::new))).stream().collect(Collectors.toMap(k -> k.styleId, k -> k));
        List<Product> products = skus.stream().map(k -> product(k, keys.get(k.styleId))).toList();
        boolean[] allowed = new boolean[skus.size()];
        for (int i = 0; i < allowed.length; i++) allowed[i] = "N".equals(keys.get(skus.get(i).styleId).couponExcludedYn);
        List<AvailableCoupon> out = new ArrayList<>();
        for (long id : ids) {
            PromotionRows.Coupon c = coupons.get(id);
            PromotionRows.Policy q = c == null ? null : policies.get(c.discountPolicyId);
            if (c == null || employee && "Y".equals(q.employeeExcludedYn) || !couponOk(c, q, who, now)) continue;
            List<Target> ts = targets.getOrDefault(c.discountPolicyId, List.of());
            Set<Integer> at = PolicyMatcher.matchesGrade(ts, m.gradeCd) ? targetsOf(ts, products, allowed) : Set.of();
            if (at.isEmpty()) continue;
            java.math.BigDecimal value = q.discountRt != null ? q.discountRt : q.discountAmt != null ? java.math.BigDecimal.valueOf(q.discountAmt) : null;
            out.add(new AvailableCoupon(id, q.discountPolicyTypeCd, q.customerDisplayNm, new CouponWalletService.Benefit(q.benefitMethodCd, value, q.maxDiscountAmt), q.minPurchaseAmt, c.expiresAt,
                    at.stream().map(i -> skus.get(i).skuId).toList()));
        }
        return out;
    }

    private static Set<Integer> targetsOf(List<Target> ts, List<Product> products, boolean[] couponAllowed) {
        Set<Integer> at = new TreeSet<>();
        for (int i = 0; i < products.size(); i++) if (couponAllowed[i] && PolicyMatcher.matches(ts, products.get(i))) at.add(i);
        return at;
    }

    private static boolean couponOk(PromotionRows.Coupon c, PromotionRows.Policy q, MemberFacts who, LocalDateTime now) {
        return !who.couponRestricted && usable(c, q, now) && (!"Y".equals(q.firstPurchaseOnlyYn) || who.firstPurchase);
    }

    /** 정책이 끝났거나 멈췄어도 받은 쿠폰은 쓸 수 있고, 발급분까지 회수한 것만 못 쓴다 (PM-39 A) */
    private static boolean usable(PromotionRows.Coupon c, PromotionRows.Policy q, LocalDateTime now) {
        return "AVAILABLE".equals(c.couponStatusCd) && !now.isBefore(c.usageStartAt) && now.isBefore(c.expiresAt) && !"Y".equals(q.issuedCouponRevokedYn);
    }

    private static boolean memberOk(PolicyRow p, MemberFacts w, LocalDateTime now) {
        return (!"Y".equals(p.firstPurchaseOnlyYn) || w.firstPurchase)
                && (p.newMemberJoinDayCnt == null || now.isBefore(w.joinedAt.plusDays(p.newMemberJoinDayCnt)))
                && (!"Y".equals(p.rejoinRestrictionAppliedYn) || w.newMemberBenefitRestrictionEndDt == null || w.newMemberBenefitRestrictionEndDt.isBefore(now.toLocalDate()));
    }

    private static final Map<String, TargetType> TARGET_TYPES = Map.of("STYLE", TargetType.STYLE, "STYLE_COLOR", TargetType.STYLE_COLOR, "CATEGORY", TargetType.CATEGORY,
            "BRAND", TargetType.BRAND, "SEASON", TargetType.SEASON, "MEMBER_GRADE", TargetType.MEMBER_GRADE);

    private static Target target(TargetRow t, TargetType type) {
        return new Target(type, "INCLUDE".equals(t.inclusionTypeCd), type == TargetType.MEMBER_GRADE ? t.gradeCd : t.targetKeyId);
    }

    /** 구성 그룹마다 그 그룹의 포함 행에 드는 상품. 그룹이 없는 제외 행은 모든 그룹에 건다. 포함 행이 없는 그룹은 전 상품이 아니라 채울 수 없는 그룹이다 */
    private static BundlePlanner.Bundle bundle(Policy policy, List<TargetRow> rows, List<Product> products) {
        Map<Integer, Integer> min = new HashMap<>();
        Map<Integer, Set<Integer>> members = new HashMap<>();
        for (TargetRow g : rows) {
            if (g.definedBundleGroupNo == null) continue;
            min.put(g.definedBundleGroupNo, g.bundleMinQty);
            List<Target> ts = rows.stream().filter(t -> TARGET_TYPES.containsKey(t.targetTypeCd) && !"MEMBER_GRADE".equals(t.targetTypeCd)
                    && (g.definedBundleGroupNo.equals(t.bundleGroupNo) || t.bundleGroupNo == null && "EXCLUDE".equals(t.inclusionTypeCd))).map(t -> target(t, TARGET_TYPES.get(t.targetTypeCd))).toList();
            Set<Integer> in = new TreeSet<>();
            if (ts.stream().anyMatch(Target::include)) for (int i = 0; i < products.size(); i++) if (PolicyMatcher.matches(ts, products.get(i))) in.add(i);
            members.put(g.definedBundleGroupNo, in);
        }
        if (min.isEmpty()) return new BundlePlanner.Bundle(policy, Map.of(0, 1), Map.of());   // 그룹을 정하지 않은 정책은 짝이 없다
        return new BundlePlanner.Bundle(policy, min, members);
    }

    private static Benefit benefit(String method, Long amt, java.math.BigDecimal rate, Long max) {
        return "RATE".equals(method) ? new Benefit.Rate(rate, max) : new Benefit.Fixed(amt);
    }

    private static Product product(OrderableSku k, StyleKeys s) {
        return new Product(k.styleId, k.styleColorId, set(s.categoryId, s.middleCategoryId, s.largeCategoryId), set(s.brandId, s.parentBrandId), s.seasonId);
    }

    private static Set<Long> set(Long... v) {
        return Stream.of(v).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private record Chosen(Coupon coupon, String typeCd, Set<Integer> targets) {}

    /** 배송비 쿠폰을 쓴 결과. couponId가 null이면 쓰지 않았다 */
    public record DeliveryFee(Long couponId, long amt) {}

    /** 한 정책이 이 주문에서 깎은 금액. 쿠폰이면 그 번호(여러 장이면 가장 작은 번호) */
    public record Used(long amt, Long memberCouponId) {}

    private record Offer(PolicyRow row, PaymentChoice condition, DiscountResolver.PaymentOffer offer) {}

    /** 결제 수단 할인이 지금 주문에서 어떤 상태인가. LESS_BENEFICIAL은 다른 할인이 더 커서 쓰지 않은 것 */
    public enum OfferState { APPLIED, MIN_PURCHASE, BUDGET_EXHAUSTED, LESS_BENEFICIAL }

    /** @param shortAmt 최소 구매 금액까지 모자란 금액 */
    public record OfferResult(long policyId, String name, PaymentChoice condition, CouponWalletService.Benefit benefit, long minPurchaseAmt, OfferState state, long shortAmt) {}

    /** 읽어 둔 정책과 쿠폰. 여기서부터는 DB를 보지 않는다 */
    public static final class Prepared {
        private final List<OrderableSku> skus;
        private final Selection sel;
        private final List<List<Policy>> instants = new ArrayList<>();
        private final List<BundlePlanner.Bundle> bundles = new ArrayList<>();
        private final boolean[] couponAllowed;
        private final Map<Long, Chosen> chosen = new HashMap<>();
        private final Map<Long, String> names = new HashMap<>();
        private final Map<Long, Unused> unused = new LinkedHashMap<>();
        private final Map<Long, Long> left = new HashMap<>();   // 예산이 있는 정책 → 남은 예산
        private final Map<Long, Used> used = new java.util.TreeMap<>();
        private Map<Long, Unused> before;   // items를 부르기 전에 이미 쓰지 못한 것
        private long[] sale;
        private final List<Offer> offers = new ArrayList<>();
        private PaymentChoice payment;
        private Set<Long> exhausted = Set.of();
        private Long paymentPolicyId;

        private Prepared(List<OrderableSku> skus, Selection sel) {
            this.skus = skus;
            this.sel = sel;
            this.couponAllowed = new boolean[skus.size()];
            skus.forEach(k -> instants.add(new ArrayList<>()));
        }

        /** 고른 결제 수단. 바꾸고 {@link #items}를 다시 부르면 그 수단으로 셈한다. null이면 결제 수단 할인 없이 */
        public Prepared pay(PaymentChoice choice) {
            payment = choice;
            return this;
        }

        /** 이 상품들에 걸 수 있는 결제 수단 할인의 조건. 같은 조건은 한 번만 */
        public List<PaymentChoice> paymentConditions() { return offers.stream().map(Offer::condition).distinct().toList(); }

        /** 건 결제 수단 할인의 조건. 없으면 null */
        public PaymentChoice appliedCondition() {
            return paymentPolicyId == null ? null : offers.stream().filter(o -> o.row.discountPolicyId == paymentPolicyId).findFirst().orElseThrow().condition;
        }

        /** 마지막 셈에서 고른 수단에 맞는 할인 하나의 결과: 걸린 것, 없으면 가장 가까운 것. 맞는 할인이 없으면 null */
        public OfferResult paymentOffer() {
            List<OfferResult> all = offers.stream().filter(o -> o.condition.allows(payment)).map(o -> {
                long base = o.offer.targets().stream().mapToLong(i -> sale[i]).sum(), min = o.row.minPurchaseAmt;
                OfferState st = Objects.equals(paymentPolicyId, o.row.discountPolicyId) ? OfferState.APPLIED : !DiscountRules.meetsMinimum(min, base) ? OfferState.MIN_PURCHASE
                        : exhausted.contains(o.row.discountPolicyId) ? OfferState.BUDGET_EXHAUSTED : OfferState.LESS_BENEFICIAL;
                java.math.BigDecimal value = o.row.discountRt != null ? o.row.discountRt : java.math.BigDecimal.valueOf(o.row.discountAmt);
                return new OfferResult(o.row.discountPolicyId, o.row.customerDisplayNm, o.condition, new CouponWalletService.Benefit(o.row.benefitMethodCd, value, o.row.maxDiscountAmt), min, st,
                        st == OfferState.MIN_PURCHASE ? min - base : 0);
            }).toList();
            return all.stream().min(java.util.Comparator.comparing(OfferResult::state).thenComparing(OfferResult::shortAmt).thenComparing(OfferResult::policyId)).orElse(null);
        }

        /** 고객에게 보일 할인 이름 */
        public String name(Long policyId) { return policyId == null ? null : names.get(policyId); }

        /** 고른 쿠폰 가운데 쓰지 못한 것과 까닭 */
        public Map<Long, Unused> unused() { return unused; }

        /**
         * 상품 할인. 배열은 SKU 순서 그대로. 등급과 임직원 할인을 바꿔 가며 여러 번 불러도 되고 마지막 결과가 남는다.
         *
         * @param gradeAmts 상품마다 준 등급이나 임직원 할인 @param employee 그것이 임직원 할인인가
         */
        public Resolved items(long[] saleAmts, int[] qty, long[] gradeAmts, boolean[] employee) {
            sale = saleAmts;
            if (before == null) before = new LinkedHashMap<>(unused);
            unused.clear();
            unused.putAll(before);
            List<Line> lines = new ArrayList<>();
            for (int i = 0; i < skus.size(); i++) {
                Chosen c = take(sel.productCouponBySku.get(skus.get(i).skuId), "PRODUCT_COUPON");
                if (c != null && !c.targets.contains(i)) c = drop(c, Unused.NOT_TARGET);
                lines.add(new Line(saleAmts[i], qty[i], gradeAmts[i], instants.get(i), c == null ? null : c.coupon, couponAllowed[i], employee[i]));
            }
            Chosen cart = take(sel.cartCouponId, "CART_COUPON");
            Resolved r = withinBudget(lines, cart == null ? null : new CartCoupon(cart.coupon, cart.targets));
            if (!r.exact()) log.warn("함께 구매의 짝이 {}가지를 넘어 두 가지만 견주었다. 상품 {}줄", BundlePlanner.LIMIT, lines.size());
            unused.putAll(r.unused());
            return r;
        }

        /** 예산이 모자란 정책은 그 할인만 빼고 다시 셈한다 (PM-164) */
        private Resolved withinBudget(List<Line> lines, CartCoupon cart) {
            Set<Long> out = new HashSet<>();
            Map<Long, Unused> short_ = new LinkedHashMap<>();
            while (true) {
                List<Line> now = lines.stream().map(l -> new Line(l.saleAmt(), l.qty(), l.gradeAmt(), l.instants().stream().filter(p -> !out.contains(p.policyId())).toList(),
                        l.coupon() != null && out.contains(l.coupon().policy().policyId()) ? null : l.coupon(), l.couponAllowed(), l.employee())).toList();
                CartCoupon c = cart != null && out.contains(cart.coupon().policy().policyId()) ? null : cart;
                Resolved r = DiscountResolver.resolve(now, c, bundles.stream().filter(b -> !out.contains(b.policy().policyId())).toList(),
                        offers.stream().filter(o -> o.condition.allows(payment) && !out.contains(o.row.discountPolicyId)).map(Offer::offer).toList());
                used.clear();
                for (int i = 0; i < now.size(); i++) {
                    OrderDiscounts.LineResult x = r.amounts().lines().get(i);
                    if (r.instantPolicyId().get(i) != null) use(r.instantPolicyId().get(i), x.promotionAmt(), null);
                    if (x.couponAmt() > 0) use(now.get(i).coupon().policy().policyId(), x.couponAmt(), now.get(i).coupon().memberCouponId());
                    if (x.paymentMethodAmt() > 0) use(r.paymentPolicyId(), x.paymentMethodAmt(), null);
                    if (x.cartCouponAmt() > 0) use(c.coupon().policy().policyId(), x.cartCouponAmt(), c.coupon().memberCouponId());
                }
                List<Long> over = used.entrySet().stream().filter(e -> left.containsKey(e.getKey()) && e.getValue().amt > left.get(e.getKey())).map(Map.Entry::getKey).toList();
                if (over.isEmpty()) {
                    exhausted = out;
                    paymentPolicyId = r.paymentPolicyId();
                    r.unused().putAll(short_);
                    return r;
                }
                out.addAll(over);
                Stream.concat(lines.stream().map(Line::coupon), Stream.of(cart == null ? null : cart.coupon())).filter(k -> k != null && over.contains(k.policy().policyId()))
                        .forEach(k -> short_.put(k.memberCouponId(), Unused.BUDGET_EXHAUSTED));
            }
        }

        private void use(long policyId, long amt, Long couponId) {
            used.merge(policyId, new Used(amt, couponId), (a, b) -> new Used(a.amt + b.amt, a.memberCouponId == null ? b.memberCouponId : b.memberCouponId == null ? a.memberCouponId : Long.valueOf(Math.min(a.memberCouponId, b.memberCouponId))));
        }

        /** 정책 번호 순서의 할인 금액. 주문 생성이 예산을 예약할 때 쓴다 */
        public Map<Long, Used> used() { return used; }

        /** 배송비 쿠폰은 등급이나 금액 기준으로 이미 무료인 주문에는 쓰지 않는다 (OC-93 A). 도서산간 추가 배송비는 깎지 않는다 */
        public DeliveryFee deliveryFee(long baseFee, boolean alreadyFree) {
            Chosen c = take(sel.deliveryCouponId, "DELIVERY_FEE_COUPON");
            if (c == null) return new DeliveryFee(null, 0);
            Policy p = c.coupon.policy();
            if (alreadyFree || baseFee == 0) c = drop(c, Unused.ALREADY_FREE);
            else if (c.targets.isEmpty()) c = drop(c, Unused.NOT_TARGET);
            else if (!DiscountRules.meetsMinimum(p.minPurchaseAmt(), c.targets.stream().mapToLong(i -> sale[i]).sum())) c = drop(c, Unused.MIN_PURCHASE);
            if (c == null) return new DeliveryFee(null, 0);
            long amt = p.benefit() == null ? baseFee : DiscountRules.discount(p.benefit(), baseFee);
            if (left.containsKey(p.policyId()) && amt + (used.containsKey(p.policyId()) ? used.get(p.policyId()).amt : 0) > left.get(p.policyId())) {
                drop(c, Unused.BUDGET_EXHAUSTED);
                return new DeliveryFee(null, 0);
            }
            use(p.policyId(), amt, c.coupon.memberCouponId());
            return new DeliveryFee(c.coupon.memberCouponId(), amt);
        }

        private Chosen take(Long id, String typeCd) {
            Chosen c = id == null ? null : chosen.get(id);
            return c != null && !c.typeCd.equals(typeCd) ? drop(c, Unused.NOT_USABLE) : c;
        }

        private Chosen drop(Chosen c, Unused why) {
            unused.put(c.coupon.memberCouponId(), why);
            return null;
        }
    }
}
