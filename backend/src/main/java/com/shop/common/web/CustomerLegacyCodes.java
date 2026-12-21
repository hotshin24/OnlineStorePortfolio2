package com.shop.common.web;

import java.util.Map;

/**
 * 고객 API 응답에 나가는 공통코드 값을 명명 표준 반영 전 값으로 되돌린다 (1차 명명규칙 실제 반영, 고객 API 계약 유지).
 * DB·관리자 API는 확정 값을 쓰고, 고객 앱은 기존 값을 받는다. 업무 의미는 같다.
 */
public final class CustomerLegacyCodes {
    private CustomerLegacyCodes() {}

    /** 운송장 상태 WAYBILL_STATUS (NS-97 등 확정 값 → 기존 고객 값) */
    private static final Map<String, String> WAYBILL_STATUS = Map.of(
            "WAYBILL_ISSUED", "INVOICE_ISSUED", "WAYBILL_CANCELED", "INVOICE_CANCELED",
            "COURIER_RETURNING", "RETURNING", "COURIER_RETURNED", "RETURNED");

    /** 결제 표시 상태 PAYMENT_DISPLAY_STATUS (NS-71 확정 값 → 기존 고객 값) */
    private static final Map<String, String> PAYMENT_DISPLAY_STATUS = Map.of(
            "REFUND_PENDING", "CANCEL_PENDING", "REFUNDED", "CANCELED", "PARTIALLY_REFUNDED", "PARTIALLY_CANCELED");

    public static String waybillStatus(String v) { return v == null ? null : WAYBILL_STATUS.getOrDefault(v, v); }

    public static String paymentDisplayStatus(String v) { return v == null ? null : PAYMENT_DISPLAY_STATUS.getOrDefault(v, v); }
}
