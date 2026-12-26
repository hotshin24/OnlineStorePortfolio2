package com.shop.order.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.order.domain.*;
import com.shop.order.mapper.OrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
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
 *       남은 수량이 이미 배송 완료된 운송장으로 채워지면 배송이 같은 트랜잭션에서 {@link #markDelivered}로 다시 판정한다 (OC-256 A, IM-106 A).</li>
 *   <li>배송 완료 (IM-101 A, IM-105 A): 배송이 운송장 상품을 더해 만든 판정 값을 받아 출고 → 배송 완료, 이력 DELIVERY_UPDATE에 판정 근거 8칸
 *       (OC-270~OC-291). 배송 완료 일시 = 판정 근거 운송장의 배송 완료 일시 (DC-68 A).</li>
 *   <li>배송 완료 되돌림 (IM-109 A): 배송 완료 → 출고 정정 행(CORRECTION, ADMIN_ENTRY_ERROR, OC-338 A), 배송 완료 일시를 비운다.</li>
 *   <li>미수령 확정 (IM-130 A): 모자라면 배송 완료 → 출고 정정(RECEIPT_SHORTAGE, 등록 행위자 SYSTEM), 다시 확정해 줄어 채우면
 *       출고 → 배송 완료(계기 SHORTAGE_QTY_DECREASED). 두 행 모두 미수령 재확정 근거 4칸을 채우고, 기록 일시 = 확정 일시 (OC-313 A, DC-163 A).</li>
 *   <li>주문 상태는 같은 트랜잭션에서 주문 상품 상태 요약으로 다시 계산하고 행 버전을 올린다 (7-1 A, OC-71 A).</li>
 * </ul>
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OrderShipmentSupport {

    private final OrderMapper mapper;
    private final OrderSummaryWriter summary;
    private final OrderNotices notices;
    private final OrderRecords records;
    private final com.shop.member.service.MemberLockSupport memberLocks;
    private final org.springframework.beans.factory.ObjectProvider<OrderItemChangeListener> listeners;

    private final com.shop.order.discount.OrderCoupons coupons;
    private final com.shop.order.discount.OrderPoints points;

    private final com.shop.order.OrderPolicy policy;
    private final DeliveryFeeRefundRule feeRule;
    private final com.shop.freebie.FreebieFulfillmentService freebies;

    public OrderShipmentSupport(OrderMapper mapper, OrderSummaryWriter summary, OrderNotices notices, OrderRecords records,
                                com.shop.member.service.MemberLockSupport memberLocks,
                                org.springframework.beans.factory.ObjectProvider<OrderItemChangeListener> listeners,
                                com.shop.order.discount.OrderCoupons coupons, com.shop.order.discount.OrderPoints points, com.shop.order.OrderPolicy policy, DeliveryFeeRefundRule feeRule, com.shop.freebie.FreebieFulfillmentService freebies) {
        this.freebies = freebies;
        this.points = points;
        this.listeners = listeners;
        this.coupons = coupons;
        this.feeRule = feeRule;
        this.policy = policy;
        this.memberLocks = memberLocks;
        this.records = records;
        this.mapper = mapper;
        this.summary = summary;
        this.notices = notices;
    }

    /** 받은 수량이나 반품 수량이 바뀌었음을 알린다. 처리의 맨 끝에서 한 번 부른다 (PM-427 A) */
    public void itemsChanged(java.util.Collection<Long> orderItemIds, LocalDateTime now) {
        List<Long> ids = orderItemIds.stream().distinct().sorted().toList();
        if (!ids.isEmpty()) listeners.forEach(l -> l.onOrderItemsChanged(ids, now));
    }

    /** 주문 행을 잠그고 출고에 필요한 값을 읽는다 */
    /**
     * 잠근 주문들의 회원 행을 공유 잠금한다. 재고 행을 잡고 그 뒤에 알림(회원 FK 행)을 넣는 트랜잭션이 재고 잠금 <b>전에</b> 부른다:
     * 피킹 결품, 창고 이동 검수 부족, 출고 확정, 출고 확정 무효 (회원 → 재고 순서, 구현 IM-971 A)
     */
    public void lockMembersBeforeStock(java.util.Collection<OrderShipmentOrder> orders) {
        memberLocks.lockSharedBeforeStock(orders.stream().map(o -> o.memberId).toList());
    }

    /** 적립금을 되돌릴 수 있는 처리가 회원을 공유로 잡는 어떤 자리보다도 앞에서 부른다. 배타 */
    public void lockMemberForPoints(OrderShipmentOrder o) { points.lockMember(o.memberId); }

    /** 결품이 재고 앞에서 부른다: 회원에 이어 되돌릴 쿠폰의 정책과 예산. 정책은 여러 주문이 함께 쓰므로 주문이 여럿이면 번호 순으로 한 번에 잠근다 */
    public void lockDiscountsBeforeStock(java.util.Collection<OrderShipmentOrder> orders) {
        points.lockMembers(orders.stream().map(o -> o.memberId).toList());   // 결품은 적립금을 되돌리므로 공유가 아니라 배타
        coupons.lockBeforeStock(orders.stream().map(o -> o.orderId).toList());
    }

    /** 택배사에 알릴 공동현관 출입 방법 (DC-7 A). 여러 주문이면 가장 나중 주문의 것, 주문이 없거나 고객이 적지 않았으면 null */
    public com.shop.order.domain.OrderDetailRow entranceAccess(java.util.Collection<Long> orderIds) {
        Long last = orderIds.stream().filter(java.util.Objects::nonNull).max(Long::compare).orElse(null);
        return last == null ? null : mapper.findEntranceAccess(last);
    }

    public OrderShipmentOrder lockOrder(long orderId) {
        OrderShipmentOrder o = mapper.lockForShipment(orderId);
        if (o == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다. " + orderId);
        return o;
    }

    /** 주문 당시 1개 값 = 판매가 + 사이즈 추가 금액 (신고 가액, 배송 DC-80 B) */
    public Map<Long, Long> unitPrices(java.util.Collection<Long> orderItemIds) {
        Map<Long, Long> out = new java.util.HashMap<>();
        if (orderItemIds.isEmpty()) return out;
        for (Map<String, Object> r : mapper.findItemUnitPrices(orderItemIds))
            out.put(((Number) r.get("ORDER_ITEM_ID")).longValue(), ((Number) r.get("UNIT_PRICE_AMT")).longValue());
        return out;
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
        summary.resummarize(o, items);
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
                    h.sourceShipmentId = shipmentId;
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
        summary.resummarize(o, items);
    }

    /** 결품 반영 결과. itemCanceled = 이번 결품으로 주문 상품 전량 취소, deliveryFeeRefundable = 이번 결품으로 주문이 모두 끝나 처음 낸 배송비를 돌려줌 (DeliveryFeeRefundRule) */
    public record ShortageApplied(boolean itemCanceled, boolean deliveryFeeRefundable) {}

    /** 결품 (IM-81 A, 8-4 A). 호출자가 주문 행·주문 상품 상세를 잠근 뒤 부른다 */
    public ShortageApplied applyShortage(OrderShipmentOrder o, List<OrderShipmentItem> items, long orderItemId, int qty,
                                         long shipmentRequestId, long shipmentRequestItemId, String shortageKey, LocalDateTime now) {
        return applyShortage(o, items, orderItemId, qty, shipmentRequestId, shipmentRequestItemId, shortageKey, "OUT_OF_STOCK", now);
    }

    /** 결품 원인별 공급 곤란 사유 (OC-324 A): 피킹·실사 부족·입고 무산 OUT_OF_STOCK, 검수 양품 부족 QUALITY_ISSUE (구현 IM-288 A) */
    public ShortageApplied applyShortage(OrderShipmentOrder o, List<OrderShipmentItem> items, long orderItemId, int qty,
                                         long shipmentRequestId, long shipmentRequestItemId, String shortageKey, String supplyReasonCd, LocalDateTime now) {
        OrderShipmentItem it = items.stream().filter(i -> i.orderItemId == orderItemId).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "주문 상품 " + orderItemId + "이 주문에 없습니다."));
        if (!java.util.Set.of("SHIPMENT_REQUESTED", "SHIPPED").contains(it.orderItemStatusCd) || it.canceledQty + qty > it.orderQty)
            throw new BusinessException(ErrorCode.SHORTAGE_QTY_EXCEEDED, "주문 상품 " + orderItemId + "(" + it.orderItemStatusCd + ", 주문 "
                    + it.orderQty + ", 취소 " + it.canceledQty + ")에 결품 " + qty + "을 반영할 수 없습니다.");
        boolean all = it.canceledQty + qty == it.orderQty;
        OrderItemShortageChange c = new OrderItemShortageChange();
        c.orderItemId = orderItemId;
        c.qty = qty;
        c.beforeStatusCd = it.orderItemStatusCd;
        c.afterStatusCd = all ? "CANCELED" : it.orderItemStatusCd;
        c.rowVer = it.rowVer;
        c.supplyDifficultyReasonCd = supplyReasonCd;
        if (mapper.addItemShortage(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품 " + orderItemId + "이 다른 처리에서 바뀌었습니다.");
        it.rowVer++;
        it.canceledQty += qty;
        if (all) {
            OrderItemStatusHistRow h = hist(it, "CANCELED", "OUT_OF_STOCK_CANCELED", now);
            h.shipmentRequestId = shipmentRequestId;
            h.sourceShipmentRequestItemId = shipmentRequestItemId;
            h.outOfStockProcessKeyVal = shortageKey;
            h.changeCanceledQty = qty;
            mapper.insertStatusHist(h);
            it.orderItemStatusCd = "CANCELED";
        }
        coupons.ended(o.orderId, o.memberId, items, false, now);   // 쿠폰이 걸린 상품이 모두 취소됐으면 돌려준다. 회원 공유 잠금은 재고 앞에서 이미 잡았다
        freebies.releaseIfAllEnded(o.orderId, now);
        summary.resummarize(o, items);
        notices.requestSupplyDifficulty(orderItemId, o.orderNo, o.memberId, qty);   // 공급 곤란 통지 (OC-324 A, IM-225 A)
        return new ShortageApplied(all, feeRule.refundable(o.orderId, items));
    }

    /** 주문 당시의 상품명, 컬러, 사이즈 */
    public java.util.Map<String, Object> itemNames(long orderItemId) { return mapper.findItemNames(orderItemId); }

    /**
     * 받지 못한 수량을 다시 보내지 않고 취소 (배송 DC-128 A, 구현 IM-979). 호출자가 주문 행·주문 상품 상세를 잠근 뒤 부른다.
     * 취소로 끝나면 결품 취소, 이미 반품된 수량과 합쳐 끝나면 반품, 남은 수량이 있으면 상태 그대로(배송 완료 여부는 배송이 다시 판정).
     * supplyDifficulty = 보내지 못해서 취소하는 것. 재고가 있는데 고객이 환불을 요청했으면 거짓이고, 공급이 어렵다고 적거나 알리지 않는다.
     */
    public void cancelMissing(OrderShipmentOrder o, List<OrderShipmentItem> items, long orderItemId, int qty,
                              long shipmentRequestId, long shipmentRequestItemId, String processKey, boolean supplyDifficulty, LocalDateTime now) {
        OrderShipmentItem it = find(items, orderItemId);
        if (!java.util.Set.of("SHIPPED", "PURCHASE_CONFIRMED").contains(it.orderItemStatusCd) || it.canceledQty + it.returnedQty + qty > it.orderQty)
            throw new BusinessException(ErrorCode.MISSING_REFUND_NOT_ALLOWED, "주문 상품 " + orderItemId + "의 상태나 남은 수량이 달라 취소할 수 없습니다. 지금 " + it.orderItemStatusCd);
        boolean finished = it.canceledQty + it.returnedQty + qty == it.orderQty;
        OrderItemShortageChange c = new OrderItemShortageChange();
        c.orderItemId = orderItemId;
        c.qty = qty;
        c.beforeStatusCd = it.orderItemStatusCd;
        c.afterStatusCd = !finished ? it.orderItemStatusCd : it.returnedQty > 0 ? "RETURNED" : "CANCELED";
        c.rowVer = it.rowVer;
        c.supplyDifficultyReasonCd = supplyDifficulty ? "OUT_OF_STOCK" : null;
        if (mapper.addItemShortage(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품 " + orderItemId + "이 다른 처리에서 바뀌었습니다.");
        it.rowVer++;
        it.canceledQty += qty;
        if (finished) {
            boolean canceled = "CANCELED".equals(c.afterStatusCd);
            OrderItemStatusHistRow h = hist(it, c.afterStatusCd, canceled ? "OUT_OF_STOCK_CANCELED" : "ADMIN_ACTION", now);
            h.statusChangeReasonCn = "받지 못한 수량 " + qty + "을 재발송 대신 환불";
            if (canceled) {
                h.shipmentRequestId = shipmentRequestId;
                h.sourceShipmentRequestItemId = shipmentRequestItemId;
                h.outOfStockProcessKeyVal = processKey;
                h.changeCanceledQty = qty;
            }
            mapper.insertStatusHist(h);
            it.orderItemStatusCd = c.afterStatusCd;
        }
        coupons.ended(o.orderId, o.memberId, items, it.returnedQty > 0, now);   // 결품과 같다: 쿠폰이 걸린 상품이 모두 끝났으면 쿠폰을, 끝난 수량만큼 할인 예산을 돌려놓는다. 회원은 부르는 쪽이 이미 잠갔다
        freebies.releaseIfAllEnded(o.orderId, now);
        summary.resummarize(o, items);
        if (supplyDifficulty) notices.requestSupplyDifficulty(orderItemId, o.orderNo, o.memberId, qty);
    }

    /**
     * 배송 완료 판정 값 (IM-105 A). 배송이 그 주문 상품을 가리키는 요청 상품의 배송 완료 운송장 상품을 더해 만든다 (DC-68 A, DC-72 A).
     *
     * @param triggerCd        판정 계기 ADMIN_ENTRY(1차 관리자 배송 완료 입력) / CANCEL_QTY_INCREASED(결품으로 다시 판정)
     * @param basisWaybillId   판정에 든 마지막 운송장 (배송 완료 일시 순으로 더해 필요 수량에 닿은 운송장)
     * @param basisShipmentId  그 운송장의 출고 (이력 SOURCE_SHIPMENT_ID, CK_ORD_ORDER_ITEM_STATUS_HIST_REASON_CAUSE)
     * @param deliveredAt      그 운송장의 배송 완료 일시 = 주문 상품 배송 완료 일시
     */
    public record DeliveryJudgment(String triggerCd, long basisWaybillId, long basisShipmentId, LocalDateTime deliveredAt,
                                   int deliveredQty, int contributingWaybillCnt, int confirmedShortageQty,
                                   int reshipDeliveredQty, int damageReshipExcludedQty) {}

    /** 필요 수량 = 주문 수량 − 취소 수량 (반품은 배송 완료 뒤라 1차 판정에 들지 않음) */
    public static int requiredQty(OrderShipmentItem it) {
        return it.orderQty - it.canceledQty;
    }

    /**
     * 출고 → 배송 완료. 호출자가 주문 행·주문 상품 상세를 잠근 뒤 부른다 (주문 → 주문 상품 상세 → 배송, DC-159 A).
     * 결품으로 다시 판정한 행이면 원인 출고 요청 상품·결품 처리 키·이번 취소 수량을 함께 넘긴다 (OC-273 A).
     */
    public void markDelivered(OrderShipmentOrder o, List<OrderShipmentItem> items, long orderItemId, DeliveryJudgment j,
                              Long shipmentRequestItemId, String shortageKey, Integer changeCanceledQty, String reasonCn, LocalDateTime now) {
        markDelivered(o, items, orderItemId, j, shipmentRequestItemId, shortageKey, changeCanceledQty, null, reasonCn, now);
    }

    /**
     * 미수령 재확정 근거 (OC-313 A): 다시 확정한 운송장 상품 줄 (운송장, 출고 요청 상품), 그 줄의 확정 일시 사본, 증감 수량.
     * 되돌림 행은 1 이상, 복귀 행은 −1 이하 (CK_ORD_ORDER_ITEM_STATUS_HIST_SHORTAGE_RECONFIRM).
     */
    public record ShortageBasis(long waybillId, long shipmentRequestItemId, LocalDateTime confirmedAt, int deltaQty) {}

    /** 미수령 감소로 다시 판정한 복귀 행 (계기 SHORTAGE_QTY_DECREASED, DC-160 A, OC-312 A) */
    public void markDeliveredAfterShortageDecrease(OrderShipmentOrder o, List<OrderShipmentItem> items, long orderItemId, DeliveryJudgment j,
                                                   ShortageBasis basis, String reasonCn, LocalDateTime now) {
        if (basis.deltaQty() > -1) throw new IllegalArgumentException("복귀 행의 미수령 증감은 −1 이하입니다.");
        markDelivered(o, items, orderItemId, j, null, null, null, basis, reasonCn, now);
    }

    private void markDelivered(OrderShipmentOrder o, List<OrderShipmentItem> items, long orderItemId, DeliveryJudgment j,
                               Long shipmentRequestItemId, String shortageKey, Integer changeCanceledQty, ShortageBasis basis,
                               String reasonCn, LocalDateTime now) {
        OrderShipmentItem it = find(items, orderItemId);
        int required = requiredQty(it);
        if (!"SHIPPED".equals(it.orderItemStatusCd) || j.deliveredQty() < required || required < 1)
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "주문 상품 " + orderItemId + "(" + it.orderItemStatusCd + ", 필요 " + required
                    + ", 인도 " + j.deliveredQty() + ")은 배송 완료로 바꿀 수 없습니다.");
        LocalDateTime knownAt = mapper.findDeliveryKnownAt(orderItemId, j.deliveredAt());   // 같은 배송 완료를 전에 적었으면 그때가 처음 안 때다
        deliveryChange(it, "DELIVERED", j.deliveredAt(), knownAt != null ? knownAt : basis != null ? basis.confirmedAt() : now, null, null);
        OrderItemStatusHistRow h = hist(it, "DELIVERED", "DELIVERY_UPDATE", j.deliveredAt());   // 업무 발생 일시 = 판정 근거 운송장의 배송 완료 일시 (OC-279 B)
        h.sourceShipmentId = j.basisShipmentId();
        h.deliveryJudgmentTriggerCd = j.triggerCd();
        h.deliveryBasisShipmentWaybillId = j.basisWaybillId();
        h.judgmentDeliveredQty = j.deliveredQty();
        h.judgmentRequiredQty = required;
        h.judgmentContributingWaybillCnt = j.contributingWaybillCnt();
        h.judgmentConfirmedShortageQty = j.confirmedShortageQty();
        h.judgmentReshipDeliveredQty = j.reshipDeliveredQty();
        h.judgmentDamageReshipExcludedQty = j.damageReshipExcludedQty();
        h.sourceShipmentRequestItemId = shipmentRequestItemId;
        h.outOfStockProcessKeyVal = shortageKey;
        h.changeCanceledQty = changeCanceledQty;
        h.statusChangeReasonCn = reasonCn;
        if (basis != null) {
            shortageBasis(h, basis);
            h.setCreatedAt(basis.confirmedAt());   // 기록 일시 = 확정 처리 시각 (DC-163 A)
        }
        mapper.insertStatusHist(h);
        it.orderItemStatusCd = "DELIVERED";
        it.deliveredAt = j.deliveredAt();
        summary.resummarize(o, items);
    }

    /** 배송 완료 → 출고 정정 (IM-109 A, OC-275 A, OC-338 A). 구매 확정 여부는 호출자가 잠근 뒤 먼저 확인한다 */
    public void revertDelivered(OrderShipmentOrder o, List<OrderShipmentItem> items, long orderItemId, String reasonCn, LocalDateTime now) {
        OrderShipmentItem it = find(items, orderItemId);
        if (!"DELIVERED".equals(it.orderItemStatusCd))
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "주문 상품 " + orderItemId + "의 상태가 " + it.orderItemStatusCd + "입니다.");
        deliveryChange(it, "SHIPPED", null, null, null, null);
        OrderItemStatusHistRow h = hist(it, "SHIPPED", "CORRECTION", now);
        h.statusCorrectionTypeCd = "ADMIN_ENTRY_ERROR";
        h.statusChangeReasonCn = reasonCn;
        mapper.insertStatusHist(h);
        it.orderItemStatusCd = "SHIPPED";
        it.deliveredAt = null;
        summary.resummarize(o, items);
    }

    /**
     * 미수령 확정으로 배송 완료 → 출고 정정 (OC-299 A, OC-300 A, 배송 DC-152 A). 정정 유형 RECEIPT_SHORTAGE, 원인 컬럼은 비우고
     * 미수령 재확정 근거 4칸만 남긴다(OC-276 C의 예외). 배송 트랜잭션이 쓰므로 등록 행위자는 SYSTEM, 기록 일시 = 확정 처리 시각 (DC-163 A).
     * 구매 확정 여부는 호출자가 잠근 뒤 먼저 확인한다 (IM-131 A).
     */
    public void revertForShortage(OrderShipmentOrder o, List<OrderShipmentItem> items, long orderItemId, ShortageBasis basis, String reasonCn) {
        OrderShipmentItem it = find(items, orderItemId);
        if (!"DELIVERED".equals(it.orderItemStatusCd) || basis.deltaQty() < 1)
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "주문 상품 " + orderItemId + "(" + it.orderItemStatusCd + ")은 미수령 정정을 할 수 없습니다.");
        deliveryChange(it, "SHIPPED", null, null, null, null);
        OrderItemStatusHistRow h = hist(it, "SHIPPED", "CORRECTION", basis.confirmedAt());
        h.statusCorrectionTypeCd = "RECEIPT_SHORTAGE";
        h.statusChangeReasonCn = reasonCn;
        shortageBasis(h, basis);
        h.setCreatedByTypeCd(com.shop.common.actor.Actor.SYSTEM.type());
        h.setCreatedBy(com.shop.common.actor.Actor.SYSTEM.id());
        h.setCreatedAt(basis.confirmedAt());
        mapper.insertStatusHist(h);
        it.orderItemStatusCd = "SHIPPED";
        it.deliveredAt = null;
        summary.resummarize(o, items);
    }

    /**
     * 출고를 되돌리거나 출고 일시를 고친 뒤 주문 상품의 첫 출고 일시를 다시 맞춘다 (DC-119 A, OC-383 A).
     * 남은 출고가 없으면 출고 → 출고 요청(정정 DISPATCH_VOIDED)이고 일시를 비운다. 남아 있고 일시만 달라지면 상태는 그대로 두고 주문 처리 기록에 정정 행을 남긴다.
     *
     * @param firstShippedAt 주문 상품 ID → 남은 출고 중 가장 이른 출고 일시 (없으면 NULL)
     */
    public void correctShippedAt(OrderShipmentOrder o, List<OrderShipmentItem> items, Map<Long, LocalDateTime> firstShippedAt, String reason, LocalDateTime now) {
        firstShippedAt.forEach((orderItemId, at) -> {
            OrderShipmentItem it = find(items, orderItemId);
            if (java.util.Objects.equals(it.firstShippedAt, at)) return;
            if (at == null && !"SHIPPED".equals(it.orderItemStatusCd))
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "주문 상품 " + orderItemId + "의 상태가 " + it.orderItemStatusCd + "라 출고를 되돌릴 수 없습니다.");
            String next = at == null ? "SHIPMENT_REQUESTED" : it.orderItemStatusCd;
            OrderItemShipmentChange c = new OrderItemShipmentChange();
            c.orderItemId = orderItemId;
            c.beforeStatusCd = it.orderItemStatusCd;
            c.afterStatusCd = next;
            c.rowVer = it.rowVer;
            c.shippedAt = at;
            if (mapper.correctItemShippedAt(c) == 0)
                throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품 " + orderItemId + "이 다른 처리에서 바뀌었습니다.");
            it.rowVer++;
            if (at == null) {
                OrderItemStatusHistRow h = hist(it, next, "CORRECTION", now);
                h.statusCorrectionTypeCd = "DISPATCH_VOIDED";
                h.statusChangeReasonCn = reason;
                mapper.insertStatusHist(h);
            } else {
                records.shippedAtCorrection(o.orderId, orderItemId, it.firstShippedAt, at, reason, now);
            }
            it.orderItemStatusCd = next;
            it.firstShippedAt = at;
        });
        summary.resummarize(o, items);
    }

    private static void shortageBasis(OrderItemStatusHistRow h, ShortageBasis b) {
        h.shortageReconfirmShipmentWaybillId = b.waybillId();
        h.shortageReconfirmShipmentRequestItemId = b.shipmentRequestItemId();
        h.shortageReconfirmedAt = b.confirmedAt();
        h.shortageDeltaQty = b.deltaQty();
    }

    private static OrderShipmentItem find(List<OrderShipmentItem> items, long orderItemId) {
        return items.stream().filter(i -> i.orderItemId == orderItemId).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "주문 상품 " + orderItemId + "이 주문에 없습니다."));
    }

    /**
     * 늦게 안 배송 완료의 예정일 (배송 DC-277 B): 처음 안 때 + 48시간이 되는 날의 다음 날. V47이 옛 행을 채우는 셈과 같다.
     * 날짜로만 세므로 02:00 배치가 이르게 확정하는 일이 없다. 자정~02:00에 안 것은 꼭 48시간보다 하루 늦어진다.
     */
    static LocalDate confirmableAfterNotice(LocalDateTime knownAt) { return knownAt.plus(PurchaseConfirmService.NOTICE_GRACE).toLocalDate().plusDays(1); }

    /** @param knownAt 배송 완료를 처음 안 때. 배송 완료로 바꿀 때만 */
    private void deliveryChange(OrderShipmentItem it, String newStatus, LocalDateTime deliveredAt, LocalDateTime knownAt, LocalDateTime confirmedAt, String methodCd) {
        OrderItemDeliveryChange c = new OrderItemDeliveryChange();
        c.orderItemId = it.orderItemId;
        c.beforeStatusCd = it.orderItemStatusCd;
        c.afterStatusCd = newStatus;
        c.rowVer = it.rowVer;
        c.expectDeliveredAt = it.deliveredAt;
        c.deliveredAt = deliveredAt;
        // 예정일은 배송 완료 때만 정한다. 되돌려도 비우지 않고, 다시 완료되면 늦은 날로 해 고객의 기간이 짧아지지 않게 한다 (OC-396 A)
        LocalDate due = it.autoPurchaseConfirmDueDt;
        String basis = it.autoPurchaseConfirmBasisCd;
        if (deliveredAt != null) {
            LocalDate next = deliveredAt.toLocalDate().plusDays(policy.autoPurchaseConfirmDays() + 1L);
            LocalDate notice = confirmableAfterNotice(knownAt);   // 늦게 알았으면 늦은 쪽. 고객 화면과 매일 검증이 이 한 값을 본다 (STB-114와 STB-126)
            if (notice.isAfter(next)) next = notice;
            // 보류로 미룬 날이 더 늦어 그대로 남으면 근거도 남긴다. 예외였던 상품은 이제 그때의 정책을 아니 근거가 정책으로 바뀐다 (OC-398 A, OC-400 A)
            if (due == null || !due.isAfter(next) || !"HOLD_EXTENDED".equals(basis)) basis = "POLICY_AT_DELIVERY";
            if (due == null || next.isAfter(due)) due = next;
        }
        c.autoPurchaseConfirmDueDt = due;
        c.autoPurchaseConfirmBasisCd = basis;
        c.purchaseConfirmedAt = confirmedAt;
        c.purchaseConfirmationMethodCd = methodCd;
        if (mapper.updateItemDelivery(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품 " + it.orderItemId + "이 다른 처리에서 바뀌었습니다.");
        it.rowVer++;
        it.autoPurchaseConfirmDueDt = due;
        it.autoPurchaseConfirmBasisCd = basis;
    }

    private void change(OrderShipmentItem it, String newStatus, LocalDateTime requestedAt, LocalDateTime shippedAt) {
        OrderItemShipmentChange c = new OrderItemShipmentChange();
        c.orderItemId = it.orderItemId;
        c.beforeStatusCd = it.orderItemStatusCd;
        c.afterStatusCd = newStatus;
        c.rowVer = it.rowVer;
        c.shipmentRequestedAt = requestedAt;
        c.shippedAt = shippedAt;
        if (mapper.updateItemShipmentStatus(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품 " + it.orderItemId + "이 다른 처리에서 바뀌었습니다.");
        it.rowVer++;
    }

    private static OrderItemStatusHistRow hist(OrderShipmentItem it, String newStatus, String reasonCd, LocalDateTime at) {
        OrderItemStatusHistRow h = new OrderItemStatusHistRow();
        h.orderItemId = it.orderItemId;
        h.afterOrderItemRowVer = it.rowVer;
        h.beforeStatusCd = it.orderItemStatusCd;
        h.afterStatusCd = newStatus;
        h.statusChangeReasonCd = reasonCd;
        h.statusChangedAt = at;
        return h;
    }

}
