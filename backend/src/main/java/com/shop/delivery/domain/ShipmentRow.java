package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 출고. 수령인·주소는 주문 값 사본 (DC-6 A), 갱신은 expectStatusCd·expectRowVer 조건 */
public class ShipmentRow extends Audited {
    public Long shipmentId;
    public String shipmentNo;
    public String shipmentStatusCd;
    public LocalDateTime statusChangedAt;
    public LocalDateTime shippedAt;
    public int validWaybillCnt;
    public int deliveredWaybillCnt;
    public int returnedWaybillCnt;
    public int lostWaybillCnt;
    public LocalDateTime cancelRequestedAt;
    public String recipientNm;
    public byte[] recipientMobilePhoneNumberEnc;
    public String postalCodeVal;
    public String roadAddr;
    public String lotNumberAddr;
    public byte[] detailAddressEnc;
    public String deliveryPlaceCd;
    public int deliveryAddressVer = 1;
    public byte[] deliveryRequestEnc;
    public String remoteAreaCd;
    public long warehouseId;
    public String shipmentManualCheckReasonCd;
    public LocalDateTime manualCheckFlaggedAt;
    public LocalDateTime manualCheckResolvedAt;
    public long rowVer;

    public String expectStatusCd;
    public long expectRowVer;
}
