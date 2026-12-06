package com.shop.payment.service;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 결제창 실패·이탈 뒤 브라우저가 보내는 통지 (토스 failUrl의 code·message, IM-57 A). 결과 확정 경로 BROWSER_RETURN */
public record PaymentFailRequest(@NotBlank @Size(max = 50) String code, @Size(max = 500) String message) {
}
