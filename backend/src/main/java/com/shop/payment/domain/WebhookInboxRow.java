package com.shop.payment.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** PG 웹훅 수신함 행 (PAY_PG_WEBHOOK_INBOX, 7-2 A). 받으면 먼저 커밋하고 처리기가 조회·반영한다 */
public class WebhookInboxRow extends Audited {
    public Long pgWebhookInboxId;
    public String pgCd;
    public String deduplicationKeyVal;
    public String deduplicationKeyRuleVer;
    public String webhookEventTypeRawVal;
    public LocalDateTime receivedAt;
    public String webhookProcessingStatusCd;
    public String webhookProcessingReasonCd;
    public LocalDateTime processedAt;
    public int retryCnt;
    public LocalDateTime nextRetryAt;
    public LocalDateTime lastAttemptAt;
    public String webhookVerificationMethodCd;
    public String signatureVerificationResultCd;
    public LocalDateTime verifiedAt;
    public String paymentNo;
    public String pgTransactionNo;
    public Long matchedPaymentId;
    public String lastFailureStageCd;
    public String lastFailureCodeVal;
    public LocalDateTime reviewRequiredAt;
    public LocalDateTime reviewResolvedAt;
    public Long reviewResolvedByAdminUserId;
    public String pgEventStatusRawVal;
    public LocalDateTime pgEventOccurredAt;
    public String pgTransmissionIdVal;
    public Integer pgRetransmissionCnt;
    public int duplicateReceiptCnt;
    public String senderIp;
    /** 처리기가 잡은 시각 (반영 조건) */
    public LocalDateTime claimedAt;
}
