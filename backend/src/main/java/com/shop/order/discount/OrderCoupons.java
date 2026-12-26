package com.shop.order.discount;

import com.shop.member.service.MemberLockSupport;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.mapper.OrderDiscountMapper;
import com.shop.order.mapper.OrderDiscountMapper.UsedCoupon;
import com.shop.promotion.mapper.PromotionMapper;
import com.shop.promotion.service.CouponOrderService;
import com.shop.promotion.service.DiscountBudgetService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 주문의 결과를 그 주문에 쓴 쿠폰과 정책의 예산에 옮긴다. 부르는 쪽이 주문과 주문 상품을 먼저 잠근다.
 * 회원 → 정의(공유) → 쿠폰 → 규칙(예산) → 재고 순서로 잠근다. 재고를 먼저 만져야 하는 취소와 결품은 재고 앞에서 lockBeforeStock을 부른다.
 * 쿠폰도 예산도 쓰지 않은 주문은 아무것도 잠그지 않는다.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OrderCoupons {
    @org.springframework.beans.factory.annotation.Autowired private com.shop.freebie.FreebieFulfillmentMapper gifts;

    private final OrderDiscountMapper mapper;
    private final CouponOrderService coupons;
    private final MemberLockSupport members;
    private final DiscountBudgetService budgets;
    private final PromotionMapper promotions;

    public OrderCoupons(OrderDiscountMapper mapper, CouponOrderService coupons, MemberLockSupport members, DiscountBudgetService budgets, PromotionMapper promotions) {
        this.budgets = budgets;
        this.promotions = promotions;
        this.mapper = mapper;
        this.coupons = coupons;
        this.members = members;
    }

    /** 주문 생성: 부르는 쪽이 회원 행을 배타로 잡고 있다 */
    public void reserve(long memberId, long orderId, Collection<Long> couponIds, java.util.Map<Long, OrderDiscountService.Used> used, LocalDateTime now) {
        if (!couponIds.isEmpty()) coupons.reserve(memberId, orderId, couponIds, now);
        used.forEach((policyId, u) -> {   // 정책 번호 순서다. 남은 예산은 규칙 행을 잠근 채 이미 확인했다
            if (!budgets.reserve(policyId, orderId, u.amt(), u.memberCouponId(), now)) throw new IllegalStateException("예산을 확인한 뒤에 모자라졌다: " + policyId);
        });
    }

    /**
     * 이 주문들이 쓴 쿠폰과 예산을 바꾸기 전에 정의(공유) → 쿠폰 → 규칙(예산) 순서로 한꺼번에 잠근다. 회원은 부르는 쪽이 먼저 잠근다.
     * 쿠폰을 바꾸면 실적 행이 외래 키로 규칙 행을 공유로 잡는다. 예산을 고칠 배타 잠금을 그 뒤에 얻으면 같은 행사를 쓴 두 주문이 서로를 기다린다 (23번이 찾음, D23-26).
     */
    public void lockBeforeStock(Collection<Long> orderIds) {
        TreeSet<Long> policies = new TreeSet<>(), used = new TreeSet<>();
        for (long o : orderIds) {
            Long gift = mapper.findGiftPolicy(o); if (gift != null) policies.add(gift);
            mapper.findApplied(o).forEach(a -> policies.add(a.discountPolicyId));
            mapper.findUsedCoupons(o).forEach(u -> used.add(u.memberCouponId));
        }
        policies.forEach(promotions::lockPolicyShared);
        if (!used.isEmpty()) promotions.lockCouponsByIds(used);
        if (!policies.isEmpty()) mapper.findBudgets(policies, true);
    }

    public void paid(long orderId, Long memberId, long paymentId, LocalDateTime now) {
        if (!locked(orderId, memberId)) return;
        coupons.use(orderId, now);
        budgets.settle(orderId, paymentId, now);
    }

    /** 결제하지 못하고 끝난 주문 @param failed 시도 상한에 닿아 끝났으면 true, 기한이 지났으면 false */
    public void expired(long orderId, Long memberId, boolean failed, LocalDateTime now) {
        if (!locked(orderId, memberId)) return;
        String reason = failed ? "PAYMENT_FAILED" : "PAYMENT_EXPIRED";
        coupons.release(orderId, reason, now);
        budgets.release(orderId, reason, now);
    }

    /**
     * 취소나 반품을 주문 상품에 반영한 뒤 부른다. 쿠폰이 걸린 상품이 모두 취소되거나 반품됐을 때만 그 쿠폰을 돌려준다 (PM-13 A).
     * 배송비 쿠폰은 배송을 하지 않았을 때, 곧 모든 상품이 취소됐을 때만 돌려준다. 두 번 불러도 결과가 같다.
     */
    public void ended(long orderId, Long memberId, List<OrderShipmentItem> items, boolean returned, LocalDateTime now) {
        String reason = returned ? "ORDER_RETURNED" : "ORDER_CANCELED";
        if (!locked(orderId, memberId)) return;
        Set<Long> ids = new java.util.HashSet<>(restorable(mapper.findUsedCoupons(orderId), items));
        // 탈퇴가 확정된 회원의 쿠폰은 살리지 않고 쓴 상태로 둔다. 탈퇴 때 쓰지 않은 쿠폰을 지우는 규칙(PM-46 A)과 같게. 예산은 아래에서 돌려놓는다
        if (!ids.isEmpty()) mapper.findWithdrawnOwnersCoupons(ids).forEach(ids::remove);
        if (!ids.isEmpty()) coupons.restore(orderId, ids, reason, now);
        // 예산은 취소·반품이 끝난 수량의 할인만큼 돌려놓는다. 쿠폰은 돌려주지 않는 일부 취소에서도 같다 (PM-166)
        boolean allCanceled = items.stream().allMatch(i -> i.canceledQty == i.orderQty);
        for (OrderDiscountMapper.AppliedDiscount a : mapper.findApplied(orderId)) {
            OrderShipmentItem i = items.stream().filter(x -> x.orderItemId == a.orderItemId).findFirst().orElseThrow();
            int ended = i.canceledQty + i.returnedQty;
            long amt = (a.deliveryFee ? (allCanceled ? a.discountAmt : 0) : ended == i.orderQty ? a.discountAmt : a.discountAmt * ended / i.orderQty) - a.restoredAmt;
            if (amt > 0) budgets.restore(a.discountPolicyId, orderId, a.orderItemId, ended, amt, reason, now);
        }
        if (gifts != null && items.stream().allMatch(i -> i.orderQty == i.canceledQty + i.returnedQty)) {
            var gift = gifts.findGift(orderId);
            if (gift != null && gift.promotionId != null && "RESERVED".equals(gift.freebieReservationStatusCd)) {
                var first = items.getFirst();
                budgets.restore(gift.promotionId, orderId, first.orderItemId, first.orderQty,
                        Math.multiplyExact(gift.freebieUnitValueAmt, gift.freebieQty), reason, now);
            }
        }
    }

    static Set<Long> restorable(List<UsedCoupon> used, List<OrderShipmentItem> items) {
        Set<Long> live = items.stream().filter(i -> i.canceledQty + i.returnedQty < i.orderQty).map(i -> i.orderItemId).collect(Collectors.toSet());
        boolean allCanceled = items.stream().allMatch(i -> i.canceledQty == i.orderQty);
        Set<Long> keep = used.stream().filter(u -> u.orderItemId == null ? !allCanceled : live.contains(u.orderItemId)).map(u -> u.memberCouponId).collect(Collectors.toSet());
        return used.stream().map(u -> u.memberCouponId).filter(id -> !keep.contains(id)).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    /** 할인을 쓴 주문이면 회원부터 차례로 잠그고 true */
    private boolean locked(long orderId, Long memberId) {
        if (mapper.findGiftPolicy(orderId) == null && mapper.findApplied(orderId).isEmpty() && mapper.findUsedCoupons(orderId).isEmpty()) return false;
        if (memberId != null) members.lockSharedBeforeStock(memberId);
        lockBeforeStock(List.of(orderId));
        return true;
    }
}
