package com.shop.order.service;

import com.shop.common.persistence.Audited;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.domain.OrderStatusChange;
import com.shop.order.mapper.OrderMapper;
import com.shop.order.mapper.OrderRecordMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 주문 상태를 주문 상품 상태 요약으로 다시 계산해 쓴다 (7-1 A, OC-71 A). 호출자가 주문 행을 잠근 트랜잭션 안에서 부른다.
 * 보존 기산일은 주문이 끝 상태이고 진행 중 클레임이 없는 날이다. 끝난 주문에 클레임이 열리면 비우고, 끝나면 그날로 다시 잡는다 (주문 10-9 B).
 */
@Component
public class OrderSummaryWriter {

    /** 주문 끝 상태 (주문 OC-79 A): 완료, 전체 취소, 전체 반품, 취소·반품 종료 */
    private static final java.util.Set<String> CLOSED = java.util.Set.of("COMPLETED", "ALL_CANCELED", "ALL_RETURNED", "CANCELED_RETURNED");

    private final OrderMapper mapper;
    private final OrderRecords records;
    private final OrderRecordMapper retention;
    private final java.time.Clock clock;

    OrderSummaryWriter(OrderMapper mapper, OrderRecords records, OrderRecordMapper retention, java.time.Clock clock) {
        this.mapper = mapper;
        this.records = records;
        this.retention = retention;
        this.clock = clock;
    }

    /**
     * 반품 신청이 열리거나 끝난 뒤(완료·철회·거절) 같은 트랜잭션에서 부른다 (주문 10-9 B). 끝난 주문이 아니면 아무것도 하지 않는다.
     * 일부 반품이나 철회는 주문 상태가 그대로라 {@link #resummarize}가 기한을 다시 보지 않는다.
     */
    public void claimChanged(long orderId, LocalDateTime now) {
        if (CLOSED.contains(retention.findOrderStatusCd(orderId))) retain(orderId, now);
    }

    private void retain(long orderId, LocalDateTime now) {
        if (retention.countOpenClaims(orderId) == 0) {
            records.retainClosed(orderId, now);   // 보유 기산일·예정일 (IM-457 A)
            return;
        }
        // 이미 옮긴 분리 보관 행의 날은 정한 정책이 없어 그대로 두고, 클레임이 끝날 때 함께 고친다
        if (retention.clearOrderRetention(orderId, new Audited() {}) == 0) return;   // 이미 비어 있거나 파기한 주문
        retention.setRecordRetention(orderId, null, null, null, new Audited() {});
        retention.setPaymentRetention(orderId, null, null, new Audited() {});
        for (Map<String, Object> s : retention.findShipmentRetention(orderId)) {   // 출고도 주문을 따른다 (배송 DC-27 B)
            if (s.get("SHIPMENT_END_DT") != null) retention.clearShipmentRetention(((Number) s.get("SHIPMENT_ID")).longValue(), new Audited() {});
        }
    }

    void resummarize(OrderShipmentOrder o, List<OrderShipmentItem> items) {
        String s = OrderStatusSummary.of(items.stream().map(i -> i.orderItemStatusCd).toList());
        if (s.equals(o.orderStatusCd)) return;
        OrderStatusChange c = new OrderStatusChange();
        c.orderId = o.orderId;
        c.beforeStatusCd = o.orderStatusCd;
        c.afterStatusCd = s;
        c.rowVer = o.rowVer;
        c.closeHold = CLOSED.contains(s);   // 끝 상태면 보류 자동 해제 ORDER_CLOSED (주문 OC-79 A, 구현 IM-402 A)
        String heldReasonCd = c.closeHold ? records.activeHoldReasonCd(o.orderId) : null;
        if (mapper.updateOrderSummaryStatus(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 " + o.orderNo + "이 다른 처리에서 바뀌었습니다.");
        o.orderStatusCd = s;
        o.rowVer++;
        if (c.closeHold) {
            LocalDateTime now = LocalDateTime.now(clock).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
            if (heldReasonCd != null) records.autoRelease(o.orderId, heldReasonCd, now);   // 해제 행 (IM-456 A)
            retain(o.orderId, now);
        }
    }
}
