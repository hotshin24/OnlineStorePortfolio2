package com.shop.payment;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 결제 감시 PAY_MONITOR 정책값 (결제 PYC-217 A, 공통코드 CM-50 A, 구현 IM-330 A·IM-568 A).
 * 밀림 시간·건수·기타 실패 비율은 공통코드 PAYMENT_POLICY, 비율을 판단하는 최소 실패 수(20건)만 설정값 shop.payment.monitor.other-failure-min-count.
 */
@Component
public class PaymentMonitorPolicy {

    private final PolicyValues p;
    private final int otherFailureMinCount;

    public PaymentMonitorPolicy(PolicyValues p, @Value("${shop.payment.monitor.other-failure-min-count:20}") int otherFailureMinCount) {
        this.p = p;
        this.otherFailureMinCount = otherFailureMinCount;
    }

    /** MONITOR_BACKLOG_MINUTES: 이 시간보다 오래된 행을 밀림으로 센다 */
    public Duration backlogAge() { return p.duration(PolicyKey.PAY_MONITOR_BACKLOG_MINUTES); }

    /** MONITOR_BACKLOG_COUNT: 항목마다 밀린 행이 이 수 이상이면 알림 */
    public int backlogCount() { return p.number(PolicyKey.PAY_MONITOR_BACKLOG_COUNT); }

    /** WEBHOOK_INBOX_RETENTION: 이 개월 수가 지나도 처리가 끝나지 않은 웹훅을 하루 한 번 알림 (PYC-152 A, 구현 IM-609 A) */
    public int webhookRetentionMonths() { return p.number(PolicyKey.PAY_WEBHOOK_INBOX_RETENTION); }

    /** FAILURE_OTHER_RATE_ALERT (%): 그날 기타 사유 비율이 이를 넘으면 알림 */
    public int otherFailureRatePct() { return p.number(PolicyKey.PAY_FAILURE_OTHER_RATE_ALERT); }

    /** 그날 실패·만료가 이 수 미만이면 비율을 판단하지 않음 (CM-50 A) */
    public int otherFailureMinCount() { return otherFailureMinCount; }
}
