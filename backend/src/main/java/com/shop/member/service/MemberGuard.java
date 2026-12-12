package com.shop.member.service;

import com.shop.common.security.MemberAccessGuard;
import com.shop.common.web.ErrorCode;
import com.shop.member.mapper.MemberAccountMapper;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 회원 토큰 요청마다 회원 상태를 읽어 막는다 (구현 IM-240 A, 정책명세 탈퇴 신청과 유예 1·2항, C-184).
 * 탈퇴 유예면 허용 목록(내 정보 조회, 탈퇴 상태 조회, 철회)만 통과, 나머지는 403 MEMBER_WITHDRAWAL_PENDING.
 * 로그아웃은 토큰 없이 쓰는 경로(/api/members/token/**)라 이 필터를 거치지 않는다.
 * 정상·탈퇴 유예가 아닌 회원(탈퇴 확정 뒤 남은 15분 토큰 등)은 403 MEMBER_NOT_ACTIVE.
 */
@Component
public class MemberGuard implements MemberAccessGuard {

    static final Set<String> PENDING_ALLOWED = Set.of("GET /api/members/me", "GET /api/members/me/withdrawal",
            "POST /api/members/me/withdrawal/revoke");

    private final MemberAccountMapper mapper;

    public MemberGuard(MemberAccountMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Denial check(long memberId, String method, String path) {
        String status = mapper.findStatus(memberId);
        if ("ACTIVE".equals(status)) return null;
        if ("WITHDRAWAL_PENDING".equals(status)) {
            String p = path.endsWith("/") && path.length() > 1 ? path.substring(0, path.length() - 1) : path;
            return PENDING_ALLOWED.contains(method + " " + p) ? null
                    : new Denial(ErrorCode.MEMBER_WITHDRAWAL_PENDING, "탈퇴 유예 중에는 탈퇴 철회만 할 수 있습니다.");
        }
        return new Denial(ErrorCode.MEMBER_NOT_ACTIVE, "이용할 수 없는 회원 상태입니다: " + status);
    }
}
