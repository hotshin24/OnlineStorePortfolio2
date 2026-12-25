package com.shop.batch.admin;

import com.shop.common.persistence.DbErrors;
import com.shop.batch.BatchJobs;
import com.shop.batch.BatchLaunch;
import com.shop.batch.BatchMapper;
import com.shop.batch.BatchMonitorService;
import com.shop.batch.BatchPolicy;
import com.shop.batch.BatchRunner;
import com.shop.batch.admin.BatchViews.Accepted;
import com.shop.batch.admin.BatchViews.JobView;
import com.shop.batch.admin.BatchViews.RunPage;
import com.shop.batch.admin.BatchViews.RunView;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 배치 운영 API (배치 BT-57 A, 구현 IM-429 A~IM-436 A): 작업 목록·상세, 실행 이력 목록·상세, 수동 실행, 재실행.
 * <ul>
 *   <li>수동 실행·재실행은 이 요청에서 검사만 하고 202로 응답한다. 실행은 전용 스레드 하나가 차례로 한다 (IM-430 A).
 *       앱 배치는 등록부의 같은 본문을 실행 계기와 함께, DB 이벤트 작업은 프로시저를 계기·관리자·기준 일자·원래 실행 인자로 부른다 (IM-431 A, IM-433 A).</li>
 *   <li>코드가 없는 작업은 409. 사용 중지·실행 중이면 409 (BT-57 A).</li>
 *   <li>기준 일자: 날짜 집계 작업(통계 2개)은 어제 이하(기본 어제), 하루 한 번 작업은 오늘만, 그 밖은 없음.
 *       하루 한 번 작업이 같은 기준 일자에 실행됐으면 수동 실행 409, 재실행만 (BT-14 A, IM-432 A).</li>
 *   <li>재실행은 끝난 실행(성공·일부 실패·실패·중단)의 마지막 시도만. 기준 일자는 원래 실행에서 복사, 차수 = 원래 + 1 (BT-13 A, BT-15 A, IM-434 A).</li>
 * </ul>
 * 이 요청의 검사를 지나도 실행 스레드에서 다시 본다(작업 행 잠금 뒤 같은 기준 일자·이미 재실행됨이면 건너뜀 행, 프로시저는 GET_LOCK·UK).
 */
@Service
public class BatchAdminService {

    private static final Logger log = LoggerFactory.getLogger(BatchAdminService.class);
    /** DB 이벤트 작업 → 프로시저 (V14~V17, IM-433 A). 여기 없는 DB 작업은 코드가 없다 */
    static final Map<String, String> PROCEDURES = Map.ofEntries(
            Map.entry("PARTITION_MAINTENANCE", "PARTITION_MAINTENANCE_RUN"),
            Map.entry("ORD_CART_PURGE", "ORD_CART_PURGE_RUN"),
            Map.entry("INV_SNAPSHOT", "INV_SNAPSHOT_RUN"),
            Map.entry("MBR_PII_PURGE", "MBR_PII_PURGE_RUN"),
            Map.entry("SYS_ADMIN_RETENTION_PURGE", "SYS_ADMIN_RETENTION_PURGE_RUN"),
            Map.entry("SYS_ADMIN_RETIRED_PII_PURGE", "SYS_ADMIN_RETIRED_PII_PURGE_RUN"),
            Map.entry("SYS_AI_RETENTION_PURGE", "SYS_AI_RETENTION_PURGE_RUN"),
            Map.entry("SYS_NOTIFICATION_PURGE", "SYS_NOTIFICATION_PURGE_RUN"),
            Map.entry("SYS_RETENTION_PURGE", "SYS_RETENTION_PURGE_RUN"),
            Map.entry("SYS_STAT_DAILY_AGGREGATE", "SYS_STAT_DAILY_AGGREGATE_RUN"),
            Map.entry("PRD_SALES_AGGREGATE", "PRD_SALES_AGGREGATE_RUN"),
            Map.entry("DLV_NON_ORDER_PURGE", "DLV_NON_ORDER_PURGE_RUN"),
            Map.entry("ORD_EXPIRED_ORDER_PURGE", "ORD_EXPIRED_ORDER_PURGE_RUN"),
            Map.entry("ORD_PII_PURGE", "ORD_PII_PURGE_RUN"),   // 주문 정리 2개는 구현 IM-454 A·IM-458 A·IM-459 A, V17
            Map.entry("ORD_REQUEST_IP_PURGE", "ORD_REQUEST_IP_PURGE_RUN"),   // 아래 6개는 구현 IM-607 A·IM-608 A, V26
            Map.entry("PAY_WEBHOOK_INBOX_PURGE", "PAY_WEBHOOK_INBOX_PURGE_RUN"),
            Map.entry("DLV_CANCELED_REQUEST_PURGE", "DLV_CANCELED_REQUEST_PURGE_RUN"),
            Map.entry("INV_COMMITMENT_PURGE", "INV_COMMITMENT_PURGE_RUN"),
            Map.entry("INV_RETENTION_PURGE", "INV_RETENTION_PURGE_RUN"),   // 배치 BT-76 A
            Map.entry("MBR_RETENTION_PURGE", "MBR_RETENTION_PURGE_RUN"),   // 회원 C-305 C, 배치 BT-78 A
            Map.entry("PRM_BUDGET_AGGREGATE", "PRM_BUDGET_AGGREGATE_RUN"),   // 할인 실적 PM-175 A, V212
            Map.entry("PRM_REVIEW_AGGREGATE", "PRM_REVIEW_AGGREGATE_RUN"),   // 리뷰 PM-131 A, V94
            Map.entry("BATCH_RUN_PURGE", "BATCH_RUN_PURGE_RUN"),
            Map.entry("ORD_TEN_YEAR_PURGE", "ORD_TEN_YEAR_PURGE_RUN"));
    /** 기준 일자를 골라 그날을 다시 집계하는 작업 (IM-432 A ②) */
    static final Set<String> DATE_JOBS = Set.of("SYS_STAT_DAILY_AGGREGATE", "PRD_SALES_AGGREGATE");
    private static final Set<String> RERUNNABLE = Set.of("SUCCEEDED", "PARTIALLY_FAILED", "FAILED", "ABORTED");
    /** 화면에서 멈출 수 없는 작업: 멈추면 다른 작업이 죽어도 알림이 오지 않는다 (IM-654 A) */
    static final String MONITOR = BatchMonitorService.JOB;
    private static final int STOP_REASON_MAX = 500;
    private static final int LIMIT_MAX_MINUTES = 1_440;
    private static final int RECENT_RUNS = 20;
    private static final int DEFAULT_DAYS = 7;
    private static final int MAX_DAYS = 92;
    private static final int PAGE_DEFAULT = 50;
    private static final int PAGE_MAX = 100;

    private final BatchAdminMapper mapper;
    private final BatchMapper batch;
    private final BatchJobs jobs;
    private final ThreadPoolTaskExecutor executor;
    private final Clock clock;
    private final BatchPolicy policy;

    public BatchAdminService(BatchAdminMapper mapper, BatchMapper batch, BatchJobs jobs,
                             @Qualifier("batchManualExecutor") ThreadPoolTaskExecutor executor, Clock clock, BatchPolicy policy) {
        this.mapper = mapper;
        this.batch = batch;
        this.jobs = jobs;
        this.executor = executor;
        this.clock = clock;
        this.policy = policy;
    }

    // ---------------------------------------------------------------- 조회

    public List<JobView> jobs() {
        List<JobView> list = mapper.findJobs();
        Map<Long, RunView> last = mapper.findLastRuns().stream().collect(Collectors.toMap(r -> r.batchJobId, Function.identity()));
        for (JobView j : list) {
            j.runnable = runnable(j);
            j.stoppable = !MONITOR.equals(j.jobCd);
            j.lastRun = last.get(j.batchJobId);
        }
        return list;
    }

    /** 돌아야 할 때가 지났는데 시작하지 않았는가. 배치 감시의 빠진 실행과 같은 기준이다: 마지막 시작(그 뒤 다시 켰으면 켠 때) + 기대 간격 + 여유. 시작한 적이 없으면 말할 수 없어 거짓이다 (구현 IM-1093) */
    public boolean overdue(JobView j) { return overdue(j, policy.monitor().missedRunMargin(), LocalDateTime.now(clock)); }

    /** 검증 전용 줄에서 차례로 도는 작업. 하나가 도는 동안 나머지는 기다린다 (STB-56) */
    public java.util.Set<String> checkLine() { return jobs.checkCodes(); }

    static boolean overdue(JobView j, java.time.Duration margin, LocalDateTime now) {
        if (j.lastRun == null || j.expectedIntervalMinuteCnt == null || !"Y".equals(j.useYn)) return false;
        LocalDateTime base = j.useStatusChangedAt != null && j.useStatusChangedAt.isAfter(j.lastRun.startedAt) ? j.useStatusChangedAt : j.lastRun.startedAt;
        return base.plusMinutes(j.expectedIntervalMinuteCnt).plus("Y".equals(j.piiPurgeYn) ? java.time.Duration.ZERO : margin).isBefore(now);
    }

    /** 운영 칸 담당 관리자 고를 값: 사용 중 관리자 (구현 IM-719 A) */
    public List<Map<String, Object>> activeAdmins() {
        return mapper.findActiveAdmins();
    }

    public JobView job(String jobCd) {
        JobView j = found(jobCd);
        j.runnable = runnable(j);
        j.stoppable = !MONITOR.equals(j.jobCd);
        j.recentRuns = mapper.findRecentRuns(j.batchJobId, RECENT_RUNS);
        j.lastRun = j.recentRuns.isEmpty() ? null : j.recentRuns.get(0);
        return j;
    }

    /** 실행 이력. 기간은 시작 일시 기준, 기본 최근 7일·최대 92일, 쪽 번호 1부터 (IM-436 A) */
    public RunPage runs(String jobCd, String status, LocalDate from, LocalDate to, Integer page, Integer size) {
        return runs(jobCd, status, from, to, page, size, null, null, null);
    }

    /** 실행 이력에 resultJobs 작업의 결과 요약을 함께 준다. onlyThose면 그 작업들의 실행만. statuses가 null이면 상태를 거르지 않는다 (구현 IM-1092) */
    public RunPage runsWithResult(String jobCd, Collection<String> statuses, LocalDate from, LocalDate to, Integer page, Integer size, Collection<String> resultJobs, boolean onlyThose) {
        return runs(jobCd, null, from, to, page, size, resultJobs, onlyThose ? resultJobs : null, statuses);
    }

    private RunPage runs(String jobCd, String status, LocalDate from, LocalDate to, Integer page, Integer size, Collection<String> resultJobs, Collection<String> onlyJobs, Collection<String> statuses) {
        LocalDate today = today();
        LocalDate t = to == null ? today : to;
        LocalDate f = from == null ? t.minusDays(DEFAULT_DAYS - 1) : from;
        if (f.isAfter(t) || ChronoUnit.DAYS.between(f, t) + 1 > MAX_DAYS)
            throw new BusinessException(ErrorCode.BATCH_QUERY_INVALID, "기간은 시작 ≤ 끝이고 최대 " + MAX_DAYS + "일입니다.");
        int p = page == null ? 1 : page;
        int s = size == null ? PAGE_DEFAULT : size;
        if (p < 1 || s < 1 || s > PAGE_MAX)
            throw new BusinessException(ErrorCode.BATCH_QUERY_INVALID, "쪽 번호는 1부터, 쪽 크기는 1~" + PAGE_MAX + "입니다.");
        LocalDateTime fromAt = f.atStartOfDay(), toAt = t.plusDays(1).atStartOfDay();
        return new RunPage(p, s, mapper.countRuns(jobCd, status, fromAt, toAt, onlyJobs, statuses),
                mapper.findRuns(jobCd, status, fromAt, toAt, (p - 1) * s, s, resultJobs, onlyJobs, statuses));
    }

    public RunView run(long runId) {
        RunView r = mapper.findRun(runId);
        if (r == null) throw new BusinessException(ErrorCode.BATCH_RUN_NOT_FOUND, "실행 " + runId + "이 없습니다.");
        r.reruns = mapper.findReruns(runId);
        return r;
    }

    // ---------------------------------------------------------------- 실행

    /** 수동 실행 (BT-57 A). 백그라운드 실행의 끝은 {@link #lastSubmitted}로 테스트가 기다린다 */
    public Accepted manualRun(String jobCd, LocalDate baseDt, long adminId) {
        JobView j = startable(jobCd);
        LocalDate today = today();
        LocalDate base;
        if (DATE_JOBS.contains(jobCd)) {
            base = baseDt == null ? today.minusDays(1) : baseDt;
            if (!base.isBefore(today))
                throw new BusinessException(ErrorCode.BATCH_BASE_DATE_INVALID, jobCd + "의 기준 일자는 어제 이하입니다.");
        } else if ("Y".equals(j.oncePerBaseDateYn)) {
            if (baseDt != null && !baseDt.equals(today))
                throw new BusinessException(ErrorCode.BATCH_BASE_DATE_INVALID, jobCd + "는 오늘 기준으로만 실행합니다.");
            base = today;
        } else {
            if (baseDt != null) throw new BusinessException(ErrorCode.BATCH_BASE_DATE_INVALID, jobCd + "는 기준 일자가 없는 작업입니다.");
            base = null;
        }
        if ("Y".equals(j.oncePerBaseDateYn) && batch.existsOnceRun(j.batchJobId, base))
            throw new BusinessException(ErrorCode.BATCH_ALREADY_RAN, jobCd + "는 " + base + " 기준으로 이미 실행됐습니다. 재실행을 쓰세요.");
        return submit(j, BatchLaunch.manual(adminId, base));
    }

    /** 재실행 (BT-13 A, BT-57 A, IM-434 A) */
    public Accepted rerun(long runId, long adminId) {
        RunView r = mapper.findRun(runId);
        if (r == null) throw new BusinessException(ErrorCode.BATCH_RUN_NOT_FOUND, "실행 " + runId + "이 없습니다.");
        if (!RERUNNABLE.contains(r.batchRunStatusCd))
            throw new BusinessException(ErrorCode.BATCH_RUN_NOT_RERUNNABLE, "실행 " + runId + "(" + r.batchRunStatusCd + ")은 재실행할 수 없습니다.");
        if (batch.existsRerunOf(runId))
            throw new BusinessException(ErrorCode.BATCH_RUN_NOT_RERUNNABLE, "실행 " + runId + "은 이미 재실행됐습니다. 마지막 시도를 재실행하세요.");
        JobView j = startable(r.jobCd);
        return submit(j, BatchLaunch.rerun(adminId, r.baseDt, runId, r.attemptSn));
    }

    // ---------------------------------------------------------------- 운영 칸 (배치 BT-10 A·BT-12 A, 구현 IM-654 A~IM-657 A)

    /** 사용 중지. 도는 중인 실행은 끝까지 돌고 다음 실행부터 건너뛴다. seenChangedAt: 화면에서 본 마지막 중지·재개 시각 */
    @Transactional
    public JobView stop(String jobCd, String reason, LocalDateTime seenChangedAt) {
        JobView j = found(jobCd);
        if (MONITOR.equals(jobCd)) throw new BusinessException(ErrorCode.BATCH_JOB_STOP_NOT_ALLOWED, "감시 작업은 멈출 수 없습니다.");
        String r = reason == null ? "" : reason.strip();
        if (r.isEmpty() || r.length() > STOP_REASON_MAX)
            throw new BusinessException(ErrorCode.BATCH_SETTING_INVALID, "중지 사유를 1~" + STOP_REASON_MAX + "자로 적어 주세요.");
        if (mapper.stopJob(change(j, r, seenChangedAt)) == 0) throw changed(jobCd);
        return job(jobCd);
    }

    /** 다시 사용. 놓친 실행은 돌리지 않고 다음 예정부터 돈다 */
    @Transactional
    public JobView resume(String jobCd, LocalDateTime seenChangedAt) {
        JobView j = found(jobCd);
        if (mapper.resumeJob(change(j, null, seenChangedAt)) == 0) throw changed(jobCd);
        return job(jobCd);
    }

    /** 실행 한도·진행 없음 한도·담당 관리자 */
    public record Settings(Integer executionLimitMinuteCnt, Integer noProgressLimitMinuteCnt, Long responsibleAdminUserId) {}

    @Transactional
    public JobView updateSettings(String jobCd, Settings to, Settings seen) {
        JobView j = found(jobCd);
        if (to == null || seen == null || to.executionLimitMinuteCnt() == null || to.noProgressLimitMinuteCnt() == null
                || seen.executionLimitMinuteCnt() == null || seen.noProgressLimitMinuteCnt() == null)
            throw new BusinessException(ErrorCode.BATCH_SETTING_INVALID, "한도와 화면에서 본 값을 모두 보내 주세요.");
        int limit = to.executionLimitMinuteCnt(), idle = to.noProgressLimitMinuteCnt();
        if (limit < 1 || limit > LIMIT_MAX_MINUTES || idle < 1 || idle > limit)
            throw new BusinessException(ErrorCode.BATCH_SETTING_INVALID, "실행 한도는 1~" + LIMIT_MAX_MINUTES + "분, 진행 없음 한도는 1분부터 실행 한도까지입니다.");
        if (to.equals(seen)) throw new BusinessException(ErrorCode.BATCH_SETTING_INVALID, "바뀐 값이 없습니다.");
        Long owner = to.responsibleAdminUserId();
        if (owner != null && !owner.equals(seen.responsibleAdminUserId()) && !mapper.isActiveAdmin(owner))
            throw new BusinessException(ErrorCode.BATCH_SETTING_INVALID, "담당 관리자는 사용 중인 관리자여야 합니다.");
        BatchAdminMapper.SettingsChange c = new BatchAdminMapper.SettingsChange();
        c.batchJobId = j.batchJobId;
        c.executionLimitMinuteCnt = limit;
        c.noProgressLimitMinuteCnt = idle;
        c.responsibleAdminUserId = owner;
        c.seenExecutionLimitMinuteCnt = seen.executionLimitMinuteCnt();
        c.seenNoProgressLimitMinuteCnt = seen.noProgressLimitMinuteCnt();
        c.seenResponsibleAdminUserId = seen.responsibleAdminUserId();
        if (mapper.updateSettings(c) == 0) throw changed(jobCd);
        return job(jobCd);
    }

    private BatchAdminMapper.StatusChange change(JobView j, String reason, LocalDateTime seenChangedAt) {
        BatchAdminMapper.StatusChange c = new BatchAdminMapper.StatusChange();
        c.batchJobId = j.batchJobId;
        c.changedAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        c.stopReasonCn = reason;
        c.seenChangedAt = seenChangedAt;
        return c;
    }

    private static BusinessException changed(String jobCd) {
        return new BusinessException(ErrorCode.BATCH_JOB_CHANGED, jobCd + "를 다른 관리자가 먼저 고쳤습니다. 다시 읽은 뒤 고쳐 주세요.");
    }

    private volatile Future<?> lastSubmitted;

    /** 마지막으로 맡긴 실행 (테스트가 끝을 기다릴 때) */
    Future<?> lastSubmitted() {
        return lastSubmitted;
    }

    private Accepted submit(JobView j, BatchLaunch launch) {
        LocalDateTime acceptedAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        try {
            lastSubmitted = executor.submit(() -> execute(j, launch));
        } catch (TaskRejectedException e) {
            throw new BusinessException(ErrorCode.BATCH_QUEUE_FULL, "수동 실행 대기열이 가득 찼습니다. 잠시 뒤 다시 하세요.");
        }
        log.info("배치 {} {} 접수: 관리자 {}, 기준 일자 {}, 원래 실행 {}", j.jobCd, launch.triggerCd(), launch.adminId(), launch.baseDt(), launch.rerunOf());
        return new Accepted(j.jobCd, launch.triggerCd(), launch.baseDt(), launch.rerunOf(), acceptedAt);
    }

    private void execute(JobView j, BatchLaunch launch) {
        try {
            if ("DB_EVENT".equals(j.executionMeansCd)) {
                mapper.callJob(PROCEDURES.get(j.jobCd), launch.triggerCd(), launch.adminId(), launch.baseDt(), launch.rerunOf());
            } else {
                BatchRunner.withLaunch(launch, () -> jobs.run(j.jobCd));
            }
        } catch (RuntimeException e) {
            log.error("배치 {} {} 실행 오류", j.jobCd, launch.triggerCd(), DbErrors.forLog(e));
        }
    }

    private JobView startable(String jobCd) {
        JobView j = found(jobCd);
        if (!runnable(j)) throw new BusinessException(ErrorCode.BATCH_JOB_NOT_IMPLEMENTED, jobCd + "는 아직 코드가 없는 작업입니다.");
        if (!"Y".equals(j.useYn)) throw new BusinessException(ErrorCode.BATCH_JOB_DISABLED, jobCd + "는 사용 중지 작업입니다.");
        LocalDateTime now = LocalDateTime.now(clock);
        if (mapper.existsRunning(j.batchJobId) || (j.lockExpiresAt != null && j.lockExpiresAt.isAfter(now)))
            throw new BusinessException(ErrorCode.BATCH_JOB_RUNNING, jobCd + "가 실행 중입니다.");
        return j;
    }

    private JobView found(String jobCd) {
        JobView j = mapper.findJob(jobCd);
        if (j == null) throw new BusinessException(ErrorCode.BATCH_JOB_NOT_FOUND, "작업 " + jobCd + "이 없습니다.");
        return j;
    }

    private boolean runnable(JobView j) {
        return "DB_EVENT".equals(j.executionMeansCd) ? PROCEDURES.containsKey(j.jobCd) : jobs.contains(j.jobCd);
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
