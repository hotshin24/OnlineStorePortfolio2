package com.shop.pickup.service;

import com.shop.claim.service.ReturnRequestService;
import com.shop.order.service.ConsumerWithdrawalReturnService;
import com.shop.pickup.service.PickupLocks.Locked;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 회수 중 택배사가 잃어버린 상품의 환불을 부르는 곳 (CL-219 A). 환불할 수 있는지는 주문 쪽이 정한다 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class PickupLossRefund {

    @org.springframework.beans.factory.annotation.Autowired private com.shop.freebie.FreebiePickupService freebies;
    @org.springframework.beans.factory.annotation.Autowired private java.time.Clock clock;
    private final PickupLocks locks;
    private final ReturnRequestService claims;
    private final ConsumerWithdrawalReturnService returns;

    public PickupLossRefund(PickupLocks locks, ReturnRequestService claims, ConsumerWithdrawalReturnService returns) {
        this.locks = locks;
        this.claims = claims;
        this.returns = returns;
    }

    /** 배송 사고를 고치다 환불까지 할 수 있는 처리는 운송장과 사고보다 주문과 회수를 먼저 잠근다 */
    public void lock(long pickupWaybillId) { locks.byWaybill(pickupWaybillId, true); }

    /** lock을 부른 뒤, 택배사의 인정을 저장한 다음에 부른다 */
    public void settle(long pickupWaybillId) { settle(locks.byWaybill(pickupWaybillId, true)); }

    void settle(Locked k) {
        k.items.values().stream().filter(i -> i.freebieItemId != null && i.courierLostQty > 0
                && k.request(i.pickupRequestId).pickupRequestStatusCd.equals("PICKUP_COMPLETED"))
                .forEach(i -> freebies.settle(i.claimItemId, null, java.time.LocalDateTime.now(clock)));
        k.items.values().stream().filter(i -> i.freebieItemId == null && i.courierLostQty > 0 && k.request(i.pickupRequestId).pickupRequestStatusCd.equals("PICKUP_COMPLETED"))
                .map(i -> claims.orderItemOf(i.claimItemId)).distinct().sorted().forEach(returns::settleLosses);
    }

    void withdrawn(long claimItemId, int qty, String basis) { returns.refundWithdrawnLoss(claimItemId, qty, basis); }
}
