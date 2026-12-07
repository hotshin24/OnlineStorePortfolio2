package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 출고 운송장 (박스 1개) */
public class WaybillRow extends Audited {
    public Long waybillId;
    public long shipmentId;
    public int labelAddressVer;
    public String trackingNo;
    public long externalVendorId;
    public String carrierCustomerCd;
    public String waybillStatusCd;
    public LocalDateTime invoiceIssuedAt;
    public String boxSizeCd;
    public LocalDateTime packVerifiedAt;
    public Long packVerifiedAdminId;
    public String packVerificationMethodCd;
    /** 배송 완료 일시와 1차 수기 입력 3칸 (DC-70 A, CK_DLV_WAYBILL_MANUAL_DELIVERY) */
    public LocalDateTime deliveredAt;
    public String manualDeliveryBasisDesc;
    public LocalDateTime manualDeliveryInputAt;
    public Long manualDeliveryInputAdminId;
    /** 운송장 예외 수동 처리 (DC-25 A) */
    public String waybillManualCheckReasonCd;
    public LocalDateTime manualCheckFlaggedAt;
    public LocalDateTime manualCheckResolvedAt;
    public long rowVer;

    public String expectStatusCd;
    public long expectRowVer;
}
