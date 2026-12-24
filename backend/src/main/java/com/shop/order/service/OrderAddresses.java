package com.shop.order.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.service.Normalize;
import com.shop.order.domain.OrderDetailRow;

import java.nio.charset.StandardCharsets;

/**
 * 주문 배송지 칸 채우기. 주문 생성(구현 IM-47 A)과 관리자 배송지 변경(구현 IM-406 A)이 같은 규칙을 쓴다:
 * 수령인·주소·수령 장소·공동현관·요청 문구 전부를 덮어쓰고, 휴대폰 해시와 정규화 주소 해시를 지금 키 버전으로 다시 계산한다.
 * 도서산간은 부르는 쪽이 DeliveryAreas로 먼저 거절하므로 NONE (1차-9 B, 구현 IM-993. OC-103 A의 [APP] 규칙: NULL 아님).
 */
final class OrderAddresses {

    private OrderAddresses() {
    }

    static void fill(OrderDetailRow d, OrderCreateRequest.Address ad, FieldCipher cipher, Hasher hasher) {
        String ver = hasher.currentVersion();
        String phone = Normalize.phone(ad.recipientPhone());
        d.recipientNm = Normalize.name(ad.recipientNm());
        d.recipientMobilePhoneNumberEnc = encrypt(cipher, phone, 20);
        d.recipientMobilePhoneNumberHash = hasher.hmac(ver, phone);
        d.postalCodeVal = ad.postalCode();
        d.roadAddr = ad.roadAddr().strip();
        d.lotNumberAddr = blankToNull(ad.lotNumberAddr());
        d.detailAddressEnc = encrypt(cipher, ad.detailAddress().strip(), 200);
        d.deliveryPlaceCd = ad.deliveryPlaceCd();
        d.entranceAccessMethodCd = ad.entranceAccessMethodCd();
        String entrance = blankToNull(ad.entranceAccess());
        if (entrance != null && !("PASSWORD".equals(ad.entranceAccessMethodCd()) || "OTHER".equals(ad.entranceAccessMethodCd())))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "공동현관 출입 정보는 출입 방법이 비밀번호·기타일 때만 적습니다.");
        d.entranceAccessEnc = entrance == null ? null : encrypt(cipher, entrance, 100);
        String request = blankToNull(ad.deliveryRequest());
        d.deliveryRequestEnc = request == null ? null : encrypt(cipher, request, 300);
        d.remoteAreaCd = "NONE";
        d.legalDongCd = ad.legalDongCd();
        d.deliveryAddressHash = hasher.hmac(ver, d.roadAddr + "|" + ad.detailAddress().replaceAll("\\s+", ""));
        d.hashKeyVer = ver;
    }

    private static byte[] encrypt(FieldCipher cipher, String plain, int maxBytes) {
        if (plain.getBytes(StandardCharsets.UTF_8).length > maxBytes)
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "입력이 너무 깁니다.");
        return cipher.encrypt(plain);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
