package com.shop.batch;

import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.actor.ActorContext;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 배치 감시 BATCH_MONITOR (5분마다, 배치 BT-16 A·BT-17 A·BT-27 A, 구현 IM-252~IM-256).
 * <ol>
 *   <li>죽은 실행: 진행 없음 한도를 넘은 실행 중 행(이벤트 작업 포함)을 중단으로 끝내고 그 실행이 쥔 잠금을 푼 뒤 멈춘 실행 알림.
 *       실행 한도만 넘고 진행은 있는 행은 알림만 (IM-256 A).</li>
 *   <li>빠진 실행: 사용 중이고 실행 기록(건너뜀 포함)이 있는 작업만, 마지막 시작 + 기대 간격 + 여유 &lt; 지금이고 실행 중 행이 없으면 (IM-255 A).
 *       개인정보 파기 작업은 여유 0 (BT-27 A).</li>
 *   <li>연속 실패: 끝난 실행(건너뜀 제외) 최근 n개가 모두 실패·일부 실패·중단이면. 개인정보 파기 작업은 n = 1 (BT-27 A).</li>
 *   <li>멈춘 작업: 사용 중지한 지 24시간이 지나면 다시 켤 때까지 하루에 한 번 알림 (구현 IM-655 A).</li>
 *   <li>자동 재시도: 작업 행의 재시도 횟수·간격대로, 실패로 끝난 마지막 실행을 관리자 없는 재실행으로 다시 돌린다 (BT-15 A, 구현 IM-897 A).
 *       감시가 5분마다 보므로 간격보다 최대 5분 늦다. 재시도까지 모두 실패하면 연속 실패 알림이 간다.</li>
 * </ol>
 * 알림은 작업 행 마지막 알림 칸을 조건부 UPDATE로 잡은 트랜잭션에서만 요청한다(같은 사유는 재알림 간격 안에 한 번, 감시가 둘이어도 한 번).
 * 찾은 건은 테이블에 남기지 않는다 (BT-16 A). 작업 1건 = 트랜잭션 1개.
 */
@Service
public class BatchMonitorService {

    public static final String JOB = "BATCH_MONITOR";
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyyMMddHHmm");
    private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("MM-dd HH:mm");
    /** 멈춘 작업을 알리는 간격 (구현 IM-655 A) */
    static final int STOPPED_ALERT_HOURS = 24;
    private static final List<String> FAILED = List.of("FAILED", "PARTIALLY_FAILED", "ABORTED");

    private final BatchRunner runner;
    private final BatchMapper mapper;
    private final BatchAlerts alerts;
    private final BatchPolicy props;
    private final TransactionTemplate tx;
    private final BatchJobs jobBodies;
    private final ThreadPoolTaskExecutor executor;

    public BatchMonitorService(BatchRunner runner, BatchMapper mapper, BatchAlerts alerts, BatchPolicy props, PlatformTransactionManager tm,
                               BatchJobs jobBodies, @Qualifier("batchManualExecutor") ThreadPoolTaskExecutor executor) {
        this.jobBodies = jobBodies;
        this.executor = executor;
        this.runner = runner;
        this.mapper = mapper;
        this.alerts = alerts;
        this.props = props;
        this.tx = new TransactionTemplate(tm);
    }

    private record Finding(MonitorJob job, String reason, Long runId, String detail, Long abortRunId) {
    }

    @Scheduled(fixedDelayString = "${shop.batch.schedule.batch-monitor:PT5M}", initialDelayString = "PT2M")
    @BatchJob(JOB)
    public BatchRunRow monitor() {
        return runner.run(JOB, this::check);
    }

    void check(BatchContext ctx) {
        LocalDateTime now = ctx.now();
        BatchPolicy.Monitor m = props.monitor();
        Map<Long, MonitorJob> jobs = mapper.findMonitorJobs().stream().collect(Collectors.toMap(j -> j.batchJobId, j -> j));
        List<MonitorRun> running = mapper.findRunningRuns();
        List<Finding> found = new ArrayList<>();
        for (MonitorRun r : running) {
            MonitorJob j = jobs.get(r.batchJobId);
            if (j == null || r.batchRunId == ctx.runId()) continue;
            if (r.lastProgressAt.plusMinutes(r.noProgressLimitMinuteCnt).isBefore(now)) {
                found.add(new Finding(j, "STALLED_RUN", r.batchRunId, BatchRunner.ABORT_SUMMARY + ", 중단 처리", r.batchRunId));
            } else if (r.startedAt.plusMinutes(r.executionLimitMinuteCnt).isBefore(now)) {
                found.add(new Finding(j, "STALLED_RUN", r.batchRunId, "실행 한도 초과", null));
            }
        }
        Set<Long> runningJobs = running.stream().map(r -> r.batchJobId).collect(Collectors.toSet());
        // 검증은 한 줄로 돈다. 하나가 도는 동안 나머지는 차례를 기다리는 것이라 빠진 실행이 아니다 (STB-56)
        Set<String> checks = jobBodies.checkCodes();
        boolean checkRunning = jobs.values().stream().anyMatch(j -> checks.contains(j.jobCd) && runningJobs.contains(j.batchJobId));
        for (MonitorJob j : jobs.values().stream().sorted(java.util.Comparator.comparingLong(x -> x.batchJobId)).toList()) {
            if (j.jobCd.equals(JOB) || j.lastStartedAt == null) continue;
            boolean pii = "Y".equals(j.piiPurgeYn);
            LocalDateTime base = j.useStatusChangedAt != null && j.useStatusChangedAt.isAfter(j.lastStartedAt) ? j.useStatusChangedAt : j.lastStartedAt;
            LocalDateTime due = base.plusMinutes(j.expectedIntervalMinuteCnt).plus(pii ? java.time.Duration.ZERO : m.missedRunMargin());
            if (!runningJobs.contains(j.batchJobId) && due.isBefore(now) && !(checkRunning && checks.contains(j.jobCd))) {
                found.add(new Finding(j, "MISSED_RUN", j.lastRunId, "마지막 시작 " + j.lastStartedAt.withNano(0), null));
            }
            int n = pii ? 1 : m.consecutiveFailureCount();
            List<String> recent = mapper.findRecentFinishedStatuses(j.batchJobId, n);
            if (recent.size() == n && recent.stream().allMatch(FAILED::contains)) {
                found.add(new Finding(j, "CONSECUTIVE_FAILURE", j.lastRunId, "최근 " + n + "번 " + String.join(", ", recent), null));
            }
        }
        ctx.each(found, f -> f.job.jobCd + ":" + f.reason, f -> handle(ctx, f, now) ? Outcome.SUCCESS : Outcome.SKIPPED);
        ctx.each(mapper.findStoppedJobs(now.minusHours(STOPPED_ALERT_HOURS)), j -> j.jobCd + ":" + BatchAlerts.STOPPED_TOO_LONG,
                j -> remindStopped(ctx, j, now) ? Outcome.SUCCESS : Outcome.SKIPPED);
        ctx.each(mapper.findRetryTargets(now, now.minusDays(1)), t -> t.jobCd + ":AUTO_RETRY:" + t.batchRunId, t -> retry(ctx, t));
    }

    /** 감시가 자기 잠금을 쥔 채 긴 배치를 돌리지 않게 관리자 실행과 같은 스레드에 맡긴다. 이미 재실행됐으면 실행기가 건너뛴다 */
    private Outcome retry(BatchContext ctx, RetryTarget t) {
        if (!jobBodies.contains(t.jobCd)) return Outcome.SKIPPED;
        BatchLaunch launch = BatchLaunch.autoRetry(t.baseDt, t.batchRunId, t.attemptSn);
        executor.execute(() -> BatchRunner.withLaunch(launch, () -> jobBodies.run(t.jobCd)));
        ctx.count("auto_retries");
        return Outcome.SUCCESS;
    }

    /**
     * 다시 켜는 것을 잊은 작업 (구현 IM-655 A): 멈춘 시각부터 24시간마다 한 번. 발송 키에 멈춘 시각과 지난 일수를 넣어 같은 날 다시 보내지 않는다
     * (작업 행의 마지막 알림 칸은 감시 사유 값만 받아 쓰지 않는다).
     */
    private boolean remindStopped(BatchContext ctx, StoppedJob j, LocalDateTime now) {
        long days = java.time.Duration.between(j.useStatusChangedAt, now).toHours() / STOPPED_ALERT_HOURS;
        int sent = tx.execute(s -> alerts.send(j.batchJobId, j.jobCd, BatchAlerts.STOPPED_TOO_LONG, j.useStatusChangedAt.format(MINUTE) + "-" + days, null,
                j.useStatusChangedAt.format(SHOWN) + "에 중지, 사유: " + (j.stopReasonCn.length() > 100 ? j.stopReasonCn.substring(0, 100) + "…" : j.stopReasonCn)));
        if (sent > 0) ctx.count(BatchAlerts.STOPPED_TOO_LONG.toLowerCase());
        return sent > 0;
    }

    private boolean handle(BatchContext ctx, Finding f, LocalDateTime now) {
        String by = ActorContext.current().id();
        Boolean alerted = tx.execute(s -> {
            if (f.abortRunId != null) mapper.lockJobRow(f.job.batchJobId);   // 작업 행 → 실행 행 순서
            if (f.abortRunId != null && mapper.abortRun(f.abortRunId, now, BatchRunner.ABORT_SUMMARY, by) == 1) {
                mapper.releaseLockOfRun(f.job.batchJobId, f.abortRunId, now, by);
                ctx.count("aborted_runs");
            }
            if (mapper.claimAlert(f.job.batchJobId, f.reason, now, now.minus(props.monitor().alertRepeatInterval()), by) == 0) return false;
            alerts.send(f.job.batchJobId, f.job.jobCd, f.reason, now.format(MINUTE), f.runId, f.detail);
            return true;
        });
        if (Boolean.TRUE.equals(alerted)) ctx.count(f.reason.toLowerCase());
        return Boolean.TRUE.equals(alerted);
    }
}
