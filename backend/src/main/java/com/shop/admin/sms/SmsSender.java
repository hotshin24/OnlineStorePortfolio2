package com.shop.admin.sms;

/**
 * 인증번호 문자 발송 어댑터 (구현 결정 IM-117 A). 알림 도메인(발송 행 SYS_NOTIFICATION_SEND)을 구현하기 전이라 업체를 직접 부르는 자리만 둔다.
 * 시스템 설계(SY-47 A)대로 인증번호 문자는 대기열 없이 요청 안에서 바로 보내고, 번호 원문은 메모리에만 둔다.
 */
public interface SmsSender {

    /** @param phone 정규화한 휴대폰 번호(숫자만) */
    void sendVerificationCode(String phone, String code);

    /** 계정 발급·비밀번호 재설정 임시 비밀번호 (IM-205 A). 원문은 메모리에만 두고 저장하지 않는다 */
    void sendTemporaryPassword(String phone, String password);
}
