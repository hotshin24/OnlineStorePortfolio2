package com.shop.payment.service;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 결제 시작 요청 (IM-57 A). 이번 범위의 결제 수단은 카드와 간편결제 (IM-55 A). 간편결제는 제공사까지 고른다(라우팅 행이 제공사별, 1-5 A).
 */
public record PaymentStartRequest(
        @NotBlank @Pattern(regexp = "CARD|EASY_PAY") String paymentMethodCd,
        @Pattern(regexp = "NAVER_PAY|KAKAO_PAY|TOSS_PAY|PAYCO|SAMSUNG_PAY|APPLE_PAY") String easyPayProviderCd,
        /* 화면에 보인 결제 금액. 보내면 주문 금액과 다를 때 결제를 시작하지 않는다 (결제 수단 할인 화면, 2026-12-25) */ Long expectedPaymentAmt) {

    public PaymentStartRequest(String paymentMethodCd, String easyPayProviderCd) { this(paymentMethodCd, easyPayProviderCd, null); }
}
