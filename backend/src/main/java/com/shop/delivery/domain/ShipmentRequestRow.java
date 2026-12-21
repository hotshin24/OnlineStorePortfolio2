package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 출고 요청. 갱신은 expectStatusCd·expectRowVer 조건 (DC-174 A, DC-112 A) */
public class ShipmentRequestRow extends Audited {
    public Long shipmentRequestId;
    public String shipmentRequestReasonCd;
    public String shipmentRequestKeyVal;
    public Long orderId;
    public String shipmentRequestStatusCd;
    public LocalDateTime requestedAt;
    public LocalDateTime statusChangedAt;
    public LocalDateTime warehouseReleasedAt;
    public LocalDateTime requestCompletedAt;
    public LocalDate legalShipDueBaseDt;
    public LocalDate legalShipDueDt;
    /** 법정 기한이 없는 재발송의 내부 목표 출고 일자 (DC-54 A, IM-135 A) */
    public LocalDate internalShipTargetDt;
    /** 출고 누락 재발송의 원인 운송장 (DC-37 A) */
    public Long sourceShipmentWaybillId;
    /** 비주문 출고: 유형·사유·받는 회원 (DC-42 A, DC-45 A)과 받는 사람 암호문. 암호문은 첫 송장을 받거나 취소하면 비운다 (DC-234 A) */
    public String nonOrderTypeCd;
    public String nonOrderReasonCn;
    public Long memberId;
    public byte[] nonOrderRecipientJsonEnc;
    public String deliveryServiceTypeCd;
    public long warehouseId;
    public String shipmentHoldReasonCd;
    public LocalDateTime heldAt;
    public LocalDateTime holdReleasedAt;
    public int activeHoldCnt;
    public LocalDateTime canceledAt;
    public String shipmentRequestCancelReasonCd;
    public long rowVer;

    public boolean nonOrder() {
        return "NON_ORDER".equals(shipmentRequestReasonCd);
    }

    public String expectStatusCd;
    public long expectRowVer;
}
