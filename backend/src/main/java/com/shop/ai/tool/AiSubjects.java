package com.shop.ai.tool;

import com.shop.admin.service.AdminSessionService;
import com.shop.member.service.MemberGuard;

import java.time.Clock;
import java.time.LocalDateTime;

/** 관리자는 로그인 세션, 회원은 로그인 기기로 지금도 유효한지 본다 */
public class AiSubjects implements AiSubjectCheck {

    private final AdminSessionService sessions;
    private final MemberGuard members;
    private final Clock clock;

    public AiSubjects(AdminSessionService sessions, MemberGuard members, Clock clock) {
        this.sessions = sessions;
        this.members = members;
        this.clock = clock;
    }

    @Override
    public boolean alive(AiSubject subject) {
        return switch (subject) {
            case AiSubject.Admin a -> sessions.isAlive(a.adminUserId(), a.adminSessionId());
            case AiSubject.Member m -> members.isAlive(m.memberId(), m.deviceId(), LocalDateTime.now(clock));
        };
    }
}
