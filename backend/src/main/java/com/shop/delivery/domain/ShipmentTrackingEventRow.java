package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 출고 추적 이벤트 (DLV_SHIPMENT_TRACKING_EVENT). 택배사 기록, 관리자 정정, 시스템 재판정 */
public class ShipmentTrackingEventRow extends Audited {
    public Long trackingEventId;
    public long shipmentWaybillId;
    public String eventDedupKeyVal;
    public String eventSourceCd;
    public String courierEventCd;
    public String courierEventNm;
    public String waybillStatusCd;
    public LocalDateTime eventOccurredAt;
    public LocalDateTime receivedAt;
    public String locationNm;
    public String courierLocationCd;
    public String statusDecisionCd;
    public LocalDateTime statusDecidedAt;
    public String previousWaybillStatusCd;
    public LocalDateTime invalidatedAt;
    public String correctionTargetTypeCd;
    public Long correctedEventId;
    public LocalDateTime correctedEventOccurredAt;
    public String correctionActionCd;
    public String correctionReasonCn;
    public String courierFailureReasonCd;
    public String deliveryFailureReasonCd;
    public Integer deliveryAttemptNo;
    public LocalDate redeliveryScheduledDt;
    public String receiptMethodCd;
    public String deliveryProofRefVal;
    public String courierIngestChannelCd;
    public String courierEventIdVal;
    public Long courierEventSequenceNo;
    public Long sourceInterfaceLogId;
    public LocalDateTime sourceInterfaceRequestedAt;

    /** 같은 이벤트인지 보는 키 (UK에서 운송장을 뺀 것) */
    public String key() {
        return eventDedupKeyVal + "@" + eventOccurredAt;
    }

    /** 상태를 정하는 데 쓰는 이벤트인지 */
    public boolean counts() {
        return "COURIER".equals(eventSourceCd) && invalidatedAt == null && waybillStatusCd != null;
    }
}
