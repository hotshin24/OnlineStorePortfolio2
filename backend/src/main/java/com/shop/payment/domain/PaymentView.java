package com.shop.payment.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;

/**
 * 고객 결제 응답. 결제 시작은 결제창을 여는 값(결제번호 = PG orderId, 금액, PG, 주문명)을, 승인·실패·조회는 결과를 담는다.
 * 결제 상태 READY·AUTHENTICATED(승인 요청 중)·UNKNOWN이면 결과 확인 중이다.
 */
public class PaymentView {
    public String paymentNo;
    public String orderNo;
    public String paymentStatusCd;
    @com.fasterxml.jackson.annotation.JsonIgnore
    public String paymentDisplayStatusCd;

    /** 고객 API 기존 값 유지 (명명 반영 전 결제 표시 상태 값, NS-71) */
    @JsonProperty("paymentDisplayStatusCd")
    public String legacyPaymentDisplayStatusCd() { return com.shop.common.web.CustomerLegacyCodes.paymentDisplayStatus(paymentDisplayStatusCd); }
    public String paymentFailureReasonCd;
    public String paymentMethodCd;
    public String easyPayProviderCd;
    public long requestAmt;
    public long approvedAmt;
    public String pgCd;
    public String merchantDisplayNm;
    public String orderName;
    public LocalDateTime approvedAt;
    public String orderStatusCd;

    /**
     * 승인됐지만 주문에 쓰지 못해 전액 취소하는 결제의 취소 상태 (PYC-254 A): PROCESSING 처리 중, CANCELED 취소됨, FAILED 실패, UNKNOWN 결과를 확인하지 못함.
     * 승인되지 않았거나 주문에 쓴 결제는 null. 까닭은 paymentFailureReasonCd
     */
    public String autoCancelStatusCd;
    /** 이 주문을 지금 다시 결제할 수 있는가 */
    public boolean payAgain;
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean blocked;
    @com.fasterxml.jackson.annotation.JsonIgnore
    public LocalDateTime paymentDueAt;
}
