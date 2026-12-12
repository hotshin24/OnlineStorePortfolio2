package com.shop.notification.domain;

import java.util.List;

/**
 * 1차 알림 종류와 성질 (구현 IM-227 A). 설계는 공통코드 NOTIFICATION_TYPE의 ATTR1~ATTR5(NT-9 A)인데, 공통코드 시드가 보류 중이라 앱 상수로 둔다.
 * 값은 알림 정의서·정책명세 부록(tools/pdfgen/ntf/data.py TYPES)과 같다. 공통코드 시드가 생기면 읽는 곳만 바꾼다.
 *
 * @param advertising     광고성 (ATTR1)
 * @param channels        대체 채널 순서 (ATTR2). SYS_VERIFICATION_CODE는 대체 없이 인증번호 행의 전달 채널 하나 (SY-49 A)
 * @param priority        우선순위 (ATTR4, 1이 가장 먼저)
 * @param retentionMonths 보관 개월 (ATTR5). null이면 정책값 기본 12개월 (NT-23 A, NT-32 A, NT-34 A)
 * @param applyRequired   결과를 업무 행에 돌려줄지 (NT-19 A, 정책명세 부록의 반영 대상)
 * @param legalNotice     모든 채널이 실패하면 관리자에게 최종 실패 알림을 보낼지 (NT-20 A, 주문 OC-118 A)
 */
public enum NotificationType {
    ORD_ORDER_RECEIPT(false, List.of("ALIMTALK", "LMS", "EMAIL"), 2, 60, true, true),
    ORD_CONTRACT_DOCUMENT(false, List.of("ALIMTALK", "LMS", "EMAIL"), 2, 60, true, true),
    ORD_SUPPLY_DIFFICULTY(false, List.of("ALIMTALK", "LMS", "EMAIL"), 2, 60, true, true),
    DLV_SHIPPED(false, List.of("ALIMTALK", "LMS"), 5, null, false, false),
    DLV_OUT_FOR_DELIVERY(false, List.of("ALIMTALK", "LMS"), 5, null, false, false),
    DLV_DELIVERED(false, List.of("ALIMTALK", "LMS"), 5, null, false, false),
    DLV_DELAYED(false, List.of("ALIMTALK", "LMS"), 4, null, false, false),
    PAY_ABNORMAL_APPROVAL_CANCELED(false, List.of("ALIMTALK", "LMS"), 3, null, false, false),
    PAY_REFUND_ACCOUNT_REQUEST(false, List.of("ALIMTALK", "LMS", "EMAIL"), 3, null, false, false),
    PAY_MONITOR_ALERT(false, List.of("EMAIL", "SMS"), 3, null, false, false),
    SYS_BATCH_MONITOR_ALERT(false, List.of("EMAIL", "SMS"), 3, null, false, false),
    SYS_NOTIFICATION_FINAL_FAILURE_ALERT(false, List.of("EMAIL", "SMS"), 3, null, false, false),
    SYS_VERIFICATION_CODE(false, List.of("SMS", "EMAIL"), 1, null, false, false),
    MBR_AD_CONSENT_RESULT(false, List.of("ALIMTALK", "LMS", "EMAIL"), 4, 60, true, true),
    SYS_PII_BREACH_NOTICE(false, List.of("ALIMTALK", "LMS", "EMAIL"), 2, 60, false, true);

    public final boolean advertising;
    public final List<String> channels;
    public final int priority;
    public final Integer retentionMonths;
    public final boolean applyRequired;
    public final boolean legalNotice;

    NotificationType(boolean advertising, List<String> channels, int priority, Integer retentionMonths, boolean applyRequired, boolean legalNotice) {
        this.advertising = advertising;
        this.channels = channels;
        this.priority = priority;
        this.retentionMonths = retentionMonths;
        this.applyRequired = applyRequired;
        this.legalNotice = legalNotice;
    }

    /** 이 채널 다음 대체 채널 (없으면 null). 인증번호 문자는 대체 없음 (SY-49 A) */
    public String nextChannel(String channel) {
        if (this == SYS_VERIFICATION_CODE) return null;
        int i = channels.indexOf(channel);
        return i >= 0 && i + 1 < channels.size() ? channels.get(i + 1) : null;
    }
}
