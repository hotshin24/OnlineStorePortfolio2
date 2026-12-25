package com.shop.batch;

import com.shop.common.persistence.DbErrors;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 앱 배치 공통 실행기 (IM-75 A, 배치 BT-1~BT-8·BT-18·BT-22).
 * <ol>
 *   <li>작업 행을 읽는다. 없으면 실행할 수 없다 (BT-2 A). 사용 여부 N이면 건너뜀 실행 행만 남긴다 (BT-10 A).
 *       정기 실행의 건너뜀 행은 작업마다 하루 1행만 남기고, 그날 이미 있으면 null (구현 IM-656 A).</li>
 *   <li>실행 중 행 INSERT와 작업 행 잠금(조건부 UPDATE, BT-3 A)을 한 트랜잭션으로 커밋한다. 잠금을 못 잡으면(다른 서버가 실행 중) 둘 다 되돌려 아무것도 남기지 않는다.</li>
 *   <li>본문은 대상마다 자기 트랜잭션으로 처리한다 (IM-76 A). 실행 행은 업무 트랜잭션 밖이다 (BT-18 A).</li>
 *   <li>건수·실패 건 목록·상태로 실행 행을 끝내고 같은 트랜잭션에서 잠금을 푼다.</li>
 * </ol>
 * 행위자는 BATCH + 작업 코드 (BT-22 A). 만료된 잠금을 넘겨받으면 앞 실행 중 행을 중단으로 끝낸다 (BT-17 A, 구현 IM-256 A).
 * 실행 계기·관리자·원래 실행은 {@link #withLaunch}로 받고, 없으면 정기 실행이다 (BT-57 A, 구현 IM-430 A).
 * 하루 한 번 작업은 기준 일자(지정 없으면 오늘)를 채우고, 작업 행 잠금 뒤 같은 기준 일자 실행(재실행 제외)이 있거나
 * 같은 원래 실행의 재실행이 이미 있으면 건너뜀 행만 남긴다 (BT-14 A, 구현 IM-432 A·IM-434 A).
 */
@Service
public class BatchRunner {

    private static final Logger log = LoggerFactory.getLogger(BatchRunner.class);
    /** 죽은 실행을 중단으로 끝낼 때 오류 요약 (BT-17 A) */
    public static final String ABORT_SUMMARY = "진행 없음 한도 초과";
    /** 멈춘 작업의 건너뜀 행 (V14 프로시저와 같은 문구) */
    static final String DISABLED_SUMMARY = "작업 사용 중지 (USE_YN = N)";
    static final String SAME_DAY_SUMMARY = "같은 기준 일자 실행이 이미 있음 (BT-14 A)";
    static final String RERUN_DONE_SUMMARY = "이미 재실행된 실행 (구현 IM-434 A)";
    /** 검증이 남은 규칙을 시작하지 않고 멈춘 까닭 (STB-56) */
    static final String CHECK_CLOSING = "앱을 끄는 중이라 남은 규칙을 돌리지 않음", CHECK_LIMIT = "실행 제한 시간이 지나 남은 규칙을 돌리지 않음",
            CHECK_ABORTED = "중단으로 적힌 실행이라 남은 규칙을 돌리지 않음",
            LOCK_LOST = "작업 잠금이 다른 실행으로 넘어가 남은 대상을 처리하지 않음";
    /** 처리하는 동안 진행 일시를 다시 적는 간격 */
    static final Duration PROGRESS_EVERY = Duration.ofSeconds(10);
    private static final ThreadLocal<BatchLaunch> LAUNCH = new ThreadLocal<>();

    /** 배치 본문 */
    public interface Body {
        void run(BatchContext ctx);
    }

    private final BatchMapper mapper;
    private final TransactionTemplate tx;
    /** 진행 일시는 부르는 쪽이 트랜잭션 안(읽기 전용)이어도 따로 바로 커밋한다 */
    private final TransactionTemplate separate;
    private final Clock clock;
    private final BatchPolicy props;
    private final String instance;
    private volatile boolean closing;

    public BatchRunner(BatchMapper mapper, PlatformTransactionManager tm, Clock clock, BatchPolicy props) {
        this.mapper = mapper;
        this.tx = new TransactionTemplate(tm);
        this.separate = new TransactionTemplate(tm);
        this.separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
        this.props = props;
        this.instance = props.instanceName() != null && !props.instanceName().isBlank() ? props.instanceName() : host();
    }

    @EventListener
    public void closing(ContextClosedEvent e) { closing = true; }

    /**
     * 매일 검증과 재고 대사 (STB-56). 규칙 하나를 시작하기 전에 앱을 끄는 중인지, 제한 시간이 지났는지, 감시가 이 실행을 중단으로 적었는지 보고 스스로 멈춘다.
     * 멈추면 실행은 실패로 끝나고 그때까지의 결과는 남는다. 업무 작업은 {@link #run}을 쓰고 끝까지 돈다
     */
    public BatchRunRow runCheck(String jobCd, Body body) { return run(jobCd, body, true); }

    /** 이 스레드에서 부르는 run()을 launch 계기로 실행한다 (수동 실행·재실행, 구현 IM-430 A) */
    public static <T> T withLaunch(BatchLaunch launch, Supplier<T> work) {
        BatchLaunch before = LAUNCH.get();
        LAUNCH.set(launch);
        try {
            return work.get();
        } finally {
            if (before == null) LAUNCH.remove(); else LAUNCH.set(before);
        }
    }

    /** 실행한 실행 행을 돌려준다. 다른 실행이 잠금을 쥐고 있어 시작하지 않았거나, 멈춘 작업의 오늘 건너뜀 행이 이미 있으면 null */
    public BatchRunRow run(String jobCd, Body body) { return run(jobCd, body, false); }

    private BatchRunRow run(String jobCd, Body body, boolean check) {
        return ActorContext.callAs(Actor.batch(jobCd), () -> {
            BatchJobRow job = mapper.findJob(jobCd);
            if (job == null) throw new IllegalStateException("배치 작업 행이 없습니다: " + jobCd);
            LocalDateTime start = now();
            BatchRunRow run = new BatchRunRow();
            run.batchJobId = job.batchJobId;
            run.startedAt = start;
            run.lastProgressAt = start;
            run.oncePerBaseDateYn = job.oncePerBaseDateYn;
            run.executionServerNm = instance;
            run.applicationVer = props.applicationVersion();
            run.logTraceKeyVal = "batch-" + UUID.randomUUID().toString().substring(0, 18);
            BatchLaunch launch = LAUNCH.get() != null ? LAUNCH.get() : BatchLaunch.SCHEDULED;
            run.executionTriggerCd = launch.triggerCd();
            run.executedByAdminUserId = launch.adminId();
            run.rerunOfBatchRunId = launch.rerunOf();
            run.attemptSn = launch.attemptSn();
            run.baseDt = launch.baseDt() != null ? launch.baseDt() : "Y".equals(job.oncePerBaseDateYn) ? start.toLocalDate() : null;
            if (!"Y".equals(job.useYn)) {
                run.batchRunStatusCd = "SKIPPED";
                run.endedAt = start;
                run.errorSummaryCn = DISABLED_SUMMARY;
                boolean scheduled = run.executedByAdminUserId == null && run.rerunOfBatchRunId == null;
                Boolean left = tx.execute(s -> {
                    if (scheduled) {
                        mapper.lockJobRow(job.batchJobId);
                        if (mapper.existsDisabledSkip(job.batchJobId, DISABLED_SUMMARY, start.toLocalDate().atStartOfDay())) return false;
                    }
                    mapper.insertRun(run);
                    return true;
                });
                return Boolean.TRUE.equals(left) ? run : null;
            }
            run.batchRunStatusCd = "RUNNING";
            String[] skip = new String[1];
            Boolean locked = tx.execute(s -> {
                // 작업 행을 먼저 잠근다: 실행 행 INSERT의 FK 공유 잠금 뒤 작업 행 UPDATE로 두 서버가 교착하지 않게 (구현 IM-257 A 동시성 테스트에서 찾음)
                mapper.lockJobRow(job.batchJobId);
                if (run.rerunOfBatchRunId != null && mapper.existsRerunOf(run.rerunOfBatchRunId)) skip[0] = RERUN_DONE_SUMMARY;
                else if (run.baseDt != null && "Y".equals(job.oncePerBaseDateYn) && run.rerunOfBatchRunId == null
                        && mapper.existsOnceRun(job.batchJobId, run.baseDt)) skip[0] = SAME_DAY_SUMMARY;
                if (skip[0] != null) {
                    run.batchRunStatusCd = "SKIPPED";
                    run.endedAt = start;
                    run.errorSummaryCn = skip[0];
                    mapper.insertRun(run);
                    return false;
                }
                mapper.insertRun(run);
                // 만료된 잠금을 잡을 때 앞 실행이 아직 실행 중이면 중단으로 끝낸다 (BT-17 A, 구현 IM-256 A)
                mapper.abortExpiredCurrentRun(job.batchJobId, start, ABORT_SUMMARY, jobCd);
                if (mapper.acquireLock(job.batchJobId, run.batchRunId, instance, start.plusMinutes(job.executionLimitMinuteCnt), start, start, jobCd) == 0) {
                    s.setRollbackOnly();
                    return false;
                }
                return true;
            });
            if (skip[0] != null) {
                log.info("배치 {}: {}", jobCd, skip[0]);
                return run;
            }
            if (!Boolean.TRUE.equals(locked)) {
                log.debug("배치 {}: 다른 실행이 잠금을 쥐고 있어 건너뜀", jobCd);
                return null;
            }
            BatchContext ctx = new BatchContext(run, job, check ? checkUntil(job, start) : null);
            RuntimeException error = null;
            String stopped = null;
            MDC.put("batchRun", run.logTraceKeyVal);
            try {
                body.run(ctx);
            } catch (StoppedException e) {
                stopped = e.getMessage();
                log.warn("배치 {} 실행 {} 멈춤: {}", jobCd, run.batchRunId, stopped);
            } catch (RuntimeException e) {
                error = e;
                log.error("배치 {} 실행 {} 오류", jobCd, run.batchRunId, DbErrors.forLog(e));
            } finally {
                MDC.remove("batchRun");
            }
            finish(job, run, ctx, error, stopped);
            return run;
        });
    }

    private void finish(BatchJobRow job, BatchRunRow run, BatchContext ctx, RuntimeException error, String stopped) {
        LocalDateTime end = now();
        run.endedAt = end;
        run.lastProgressAt = end;
        if (error != null) {
            run.batchRunStatusCd = "FAILED";
            run.errorSummaryCn = mask(error.getClass().getSimpleName() + ": " + error.getMessage());
        } else if (stopped != null) {
            run.batchRunStatusCd = "FAILED";
            run.errorSummaryCn = stopped;
        } else if (run.failureCnt == 0) {
            run.batchRunStatusCd = "SUCCEEDED";
        } else {
            run.batchRunStatusCd = run.successCnt > 0 || run.skipCnt > 0 ? "PARTIALLY_FAILED" : "FAILED";
            run.errorSummaryCn = mask("실패 " + run.failureCnt + "건: " + String.join(", ", ctx.firstErrors()));
        }
        run.failedItemJson = ctx.failedItemJson();
        run.resultSummaryJson = ctx.summary.isEmpty() ? null : json(ctx.summary);
        tx.executeWithoutResult(s -> {
            mapper.lockJobRow(job.batchJobId);   // 넘겨받기와 같은 순서: 작업 행 → 실행 행
            if (mapper.finishRun(run) == 0) {   // 도는 동안 감시가 중단으로 적었다. DB의 행은 그대로 두고, 돌려주는 값도 성공으로 보이지 않게 맞춘다
                log.warn("배치 {} 실행 {}: 끝났지만 이미 중단으로 적힌 실행", job.jobCd, run.batchRunId);
                run.batchRunStatusCd = "ABORTED";
                run.errorSummaryCn = ABORT_SUMMARY;
            }
            mapper.releaseLock(job.batchJobId, run.batchRunId, end, ActorContext.current().id());
        });
    }

    private LocalDateTime checkUntil(BatchJobRow job, LocalDateTime start) {
        Duration byJob = Duration.ofMinutes(Math.max(1, job.executionLimitMinuteCnt - 10)), limit = props.checkRunLimit();
        return start.plus(byJob.compareTo(limit) < 0 ? byJob : limit);
    }

    private static final class StoppedException extends RuntimeException {
        StoppedException(String why) { super(why, null, false, false); }
    }

    LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    /** 오류 요약의 따옴표 안 값을 ?로 (BT-29 A) */
    static String mask(String s) {
        if (s == null) return null;
        String m = s.replaceAll("'[^']*'", "?").replaceAll("\"[^\"]*\"", "?");
        return m.length() <= 1000 ? m : m.substring(0, 1000);
    }

    private static String host() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "app";
        }
    }

    static String json(Object v) {
        if (v == null) return "null";
        if (v instanceof Number || v instanceof Boolean) return v.toString();
        if (v instanceof Map<?, ?> m) {
            List<String> parts = new ArrayList<>();
            m.forEach((k, x) -> parts.add(json(k.toString()) + ":" + json(x)));
            return "{" + String.join(",", parts) + "}";
        }
        if (v instanceof List<?> l) return "[" + String.join(",", l.stream().map(BatchRunner::json).toList()) + "]";
        String s = v.toString().replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
        return "\"" + s + "\"";
    }

    /** 한 대상의 결과 */
    public record Outcome(boolean success, boolean skipped, String errorCode) {
        public static final Outcome SUCCESS = new Outcome(true, false, null);
        public static final Outcome SKIPPED = new Outcome(false, true, null);

        public static Outcome failed(String code) {
            return new Outcome(false, false, code);
        }
    }

    /** 실행 중 건수·실패 건을 모으고 묶음마다 진행 일시를 남긴다 */
    public class BatchContext {
        private final BatchRunRow run;
        private final List<Map<String, Object>> failed = new ArrayList<>();
        final Map<String, Object> summary = new LinkedHashMap<>();
        /** 검증이 새 규칙을 시작할 수 있는 때까지. null이면 업무 작업 */
        private final LocalDateTime checkUntil;
        /** 진행을 적을 때마다 잠금을 지금부터 이만큼으로 고친다. 감시가 멈춘 실행으로 보는 한도와 같다 (정의서 LOCK_EXPIRES_AT, STB-90) */
        private final int lockMinutes;
        private boolean aborted;
        /** 진행을 적고 잠금이 내 것임을 마지막으로 확인한 때 */
        private LocalDateTime confirmedAt;
        /** 확인하지 못한 채 새 대상을 시작해도 되는 시간. 감시와 다음 실행이 잠금을 넘겨받는 한도의 절반이라 그 전에 멈춘다 */
        private final Duration unconfirmedLimit;

        BatchContext(BatchRunRow run, BatchJobRow job, LocalDateTime checkUntil) {
            this.run = run;
            this.lockMinutes = job.noProgressLimitMinuteCnt;
            this.unconfirmedLimit = Duration.ofMinutes(Math.min(job.executionLimitMinuteCnt, job.noProgressLimitMinuteCnt)).dividedBy(2);
            this.confirmedAt = run.startedAt;
            this.checkUntil = checkUntil;
        }

        public long runId() {
            return run.batchRunId;
        }

        public LocalDateTime now() {
            return BatchRunner.this.now();
        }

        public int pageSize() {
            return props.pageSize();
        }

        /** 결과 요약 JSON에 숫자를 더한다 */
        public void count(String name) {
            summary.merge(name, 1, (a, b) -> (Integer) a + (Integer) b);
        }

        /** 결과 요약 JSON의 목록에 항목 하나를 더한다 (알림 대신 남기는 항목 등, IM-143 A) */
        @SuppressWarnings("unchecked")
        public void note(String list, Map<String, Object> item) {
            ((List<Object>) summary.computeIfAbsent(list, k -> new ArrayList<>())).add(item);
        }

        /** 대상 묶음 하나를 처리하고 진행 일시를 남긴다. 오래 걸리면 처리하는 동안에도 남긴다(없으면 감시가 멀쩡한 실행을 중단으로 적는다). 대상 하나의 예외는 그 대상의 실패로 센다 */
        public <T> void each(List<T> items, Function<T, String> key, Function<T, Outcome> work) {
            run.targetCnt += items.size();
            for (T it : items) {
                stopIfNeeded();
                Outcome o;
                try {
                    o = work.apply(it);
                } catch (RuntimeException e) {
                    log.warn("배치 대상 {} 실패", key.apply(it), DbErrors.forLog(e));
                    o = Outcome.failed(e.getClass().getSimpleName());
                }
                if (o.success()) run.successCnt++;
                else if (o.skipped()) run.skipCnt++;
                else {
                    run.failureCnt++;
                    if (failed.size() < props.failedItemMax()) {
                        Map<String, Object> f = new LinkedHashMap<>();
                        f.put("key", key.apply(it));
                        f.put("error", o.errorCode());
                        failed.add(f);
                    }
                }
                if (checkUntil != null || !run.lastProgressAt.plus(PROGRESS_EVERY).isAfter(now())) keepAlive();
            }
            keepAlive();
        }

        /**
         * 업무 작업은 진행 적기가 한 번 실패해도(잠금 대기 초과, 접속 끊김) 남은 대상을 버리지 않고 다음 대상 뒤에 다시 적는다.
         * 확인하지 못한 시간이 {@link #unconfirmedLimit}에 이르면 잠금이 남아 있어도 새 대상을 시작하지 않고 실패한다: 두 실행이 겹치지 않게 (BT-3 A, BT-17 A).
         * 대상 하나를 처리하는 동안에는 진행을 적지 못한다. 그래서 실제 외부 업체를 붙일 때 호출 제한 시간은 그 작업의 진행 없음 한도보다 짧아야 한다 (가장 짧은 것은 알림 발송 2분).
         * 대상은 모두 처리한 것이므로 적기 실패는 실패 건수에 넣지 않는다. 검증은 전처럼 바로 실패한다
         */
        private void keepAlive() {
            try {
                progress();
            } catch (DataAccessException | TransactionException e) {
                if (checkUntil != null || !now().isBefore(confirmedAt.plus(unconfirmedLimit))) throw e;
                log.warn("배치 실행 {}: 진행을 적지 못함, 다음 대상 뒤에 다시 적음", run.batchRunId, DbErrors.forLog(e));
            }
        }

        /**
         * 진행 일시와 건수를 적고 작업 행의 잠금 만료를 지금 + 진행 없음 한도로 고친다 (BT-3 A, BT-8 A). 검증은 그때까지의 결과도 함께 적는다.
         * 잠금은 이 실행이 쥔 것만 늘린다. 이미 넘어갔으면 다음 대상을 시작하지 않는다. 두 행을 따로 커밋해 한 번에 하나만 잠근다
         */
        void progress() {
            LocalDateTime at = now();
            Integer mine = separate.execute(s -> mapper.extendLock(run.batchJobId, run.batchRunId, at.plusMinutes(lockMinutes), at, ActorContext.current().id()));
            aborted = mine == null || mine == 0;   // 아래 적기가 실패해도 잃은 잠금은 잊지 않는다
            run.lastProgressAt = at;
            if (checkUntil != null && !summary.isEmpty()) run.resultSummaryJson = json(summary);
            Integer n = separate.execute(s -> mapper.updateProgress(run));
            aborted = aborted || n == null || n == 0;   // 감시가 중단으로 적었거나 다른 실행이 잠금을 넘겨받았다
            confirmedAt = at;
        }

        private void stopIfNeeded() {
            String why = stopReason();
            if (why != null) throw new StoppedException(why);
        }

        /** 여기서 멈춰야 하는 까닭. 없으면 null. 잠금을 잃은 것은 모든 작업이, 나머지는 검증만 본다 */
        String stopReason() {
            if (aborted) return checkUntil == null ? LOCK_LOST : CHECK_ABORTED;
            if (checkUntil == null) return null;
            return closing ? CHECK_CLOSING : now().isAfter(checkUntil) ? CHECK_LIMIT : null;
        }

        List<String> firstErrors() {
            return failed.stream().limit(5).map(f -> f.get("key") + " " + f.get("error")).toList();
        }

        String failedItemJson() {
            return failed.isEmpty() ? null : json(failed);
        }
    }
}
