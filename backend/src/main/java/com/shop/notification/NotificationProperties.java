package com.shop.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 알림 설정값 (구현 IM-231 A). 공통코드 정책 그룹 NOTIFICATION_POLICY의 값이 [미정]이라 구현 설정값으로 둔다 [확인 필요]. 공통코드 시드가 생기면 정책 키로 읽게 바꾼다.
 *
 * @param lockTimeout             발송 잠금 시간 SEND_LOCK_TIMEOUT (NT-22 A). 발송 중으로 멈춘 행을 이 시간 뒤 다시 잡는다
 * @param retryCount              같은 채널 재시도 횟수 SAME_CHANNEL_RETRY_COUNT (일시 오류·업체 오류, NT-22 A)
 * @param retryInterval           같은 채널 재시도 간격 SAME_CHANNEL_RETRY_INTERVAL
 * @param resultInquiryWait       결과 조회 대기 시간 RESULT_INQUIRY_WAIT (NT-18 A). 접수 뒤 이 시간이 지나면 업체에 결과를 묻는다
 * @param defaultRetentionMonths  발송 기본 보관 기간 DEFAULT_SEND_RETENTION_PERIOD 12개월 (NT-23 A)
 * @param contractDocResendMax    계약 서면 다시 보내기 최대 횟수 ORDER_POLICY.CONTRACT_DOC_RESEND_MAX (OC-118 A). 한 발송 키의 시도 수 상한 = 대체 채널 수 3
 * @param messageVendorId         알림톡·문자 업체 SYS_EXTERNAL_VENDOR ID (1차 DDL 밖이라 설정값, 테스트 데이터 업체 5) [확인 필요: 알림 업체 계약]
 * @param emailVendorId           이메일 업체 ID (테스트 데이터 업체 6)
 * @param pageSize                배치가 한 번에 잡는 행 수
 * @param adConsentResultAlertDays 광고 수신 처리 결과 통지 감시 일수 AD_CONSENT_RESULT_ALERT_DAYS 10일 (NT-36 A, 법정 기한 14일 전에 알림, 구현 IM-534 A). 없으면 10
 */
@ConfigurationProperties("shop.notification")
public record NotificationProperties(Duration lockTimeout, int retryCount, Duration retryInterval, Duration resultInquiryWait,
                                     int defaultRetentionMonths, int contractDocResendMax, long messageVendorId, long emailVendorId, int pageSize,
                                     int adConsentResultAlertDays) {
    public NotificationProperties {
        if (adConsentResultAlertDays <= 0) adConsentResultAlertDays = 10;
    }
}
