package com.shop.delivery.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.domain.ItemShortageChange;
import com.shop.delivery.domain.ShipmentRequestItemRow;
import com.shop.delivery.domain.ShipmentRequestRow;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.inventory.domain.CommitmentPlace;
import com.shop.inventory.service.StockShipmentService;
import com.shop.inventory.service.TransferOutcomeHandler;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.service.OrderShipmentSupport;
import com.shop.order.service.OrderShipmentSupport.ShortageApplied;
import com.shop.payment.service.RefundRequestService;
import com.shop.payment.service.RefundRequestService.OutOfStockRefund;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 창고 이동 결과를 배송·주문·결제에 반영한다 (구현 IM-286 A, IM-288 A). 재고 StockTransferService가 자기 트랜잭션 안에서 부른다.
 * <ul>
 *   <li>잠금: 주문 행(ID 순) → 출고 요청 행(ID 순). 피킹 결품·출고 생성과 같은 순서 (DC-148 A).</li>
 *   <li>재고 입고 대기 해제: 요청의 모든 줄에 입고 대기 확보(보관 센터 확보, 이동 입고 대기)가 없으면 출고 대기, 처리 사유 STOCK_SECURED (DC-170 A).</li>
 *   <li>검수 양품 부족 결품 (IC-476 A, DC-169 A, OC-322 A·OC-324 A, PYC-190 A): 출고 요청 상품 결품 수량·사유 INSPECTION_SHORTAGE, 주문 상품 취소 수량·
 *       공급 곤란 사유 QUALITY_ISSUE·통지, 결제 결품 환불 요청(결품 처리 키 = 재고 해제 키 INSPECT_SHORT:…). 피킹 결품과 같은 코드를 원인만 바꿔 쓴다.</li>
 * </ul>
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class TransferDeliverySupport implements TransferOutcomeHandler {

    private final DeliveryMapper mapper;
    private final DeliveryHistory history;
    private final OrderShipmentSupport orders;
    private final StockShipmentService stock;
    private final RefundRequestService refunds;
    private final DeliveryJudge judge;

    public TransferDeliverySupport(DeliveryMapper mapper, DeliveryHistory history, OrderShipmentSupport orders, StockShipmentService stock,
                                   RefundRequestService refunds, DeliveryJudge judge) {
        this.mapper = mapper;
        this.history = history;
        this.orders = orders;
        this.stock = stock;
        this.refunds = refunds;
        this.judge = judge;
    }

    @Override
    public void lock(Collection<Long> orderItemIds) {
        if (orderItemIds.isEmpty()) return;
        List<ShipmentRequestItemRow> items = mapper.findOpenRequestItemsByOrderItems(orderItemIds);
        TreeSet<Long> orderIds = new TreeSet<>(), requestIds = new TreeSet<>();
        for (ShipmentRequestItemRow i : items) {
            orderIds.add(i.orderId);
            requestIds.add(i.shipmentRequestId);
        }
        List<OrderShipmentOrder> locked = new ArrayList<>();
        for (Long id : orderIds) locked.add(orders.lockOrder(id));
        if (!requestIds.isEmpty()) mapper.lockRequests(requestIds);
        // 창고 이동 도착은 이 뒤에 재고 행을 잡고 검수 부족이면 공급 곤란 통지(회원 FK 행)를 넣는다: 회원 행을 먼저 (구현 IM-971 A)
        orders.lockDiscountsBeforeStock(locked);
    }

    @Override
    public Map<Long, LocalDate> dueDates(Collection<Long> orderItemIds) {
        Map<Long, LocalDate> out = new HashMap<>();
        if (orderItemIds.isEmpty()) return out;
        for (Map<String, Object> r : mapper.findLegalDeadlines(orderItemIds)) {
            Object d = r.get("DUE_DT");
            out.put(((Number) r.get("ORDER_ITEM_ID")).longValue(), d instanceof Date sd ? sd.toLocalDate() : (LocalDate) d);
        }
        return out;
    }

    @Override
    public void stockSecured(Collection<Long> orderItemIds, LocalDateTime now) {
        if (orderItemIds.isEmpty()) return;
        TreeSet<Long> requestIds = new TreeSet<>();
        for (ShipmentRequestItemRow i : mapper.findOpenRequestItemsByOrderItems(orderItemIds))
            if ("WAITING_STOCK".equals(i.shipmentRequestStatusCd)) requestIds.add(i.shipmentRequestId);
        for (Long id : requestIds) releaseIfSecured(mapper.lockRequests(List.of(id)).get(0), now);
    }

    @Override
    public void inspectionShortage(long orderItemId, int qty, String key, LocalDateTime now) {
        List<ShipmentRequestItemRow> found = mapper.findOpenRequestItemsByOrderItems(List.of(orderItemId));
        if (found.isEmpty()) return;   // 출고 요청 없는 확보(1차에는 없음): 재고 해제만
        ShipmentRequestItemRow it = found.get(0);
        OrderShipmentOrder o = orders.lockOrder(it.orderId);
        ShipmentRequestRow r = mapper.lockRequests(List.of(it.shipmentRequestId)).get(0);
        it = mapper.findRequestItemsByIds(List.of(it.shipmentRequestItemId)).get(0);
        // ① 출고 요청 상품 결품
        if (mapper.addOutOfStock(new ItemShortageChange(it.shipmentRequestItemId, qty, "INSPECTION_SHORTAGE", now, it.rowVer)) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청 상품 " + it.shipmentRequestItemId + "이 다른 처리에서 바뀌었습니다.");
        int eventCnt = it.outOfStockEventCnt + 1;
        // ② 주문 상품 취소 수량·공급 곤란 (QUALITY_ISSUE)
        List<OrderShipmentItem> oItems = orders.lockItems(o.orderId);
        ShortageApplied applied = orders.applyShortage(o, oItems, orderItemId, qty, r.shipmentRequestId, it.shipmentRequestItemId, key, "QUALITY_ISSUE", now);
        if (!applied.itemCanceled()) {
            OrderShipmentItem oi = oItems.stream().filter(x -> x.orderItemId == orderItemId).findFirst().orElseThrow();
            long itemId = it.shipmentRequestItemId;
            if ("SHIPPED".equals(oi.orderItemStatusCd))
                judge.judge(oi.orderItemId, OrderShipmentSupport.requiredQty(oi), "CANCEL_QTY_INCREASED")
                        .ifPresent(j -> orders.markDelivered(o, oItems, oi.orderItemId, j, itemId, key, qty,
                                "검수 양품 부족으로 다시 판정 (출고 요청 상품 ID " + itemId + ")", now));
        }
        // ③ 요청: 다 끝났으면 완료·취소, 아니면 남은 입고 대기가 없을 때 출고 대기
        List<ShipmentRequestItemRow> items = mapper.findRequestItems(List.of(r.shipmentRequestId));
        boolean finished = items.stream().allMatch(i -> i.shippedQty + i.outOfStockQty + i.canceledQty == i.requestQty && i.cancelPendingQty == 0);
        if (finished) {
            boolean anyShipped = items.stream().anyMatch(i -> i.shippedQty > 0);
            String before = r.shipmentRequestStatusCd;
            r.expectStatusCd = before;
            r.expectRowVer = r.rowVer;
            r.shipmentRequestStatusCd = anyShipped ? "SHIPPED" : "CANCELED";
            r.statusChangedAt = now;
            r.requestCompletedAt = anyShipped ? now : null;
            if (!anyShipped) {
                r.canceledAt = now;
                r.shipmentRequestCancelReasonCd = "OUT_OF_STOCK";
            }
            if (mapper.updateRequest(r) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청이 다른 처리에서 바뀌었습니다.");
            r.rowVer++;
            history.request(r, before, "OUT_OF_STOCK", null, it.shipmentRequestItemId, key, items, now);
        } else if ("WAITING_STOCK".equals(r.shipmentRequestStatusCd)) {
            releaseIfSecured(r, now);
        }
        // ④ 결품 환불 요청 (키 = 결품 처리 키, PYC-156 A)
        refunds.createOutOfStock(new OutOfStockRefund(it.shipmentRequestItemId, eventCnt, key, qty, applied.itemCanceled(), applied.deliveryFeeRefundable()), now);
    }

    /** 재고 입고 대기 요청의 남은 출고 줄에 입고 대기 확보가 없으면 출고 대기로 (DC-170 A) */
    private void releaseIfSecured(ShipmentRequestRow r, LocalDateTime now) {
        if (!"WAITING_STOCK".equals(r.shipmentRequestStatusCd)) return;
        List<ShipmentRequestItemRow> items = mapper.findRequestItems(List.of(r.shipmentRequestId));
        List<Long> open = items.stream().filter(i -> i.packableQty() > 0 && i.orderItemId != null).map(i -> i.orderItemId).toList();
        Map<Long, CommitmentPlace> places = stock.places(open);
        boolean waiting = open.stream().anyMatch(id -> places.get(id) == null || ShipmentRequestService.waiting(places.get(id)));
        if (waiting || open.isEmpty()) return;
        String before = r.shipmentRequestStatusCd;
        r.expectStatusCd = before;
        r.expectRowVer = r.rowVer;
        r.shipmentRequestStatusCd = "READY";
        r.statusChangedAt = now;
        if (mapper.updateRequest(r) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청이 다른 처리에서 바뀌었습니다.");
        r.rowVer++;
        history.request(r, before, "STOCK_SECURED", null, items, now);
    }
}
