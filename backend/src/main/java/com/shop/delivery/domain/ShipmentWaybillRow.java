package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 출고 운송장 (박스 1개) */
public class ShipmentWaybillRow extends Audited {
    public Long shipmentWaybillId;
    public long shipmentId;
    public int labelAddressVer;
    public String trackingNo;
    public long externalVendorId;
    public String courierCustomerCd;
    public String shipmentWaybillStatusCd;
    public LocalDateTime waybillIssuedAt;
    public String boxSizeCd;
    /** 포장할 때 잰 무게(g)와 그날 운임표에서 복사한 금액. 맞는 운임이 없으면 운임 네 칸이 모두 NULL (DC-252 A) */
    public Integer weightGramVal;
    public Long courierRateId;
    public Long baseFreightAmt;
    public Long surchargeFreightAmt;
    public String freightBearerCd;
    /** 신고 가액. 기준 금액을 넘는 박스만, 아니면 NULL (DC-10 B) */
    public Long declaredValueAmt;
    public LocalDateTime packVerifiedAt;
    public Long packVerifiedByAdminUserId;
    public String packVerificationMethodCd;
    /** 배송 완료 일시와 1차 수기 입력 3칸 (DC-70 A, CK_DLV_WAYBILL_MANUAL_DELIVERY) */
    public LocalDateTime deliveredAt;
    public String manualDeliveryBasisCn;
    public LocalDateTime manualDeliveryInputAt;
    public Long manualDeliveryInputByAdminUserId;
    /** 택배사 추적 (배송 2차): 지금 상태의 근거 시각, 집화, 배송 출발, 도착 예정일, 배송 완료 근거 사본 (DC-9 A) */
    public LocalDateTime statusEventOccurredAt;
    public LocalDateTime pickedUpAt;
    public LocalDateTime outForDeliveryAt;
    public java.time.LocalDate expectedDeliveryDt;
    public String deliveryHandoverMethodCd;
    public String deliveryEvidenceCourierEventRawVal;
    public String deliveryEvidenceLocationNm;
    public String deliveryEvidenceProofRefVal;
    /** 운송장 예외 수동 처리 (DC-25 A) */
    public String shipmentWaybillManualCheckReasonCd;
    public LocalDateTime manualCheckFlaggedAt;
    public LocalDateTime manualCheckResolvedAt;
    /** 재발번이면 이전 운송장 (DC-8 A) */
    public Long reissuedFromShipmentWaybillId;
    public long rowVer;

    public String expectStatusCd;
    public long expectRowVer;

    /** 택배사 송장 취소를 보내기 시작했지만 우리 반영이 끝나지 않음 (IM-797 A). 이 표시가 있으면 출발과 취소 요청 철회를 막는다 */
    public boolean carrierCancelOpen() {
        return "COURIER_INTERFACE_FAILED".equals(shipmentWaybillManualCheckReasonCd) && manualCheckResolvedAt == null;
    }
}
