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
    PAY_POINT_EXPIRY_NOTICE(false, List.of("ALIMTALK", "LMS"), 4, null, false, false),   // 적립금이 사라지기 30일 전과 7일 전 (결제 PYC-250 B)
    DLV_SHIPPED(false, List.of("ALIMTALK", "LMS"), 5, null, false, false),
    DLV_DISPATCH_VOIDED(false, List.of("ALIMTALK", "LMS"), 5, null, false, false),   // 알림 NT-65 A, 구현 IM-824 B
    DLV_OUT_FOR_DELIVERY(false, List.of("ALIMTALK", "LMS"), 5, null, false, false),
    DLV_DELIVERED(false, List.of("ALIMTALK", "LMS"), 5, null, false, false),
    DLV_DELAYED(false, List.of("ALIMTALK", "LMS"), 4, null, true, false),   // 결과 반영: 출고 요청 지연 안내 일시 (배송 DC-232 B, 알림 NT-68)
    PAY_ABNORMAL_APPROVAL_CANCELED(false, List.of("ALIMTALK", "LMS"), 3, null, false, false),
    PAY_REFUND_COMPLETED(false, List.of("ALIMTALK", "LMS"), 3, null, false, false),   // 알림 NT-60 A, 구현 IM-407 A
    CLM_REASON_CHANGED(false, List.of("ALIMTALK", "LMS"), 4, null, false, false),   // 관리자가 반품 사유를 바꿔 확정함 (클레임 대기-53 A, NS-126 A)
    CLM_PICKUP_EXPIRY_NOTICE(false, List.of("ALIMTALK", "LMS"), 4, null, false, false),   // 회수 기한 3일 전 (CL-216 A, DC-279 A)
    CLM_REJECTED(false, List.of("ALIMTALK", "LMS"), 4, null, false, false),   // 오지 않은 상품의 반품을 거절함. 까닭과 이의를 내는 방법 (CL-220 A)
    CLM_WITHDRAWN(false, List.of("ALIMTALK", "LMS"), 4, null, false, false),   // 회수 기한이 지나 신청이 끝남 (CL-216 A)
    PAY_REFUND_ACCOUNT_REQUEST(false, List.of("ALIMTALK", "LMS", "EMAIL"), 3, null, false, false),
    ORD_RESALE_HOLD_ALERT(false, List.of("EMAIL", "SMS"), 3, null, false, false),   // 알림 NT-69, 구현 IM-853 C
    ORD_SUPPLY_DEADLINE_ALERT(false, List.of("EMAIL", "SMS"), 3, null, false, false),   // 알림 NT-64 A, 구현 IM-603 A
    DLV_ACCIDENT_DEADLINE_ALERT(false, List.of("EMAIL"), 3, null, false, false),   // 알림 NT-49 A
    PAY_MONITOR_ALERT(false, List.of("EMAIL", "SMS"), 3, null, false, false),
    SYS_BATCH_MONITOR_ALERT(false, List.of("EMAIL", "SMS"), 3, null, false, false),
    SYS_NOTIFICATION_FINAL_FAILURE_ALERT(false, List.of("EMAIL", "SMS"), 3, null, false, false),
    SYS_VERIFICATION_CODE(false, List.of("SMS", "EMAIL"), 1, null, false, false),
    CLM_INQUIRY_ANSWERED(false, List.of("ALIMTALK", "LMS"), 3, null, false, false),   // 문의 답변 (고객센터 CL-65 A). 내용은 넣지 않는다
    CLM_PRIVACY_REQUEST_RESULT(false, List.of("ALIMTALK", "LMS"), 3, null, true, true),   // 개인정보 요구의 결과와 연기 (고객센터 CL-86 A, CL-222 A). 결과 반영: 통지한 때
    CLM_RIGHTS_ACTION_NOTICE(false, List.of("LMS"), 3, null, true, true),   // 권리침해 신청인에게 (CL-83 A, 알림 NT-46 A: 고른 수단 하나)
    CLM_INQUIRY_DEADLINE_ALERT(false, List.of("EMAIL"), 5, null, false, false),   // 관리자: 답변 목표 임박과 경과
    PRM_REVIEW_OBJECTION_RESULT(false, List.of("ALIMTALK", "LMS"), 5, null, false, false),   // 이의 결과 (리뷰 PM-126 A)
    PRM_REVIEW_RIGHTS_ACTION(false, List.of("ALIMTALK", "LMS"), 3, null, true, true),   // 권리침해 임시조치 통지. 결과 반영: 작성자 통지 일시 (PM-416 A)
    PRM_REVIEW_TEMP_MEASURE_EXPIRING(false, List.of("EMAIL"), 3, null, false, false),   // 관리자: 임시조치 기한 (확정표 8-5)
    MBR_PASSWORD_RESET_LINK(false, List.of("EMAIL"), 1, null, false, false),   // 알림 NT-57 A, 구현 IM-373 B
    MBR_AD_CONSENT_RESULT(false, List.of("ALIMTALK", "LMS", "EMAIL"), 4, 60, true, true),
    // 상품 알림 (3차, 회원 C-402 A). 앱 푸시가 없어 알림톡만, 대체 문자 템플릿도 아직 없다. 보내기는 shop.member.product-alert.send-enabled로 켠다
    MBR_RESTOCK(false, List.of("ALIMTALK"), 6, null, true, false),
    MBR_EMPLOYEE_REVERIFICATION_DUE(false, List.of("ALIMTALK", "LMS"), 4, null, false, false),   // 임직원 재인증 안내, 자격 종료 안내 (C-334 A)
    MBR_EMPLOYEE_ELIGIBILITY_ENDED(false, List.of("ALIMTALK", "LMS"), 4, null, false, false),
    MBR_WISH_PRICE_DROP(true, List.of("EMAIL"), 7, null, true, false),   // 찜 가격 인하 (C-406 조건부 A). 광고. 스위치가 N이면 만들지 않는다
    MBR_LAUNCH(false, List.of("ALIMTALK"), 6, null, true, false),
    SYS_PII_BREACH_NOTICE(false, List.of("ALIMTALK", "LMS", "EMAIL"), 2, 60, false, true),   // 유출 확정 통지 (개인정보 보호법 34조 1항)
    SYS_PII_BREACH_SUSPECTED(false, List.of("ALIMTALK", "LMS", "EMAIL"), 2, 60, false, true),   // 유출 의심 통지 (법 34조 2항, 시행령 39조의2, STB-99)
    SYS_PII_BREACH_ADDITIONAL(false, List.of("ALIMTALK", "LMS", "EMAIL"), 2, 60, false, true),   // 추가 통지 (시행령 39조 2항, STB-99)
    SYS_PII_BREACH_NOT_LEAKED(false, List.of("ALIMTALK", "LMS", "EMAIL"), 2, 60, false, true);   // 유출 아님 통지 (시행령 39조의3 3항, STB-99)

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

    /**
     * 대기열 없이 요청이 바로 업체를 부르는 종류: 인증번호 문자(SY-47 A)와 비밀번호 재설정 링크(NT-57 A). 원문(번호·토큰)이 그 요청의
     * 메모리에만 있어 발송 배치가 보내지 않고, 대체·재시도도 없다.
     */
    public boolean direct() {
        return this == SYS_VERIFICATION_CODE || this == MBR_PASSWORD_RESET_LINK;
    }

    /** 발송 행의 종류 코드로 판단 (앱 상수에 없는 2차 종류 행도 있어 valueOf를 쓰지 않는다) */
    public static boolean isDirect(String typeCd) {
        return SYS_VERIFICATION_CODE.name().equals(typeCd) || MBR_PASSWORD_RESET_LINK.name().equals(typeCd);
    }

    /** 이 채널 다음 대체 채널 (없으면 null). 바로 보내는 종류는 대체 없음 (SY-49 A, NT-57 A) */
    public String nextChannel(String channel) {
        if (direct()) return null;
        int i = channels.indexOf(channel);
        return i >= 0 && i + 1 < channels.size() ? channels.get(i + 1) : null;
    }
}
