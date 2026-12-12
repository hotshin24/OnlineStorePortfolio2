package com.shop.notification.domain;

/** 알림 수신 대상 (NT-13 A, NT-17 A): 유형에 맞는 ID 하나만 채운다 (CK_SYS_NOTIFICATION_SEND_RECIPIENT) */
public record Recipient(String typeCd, long id) {
    public static Recipient member(long memberId) { return new Recipient("MEMBER", memberId); }
    public static Recipient admin(long adminUserId) { return new Recipient("ADMIN", adminUserId); }
    public static Recipient guestOrderer(long orderId) { return new Recipient("GUEST_ORDERER", orderId); }
}
