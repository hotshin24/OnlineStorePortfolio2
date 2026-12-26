package com.shop.common.security;

/**
 * 회원 토큰으로 들어온 요청마다 회원 상태로 막을지 정한다 (구현 IM-240 A). 회원 모듈이 구현한다.
 * 토큰은 15분 동안 살아 있으므로, 탈퇴 유예·확정 뒤 남은 토큰으로 다른 기능을 쓰지 못하게 요청마다 DB 상태를 읽는다.
 */
public interface MemberAccessGuard {

    /**
     * @param deviceId 토큰의 기기 행 ID (없으면 null)
     * @param session  토큰을 만든 로그인 (없으면 null)
     * @return 막으면 거절 이유, 통과면 null
     */
    Denial check(long memberId, Long deviceId, String session, String method, String path);

    record Denial(com.shop.common.web.ErrorCode code, String detail) {}
}
