package com.shop.admin.service;

import com.shop.admin.domain.AccessLogRow;
import com.shop.admin.mapper.AdminMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 관리자 로그인 계열 접속 기록 (SY-9 A, AD-18 A, IM-118 A). 로그인이 거절돼도 기록은 남아야 하므로 따로 커밋한다(REQUIRES_NEW).
 * 로그인 계열 행은 시도한 로그인 ID가 필수다 (CK_SYS_PII_ACCESS_LOG_LOGIN_TYPE).
 */
@Component
public class AccessLogWriter {

    public record Request(String ip, String userAgent) {
        public String ua() {
            return userAgent == null ? null : userAgent.length() > 500 ? userAgent.substring(0, 500) : userAgent;
        }
    }

    private final AdminMapper mapper;

    public AccessLogWriter(AdminMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void write(String typeCd, Long adminUserId, String loginId, Long sessionId, Request req, String failureReasonCd, LocalDateTime at) {
        AccessLogRow r = new AccessLogRow();
        r.accessedAt = at;
        r.adminUserId = adminUserId;
        r.attemptedLoginIdVal = loginId == null || loginId.isBlank() ? "-" : loginId.length() > 100 ? loginId.substring(0, 100) : loginId;
        r.adminSessionId = sessionId;
        r.accessIp = req.ip();
        r.userAgentVal = req.ua();
        r.accessTypeCd = typeCd;
        r.resultCd = failureReasonCd == null ? "SUCCESS" : "FAILURE";
        r.failureReasonCd = failureReasonCd;
        mapper.insertAccessLog(r);
    }
}
