package com.shop.member.domain;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 동의 항목 묶음 (회원 정책명세 동의 항목 목록, 17-3, C-117 A). 가입·마이페이지·결과 통지가 함께 쓴다. */
public final class ConsentItems {

    /** 필수 동의·고지 확인: 언제나 Y, 철회 대상 아님 (법률 L9-1) */
    public static final Set<String> REQUIRED = Set.of("TERMS_OF_SERVICE", "PRIVACY_NOTICE");

    /** 동의할 때 문서 버전을 남기는 개인정보 동의 5개 (CK_MBR_CONSENT_TERMS_VER, C-117 A) */
    public static final Set<String> VERSIONED_OPTIONAL = Set.of("MARKETING_PRIVACY_COLLECTION", "BODY_INFORMATION", "ADVERTISING_PLATFORM_SHARE",
            "ANALYTICS_OVERSEAS_TRANSFER", "REFUND_ACCOUNT_STORAGE", "PERSONALIZED_EXHIBITION");

    /** 광고 수신 4개 (정보통신망법 50조, 처리 결과 통지 대상). 순서 = 통지 문구 순서 */
    public static final List<String> ADS = List.of("ADVERTISING_SMS", "ADVERTISING_EMAIL", "ADVERTISING_PUSH", "NIGHT_ADVERTISING");

    /** 통지 문구의 항목 이름 (알림 NT-63 A 예시) */
    public static final Map<String, String> AD_LABEL = Map.of("ADVERTISING_SMS", "문자", "ADVERTISING_EMAIL", "이메일",
            "ADVERTISING_PUSH", "앱 푸시", "NIGHT_ADVERTISING", "야간");

    /**
     * 마이페이지에서 바꿀 수 있는 항목 (구현 IM-535 C): 가입 때 받은 선택 동의 8개 + 이용·제공 내역 통지.
     * 환불 계좌 보관은 계좌 등록 때 받는 동의라 넣지 않는다(1차는 가입 때 N). 순서 = 화면 순서
     */
    public static final List<String> EDITABLE = List.of("ADVERTISING_EMAIL", "ADVERTISING_SMS", "ADVERTISING_PUSH", "NIGHT_ADVERTISING",
            "MARKETING_PRIVACY_COLLECTION", "BODY_INFORMATION", "ADVERTISING_PLATFORM_SHARE", "ANALYTICS_OVERSEAS_TRANSFER", "PRIVACY_USAGE_NOTICE", "PERSONALIZED_EXHIBITION");

    /**
     * 지금 새로 받지 않는 항목 (사용자 결정 48번 B): 해외 분석 업체로 보내는 자료가 아직 없다. 가입 요청에 있어도 행을 만들지 않고,
     * 마이페이지에는 이미 동의한 회원에게만 보여 철회할 수 있게 한다. 저장된 동의는 그대로다. 보내기 시작할 때 여기서 뺀다
     */
    public static final Set<String> CLOSED = Set.of("ANALYTICS_OVERSEAS_TRANSFER");

    /**
     * 가입 뒤에 따로 받는 동의: 구매 기록으로 맞춤 기획전 (회원 C-408 A, 2026-12-25 15:13 답). 가입 요청에 있어도 행을 만들지 않는다.
     * 동의 글의 버전(shop.member.terms-versions)이 없으면 켤 수 없고 화면에도 보이지 않는다
     */
    public static final Set<String> AFTER_JOIN = Set.of("PERSONALIZED_EXHIBITION");

    /** 안내·통지 최근 발송 일시를 현재 행에 두는 항목 (CK_MBR_CONSENT_NOTICE_SENT_AT, C-201 A) */
    public static final Set<String> NOTICE_CARRIED = Set.of("PRIVACY_USAGE_NOTICE", "ADVERTISING_SMS", "ADVERTISING_EMAIL", "ADVERTISING_PUSH",
            "NIGHT_ADVERTISING");

    private ConsentItems() {
    }
}
