package com.shop.delivery.domain;

import com.shop.common.crypto.FieldCipher;
import tools.jackson.databind.json.JsonMapper;

/**
 * 비주문 출고의 받는 사람. 출고 요청에는 이 묶음을 JSON으로 통째 암호화해 두고, 첫 송장을 받으면 출고 행에만 남긴다 (배송 DC-234 A, 구현 IM-866 A).
 * 값은 정리(공백 제거, 휴대폰 숫자만)를 마친 것이다.
 */
public record NonOrderRecipient(String recipientNm, String mobilePhone, String postalCode, String roadAddr, String lotNumberAddr,
                                String detailAddress, String deliveryPlaceCd, String deliveryRequest) {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public byte[] encrypt(FieldCipher cipher) {
        return cipher.encrypt(JSON.writeValueAsString(this));
    }

    public static NonOrderRecipient decrypt(FieldCipher cipher, byte[] enc) {
        return JSON.readValue(cipher.decryptToString(enc), NonOrderRecipient.class);
    }

    public void fill(ShipmentRow s, FieldCipher cipher) {
        s.recipientNm = recipientNm;
        s.recipientMobilePhoneNumberEnc = cipher.encrypt(mobilePhone);
        s.postalCodeVal = postalCode;
        s.roadAddr = roadAddr;
        s.lotNumberAddr = lotNumberAddr;
        s.detailAddressEnc = cipher.encrypt(detailAddress);
        s.deliveryPlaceCd = deliveryPlaceCd;
        s.deliveryRequestEnc = deliveryRequest == null ? null : cipher.encrypt(deliveryRequest);
        s.remoteAreaCd = "NONE";   // 등록할 때 도서산간을 거절한다 (구현 IM-993)
    }
}
