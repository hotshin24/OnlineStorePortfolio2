package com.shop.admin.service;

import com.shop.admin.domain.AccessLogRow;
import com.shop.admin.mapper.AdminMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 관리자 로그인 계열 접속 기록 (SY-9 A, AD-18 A, IM-118 A). 로그인이 거절돼도 기록은 남는다.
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

    /**
     * 로그인 트랜잭션에 함께 커밋한다 (STB-113). 로그인은 거절(BusinessException)이어도 커밋하므로 기록이 남는다.
     * 따로 커밋하면 로그인 하나가 연결 두 개를 써서, 함께 들어온 로그인끼리 서로의 연결을 기다렸다.
     */
    @Transactional
    public void write(String typeCd, Long adminUserId, String loginId, Long sessionId, Request req, String failureReasonCd, LocalDateTime at) {
        AccessLogRow r = new AccessLogRow();
        r.accessedAt = at;
        r.adminUserId = adminUserId;
        r.attemptedLoginIdVal = loginId == null || loginId.isBlank() ? "-" : loginId.length() > 100 ? loginId.substring(0, 100) : loginId;
        r.adminSessionId = sessionId;
        r.accessIp = req.ip();
        r.userAgentVal = req.ua();
        r.accessTypeCd = typeCd;
        r.resultCd = failureReasonCd == null ? "SUCCESS" : "FAILED";
        r.failureReasonCd = failureReasonCd;
        mapper.insertAccessLog(r);
    }

    /**
     * 주문·회원·출고 조회와 가림 해제 1번 = 1행 (IM-320 A). 응답을 만든 뒤 따로 커밋하고, 기록을 못 남기면 조회를 실패(500)로 돌려
     * 기록 없는 열람을 막는다. 권한·담당 범위 거부도 실패 행(NO_PERMISSION)으로 남긴다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void writeQuery(AccessLogRow r) {
        r.userAgentVal = r.userAgentVal == null ? null : r.userAgentVal.length() > 500 ? r.userAgentVal.substring(0, 500) : r.userAgentVal;
        if (r.queryConditionCn != null && r.queryConditionCn.length() > 2000) r.queryConditionCn = r.queryConditionCn.substring(0, 2000);
        r.resultCd = r.failureReasonCd == null ? "SUCCESS" : "FAILED";
        mapper.insertQueryAccessLog(r);
    }

    static final int SUBJECT_CHUNK = 1000;

    /** 다운로드 1번 = 접속 기록 1행 + 대상 회원마다 상세 1행, 한 트랜잭션 (SY-10 A, IM-690 A). 파일을 주기 전에 커밋한다 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void writeDownload(AccessLogRow r, java.util.List<Long> memberIds) {
        r.subjectCnt = memberIds.size();
        writeQuery(r);
        for (int i = 0; i < memberIds.size(); i += SUBJECT_CHUNK)
            mapper.insertAccessSubjects(r, memberIds.subList(i, Math.min(i + SUBJECT_CHUNK, memberIds.size())));
    }
}
