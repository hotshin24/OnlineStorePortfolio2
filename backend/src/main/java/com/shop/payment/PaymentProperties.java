package com.shop.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 결제 정책값 (IM-59 A). 공통코드 PAYMENT_POLICY 시드가 생기면 그 값을 읽게 바꾼다 (재고 IM-42 A·주문 IM-48 A와 같은 방식).
 *
 * @param pgApprovalTimeLimit    PAYMENT_POLICY PG_APPROVAL_TIME_LIMIT 값 [미정], 제안값 10분 (토스는 인증 뒤 10분) [확인 필요: 계약 PG] (3-4 A)
 * @param approvalPendingTimeout PAYMENT_POLICY APPROVAL_PENDING_TIMEOUT 값 [미정], 제안값 2분. 승인 요청 뒤 인증 완료에 머문 행을 결과 불명으로 바꾸는 시간(3-6 A).
 *                               결과 불명 조회 배치 PAY_APPROVAL_INQUIRY가 쓴다 (IM-71 B)
 * @param orderAttemptMax        PAYMENT_POLICY ORDER_PAYMENT_ATTEMPT_MAX 값 [미정], 제안값 10 [확인 필요] (9-2 A)
 * @param inquiryInterval        PAYMENT_POLICY INQUIRY_INTERVAL 값 [미정], 제안값 1분 [확인 필요] (3-7 A, IM-77 A)
 * @param inquiryMaxCount        PAYMENT_POLICY INQUIRY_MAX_COUNT 값 [미정], 제안값 10. 넘으면 예외 수동 처리(조회 한도 초과) [확인 필요] (3-7 A, IM-77 A)
 * @param webhookRetryMax        PAYMENT_POLICY WEBHOOK_RETRY_MAX 값 [미정], 제안값 5. 넘으면 운영 검토 필요(재시도 한도 초과) [확인 필요] (PYC-130 A, IM-77 A)
 * @param webhookRetryInterval   PAYMENT_POLICY WEBHOOK_RETRY_INTERVAL 값 [미정], 제안값 1분 [확인 필요] (PYC-107 A, IM-77 A)
 * @param webhookProcessTimeout  PAYMENT_POLICY WEBHOOK_PROCESS_TIMEOUT 값 [미정], 제안값 5분. 처리기가 잡은 행의 선점 기한 [확인 필요] (PYC-107 A)
 * @param webhookDedupRuleVer    PAYMENT_POLICY WEBHOOK_DEDUP_RULE_VER 값 [미정], 제안값 TOSS_HASH_V1 (PYC-134 A)
 * @param cancelRetryMax         PAYMENT_POLICY CANCEL_RETRY_MAX 값 [미정], 제안값 3. 명확한 실패를 몇 번 다시 보낼지, 넘으면 예외 수동 처리 [확인 필요] (5-9 A, IM-93 A)
 * @param cancelRetryInterval    PAYMENT_POLICY CANCEL_RETRY_INTERVAL 값 [미정], 제안값 5분 [확인 필요] (5-9 A, IM-93 A)
 * @param cancelResponseWait     PAYMENT_POLICY CANCEL_RESPONSE_WAIT 값 [미정], 제안값 1분. 취소 전송 전 커밋하는 다음 조회 예정 일시 [확인 필요] (PYC-172 A, IM-93 A)
 * @param refundRequestClaimTimeout PAYMENT_POLICY REFUND_REQUEST_CLAIM_TIMEOUT 값 [미정], 제안값 5분. 처리기가 잡은 환불 요청을 다시 집기까지 [확인 필요] (IM-93 A)
 * 취소 조회 간격·횟수는 승인 조회의 inquiryInterval·inquiryMaxCount를 함께 쓴다 (IM-93 A).
 */
@ConfigurationProperties("shop.payment")
public record PaymentProperties(Duration pgApprovalTimeLimit, Duration approvalPendingTimeout, int orderAttemptMax,
                                Duration inquiryInterval, int inquiryMaxCount, int webhookRetryMax, Duration webhookRetryInterval,
                                Duration webhookProcessTimeout, String webhookDedupRuleVer,
                                int cancelRetryMax, Duration cancelRetryInterval, Duration cancelResponseWait, Duration refundRequestClaimTimeout) {
}
