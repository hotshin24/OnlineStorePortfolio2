package com.shop.order.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.service.Normalize;
import com.shop.order.domain.OrderDetailRow;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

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
        if (request == null && "OTHER".equals(ad.deliveryPlaceCd()))   // 저장 배송지와 같은 규칙 (5-6 A, C-60)
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "수령 장소가 기타이면 배송 요청 사항을 적어 주세요.");
        d.deliveryRequestEnc = request == null ? null : encrypt(cipher, request, 300);
        d.remoteAreaCd = "NONE";
        d.legalDongCd = ad.legalDongCd();
        d.deliveryAddressHash = hasher.hmac(ver, d.roadAddr + "|" + home(ad.detailAddress()));
        d.hashKeyVer = ver;
    }

    private static final Pattern BUILDING = Pattern.compile("(제\\s*)?([0-9]+|(?<![가-힣])[가-힣]|(?<![A-Z])[A-Z])\\s*동[\\s,-]*(제\\s*)?(?=[0-9]+\\s*(?:호|$|[^0-9\\s층동]))");
    private static final Pattern UNIT = Pattern.compile("(?:제\\s*)?([0-9]+)\\s*호(?:실)?(?![가-힣0-9])");
    private static final Pattern GAP = Pattern.compile("(?<=[0-9A-Z])\\s*[-\\u2010-\\u2015\\u2212]\\s*(?=[0-9])|(?<=[0-9])\\s+(?=[0-9])");

    /**
     * 같은 집을 찾는 해시에 넣을 상세 주소 (주문 8-3 A, OC-99 B): 빈칸을 없애고 동·호 표기를 하나로 맞춘다.
     * "101동 202호", "101동202호", "101-202", "제101동 제202호"는 같은 집이다. 동과 호로 볼 수 없는 글(층, 건물 이름)은 빈칸만 없앤다.
     */
    static String home(String detail) {
        String s = Normalizer.normalize(detail, Normalizer.Form.NFKC).toUpperCase(Locale.ROOT).strip();
        s = BUILDING.matcher(s).replaceAll("$2-");
        s = UNIT.matcher(s).replaceAll("$1");
        return GAP.matcher(s).replaceAll("-").replaceAll("\\s+", "");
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
