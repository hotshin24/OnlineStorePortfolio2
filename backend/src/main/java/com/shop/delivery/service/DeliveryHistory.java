package com.shop.delivery.service;

import com.shop.delivery.domain.DeliveryStatusHistRow;
import com.shop.delivery.domain.ShipmentRequestItemRow;
import com.shop.delivery.domain.ShipmentRequestRow;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.mapper.DeliveryMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 상태 이력 쓰기 (T-1 C, DC-140 A~DC-146 A). 대상 행을 고친 UPDATE와 같은 트랜잭션에서 그 UPDATE가 올린 행 버전으로 쓴다 (DC-141 A).
 * 최초 생성·상태 전이 행에는 판정 당시 수량을 복사하고, 보류 행은 비운다 (CK_DLV_STATUS_HIST_JUDGED_QTY).
 */
@Component
class DeliveryHistory {

    private final DeliveryMapper mapper;

    DeliveryHistory(DeliveryMapper mapper) {
        this.mapper = mapper;
    }

    /** 요청 대상 최초 생성(before = null)·상태 전이 */
    void request(ShipmentRequestRow r, String before, String reasonCd, Long sourceShipmentId, List<ShipmentRequestItemRow> items, LocalDateTime at) {
        request(r, before, reasonCd, sourceShipmentId, null, null, items, at);
    }

    /** 관리자가 사유를 적은 상태 전이 (창고 작업 취소, IM-801 A). desc가 없으면 위와 같다 */
    void request(ShipmentRequestRow r, String before, String reasonCd, String desc, Long sourceShipmentId, List<ShipmentRequestItemRow> items, LocalDateTime at) {
        write(r, before, reasonCd, desc, sourceShipmentId, null, null, items, at);
    }

    /** 결품으로 바뀐 상태 전이: 원인 출고 요청 상품·결품 처리 키를 남긴다 (DC-107 A) */
    void request(ShipmentRequestRow r, String before, String reasonCd, Long sourceShipmentId, Long sourceItemId, String shortageKey,
                 List<ShipmentRequestItemRow> items, LocalDateTime at) {
        write(r, before, reasonCd, null, sourceShipmentId, sourceItemId, shortageKey, items, at);
    }

    private void write(ShipmentRequestRow r, String before, String reasonCd, String desc, Long sourceShipmentId, Long sourceItemId, String shortageKey,
                       List<ShipmentRequestItemRow> items, LocalDateTime at) {
        DeliveryStatusHistRow h = base(at, before, r.shipmentRequestStatusCd, reasonCd);
        h.statusChangeReasonCn = desc;
        h.sourceShipmentRequestItemId = sourceItemId;
        h.outOfStockProcessKeyVal = shortageKey;
        h.shipmentRequestId = r.shipmentRequestId;
        h.afterTargetRowVer = r.rowVer;
        h.historyEventTypeCd = before == null ? "CREATED" : "STATUS_CHANGED";
        h.sourceShipmentId = sourceShipmentId;
        h.afterRequestShippedQty = items.stream().mapToInt(i -> i.shippedQty).sum();
        h.afterRequestRemainingShipQty = items.stream().mapToInt(ShipmentRequestItemRow::packableQty).sum()
                + items.stream().mapToInt(i -> i.packedTotalQty - i.shippedQty).sum();
        mapper.insertHist(h);
    }

    /** 요청 보류 적용 (DC-142 A): 상태 그대로, 사유 HOLD_CHANGED */
    long hold(ShipmentRequestRow r, String holdReasonCd, LocalDateTime at) {
        DeliveryStatusHistRow h = base(at, r.shipmentRequestStatusCd, r.shipmentRequestStatusCd, "HOLD_CHANGED");
        h.shipmentRequestId = r.shipmentRequestId;
        h.afterTargetRowVer = r.rowVer;
        h.historyEventTypeCd = "HOLD_APPLIED";
        h.shipmentHoldReasonCd = holdReasonCd;
        h.afterActiveHoldCnt = r.activeHoldCnt;
        mapper.insertHist(h);
        return h.statusHistId;
    }

    /** 요청 보류 해제 (DC-142 A): 상태 그대로, 사유 HOLD_CHANGED, 푼 보류 적용 행과 해제 사유(주문 보류 해제 사유와 같은 값) */
    void holdReleased(ShipmentRequestRow r, long appliedHistId, String releaseReasonCd, LocalDateTime at) {
        DeliveryStatusHistRow h = base(at, r.shipmentRequestStatusCd, r.shipmentRequestStatusCd, "HOLD_CHANGED");
        h.shipmentRequestId = r.shipmentRequestId;
        h.afterTargetRowVer = r.rowVer;
        h.historyEventTypeCd = "HOLD_RELEASED";
        h.releasedShipmentStatusHistId = appliedHistId;
        h.holdReleaseReasonCd = releaseReasonCd;
        h.afterActiveHoldCnt = r.activeHoldCnt;
        mapper.insertHist(h);
    }

    /** 출고 대상 최초 생성·상태 전이 (운송장 결과 수 4개를 복사, DC-151 A) */
    void shipment(ShipmentRow s, String before, String reasonCd, LocalDateTime at) {
        DeliveryStatusHistRow h = base(at, before, s.shipmentStatusCd, reasonCd);
        h.shipmentId = s.shipmentId;
        h.afterTargetRowVer = s.rowVer;
        h.historyEventTypeCd = before == null ? "CREATED" : "STATUS_CHANGED";
        h.afterValidWaybillCnt = s.validWaybillCnt;
        h.afterDeliveredWaybillCnt = s.deliveredWaybillCnt;
        h.afterCourierReturnedWaybillCnt = s.courierReturnedWaybillCnt;
        h.afterLostWaybillCnt = s.lostWaybillCnt;
        mapper.insertHist(h);
    }

    /** 출발 전 취소 요청·철회: 상태 그대로, 사유 DISPATCH_CANCELED, 운송장 수는 비운다 (DC-140 A, CK_DLV_STATUS_HIST_JUDGED_QTY) */
    void dispatchCancelEvent(ShipmentRow s, String eventCd, String desc, LocalDateTime at) {
        DeliveryStatusHistRow h = base(at, s.shipmentStatusCd, s.shipmentStatusCd, "DISPATCH_CANCELED");
        h.shipmentId = s.shipmentId;
        h.afterTargetRowVer = s.rowVer;
        h.historyEventTypeCd = eventCd;
        h.statusChangeReasonCn = desc;
        mapper.insertHist(h);
    }

    /** 출발 전 취소 확정 (DC-115 A) */
    void dispatchCanceled(ShipmentRow s, String before, String desc, LocalDateTime at) {
        DeliveryStatusHistRow h = base(at, before, s.shipmentStatusCd, "DISPATCH_CANCELED");
        shipmentCounts(h, s);
        h.historyEventTypeCd = "STATUS_CHANGED";
        h.statusChangeReasonCn = desc;
        mapper.insertHist(h);
    }

    /** 출고 확정 무효: 박스가 하나도 나가지 않아 출고를 닫음 (DC-119 A) */
    void dispatchVoided(ShipmentRow s, String before, String desc, LocalDateTime at) {
        DeliveryStatusHistRow h = base(at, before, s.shipmentStatusCd, "DISPATCH_VOIDED");
        shipmentCounts(h, s);
        h.historyEventTypeCd = "STATUS_CHANGED";
        h.statusChangeReasonCn = desc;
        mapper.insertHist(h);
    }

    /** 출발 확정 이력을 고치는 정정 행: 박스 일부만 되돌림(사유 DISPATCH_VOIDED)·출고 일시 정정(사유 CORRECTION, at = 고친 출고 일시) (DC-144 A, DC-119 A) */
    void dispatchCorrection(ShipmentRow s, String before, String reasonCd, long correctedHistId, String desc, Long sourceShipmentWaybillId, LocalDateTime at) {
        DeliveryStatusHistRow h = base(at, before, s.shipmentStatusCd, reasonCd);
        shipmentCounts(h, s);
        h.historyEventTypeCd = "CORRECTION";
        h.correctedStatusHistId = correctedHistId;
        h.statusCorrectionTypeCd = "ADMIN_ENTRY_ERROR";
        h.statusChangeReasonCn = desc;
        h.sourceShipmentWaybillId = sourceShipmentWaybillId;
        mapper.insertHist(h);
    }

    /** 수기 배송 완료로 바뀐 출고 상태 (IM-107 A): 사유 ADMIN_ACTION, 문구 = 수기 확인 근거, 원인 운송장 */
    void shipmentByAdmin(ShipmentRow s, String before, String desc, long sourceShipmentWaybillId, LocalDateTime at) {
        DeliveryStatusHistRow h = base(at, before, s.shipmentStatusCd, "ADMIN_ACTION");
        shipmentCounts(h, s);
        h.historyEventTypeCd = "STATUS_CHANGED";
        h.statusChangeReasonCn = desc;
        h.sourceShipmentWaybillId = sourceShipmentWaybillId;
        mapper.insertHist(h);
    }

    /** 택배사 기록으로 바뀐 출고 상태: 업무 시각은 기록의 발생 일시, 받은 시각은 CREATED_AT (DC-144 A) */
    void shipmentByCourier(ShipmentRow s, String before, long sourceShipmentWaybillId, long sourceTrackingEventId, LocalDateTime occurredAt) {
        DeliveryStatusHistRow h = base(occurredAt, before, s.shipmentStatusCd, "COURIER_EVENT_APPLIED");
        shipmentCounts(h, s);
        h.historyEventTypeCd = "STATUS_CHANGED";
        h.sourceShipmentWaybillId = sourceShipmentWaybillId;
        h.sourceTrackingEventId = sourceTrackingEventId;
        mapper.insertHist(h);
    }

    /** 배송 완료 되돌림 정정 행 (IM-109 A, DC-188 A): 사건 CORRECTION, 정정 유형 ADMIN_ENTRY_ERROR, 바로 앞 출고 이력 행을 가리킨다 */
    void shipmentCorrection(ShipmentRow s, String before, long correctedHistId, String desc, long sourceShipmentWaybillId, LocalDateTime at) {
        DeliveryStatusHistRow h = base(at, before, s.shipmentStatusCd, "CORRECTION");
        shipmentCounts(h, s);
        h.historyEventTypeCd = "CORRECTION";
        h.correctedStatusHistId = correctedHistId;
        h.statusCorrectionTypeCd = "ADMIN_ENTRY_ERROR";
        h.statusChangeReasonCn = desc;
        h.sourceShipmentWaybillId = sourceShipmentWaybillId;
        mapper.insertHist(h);
    }

    private static void shipmentCounts(DeliveryStatusHistRow h, ShipmentRow s) {
        h.shipmentId = s.shipmentId;
        h.afterTargetRowVer = s.rowVer;
        h.afterValidWaybillCnt = s.validWaybillCnt;
        h.afterDeliveredWaybillCnt = s.deliveredWaybillCnt;
        h.afterCourierReturnedWaybillCnt = s.courierReturnedWaybillCnt;
        h.afterLostWaybillCnt = s.lostWaybillCnt;
    }

    private static DeliveryStatusHistRow base(LocalDateTime at, String before, String after, String reasonCd) {
        DeliveryStatusHistRow h = new DeliveryStatusHistRow();
        h.beforeStatusCd = before;
        h.afterStatusCd = after;
        h.statusChangeReasonCd = reasonCd;
        h.changedAt = at;
        return h;
    }
}
