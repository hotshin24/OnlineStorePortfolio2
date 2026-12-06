package com.shop.payment.service;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 결제창 인증 성공 뒤 브라우저가 돌아와 보내는 승인 요청 (토스 successUrl의 paymentKey·amount, IM-57 A) */
public record PaymentConfirmRequest(@NotBlank @Size(max = 200) String paymentKey, @NotNull @Positive Long amount) {
}
