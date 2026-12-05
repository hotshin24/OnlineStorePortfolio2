package com.shop.common.actor;

import java.util.Objects;

/**
 * 행위자 (공통 결정 8번): 유형 + 식별자(VARCHAR(100)).
 * 식별자 기록 방식: 회원은 MEMBER_ID, 관리자는 실제 작업한 ADMIN_USER_ID(대리 작업 포함), 외부 연동은 업체 코드,
 * 비회원은 비회원 주문번호, 배치는 작업 코드(배치 BT-22 A), 시스템은 처리 이름.
 */
public record Actor(ActorType type, String id) {

    public static final Actor SYSTEM = new Actor(ActorType.SYSTEM, "app");

    public Actor {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(id, "id");
        if (id.isBlank() || id.length() > 100) throw new IllegalArgumentException("행위자 식별자는 1~100자: " + id);
    }

    public static Actor member(long memberId) { return new Actor(ActorType.MEMBER, Long.toString(memberId)); }
    public static Actor admin(long adminUserId) { return new Actor(ActorType.ADMIN, Long.toString(adminUserId)); }
    public static Actor batch(String jobCode) { return new Actor(ActorType.BATCH, jobCode); }
    public static Actor external(String vendorCode) { return new Actor(ActorType.EXTERNAL, vendorCode); }
    public static Actor guest(String orderNo) { return new Actor(ActorType.GUEST, orderNo); }
}
