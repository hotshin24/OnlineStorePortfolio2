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
    public long rowVer;
}
