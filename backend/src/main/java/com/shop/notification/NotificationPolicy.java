package com.shop.notification;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** 알림 정책값 (구현 IM-231 A·IM-568 A). 값은 공통코드 NOTIFICATION_POLICY·ORDER_POLICY에서 읽고, 업체 코드·묶음 크기는 {@link NotificationProperties} */
@Component
public class NotificationPolicy {

    private final PolicyValues p;
    private final NotificationProperties props;

    public NotificationPolicy(PolicyValues p, NotificationProperties props) {
        this.p = p;
        this.props = props;
    }

    /** 발송 잠금 시간 SEND_LOCK_TIMEOUT (NT-22 A) */
    public Duration lockTimeout() { return p.duration(PolicyKey.NTF_SEND_LOCK_TIMEOUT); }

    /** 같은 채널 재시도 횟수 SAME_CHANNEL_RETRY_COUNT (NT-22 A) */
    public int retryCount() { return p.number(PolicyKey.NTF_SAME_CHANNEL_RETRY_COUNT); }

    /** 같은 채널 재시도 간격 SAME_CHANNEL_RETRY_INTERVAL */
    public Duration retryInterval() { return p.duration(PolicyKey.NTF_SAME_CHANNEL_RETRY_INTERVAL); }

    /** 결과 조회 대기 시간 RESULT_INQUIRY_WAIT (NT-18 A) */
    public Duration resultInquiryWait() { return p.duration(PolicyKey.NTF_RESULT_INQUIRY_WAIT); }

    /** 발송 기본 보관 개월 DEFAULT_SEND_RETENTION_PERIOD (NT-23 A, 화면 수정 불가) */
    public int defaultRetentionMonths() { return p.number(PolicyKey.NTF_DEFAULT_SEND_RETENTION_PERIOD); }

    /** 계약 서면 다시 보내기 최대 횟수 ORDER_POLICY CONTRACT_DOC_RESEND_MAX (OC-118 A) */
    public int contractDocResendMax() { return p.number(PolicyKey.ORDER_CONTRACT_DOC_RESEND_MAX); }

    public String messageVendorCd() { return props.messageVendorCd(); }

    public String emailVendorCd() { return props.emailVendorCd(); }

    public int pageSize() { return props.pageSize(); }

    /** 광고 수신 처리 결과 통지 감시 일수 AD_CONSENT_RESULT_ALERT_DAYS (NT-36 A) */
    public int adConsentResultAlertDays() { return p.number(PolicyKey.NTF_AD_CONSENT_RESULT_ALERT_DAYS); }
}
