package com.shop.admin.service;

import com.shop.admin.domain.ActionLogRow;
import com.shop.common.history.DataChangeLog;
import com.shop.admin.mapper.AdminMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 관리자 작업 로그 1행 (SY-8 A, 구현 IM-215 A). 성공 기록은 업무 트랜잭션에 참여해 변경 로그와 함께 커밋한다. 거절 기록은 따로 커밋한다.
 * 작업 유형 값은 CHECK 없이 공통코드 값 목록이다 (시스템 정의서). 대상이 없는 작업은 대상 테이블·ID 둘 다 NULL (CK_SYS_ADMIN_ACTION_LOG_TARGET).
 */
@Component
public class ActionLogWriter {

    private final AdminMapper mapper;

    public ActionLogWriter(AdminMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void write(long adminUserId, String actionTypeCd, String screenFunctionCd, String requestIp, String referenceJson, LocalDateTime at) {
        ActionLogRow r = new ActionLogRow();
        r.loggedAt = at;
        r.adminUserId = adminUserId;
        r.actionTypeCd = actionTypeCd;
        r.screenFunctionCd = screenFunctionCd;
        r.requestIp = requestIp == null ? "-" : requestIp;
        r.resultCd = "SUCCESS";
        r.referenceJson = referenceJson;
        mapper.insertActionLog(r);
        DataChangeLog.actionWritten(r);
    }

    /** 대상 행이 있는 작업 (예: 주문 보류·해제·배송지 변경, 구현 IM-403 A·IM-405 A). 대상은 테이블 물리명 + 행 ID 값 참조 (SY-1 B) */
    @Transactional(propagation = Propagation.REQUIRED)
    public void write(long adminUserId, String actionTypeCd, String screenFunctionCd, String requestIp, String referenceJson, LocalDateTime at,
                      String targetTableNm, long targetId) {
        ActionLogRow r = new ActionLogRow();
        r.loggedAt = at;
        r.adminUserId = adminUserId;
        r.actionTypeCd = actionTypeCd;
        r.screenFunctionCd = screenFunctionCd;
        r.targetTableNm = targetTableNm;
        r.targetRowId = targetId;
        r.requestIp = requestIp == null ? "-" : requestIp;
        r.resultCd = "SUCCESS";
        r.referenceJson = referenceJson;
        mapper.insertActionLog(r);
        DataChangeLog.actionWritten(r);
    }

    /** 대상 없는 작업 + 사유 상세 (접속 기록 점검 완료 PII_ACCESS_REVIEW, SY-34 A, 구현 IM-529 A). 새 작업 로그 ID를 돌려준다 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long writeWithReason(long adminUserId, String actionTypeCd, String screenFunctionCd, String requestIp, String referenceJson,
                                String reasonDesc, LocalDateTime at) {
        return insertWithReason(adminUserId, actionTypeCd, screenFunctionCd, requestIp, referenceJson, reasonDesc, at, null, null);
    }

    /** 로그가 곧 업무 상태일 때: 작업과 같은 트랜잭션에 넣어, 작업이 되돌려지면 로그도 남지 않게 한다 (유출 통지 "보냄", 구현 IM-899 A) */
    @Transactional(propagation = Propagation.MANDATORY)
    public long writeWithReasonTogether(long adminUserId, String actionTypeCd, String screenFunctionCd, String requestIp, String referenceJson,
                                        String reasonDesc, LocalDateTime at) {
        return insertWithReason(adminUserId, actionTypeCd, screenFunctionCd, requestIp, referenceJson, reasonDesc, at, null, null);
    }

    /** 위와 같고 대상 행을 함께 적는다 (기획전과 공지를 누가 썼나) */
    @Transactional(propagation = Propagation.MANDATORY)
    public long writeWithReasonTogether(long adminUserId, String actionTypeCd, String screenFunctionCd, String requestIp, String referenceJson,
                                        String reasonDesc, LocalDateTime at, String targetTable, long targetRowId) {
        return insertWithReason(adminUserId, actionTypeCd, screenFunctionCd, requestIp, referenceJson, reasonDesc, at, targetTable, targetRowId);
    }

    /** writeWithReasonTogether와 같고 대상 행이 있다 (반품 미도착 확인, STB-103) */
    @Transactional(propagation = Propagation.MANDATORY)
    public void writeOnTogether(long adminUserId, String actionTypeCd, String screenFunctionCd, String requestIp, String referenceJson,
                                String reasonDesc, LocalDateTime at, String targetTableNm, long targetId) {
        ActionLogRow r = new ActionLogRow();
        r.loggedAt = at;
        r.adminUserId = adminUserId;
        r.actionTypeCd = actionTypeCd;
        r.screenFunctionCd = screenFunctionCd;
        r.targetTableNm = targetTableNm;
        r.targetRowId = targetId;
        r.requestIp = requestIp == null ? "-" : requestIp;
        r.resultCd = "SUCCESS";
        r.referenceJson = referenceJson;
        r.actionReasonCn = reasonDesc;
        mapper.insertActionLog(r);
        DataChangeLog.actionWritten(r);
    }

    /** 막힌 일. 업무는 되돌려지므로 따로 커밋한다 (승인한 계좌와 달라 지급을 막음, WC-457 A) */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void writeFailed(long adminUserId, String actionTypeCd, String screenFunctionCd, String referenceJson, LocalDateTime at, String targetTableNm, long targetId) {
        ActionLogRow r = new ActionLogRow();
        r.loggedAt = at;
        r.adminUserId = adminUserId;
        r.actionTypeCd = actionTypeCd;
        r.screenFunctionCd = screenFunctionCd;
        r.targetTableNm = targetTableNm;
        r.targetRowId = targetId;
        r.requestIp = "-";
        r.resultCd = "FAILED";
        r.referenceJson = referenceJson;
        mapper.insertActionLog(r);
        DataChangeLog.actionWritten(r);
    }

    private long insertWithReason(long adminUserId, String actionTypeCd, String screenFunctionCd, String requestIp, String referenceJson,
                                  String reasonDesc, LocalDateTime at, String targetTable, Long targetRowId) {
        ActionLogRow r = new ActionLogRow();
        r.targetTableNm = targetTable;
        r.targetRowId = targetRowId;
        r.loggedAt = at;
        r.adminUserId = adminUserId;
        r.actionTypeCd = actionTypeCd;
        r.screenFunctionCd = screenFunctionCd;
        r.requestIp = requestIp == null ? "-" : requestIp;
        r.resultCd = "SUCCESS";
        r.referenceJson = referenceJson;
        r.actionReasonCn = reasonDesc;
        mapper.insertActionLog(r);
        DataChangeLog.actionWritten(r);
        return r.adminActionLogId;
    }
}
