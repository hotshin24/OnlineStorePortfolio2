package com.shop.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 결제 감시 PAY_MONITOR 정책값 (결제 PYC-217 A, 7-6 B, 공통코드 CM-50 A, 구현 IM-330 A). 공통코드 PAYMENT_POLICY 시드가 생기면 그 값을 읽게 바꾼다.
 *
 * @param backlogAge            MONITOR_BACKLOG_MINUTES 10분. 이 시간보다 오래된 결과 불명·미처리·재시도 대기 행을 밀림으로 센다
 * @param backlogCount          MONITOR_BACKLOG_COUNT 5건. 항목마다 밀린 행이 이 수 이상이면 알림
 * @param otherFailureRatePct   FAILURE_OTHER_RATE_ALERT 10%. 그날 실패·만료 가운데 기타 사유 비율이 이를 넘으면 알림
 * @param otherFailureMinCount  그날 실패·만료가 이 수 미만이면 비율을 판단하지 않음 (20건, CM-50 A)
 */
@ConfigurationProperties("shop.payment.monitor")
public record PaymentMonitorProperties(Duration backlogAge, int backlogCount, int otherFailureRatePct, int otherFailureMinCount) {
}
