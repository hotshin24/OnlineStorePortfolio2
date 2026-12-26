package com.shop.notification.domain;

/** 알림 수신 대상 (NT-13 A, NT-17 A): 유형에 맞는 ID 하나만 채운다 (CK_SYS_NOTIFICATION_SEND_RECIPIENT) */
public record Recipient(String typeCd, long id) {
    public static Recipient member(long memberId) { return new Recipient("MEMBER", memberId); }
    public static Recipient admin(long adminUserId) { return new Recipient("ADMIN", adminUserId); }
    /** 비회원 문의자: 회원·주문·관리자 칸은 비우고 업무 참조(문의나 인증번호)로 연락처를 찾는다 (고객센터 CL-221 A) */
    public static Recipient guestInquirer() { return new Recipient("GUEST_INQUIRER", 0); }
    public static Recipient guestOrderer(long orderId) { return new Recipient("GUEST_ORDERER", orderId); }
}
