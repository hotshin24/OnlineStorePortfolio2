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
        if (mapper.updateOrderSummaryStatus(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 " + o.orderNo + "이 다른 처리에서 바뀌었습니다.");
        o.orderStatusCd = s;
        o.rowVersionNo++;
    }
}
