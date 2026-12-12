package com.shop.notification.domain;

/** 수신처 암호문 (회원 상세·관리자 계정의 휴대폰·이메일, NT-13 A). 발송 배치가 업체 호출 직전에만 복호화한다 */
public class RecipientContact {
    public byte[] mobilePhoneNumberEnc;
    public byte[] emailEnc;
}
