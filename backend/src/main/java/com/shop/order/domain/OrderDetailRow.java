package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 주문 상세 ORD_ORDER_DETAIL (배송지·주문 내용 확인·요청 IP, OC-130 B). 암호문·해시는 서비스가 만든다. */
public class OrderDetailRow extends Audited {
    public Long orderId;
    public String recipientNm;
    public byte[] recipientMobilePhoneNumberEnc;
    public byte[] recipientMobilePhoneNumberHash;
    public String postalCodeVal;
    public String roadAddr;
    public String lotNumberAddr;
    public byte[] detailAddressEnc;
    public String deliveryPlaceCd;
    public String entranceAccessMethodCd;
    public byte[] entranceAccessEnc;
    public byte[] deliveryRequestEnc;
    public String remoteAreaCd;
    public String legalDongCd;
    public byte[] deliveryAddressHash;
    public String hashKeyVer;
    public LocalDateTime orderContentConfirmedAt;
    public String appliedTermsVer;
    public String orderRequestIp;
}
