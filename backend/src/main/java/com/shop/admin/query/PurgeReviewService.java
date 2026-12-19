package com.shop.admin.query;

import com.shop.admin.service.ActionLogWriter;
import com.shop.batch.BatchPolicy;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 개인정보 파기 결과 확인 (배치 BT-31 A, 시스템 SY-42 A, 표준 개인정보 보호지침 10조 4항).
 * 보호책임자가 기간을 골라 파기 작업마다 실행·성공·실패·처리 건수를 보고, 확인을 마치면 관리자 작업 로그 PII_PURGE_REVIEW 1행(대상 NULL, 참고 JSON).
 * 권한은 접속 기록 점검과 같다: 조회 (SYS_PII_ACCESS_LOG, READ), 완료 WRITE. 실행 이력에는 개인정보가 없어 접속 기록을 남기지 않는다.
 * 기간을 주지 않으면 지난 달. 주기는 정책값 BATCH_POLICY.PII_PURGE_REVIEW_CYCLE (개월).
 */
@Service
public class PurgeReviewService {

    public record Summary(LocalDate from, LocalDate to, List<Map<String, Object>> jobs, long runCnt, long failedCnt, long notRunJobCnt,
                          Map<String, Object> lastReview, LocalDate nextReviewDueDt, int reviewCycleMonths) {}

    public record Completed(long adminActionLogId, LocalDateTime completedAt, Summary summary, LocalDate nextReviewDueDt) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX_DAYS = 366;

    private final AdminAuditMapper mapper;
    private final BatchPolicy policy;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public PurgeReviewService(AdminAuditMapper mapper, BatchPolicy policy, ActionLogWriter actionLog, Clock clock) {
        this.mapper = mapper;
        this.policy = policy;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Summary summary(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(clock);
        if (from == null && to == null) {
            from = today.withDayOfMonth(1).minusMonths(1);
            to = today.withDayOfMonth(1).minusDays(1);
        }
        if (from == null || to == null) throw new BusinessException(ErrorCode.AUDIT_PERIOD_INVALID, "기간(from, to)을 둘 다 주거나 둘 다 비워 주세요.");
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_DAYS)
            throw new BusinessException(ErrorCode.AUDIT_PERIOD_INVALID, "기간은 시작 ≤ 끝, 최대 " + MAX_DAYS + "일입니다.");
        List<Map<String, Object>> jobs = mapper.purgeRunSummary(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
        long runs = 0, failed = 0, notRun = 0;
        for (Map<String, Object> j : jobs) {
            long r = ((Number) j.get("runCnt")).longValue();
            runs += r;
            failed += ((Number) j.get("failedCnt")).longValue();
            if (r == 0) notRun++;
        }
        int cycle = policy.piiPurgeReviewCycleMonths();
        Map<String, Object> last = mapper.findLastPurgeReview(LocalDateTime.now(clock).minusYears(3));
        LocalDate due = last == null ? today : toDate(last.get("loggedAt")).plusMonths(cycle);
        return new Summary(from, to, jobs, runs, failed, notRun, last, due, cycle);
    }

    @Transactional
    public Completed complete(long adminUserId, LocalDate from, LocalDate to, String actionCn, String ip) {
        String act = actionCn == null || actionCn.isBlank() ? null : actionCn.strip();
        if (act == null || act.length() > 500) throw new BusinessException(ErrorCode.AUDIT_INPUT_INVALID, "조치 내용은 1~500자입니다.");
        Summary s = summary(from, to);
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("periodFrom", s.from().toString());
        ref.put("periodTo", s.to().toString());
        ref.put("runCnt", s.runCnt());
        ref.put("failedCnt", s.failedCnt());
        ref.put("notRunJobCnt", s.notRunJobCnt());
        ref.put("jobs", s.jobs());
        ref.put("actionCn", act);
        LocalDateTime now = LocalDateTime.now(clock);
        String text = "파기 결과 확인 " + s.from() + "~" + s.to() + ": 작업 " + s.jobs().size() + "개, 실행 " + s.runCnt() + "번, 실패 " + s.failedCnt()
                + "번, 실행 없는 작업 " + s.notRunJobCnt() + "개";
        long id = actionLog.writeWithReason(adminUserId, "PII_PURGE_REVIEW", "SYS_PII_ACCESS_LOG", ip, JSON.writeValueAsString(ref), text, now);
        return new Completed(id, now, s, now.toLocalDate().plusMonths(s.reviewCycleMonths()));
    }

    private static LocalDate toDate(Object v) {
        return v instanceof LocalDateTime t ? t.toLocalDate() : v instanceof java.sql.Timestamp ts ? ts.toLocalDateTime().toLocalDate() : LocalDate.parse(v.toString().substring(0, 10));
    }
}
