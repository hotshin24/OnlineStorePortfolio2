package com.shop.payment.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 결제 처리 정보 PAY_PAYMENT_PROCESSING (결제와 1:1, PYC-109 B). PG 응답·수동 처리, 결제창·간편결제, MID, 현금영수증 대상 금액, 인증 일시. */
public class PaymentProcessingRow extends Audited {
    public long paymentId;
    public String pgEnvironmentCd;
    public String pgPaymentStatusRawVal;
    public String pgResultCodeRawVal;
    public String pgResultMessageCn;
    public String resultConfirmReasonCn;
    public String manualCheckRequiredYn = "N";
    public String manualCheckReasonCd;
    public String paymentWindowTypeCd = "PG_INTEGRATED";
    public String easyPayProviderCd;
    public String pgEasyPayProviderRawVal;
    public String easyPayInnerMethodCd;
    public Long easyPayInnerCardAmt;
    public Long easyPayInnerCashAmt;
    public String pgMidVal;
    public String midPurposeCd;
    public String settlementMethodCd = "PG_SETTLEMENT";
    public String merchantDisplayNm;
    public String pgApprovalTransactionNo;
    public String pgReceiptUrl;
    public long cashReceiptTargetAmt;
    public LocalDateTime authenticatedAt;
    public LocalDateTime manualCheckResolvedAt;

    /** 이번 처리에서 예외를 새로 열었다: 저장할 때 앞 예외의 완료 일시·처리자를 비운다 (컬럼 아님) */
    public boolean manualCheckOpened;
}
