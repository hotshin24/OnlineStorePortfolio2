package com.shop.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 결제 정책값 (IM-59 A). 공통코드 PAYMENT_POLICY 시드가 생기면 그 값을 읽게 바꾼다 (재고 IM-42 A·주문 IM-48 A와 같은 방식).
 *
 * @param pgApprovalTimeLimit    PAYMENT_POLICY PG_APPROVAL_TIME_LIMIT 값 [미정], 제안값 10분 (토스는 인증 뒤 10분) [확인 필요: 계약 PG] (3-4 A)
 * @param approvalPendingTimeout PAYMENT_POLICY APPROVAL_PENDING_TIMEOUT 값 [미정], 제안값 2분. 승인 요청 뒤 인증 완료에 머문 행을 결과 불명으로 바꾸는 시간(3-6 A).
 *                               쓰는 곳은 결과 불명 조회 배치(5단계)이고, 이번 범위는 PG 응답이 없으면 바로 결과 불명
 * @param orderAttemptMax        PAYMENT_POLICY ORDER_PAYMENT_ATTEMPT_MAX 값 [미정], 제안값 10 [확인 필요] (9-2 A)
 */
@ConfigurationProperties("shop.payment")
public record PaymentProperties(Duration pgApprovalTimeLimit, Duration approvalPendingTimeout, int orderAttemptMax) {
}
