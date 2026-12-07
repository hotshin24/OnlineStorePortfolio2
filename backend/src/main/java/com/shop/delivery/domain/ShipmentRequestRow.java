package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 출고 요청. 갱신은 expectStatusCd·expectRowVer 조건 (DC-174 A, DC-112 A) */
public class ShipmentRequestRow extends Audited {
    public Long shipmentRequestId;
    public String requestReasonCd;
    public String shipmentRequestKeyVal;
    public Long orderId;
    public String shipmentRequestStatusCd;
    public LocalDateTime requestedAt;
    public LocalDateTime statusChangedAt;
    public LocalDateTime warehouseReleasedAt;
    public LocalDateTime requestCompletedAt;
    public LocalDate deadlineBaseDt;
    public LocalDate legalShipDeadlineDt;
    /** 법정 기한이 없는 재발송의 내부 목표 출고 일자 (DC-54 A, IM-135 A) */
    public LocalDate internalShipTargetDt;
    /** 출고 누락 재발송의 원인 운송장 (DC-37 A) */
    public Long sourceWaybillId;
    public String deliveryServiceTypeCd;
    public long warehouseId;
    public String shipmentHoldReasonCd;
    public LocalDateTime heldAt;
    public LocalDateTime holdReleasedAt;
    public int activeHoldCnt;
    public LocalDateTime canceledAt;
    public String shipmentRequestCancelReasonCd;
    public long rowVer;

    public String expectStatusCd;
    public long expectRowVer;
}
