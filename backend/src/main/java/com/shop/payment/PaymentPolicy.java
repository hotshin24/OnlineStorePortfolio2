package com.shop.payment;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 결제 정책값 (구현 IM-568 A). 값은 공통코드 PAYMENT_POLICY에서 읽는다 (CM-54 A로 확정한 값, 허용 범위 CM-56 A).
 * 취소 조회 간격·횟수는 승인 조회의 inquiryInterval·inquiryMaxCount를 함께 쓴다 (IM-93 A).
 */
@Component
public class PaymentPolicy {

    private final PolicyValues p;

    public PaymentPolicy(PolicyValues p) {
        this.p = p;
    }

    /** 인증 뒤 PG 승인 제한 시간 (PG_APPROVAL_TIME_LIMIT, 3-4 A) */
    public Duration pgApprovalTimeLimit() { return p.duration(PolicyKey.PAY_PG_APPROVAL_TIME_LIMIT); }

    /** 승인 요청 뒤 결과 불명으로 바꾸는 시간 (APPROVAL_PENDING_TIMEOUT, 3-6 A) */
    public Duration approvalPendingTimeout() { return p.duration(PolicyKey.PAY_APPROVAL_PENDING_TIMEOUT); }

    /** 주문별 결제 시도 상한 (ORDER_PAYMENT_ATTEMPT_MAX, 9-2 A) */
    public int orderAttemptMax() { return p.number(PolicyKey.PAY_ORDER_ATTEMPT_MAX); }

    /** 반복 실패를 세는 시간 창 (PAYMENT_FAIL_WINDOW, 9-2 A, 구현 IM-875 A) */
    public Duration failWindow() { return p.duration(PolicyKey.PAY_FAIL_WINDOW); }

    /** 회원별·카드별 실패 허용 횟수 (PAYMENT_FAIL_LIMIT, 9-2 A) */
    public int failLimit() { return p.number(PolicyKey.PAY_FAIL_LIMIT); }

    /** IP별 실패 허용 횟수 (PAYMENT_FAILURE_IP_LIMIT, 구현 IM-874 A) */
    public int failIpLimit() { return p.number(PolicyKey.PAY_FAIL_IP_LIMIT); }

    /** PG 조회 간격 (INQUIRY_INTERVAL, 3-7 A) */
    public Duration inquiryInterval() { return p.duration(PolicyKey.PAY_INQUIRY_INTERVAL); }

    /** PG 조회 최대 횟수 (INQUIRY_MAX_COUNT, 3-7 A) */
    public int payoutTransferRetryMax() { return p.number(PolicyKey.PAY_PAYOUT_TRANSFER_RETRY_MAX); }

    public int inquiryMaxCount() { return p.number(PolicyKey.PAY_INQUIRY_MAX_COUNT); }

    /** 웹훅 재시도 최대 횟수 (WEBHOOK_RETRY_MAX, PYC-130 A) */
    public int webhookRetryMax() { return p.number(PolicyKey.PAY_WEBHOOK_RETRY_MAX); }

    /** 웹훅 재시도 간격 (WEBHOOK_RETRY_INTERVAL, PYC-107 A) */
    public Duration webhookRetryInterval() { return p.duration(PolicyKey.PAY_WEBHOOK_RETRY_INTERVAL); }

    /** 웹훅 처리 선점 기한 (WEBHOOK_PROCESS_TIMEOUT, PYC-107 A) */
    public Duration webhookProcessTimeout() { return p.duration(PolicyKey.PAY_WEBHOOK_PROCESS_TIMEOUT); }

    /** 웹훅 중복 방지 규칙 버전 (WEBHOOK_DEDUP_RULE_VER, PYC-134 A, 화면 수정 불가) */
    public String webhookDedupRuleVer() { return p.text(PolicyKey.PAY_WEBHOOK_DEDUP_RULE_VER); }

    /** 취소 재시도 횟수 (CANCEL_RETRY_MAX, 5-9 A) */
    public int cancelRetryMax() { return p.number(PolicyKey.PAY_CANCEL_RETRY_MAX); }

    /** 취소 재시도 간격 (CANCEL_RETRY_INTERVAL, 5-9 A) */
    public Duration cancelRetryInterval() { return p.duration(PolicyKey.PAY_CANCEL_RETRY_INTERVAL); }

    /** 취소 응답 대기 (CANCEL_RESPONSE_WAIT, PYC-172 A) */
    public Duration cancelResponseWait() { return p.duration(PolicyKey.PAY_CANCEL_RESPONSE_WAIT); }

    /** 환불 요청 선점 기한 (REFUND_REQUEST_CLAIM_TIMEOUT, IM-93 A) */
    public Duration refundRequestClaimTimeout() { return p.duration(PolicyKey.PAY_REFUND_REQUEST_CLAIM_TIMEOUT); }
}
