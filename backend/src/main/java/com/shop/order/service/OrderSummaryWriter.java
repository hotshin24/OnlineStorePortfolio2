package com.shop.order.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.domain.OrderStatusChange;
import com.shop.order.mapper.OrderMapper;
import org.springframework.stereotype.Component;

import java.util.List;

/** 주문 상태를 주문 상품 상태 요약으로 다시 계산해 쓴다 (7-1 A, OC-71 A). 호출자가 주문 행을 잠근 트랜잭션 안에서 부른다 */
@Component
class OrderSummaryWriter {

    /** 주문 끝 상태 (주문 OC-79 A): 완료, 전체 취소, 전체 반품, 취소·반품 종료 */
    private static final java.util.Set<String> CLOSED = java.util.Set.of("COMPLETED", "ALL_CANCELED", "ALL_RETURNED", "CANCELED_RETURNED");

    private final OrderMapper mapper;

    OrderSummaryWriter(OrderMapper mapper) {
        this.mapper = mapper;
    }

    void resummarize(OrderShipmentOrder o, List<OrderShipmentItem> items) {
        String s = OrderStatusSummary.of(items.stream().map(i -> i.orderItemStatusCd).toList());
        if (s.equals(o.orderStatusCd)) return;
        OrderStatusChange c = new OrderStatusChange();
        c.orderId = o.orderId;
        c.previousStatusCd = o.orderStatusCd;
        c.newStatusCd = s;
        c.rowVersionNo = o.rowVersionNo;
        c.closeHold = CLOSED.contains(s);   // 끝 상태면 보류 자동 해제 ORDER_CLOSED (주문 OC-79 A, 구현 IM-402 A)
        if (mapper.updateOrderSummaryStatus(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 " + o.orderNo + "이 다른 처리에서 바뀌었습니다.");
        o.orderStatusCd = s;
        o.rowVersionNo++;
    }
}
