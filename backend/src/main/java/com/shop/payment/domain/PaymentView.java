package com.shop.payment.domain;

import java.time.LocalDateTime;

/**
 * 고객 결제 응답. 결제 시작은 결제창을 여는 값(결제번호 = PG orderId, 금액, PG, 주문명)을, 승인·실패·조회는 결과를 담는다.
 * 결제 상태 READY·AUTHENTICATED(승인 요청 중)·UNKNOWN이면 결과 확인 중이다.
 */
public class PaymentView {
    public String paymentNo;
    public String orderNo;
    public String paymentStatusCd;
    public String paymentDisplayStatusCd;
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
}
