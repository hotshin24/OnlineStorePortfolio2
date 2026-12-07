package com.shop.order.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.order.domain.*;
import com.shop.order.mapper.OrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 배송 처리를 주문에 반영한다 (IM-62 B). 배송 모듈이 자기 트랜잭션 안에서 주문 행 → 출고 요청 → 출고 순으로 잠그며 부른다 (DC-148 A, MANDATORY).
 * <ul>
 *   <li>출고 요청: 주문 상품 결제 완료 → 출고 요청, 이력 SHIPMENT_REQUESTED(출고 요청 ID), 출고 요청 일시 = 요청 일시 (1-5 A).</li>
 *   <li>출발: 주문 상품 출고 요청 → 출고, 이력 DELIVERY_UPDATE(출고 ID, 이번 출발 수량), 출고 일시는 첫 출고만 (1-7 A, OC-257 A, OC-271 A).
 *       이미 출고인 상품(나뉘어 출고)은 상태가 그대로라 이력을 쓰지 않는다.</li>
 *   <li>결품 (IM-81 A): 취소 수량 증가·공급 곤란 사유 OUT_OF_STOCK (IM-88 A). 전량이 취소되면 상태 취소와 이력 OUT_OF_STOCK_CANCELED
 *       (출고 요청·출고 요청 상품·결품 처리 키·이번 취소 수량, OC-322 A), 일부 결품은 상태가 그대로라 이력을 쓰지 않는다 (OC-168 A).
 *       취소 수량 증가로 배송 완료를 다시 판정하는 일(OC-256 A)은 1차에 배송 완료 반영이 없어 아직 할 것이 없다.</li>
 *   <li>주문 상태는 같은 트랜잭션에서 주문 상품 상태 요약으로 다시 계산하고 행 버전을 올린다 (7-1 A, OC-71 A).</li>
 * </ul>
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OrderShipmentSupport {

    private final OrderMapper mapper;

    public OrderShipmentSupport(OrderMapper mapper) {
        this.mapper = mapper;
    }

    /** 주문 행을 잠그고 출고에 필요한 값을 읽는다 */
    public OrderShipmentOrder lockOrder(long orderId) {
        OrderShipmentOrder o = mapper.lockForShipment(orderId);
        if (o == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다. " + orderId);
        return o;
    }

    /** 주문 상품 상세를 주문 상품 ID 순으로 잠그고 읽는다 */
    public List<OrderShipmentItem> lockItems(long orderId) {
        return mapper.lockShipmentItems(orderId);
    }

    public void markShipmentRequested(OrderShipmentOrder o, List<OrderShipmentItem> items, Map<Long, Long> requestByItem, LocalDateTime requestedAt) {
        for (OrderShipmentItem it : items) {
            Long requestId = requestByItem.get(it.orderItemId);
            if (requestId == null) continue;
            if (!"PAID".equals(it.orderItemStatusCd))
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "주문 상품 " + it.orderItemId + "의 상태가 " + it.orderItemStatusCd + "입니다.");
            change(it, "SHIPMENT_REQUESTED", requestedAt, null);
            OrderItemStatusHistRow h = hist(it, "SHIPMENT_REQUESTED", "SHIPMENT_REQUESTED", requestedAt);
            h.shipmentRequestId = requestId;
            mapper.insertStatusHist(h);
            it.orderItemStatusCd = "SHIPMENT_REQUESTED";
        }
        resummarize(o, items);
    }

    /** qtyByItem = 이번 출고에 담긴 주문 상품별 수량 */
    public void markShipped(OrderShipmentOrder o, List<OrderShipmentItem> items, Map<Long, Integer> qtyByItem, long shipmentId, LocalDateTime shippedAt) {
        for (OrderShipmentItem it : items) {
            Integer q = qtyByItem.get(it.orderItemId);
            if (q == null) continue;
            switch (it.orderItemStatusCd) {
                case "SHIPMENT_REQUESTED" -> {
                    change(it, "SHIPPED", null, shippedAt);
                    OrderItemStatusHistRow h = hist(it, "SHIPPED", "DELIVERY_UPDATE", shippedAt);
                    h.shipmentId = shipmentId;
                    h.changeShippedQty = q;
                    // 창고 작업자(관리자)의 출발 확정이 근거라 상세 사유에 출고를 적는다 (OC-196 C: 관리자 배송 반영은 상세 사유 필수)
                    h.statusChangeReasonCn = "창고 출발 확정 (출고 ID " + shipmentId + ", 수량 " + q + ")";
                    mapper.insertStatusHist(h);
                    it.orderItemStatusCd = "SHIPPED";
                }
                case "SHIPPED" -> { }   // 나뉘어 출고된 뒤 출고: 상태·첫 출고 일시 그대로
                default -> throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT,
                        "주문 상품 " + it.orderItemId + "의 상태가 " + it.orderItemStatusCd + "라 출고할 수 없습니다.");
            }
        }
        resummarize(o, items);
    }

    /** 결품 반영 결과. itemCanceled = 이번 결품으로 주문 상품 전량 취소, orderAllCanceled = 주문 상품이 모두 취소됨 */
    public record ShortageApplied(boolean itemCanceled, boolean orderAllCanceled) {}

    /** 결품 (IM-81 A, 8-4 A). 호출자가 주문 행·주문 상품 상세를 잠근 뒤 부른다 */
    public ShortageApplied applyShortage(OrderShipmentOrder o, List<OrderShipmentItem> items, long orderItemId, int qty,
                                         long shipmentRequestId, long shipmentRequestItemId, String shortageKey, LocalDateTime now) {
        OrderShipmentItem it = items.stream().filter(i -> i.orderItemId == orderItemId).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "주문 상품 " + orderItemId + "이 주문에 없습니다."));
        if (!java.util.Set.of("SHIPMENT_REQUESTED", "SHIPPED").contains(it.orderItemStatusCd) || it.canceledQty + qty > it.orderQty)
            throw new BusinessException(ErrorCode.SHORTAGE_QTY_EXCEEDED, "주문 상품 " + orderItemId + "(" + it.orderItemStatusCd + ", 주문 "
                    + it.orderQty + ", 취소 " + it.canceledQty + ")에 결품 " + qty + "을 반영할 수 없습니다.");
        boolean all = it.canceledQty + qty == it.orderQty;
        OrderItemShortageChange c = new OrderItemShortageChange();
        c.orderItemId = orderItemId;
        c.qty = qty;
        c.previousStatusCd = it.orderItemStatusCd;
        c.newStatusCd = all ? "CANCELED" : it.orderItemStatusCd;
        c.rowVersionNo = it.rowVersionNo;
        if (mapper.addItemShortage(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품 " + orderItemId + "이 다른 처리에서 바뀌었습니다.");
        it.rowVersionNo++;
        it.canceledQty += qty;
        if (all) {
            OrderItemStatusHistRow h = hist(it, "CANCELED", "OUT_OF_STOCK_CANCELED", now);
            h.shipmentRequestId = shipmentRequestId;
            h.shipmentRequestItemId = shipmentRequestItemId;
            h.outOfStockProcessKeyVal = shortageKey;
            h.changeCanceledQty = qty;
            mapper.insertStatusHist(h);
            it.orderItemStatusCd = "CANCELED";
        }
        resummarize(o, items);
        return new ShortageApplied(all, items.stream().allMatch(i -> "CANCELED".equals(i.orderItemStatusCd)));
    }

    private void change(OrderShipmentItem it, String newStatus, LocalDateTime requestedAt, LocalDateTime shippedAt) {
        OrderItemShipmentChange c = new OrderItemShipmentChange();
        c.orderItemId = it.orderItemId;
        c.previousStatusCd = it.orderItemStatusCd;
        c.newStatusCd = newStatus;
        c.rowVersionNo = it.rowVersionNo;
        c.shipmentRequestedAt = requestedAt;
        c.shippedAt = shippedAt;
        if (mapper.updateItemShipmentStatus(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품 " + it.orderItemId + "이 다른 처리에서 바뀌었습니다.");
        it.rowVersionNo++;
    }

    private static OrderItemStatusHistRow hist(OrderShipmentItem it, String newStatus, String reasonCd, LocalDateTime at) {
        OrderItemStatusHistRow h = new OrderItemStatusHistRow();
        h.orderItemId = it.orderItemId;
        h.orderItemRowVer = it.rowVersionNo;
        h.previousStatusCd = it.orderItemStatusCd;
        h.newStatusCd = newStatus;
        h.statusChangeReasonCd = reasonCd;
        h.statusChangedAt = at;
        return h;
    }

    private void resummarize(OrderShipmentOrder o, List<OrderShipmentItem> items) {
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
