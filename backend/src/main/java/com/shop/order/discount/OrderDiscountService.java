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

    private final OrderDiscountMapper mapper;
    private final PromotionMapper promotions;

    public OrderDiscountService(OrderDiscountMapper mapper, PromotionMapper promotions) {
        this.mapper = mapper;
        this.promotions = promotions;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Prepared prepare(OrderMemberSnapshot m, List<OrderableSku> skus, Selection sel, LocalDateTime now, boolean lock) {
        List<Long> chosen = sel.all();
        if (new HashSet<>(chosen).size() != chosen.size()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "같은 쿠폰을 두 번 넣었습니다.");
        Set<Long> skuIds = skus.stream().map(k -> k.skuId).collect(Collectors.toSet());
        if (!skuIds.containsAll(sel.productCouponBySku.keySet())) throw new BusinessException(ErrorCode.INVALID_REQUEST, "주문하지 않는 상품에 쿠폰을 골랐습니다.");

        MemberFacts who = mapper.findMemberFacts(m.memberId, now);
        boolean test = "Y".equals(m.testAccountYn);   // 테스트 계정은 할인 정책의 대상이 아니다 (PM-19 A)
        List<PolicyRow> instants = test ? List.of() : mapper.findInstantPolicies(now).stream().filter(p -> memberOk(p, who, now)).toList();
        Map<Long, PromotionRows.Coupon> coupons = new HashMap<>();
        Map<Long, PromotionRows.Policy> policies = new HashMap<>();
        if (!chosen.isEmpty()) {
            List<PromotionRows.Coupon> found = promotions.findCouponsByIds(new TreeSet<>(chosen));
            for (long id : new TreeSet<>(found.stream().map(c -> c.discountPolicyId).toList())) policies.put(id, lock ? promotions.lockPolicyShared(id) : promotions.findPolicy(id));
            (lock && !found.isEmpty() ? promotions.lockCouponsByIds(new TreeSet<>(chosen)) : found).forEach(c -> coupons.put(c.memberCouponId, c));
        }

        TreeSet<Long> ids = new TreeSet<>(policies.keySet());
        instants.forEach(p -> ids.add(p.discountPolicyId));
        Map<Long, List<Target>> targets = new HashMap<>();
        if (!ids.isEmpty()) for (TargetRow t : mapper.findTargets(ids, now)) {
            TargetType type = TARGET_TYPES.get(t.targetTypeCd);
            if (type != null) targets.computeIfAbsent(t.discountPolicyId, x -> new ArrayList<>())
                    .add(new Target(type, "INCLUDE".equals(t.inclusionTypeCd), type == TargetType.MEMBER_GRADE ? t.gradeCd : t.targetKeyId));
        }
        Prepared p = new Prepared(skus, sel);
        if (ids.isEmpty()) return p;

        Map<Long, StyleKeys> keys = mapper.findStyleKeys(skus.stream().map(k -> k.styleId).collect(Collectors.toCollection(TreeSet::new))).stream().collect(Collectors.toMap(k -> k.styleId, k -> k));
        List<Product> products = skus.stream().map(k -> product(k, keys.get(k.styleId))).toList();
        for (PolicyRow r : instants) {
            List<Target> ts = targets.getOrDefault(r.discountPolicyId, List.of());
            if (!PolicyMatcher.matchesGrade(ts, m.gradeCd)) continue;
            p.names.put(r.discountPolicyId, r.customerDisplayNm);
            Policy policy = new Policy(r.discountPolicyId, r.discountPolicyNo, benefit(r.benefitMethodCd, r.discountAmt, r.discountRt, r.maxDiscountAmt), r.minPurchaseAmt,
                    "Y".equals(r.gradeDiscountStackableYn), r.policyEndAt);
            for (int i = 0; i < skus.size(); i++) if (PolicyMatcher.matches(ts, products.get(i))) p.instants.get(i).add(policy);
        }
        for (int i = 0; i < skus.size(); i++) p.couponAllowed[i] = "N".equals(keys.get(skus.get(i).styleId).couponExcludedYn);
        for (long id : chosen) {
            PromotionRows.Coupon c = coupons.get(id);
            PromotionRows.Policy q = c == null ? null : policies.get(c.discountPolicyId);
            List<Target> ts = c == null ? List.of() : targets.getOrDefault(c.discountPolicyId, List.of());
            if (c == null || c.memberId != m.memberId || test || who.couponRestricted || !usable(c, q, now)) p.unused.put(id, Unused.NOT_USABLE);
            else if (!PolicyMatcher.matchesGrade(ts, m.gradeCd)) p.unused.put(id, Unused.NOT_TARGET);
            else {
                boolean free = "FREE_SHIPPING".equals(q.benefitMethodCd);
                Set<Integer> at = new TreeSet<>();
                for (int i = 0; i < skus.size(); i++) if (p.couponAllowed[i] && PolicyMatcher.matches(ts, products.get(i))) at.add(i);
                p.chosen.put(id, new Chosen(new Coupon(id, new Policy(q.discountPolicyId, q.discountPolicyNo, free ? null : benefit(q.benefitMethodCd, q.discountAmt, q.discountRt, q.maxDiscountAmt),
                        q.minPurchaseAmt, "Y".equals(q.gradeDiscountStackableYn), q.policyEndAt)), q.discountPolicyTypeCd, at));
            }
        }
        return p;
    }

    /** 정책이 끝났거나 멈췄어도 받은 쿠폰은 쓸 수 있고, 발급분까지 회수한 것만 못 쓴다 (PM-39 A). 예산이 있는 정책은 예산 원장이 생길 때까지 쓰지 못한다 */
    private static boolean usable(PromotionRows.Coupon c, PromotionRows.Policy q, LocalDateTime now) {
        return "AVAILABLE".equals(c.couponStatusCd) && !now.isBefore(c.usageStartAt) && now.isBefore(c.expiresAt) && !"Y".equals(q.issuedCouponRevokedYn) && q.budgetAmt == null;
    }

    private static boolean memberOk(PolicyRow p, MemberFacts w, LocalDateTime now) {
        return (p.newMemberJoinDayCnt == null || now.isBefore(w.joinedAt.plusDays(p.newMemberJoinDayCnt)))
                && (!"Y".equals(p.rejoinRestrictionAppliedYn) || w.newMemberBenefitRestrictionEndDt == null || w.newMemberBenefitRestrictionEndDt.isBefore(now.toLocalDate()));
    }

    private static final Map<String, TargetType> TARGET_TYPES = Map.of("STYLE", TargetType.STYLE, "STYLE_COLOR", TargetType.STYLE_COLOR, "CATEGORY", TargetType.CATEGORY,
            "BRAND", TargetType.BRAND, "SEASON", TargetType.SEASON, "MEMBER_GRADE", TargetType.MEMBER_GRADE);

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

    /** 읽어 둔 정책과 쿠폰. 여기서부터는 DB를 보지 않는다 */
    public static final class Prepared {
        private final List<OrderableSku> skus;
        private final Selection sel;
        private final List<List<Policy>> instants = new ArrayList<>();
        private final boolean[] couponAllowed;
        private final Map<Long, Chosen> chosen = new HashMap<>();
        private final Map<Long, String> names = new HashMap<>();
        private final Map<Long, Unused> unused = new LinkedHashMap<>();
        private long[] sale;

        private Prepared(List<OrderableSku> skus, Selection sel) {
            this.skus = skus;
            this.sel = sel;
            this.couponAllowed = new boolean[skus.size()];
            skus.forEach(k -> instants.add(new ArrayList<>()));
        }

        /** 고객에게 보일 할인 이름 */
        public String name(Long policyId) { return policyId == null ? null : names.get(policyId); }

        /** 고른 쿠폰 가운데 쓰지 못한 것과 까닭 */
        public Map<Long, Unused> unused() { return unused; }

        /** 상품 할인. saleAmts와 gradeAmts는 SKU 순서 그대로 */
        public Resolved items(long[] saleAmts, long[] gradeAmts) {
            sale = saleAmts;
            List<Line> lines = new ArrayList<>();
            for (int i = 0; i < skus.size(); i++) {
                Chosen c = take(sel.productCouponBySku.get(skus.get(i).skuId), "PRODUCT_COUPON");
                if (c != null && !c.targets.contains(i)) c = drop(c, Unused.NOT_TARGET);
                lines.add(new Line(saleAmts[i], gradeAmts[i], instants.get(i), c == null ? null : c.coupon, couponAllowed[i]));
            }
            Chosen cart = take(sel.cartCouponId, "CART_COUPON");
            Resolved r = DiscountResolver.resolve(lines, cart == null ? null : new CartCoupon(cart.coupon, cart.targets));
            unused.putAll(r.unused());
            return r;
        }

        /** 배송비 쿠폰은 등급이나 금액 기준으로 이미 무료인 주문에는 쓰지 않는다 (OC-93 A). 도서산간 추가 배송비는 깎지 않는다 */
        public DeliveryFee deliveryFee(long baseFee, boolean alreadyFree) {
            Chosen c = take(sel.deliveryCouponId, "DELIVERY_FEE_COUPON");
            if (c == null) return new DeliveryFee(null, 0);
            Policy p = c.coupon.policy();
            if (alreadyFree || baseFee == 0) c = drop(c, Unused.ALREADY_FREE);
            else if (c.targets.isEmpty()) c = drop(c, Unused.NOT_TARGET);
            else if (!DiscountRules.meetsMinimum(p.minPurchaseAmt(), c.targets.stream().mapToLong(i -> sale[i]).sum())) c = drop(c, Unused.MIN_PURCHASE);
            if (c == null) return new DeliveryFee(null, 0);
            return new DeliveryFee(c.coupon.memberCouponId(), p.benefit() == null ? baseFee : DiscountRules.discount(p.benefit(), baseFee));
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
