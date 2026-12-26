package com.shop.member.service;

import com.shop.common.security.MemberAccessGuard;
import com.shop.common.web.ErrorCode;
import com.shop.member.domain.AccountRows.GuardState;
import com.shop.member.mapper.MemberAccountMapper;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 회원 토큰 요청마다 회원 상태를 읽어 막는다 (구현 IM-240 A, 정책명세 탈퇴 신청과 유예 1·2항, C-184).
 * 탈퇴 유예면 허용 목록(내 정보 조회, 탈퇴 상태 조회, 철회)만 통과, 나머지는 403 MEMBER_WITHDRAWAL_PENDING.
 * 로그아웃은 토큰 없이 쓰는 경로(/api/members/token/**)라 이 필터를 거치지 않는다.
 * 정상·탈퇴 유예가 아닌 회원(탈퇴 확정 뒤 남은 15분 토큰 등)은 403 MEMBER_NOT_ACTIVE.
 * 관리자가 모두 로그아웃시킨 기기는 남은 15분 토큰도 바로 401 (구현 IM-885 B). 그 기기에서 다시 로그인하면 새 토큰이 생겨 풀린다.
 * 휴대폰 재할당으로 본인인증 재요구(C-15) 회원은 본인 정보 갱신 경로만 통과, 나머지는 403 IDENTITY_REVERIFICATION_REQUIRED (구현 IM-379 B).
 */
@Component
public class MemberGuard implements MemberAccessGuard {

    static final Set<String> PENDING_ALLOWED = Set.of("GET /api/members/me", "GET /api/members/me/withdrawal",
            "POST /api/members/me/withdrawal/revoke", "POST /api/privacy-requests");   // 개인정보와 권리 요청은 언제나 받는다 (고객센터 CL-222 A)

    private final MemberAccountMapper mapper;

    public MemberGuard(MemberAccountMapper mapper) {
        this.mapper = mapper;
    }

    /** 본인인증 재요구 회원이 쓸 수 있는 경로 (C-15, 구현 IM-379 B): 내 정보, 본인 정보 갱신, 본인인증 시작·완료. 로그아웃은 이 필터 밖 */
    static final Set<String> REVERIFY_ALLOWED = Set.of("GET /api/members/me", "POST /api/members/me/identity-update",
            "POST /api/members/identity-verifications", "POST /api/privacy-requests");

    @Override
    public Denial check(long memberId, Long deviceId, String session, String method, String path) {
        GuardState g = mapper.findGuardState(memberId, deviceId, session);
        if (g != null && "Y".equals(g.loggedOutYn)) return new Denial(ErrorCode.UNAUTHORIZED, "로그아웃된 기기입니다. 다시 로그인하세요.");
        String status = g == null ? null : g.memberStatusCd;
        String p = path.endsWith("/") && path.length() > 1 ? path.substring(0, path.length() - 1) : path;
        if ("ACTIVE".equals(status)) {
            if (!"Y".equals(g.identityReverificationRequiredYn) || REVERIFY_ALLOWED.contains(method + " " + p)
                    || ("POST".equals(method) && p.startsWith("/api/members/identity-verifications/") && p.endsWith("/complete"))) return null;
            return new Denial(ErrorCode.IDENTITY_REVERIFICATION_REQUIRED, "휴대폰 본인인증이 필요합니다.");
        }
        if ("WITHDRAWAL_PENDING".equals(status)) {
            return PENDING_ALLOWED.contains(method + " " + p) ? null
                    : new Denial(ErrorCode.MEMBER_WITHDRAWAL_PENDING, "탈퇴 유예 중에는 탈퇴 철회만 할 수 있습니다.");
        }
        return new Denial(ErrorCode.MEMBER_NOT_ACTIVE, "이용할 수 없는 회원 상태입니다: " + status);
    }

    /** 이 회원이 이 기기에서 지금도 로그인해 있는가. 로그아웃하면 남은 15분 토큰과 상관없이 거짓 (AI 도구 관문, AI-76 A) */
    public boolean isAlive(long memberId, long deviceId, java.time.LocalDateTime now) {
        return mapper.countAliveOnDevice(memberId, deviceId, now) == 1;
    }
}
