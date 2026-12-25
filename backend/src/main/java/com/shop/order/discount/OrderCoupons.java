package com.shop.order.discount;

import com.shop.member.service.MemberLockSupport;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.mapper.OrderDiscountMapper;
import com.shop.order.mapper.OrderDiscountMapper.UsedCoupon;
import com.shop.promotion.service.CouponOrderService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 주문의 결과를 그 주문에 쓴 쿠폰에 옮긴다. 부르는 쪽이 주문과 주문 상품을 먼저 잠근다.
 * 회원 → 쿠폰 → 재고 순서로 잠그므로 재고를 잡기 전에 부른다. 쿠폰이 없는 주문은 아무것도 잠그지 않는다.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OrderCoupons {

    private final OrderDiscountMapper mapper;
    private final CouponOrderService coupons;
    private final MemberLockSupport members;

    public OrderCoupons(OrderDiscountMapper mapper, CouponOrderService coupons, MemberLockSupport members) {
        this.mapper = mapper;
        this.coupons = coupons;
        this.members = members;
    }

    /** 주문 생성: 부르는 쪽이 회원 행을 배타로 잡고 있다 */
    public void reserve(long memberId, long orderId, Collection<Long> couponIds, LocalDateTime now) {
        if (!couponIds.isEmpty()) coupons.reserve(memberId, orderId, couponIds, now);
    }

    public void paid(long orderId, Long memberId, LocalDateTime now) {
        if (locked(orderId, memberId)) coupons.use(orderId, now);
    }

    /** 결제하지 못하고 끝난 주문 @param failed 시도 상한에 닿아 끝났으면 true, 기한이 지났으면 false */
    public void expired(long orderId, Long memberId, boolean failed, LocalDateTime now) {
        if (locked(orderId, memberId)) coupons.release(orderId, failed ? "PAYMENT_FAILED" : "PAYMENT_EXPIRED", now);
    }

    /**
     * 취소나 반품을 주문 상품에 반영한 뒤 부른다. 쿠폰이 걸린 상품이 모두 취소되거나 반품됐을 때만 그 쿠폰을 돌려준다 (PM-13 A).
     * 배송비 쿠폰은 배송을 하지 않았을 때, 곧 모든 상품이 취소됐을 때만 돌려준다. 두 번 불러도 결과가 같다.
     */
    public void ended(long orderId, Long memberId, List<OrderShipmentItem> items, boolean returned, LocalDateTime now) {
        List<UsedCoupon> used = mapper.findUsedCoupons(orderId);
        if (used.isEmpty()) return;
        Set<Long> ids = restorable(used, items);
        if (ids.isEmpty()) return;
        members.lockSharedBeforeStock(memberId);
        coupons.restore(orderId, ids, returned ? "ORDER_RETURNED" : "ORDER_CANCELED", now);
    }

    static Set<Long> restorable(List<UsedCoupon> used, List<OrderShipmentItem> items) {
        Set<Long> live = items.stream().filter(i -> i.canceledQty + i.returnedQty < i.orderQty).map(i -> i.orderItemId).collect(Collectors.toSet());
        boolean allCanceled = items.stream().allMatch(i -> i.canceledQty == i.orderQty);
        Set<Long> keep = used.stream().filter(u -> u.orderItemId == null ? !allCanceled : live.contains(u.orderItemId)).map(u -> u.memberCouponId).collect(Collectors.toSet());
        return used.stream().map(u -> u.memberCouponId).filter(id -> !keep.contains(id)).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private boolean locked(long orderId, Long memberId) {
        if (mapper.findUsedCoupons(orderId).isEmpty()) return false;
        members.lockSharedBeforeStock(memberId);
        return true;
    }
}
