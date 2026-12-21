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
    /** 마지막 운송장 배송 완료 일시(상태 배송 완료일 때만)·종결 일시 (DC-68 A, DC-116 A) */
    public LocalDateTime deliveredAt;
    public LocalDateTime closedAt;
    public int validWaybillCnt;
    public int deliveredWaybillCnt;
    public int courierReturnedWaybillCnt;
    public int lostWaybillCnt;
    /** 출발 전 취소: 요청 일시·사유는 함께 NULL / NOT NULL, 확정 일시는 출발 전 취소 상태일 때만 (DC-115 A) */
    public LocalDateTime cancelRequestedAt;
    public LocalDateTime canceledAt;
    public String shipmentCancelReasonCd;
    /** 출고 확정 무효: 일시·사유는 그 상태일 때만 (DC-119 A) */
    public LocalDateTime dispatchVoidedAt;
    public String dispatchVoidReasonCd;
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
    /** 주문 거래 기록, 비주문 출고는 NON_ORDER_DELIVERY (DC-41 A) */
    public String piiRetentionReasonCd = "ORDER_TRANSACTION";
    public String shipmentManualCheckReasonCd;
    public LocalDateTime manualCheckFlaggedAt;
    public LocalDateTime manualCheckResolvedAt;
    public long rowVer;

    public String expectStatusCd;
    public long expectRowVer;
}
