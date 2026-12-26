package com.shop.admin.query;

import com.shop.common.persistence.DbErrors;
import com.shop.admin.domain.AccessLogRow;
import com.shop.admin.service.AccessLogWriter;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * 관리자 조회의 개인정보 접속 기록 (SY-9 A, SY-33 A, 구현 IM-320 A). 목록 1번 = BULK_VIEW 1행(조건·기준 시각·총건수, 정보주체 NONE, IM-318 A),
 * 상세 1번 = VIEW 1행, 가림 해제 1번 = UNMASK 1행(정보주체 = 회원 또는 비회원 주문). 화면 기능 칸은 메뉴 코드(SY-33 A, AD-36 A).
 */
@Component
public class PiiAccessLogger {

    private static final Logger log = LoggerFactory.getLogger(PiiAccessLogger.class);

    /** 정보주체 (유형, 참조 값). 주문은 회원이면 회원 ID, 비회원이면 주문번호 (CK_SYS_PII_ACCESS_LOG_SUBJECT_REF) */
    public record Subject(String typeCd, String refVal) {
        public static final Subject NONE = new Subject("NONE", null);

        public static Subject member(Long memberId) {
            return memberId == null ? NONE : new Subject("MEMBER", String.valueOf(memberId));
        }

        /** 협력사 담당자 연락처 (SY-67 A) */
        public static Subject supplier(long supplierVendorId) {
            return new Subject("SUPPLIER", String.valueOf(supplierVendorId));
        }

        /** 관리자 계정 화면의 대상 관리자 (AD-48 A) */
        public static Subject admin(long adminUserId) {
            return new Subject("ADMIN_SELF", String.valueOf(adminUserId));
        }

        /** 문의: 회원이면 그 회원, 아니면 문의에 적힌 신청인 (고객센터 V181) */
        public static Subject inquiry(Long memberId, long inquiryId) {
            return memberId != null ? member(memberId) : new Subject("INQUIRY_APPLICANT", String.valueOf(inquiryId));
        }

        public static Subject order(Long memberId, String orderNo) {
            return memberId != null ? member(memberId) : orderNo == null ? NONE : new Subject("GUEST_ORDER", orderNo);
        }
    }

    private final AccessLogWriter writer;
    private final Clock clock;

    public PiiAccessLogger(AccessLogWriter writer, Clock clock) {
        this.writer = writer;
        this.clock = clock;
    }

    public void success(HttpServletRequest req, long adminUserId, Long sessionId, String type, String screen, Subject subject, String condition, Integer cnt) {
        write(req, adminUserId, sessionId, type, screen, subject, condition, cnt, null);
    }

    public void denied(HttpServletRequest req, long adminUserId, Long sessionId, String type, String screen) {
        String q = req.getQueryString();
        boolean bulk = type.equals("BULK_VIEW") || type.equals("DOWNLOAD");
        write(req, adminUserId, sessionId, type, screen, Subject.NONE, bulk ? (req.getRequestURI() + (q == null ? "" : "?" + q)) : null,
                bulk ? 0 : null, "NO_PERMISSION");
    }

    /** 개인정보 파일 내려받기: 대상 상세까지 남긴 뒤에만 파일을 준다 (IM-690 A, 1차는 회원만, SY-79 A). 화면 기능은 메뉴 코드 */
    public void download(HttpServletRequest req, long adminUserId, Long sessionId, String screen, String condition, java.util.List<Long> memberIds) {
        AccessLogRow r = row(req, adminUserId, sessionId, "DOWNLOAD", screen, Subject.NONE, condition, memberIds.size(), null);
        save(() -> writer.writeDownload(r, memberIds), adminUserId, "DOWNLOAD", screen);
    }

    private void write(HttpServletRequest req, long adminUserId, Long sessionId, String type, String screen, Subject subject, String condition,
                       Integer cnt, String failure) {
        AccessLogRow r = row(req, adminUserId, sessionId, type, screen, subject, condition, cnt, failure);
        save(() -> writer.writeQuery(r), adminUserId, type, screen);
    }

    private AccessLogRow row(HttpServletRequest req, long adminUserId, Long sessionId, String type, String screen, Subject subject, String condition,
                             Integer cnt, String failure) {
        AccessReason reason = AccessReason.of(req);
        LocalDateTime now = LocalDateTime.now(clock);
        AccessLogRow r = new AccessLogRow();
        r.accessedAt = now;
        r.adminUserId = adminUserId;
        r.adminSessionId = sessionId;
        r.accessIp = req.getRemoteAddr();
        r.userAgentVal = req.getHeader(HttpHeaders.USER_AGENT);
        r.accessTypeCd = type;
        r.screenFunctionCd = screen;
        r.accessReasonCd = reason.code();
        r.accessReasonCn = reason.desc();
        r.subjectTypeCd = subject.typeCd();
        r.subjectRefVal = subject.refVal();
        r.queryConditionCn = condition;   // 목록·다운로드는 조건 원문, 상세·가림 해제는 대상 주문번호 (주문 OC-382 A)
        if (type.equals("BULK_VIEW") || type.equals("DOWNLOAD")) {
            r.queryBaseAt = now;
            r.subjectCnt = cnt;
        }
        r.failureReasonCd = failure;
        return r;
    }

    private static void save(Runnable write, long adminUserId, String type, String screen) {
        try {
            write.run();
        } catch (RuntimeException e) {
            log.error("개인정보 접속 기록 실패 (관리자 {}, {} {})", adminUserId, type, screen, DbErrors.forLog(e));
            throw new BusinessException(ErrorCode.ACCESS_LOG_FAILED, "접속 기록을 남기지 못해 조회하지 않았습니다.");
        }
    }
}
