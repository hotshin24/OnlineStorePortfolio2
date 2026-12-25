package com.shop.courier.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 배송 사고의 승인 요청 한 건 (배송 DC-281 A). 출고 사고와 회수 사고 가운데 하나만 가리킨다 */
public class AccidentApprovalRow extends Audited {
    public Long accidentApprovalRequestId;
    public String approvalRequestKeyVal;
    public Long waybillAccidentId;
    public Long pickupWaybillAccidentId;
    public String approvalTypeCd;
    public String approvalStatusCd;
    public LocalDateTime statusChangedAt;
    public long accidentRowVer;
    public long maxClaimAmt;
    public long currentClaimAmt;
    public long agreedAmt;
    public String accidentCloseReasonCd;
    public Long previousWaybillAccidentId;
    public Long previousPickupWaybillAccidentId;
    public LocalDate recoveredDt;
    public String recoveredItemConditionCn;
    public String requestReasonCn;
    public String evidenceJson;
    public long requestedByAdminUserId;
    public LocalDateTime requestedAt;
    public Long decidedByAdminUserId;
    public LocalDateTime decidedAt;
    public String decisionReasonCn;
    public Long accidentStatusHistId;
    public long rowVer;

    public AccidentKind kind() { return waybillAccidentId != null ? AccidentKind.SHIPMENT : AccidentKind.PICKUP; }
    public long accidentId() { return waybillAccidentId != null ? waybillAccidentId : pickupWaybillAccidentId; }
    public Long previousAccidentId() { return previousWaybillAccidentId != null ? previousWaybillAccidentId : previousPickupWaybillAccidentId; }

    public void accident(AccidentKind kind, long id) {
        if (kind == AccidentKind.SHIPMENT) waybillAccidentId = id; else pickupWaybillAccidentId = id;
    }

    public void previous(AccidentKind kind, Long id) {
        if (kind == AccidentKind.SHIPMENT) previousWaybillAccidentId = id; else previousPickupWaybillAccidentId = id;
    }
}
