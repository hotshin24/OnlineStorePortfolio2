package com.shop.order.discount;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 주문서에서 고른 결제 수단. 결제 수단 할인(PYC-255 A)을 고르는 데만 쓴다.
 * 카드사는 고객이 고른 값일 뿐이고, 실제로 낸 카드는 PG의 승인 정보로 다시 확인한다 (PYC-254 A).
 * 할인 조건을 적을 때도 같은 모양을 쓴다. 비운 칸은 "아무거나"다.
 */
public record PaymentChoice(@NotBlank @Pattern(regexp = "CARD|EASY_PAY") String methodCd,
                            @Pattern(regexp = "NAVER_PAY|KAKAO_PAY|TOSS_PAY|PAYCO|SAMSUNG_PAY|APPLE_PAY") String easyPayProviderCd,
                            @Pattern(regexp = "SHINHAN|SAMSUNG|KB_KOOKMIN|HYUNDAI|LOTTE|HANA|WOORI|BC|NH_NONGHYUP|OTHER") String cardCompanyCd) {

    /** 이 조건을 고른 수단이 채우는가 */
    public boolean allows(PaymentChoice c) {
        return c != null && methodCd.equals(c.methodCd) && (easyPayProviderCd == null || easyPayProviderCd.equals(c.easyPayProviderCd))
                && (cardCompanyCd == null || cardCompanyCd.equals(c.cardCompanyCd));
    }

    /** 결제를 시작할 때 아는 것(수단과 간편결제사)만 견준다 */
    public boolean allowsStart(String method, String provider) { return methodCd.equals(method) && (easyPayProviderCd == null || easyPayProviderCd.equals(provider)); }
}
