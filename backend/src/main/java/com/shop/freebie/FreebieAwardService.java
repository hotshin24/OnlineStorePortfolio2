package com.shop.freebie;

import com.shop.common.persistence.Audited;
import com.shop.member.domain.OrderMemberSnapshot;
import com.shop.order.discount.PolicyMatcher;
import com.shop.order.mapper.OrderDiscountMapper;
import com.shop.product.domain.OrderableSku;
import com.shop.promotion.domain.PromotionRows.Policy;
import com.shop.promotion.mapper.PromotionMapper;
import com.shop.promotion.service.DiscountBudgetService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class FreebieAwardService {
    public record Candidate(Policy policy, FreebieRows.Item primary, FreebieRows.Item substitute) {}
    public record Plan(List<Candidate> candidates) {}
    private final FreebieAwardMapper mapper;
    private final FreebieMapper items;
    private final FreebieStockMapper stocks;
    private final OrderDiscountMapper discounts;
    private final PromotionMapper promotions;
    private final DiscountBudgetService budget;
    public FreebieAwardService(FreebieAwardMapper mapper, FreebieMapper items, FreebieStockMapper stocks,
                               OrderDiscountMapper discounts, PromotionMapper promotions, DiscountBudgetService budget) {
        this.mapper = mapper; this.items = items; this.stocks = stocks; this.discounts = discounts; this.promotions = promotions; this.budget = budget;
    }
    /** 상품을 읽은 뒤 주문 INSERT 전에 품목 사본을 공유 잠금으로 확보한다(OC-359). */
    public Plan prepare(OrderMemberSnapshot member, List<OrderableSku> skus, Map<Long, Long> netBySku, LocalDateTime now) {
        if ("Y".equals(member.testAccountYn)) return new Plan(List.of());
        List<Policy> open = mapper.findOpen(now).stream().map(p -> promotions.lockPolicyShared(p.discountPolicyId))
                .filter(p -> p != null && "Y".equals(p.useYn) && p.deletedAt == null && !now.isBefore(p.policyStartAt) && now.isBefore(p.policyEndAt)
                     && (!"Y".equals(p.approvalRequiredYn) || "APPROVED".equals(p.approvalStatusCd))).toList();
        if (open.isEmpty()) return new Plan(List.of());
        var facts = discounts.findMemberFacts(member.memberId, now);
        Map<Long, OrderDiscountMapper.StyleKeys> keys = discounts.findStyleKeys(skus.stream().map(k -> k.styleId).distinct().toList())
                .stream().collect(Collectors.toMap(k -> k.styleId, k -> k));
        Map<Long, FreebieRows.Item> locked = new HashMap<>();
        TreeSet<Long> ids = new TreeSet<>();
        open.forEach(p -> { ids.add(p.freebieItemId); if (p.substituteFreebieItemId != null) ids.add(p.substituteFreebieItemId); });
        ids.forEach(id -> locked.put(id, items.shareItem(id)));
        List<Candidate> eligible = new ArrayList<>();
        for (Policy p : open) {
            if ("Y".equals(p.employeeExcludedYn)) continue; // 등록 단계에서 아직 허용하지 않는 조건
            if ("Y".equals(p.firstPurchaseOnlyYn) && !facts.firstPurchase) continue;
            if (p.newMemberJoinDayCnt != null && !now.isBefore(facts.joinedAt.plusDays(p.newMemberJoinDayCnt))) continue;
            if ("Y".equals(p.rejoinRestrictionAppliedYn) && facts.newMemberBenefitRestrictionEndDt != null
                    && !now.toLocalDate().isAfter(facts.newMemberBenefitRestrictionEndDt)) continue;
            List<PolicyMatcher.Target> targets = promotions.findTargets(p.discountPolicyId, now).stream().map(t -> new PolicyMatcher.Target(
                    PolicyMatcher.TargetType.valueOf(t.targetTypeCd), "INCLUDE".equals(t.inclusionTypeCd),
                    "MEMBER_GRADE".equals(t.targetTypeCd) ? t.gradeCd : java.util.stream.Stream.of(t.styleId, t.styleColorId, t.categoryId, t.brandId, t.seasonId).filter(Objects::nonNull).findFirst().orElseThrow())).toList();
            if (!PolicyMatcher.matchesGrade(targets, member.gradeCd)) continue;
            long net = 0;
            boolean matched = false;
            for (OrderableSku sku : skus) {
                var k = keys.get(sku.styleId);
                var categories = new HashSet<Long>(); categories.add(k.categoryId);
                if (k.middleCategoryId != null) categories.add(k.middleCategoryId); if (k.largeCategoryId != null) categories.add(k.largeCategoryId);
                var brands = new HashSet<Long>(); brands.add(k.brandId); if (k.parentBrandId != null) brands.add(k.parentBrandId);
                if (PolicyMatcher.matches(targets, new PolicyMatcher.Product(sku.styleId, sku.styleColorId, categories, brands, k.seasonId))) {
                    matched = true; net = Math.addExact(net, netBySku.get(sku.skuId));
                }
            }
            if (!matched || net < p.minPurchaseAmt) continue;
            eligible.add(new Candidate(p, active(locked.get(p.freebieItemId)), active(locked.get(p.substituteFreebieItemId))));
        }
        // 다른 상품 예산과 마찬가지로 재고 전에 잡고, 재고 잠금 뒤에는 새 예산 행을 잡지 않는다.
        eligible.stream().map(c -> c.policy.discountPolicyId).sorted().forEach(promotions::lockBudget);
        eligible.sort(Comparator.<Candidate>comparingLong(c -> value(c.primary != null ? c.primary : c.substitute)).reversed()
                .thenComparing(c -> c.policy.policyEndAt).thenComparing(c -> c.policy.discountPolicyNo));
        return new Plan(List.copyOf(eligible));
    }
    private static FreebieRows.Item active(FreebieRows.Item i) { return i != null && "Y".equals(i.useYn) ? i : null; }
    private static long value(FreebieRows.Item i) { return i == null ? -1 : i.freebieValueAmt; }

    /** 판매 상품 현재고를 모두 잡은 뒤 호출. 사은품 부족은 주문 실패로 만들지 않는다. */
    public String reserve(Plan plan, long orderId, LocalDateTime now) {
        if (plan.candidates.isEmpty()) return null;
        Candidate c = plan.candidates.getFirst();
        var itemIds = java.util.stream.Stream.of(c.primary, c.substitute).filter(Objects::nonNull).map(i -> i.freebieItemId).distinct().toList();
        if (!itemIds.isEmpty()) {
            List<FreebieStockMapper.Stock> locked = mapper.stockIds(itemIds).stream().map(stocks::lockStock).toList();
            for (FreebieRows.Item item : java.util.stream.Stream.of(c.primary, c.substitute).filter(Objects::nonNull).toList()) {
                for (var stock : locked) {
                    if (!"ACTIVE".equals(stock.freebieIssueStatusCd) || stock.freebieItemId != item.freebieItemId || stock.normalQty - stock.reservedQty - stock.safetyStockQty < c.policy.freebieQty) continue;
                    long cost = Math.multiplyExact(item.freebieValueAmt, c.policy.freebieQty);
                    if (!budget.reserve(c.policy.discountPolicyId, orderId, cost, null, now)) return unavailable();
                    if (stocks.reserve(stock.freebieStockId, c.policy.freebieQty, new Audited() {}) != 1) throw FreebieItemService.invalid("사은품 예약 중 현재고가 바뀌었습니다.");
                    var row = new FreebieAwardMapper.Award(); row.orderId = orderId; row.freebieItemId = item.freebieItemId;
                    row.freebieStockId = stock.freebieStockId; row.freebieQty = c.policy.freebieQty; row.freebieUnitValueAmt = item.freebieValueAmt;
                    row.promotionId = c.policy.discountPolicyId; row.at = now; mapper.save(row);
                    return null;
                }
            }
        }
        return unavailable();
    }
    private static String unavailable() { return "사은품 재고 또는 행사 예산이 소진되어 사은품 없이 주문되었습니다."; }
}
