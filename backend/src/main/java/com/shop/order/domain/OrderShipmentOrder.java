package com.shop.order.domain;

import java.time.LocalDateTime;

/** 배송이 잠근 주문 행과 출고에 필요한 주문 값 (OC-71 A 잠금, DC-69 A 교부·보류 확인, DC-6 A 주소 사본) */
public class OrderShipmentOrder {
    public long orderId;
    public String orderNo;
    public Long memberId;
    public String orderStatusCd;
    public long rowVersionNo;
    public LocalDateTime paymentCompletedAt;
    /** 지금 걸린 주문 보류 (HOLD_AT 있고 해제 전) */
    public boolean holdActive;
    public LocalDateTime contractDocumentIssuedAt;
    public String recipientNm;
    public byte[] recipientMobilePhoneNumberEnc;
    public byte[] recipientMobilePhoneNumberHash;
    public String postalCodeVal;
    public String roadAddr;
    public String lotNumberAddr;
    public byte[] detailAddressEnc;
    public String deliveryPlaceCd;
    public byte[] deliveryRequestEnc;
    public String remoteAreaCd;
    public byte[] deliveryAddressHash;
}
