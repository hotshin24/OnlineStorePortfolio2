package com.shop.order.service;

import com.shop.pickup.mapper.PickupReturnMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 택배사가 분실을 인정했지만 그때 환불할 수 없던 수량을, 주문 상품이 바뀔 때 다시 본다 (CL-219 A).
 * 예: 다른 한 벌이 미수령이라 출고로 돌아가 있던 상품이 재발송이나 환불로 다시 배송 완료가 됐다. 아직 할 수 없으면 아무 일도 하지 않는다.
 */
@Component
class PendingLossRefund implements OrderItemChangeListener {

    private final PickupReturnMapper pickups;
    private final ConsumerWithdrawalReturnService returns;

    PendingLossRefund(PickupReturnMapper pickups, ConsumerWithdrawalReturnService returns) {
        this.pickups = pickups;
        this.returns = returns;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void onOrderItemsChanged(List<Long> orderItemIds, LocalDateTime now) { pickups.findItemsWithLoss(orderItemIds).forEach(returns::settleLosses); }
}
