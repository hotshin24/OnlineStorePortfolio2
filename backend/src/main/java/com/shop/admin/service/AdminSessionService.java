package com.shop.admin.service;

import com.shop.admin.AdminPolicy;
import com.shop.admin.domain.AdminSessionRow;
import com.shop.admin.mapper.AdminMapper;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminPrincipal.Stage;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.Hasher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * 요청마다 세션 확인 (AD-15 A, IM-115 A): 종료되지 않았는지, 마지막 활동 + 비활동 한도와 절대 만료가 지나지 않았는지, 계정이 사용·대기인지.
 * 만료를 발견하면 그때 종료 사유를 채운다. 마지막 활동은 1분에 한 번만 고친다.
 */
@Service
public class AdminSessionService {

    private final AdminMapper mapper;
    private final AdminPolicy props;
    private final Clock clock;

    public AdminSessionService(AdminMapper mapper, AdminPolicy props, Clock clock) {
        this.mapper = mapper;
        this.props = props;
        this.clock = clock;
    }

    /** 유효한 세션이면 주체, 아니면 null */
    @Transactional
    public AdminPrincipal authenticate(String token) {
        if (token == null || token.isBlank()) return null;
        AdminSessionRow s = mapper.findSessionByHash(Hasher.sha256(token));
        if (s == null || s.endedAt != null) return null;
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        String end = !s.absoluteExpiresAt.isAfter(now) ? "ABSOLUTE_EXPIRED"
                : !s.lastActivityAt.plus(props.sessionIdleTimeout()).isAfter(now) ? "IDLE_EXPIRED"
                : !AdminAuthService.LOGIN_ALLOWED.contains(s.adminUserStatusCd) ? "ACCOUNT_DEACTIVATED" : null;
        if (end != null) {
            AdminSessionRow e = new AdminSessionRow();
            e.adminSessionId = s.adminSessionId;
            e.endedAt = now;
            e.sessionEndReasonCd = end;
            mapper.endSession(e);
            return null;
        }
        if (!s.lastActivityAt.plusMinutes(1).isAfter(now)) {
            try (ActorContext.Scope ignored = ActorContext.open(Actor.admin(s.adminUserId))) {
                AdminSessionRow t = new AdminSessionRow();
                t.adminSessionId = s.adminSessionId;
                t.lastActivityAt = now;
                mapper.touchSession(t);
            }
        }
        Stage stage = s.secondFactorVerifiedAt == null ? Stage.MFA_PENDING
                : AdminAuthService.passwordChangeRequired(s.adminUserStatusCd, s.passwordChangedAt, now, props) ? Stage.PASSWORD_CHANGE : Stage.ACTIVE;
        return new AdminPrincipal(s.adminUserId, s.adminSessionId, s.loginId, stage);
    }

    /** 이 관리자의 이 세션이 지금도 쓸 수 있는가. 읽기만 한다: 세션을 끝내지도 활동 시각을 늘리지도 않는다 (AI 도구 관문, AI-76 A) */
    @Transactional(readOnly = true)
    public boolean isAlive(long adminUserId, long adminSessionId) {
        AdminSessionRow s = mapper.findSession(adminSessionId);
        LocalDateTime now = LocalDateTime.now(clock);
        return s != null && s.adminUserId == adminUserId && s.endedAt == null && s.absoluteExpiresAt.isAfter(now)
                && s.lastActivityAt.plus(props.sessionIdleTimeout()).isAfter(now) && s.secondFactorVerifiedAt != null
                && "ACTIVE".equals(s.adminUserStatusCd)
                && !AdminAuthService.passwordChangeRequired(s.adminUserStatusCd, s.passwordChangedAt, now, props);
    }
}
