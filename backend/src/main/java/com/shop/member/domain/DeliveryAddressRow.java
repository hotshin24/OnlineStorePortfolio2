package com.shop.member.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 회원 배송지 주소록 MBR_DELIVERY_ADDRESS (회원결정 21, C-47, C-57~C-64, 1차는 C-311 A). 시도·시군구 코드는 생성 컬럼이라 쓰지 않는다 */
public class DeliveryAddressRow extends Audited {
    public Long deliveryAddressId;
    public Long memberId;
    public String addressAliasNm;
    public LocalDateTime lastUsedAt;
    public String recipientNm;
    public byte[] recipientMobilePhoneNumberEnc;
    public byte[] recipientMobilePhoneNumberHash;
    public String hashKeyVer;
    public String postalCodeVal;
    public String roadAddr;
    public String lotNumberAddr;
    public byte[] detailAddressEnc;
    public String legalDongCd;
    public String deliveryPlaceCd;
    public byte[] deliveryRequestEnc;
    public String entranceAccessMethodCd;
    public byte[] entranceAccessEnc;
}
