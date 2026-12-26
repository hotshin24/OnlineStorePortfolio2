package com.shop.inventory.service;

import com.shop.batch.BatchAlerts;
import com.shop.batch.BatchJobRow;
import com.shop.batch.BatchMapper;
import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchScheduling;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.batch.DailyChecks;
import com.shop.batch.SumChecks;
import com.shop.common.persistence.IdRow;
import com.shop.inventory.domain.*;
import com.shop.inventory.mapper.InventoryCheckMapper;
import com.shop.inventory.mapper.ReconMapper;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 재고 대사 INV_RECON (매일 01:00).
 * <ol>
 *   <li>재고 매일 검증 규칙 3개 (구현 IM-249 A): 피킹 결품 실사 조정 기준 초과 사후 확인(IC-521 A), 재고 등급 기준 묶음(IC-449 A, IC-453 C), 같은 등급 적용 기간 겹침(IC-314 B).
 *       기준 초과 원장은 그 재고 예외 처리 내용에 사후 확인 문구를 한 번 덧붙인다 (IM-251 A).</li>
 *   <li>내부 대사 (구현 IM-293 A~IM-297 A): ② 예약·할당(판매 상품 현재고), ③ 입고 예정 확보, ⑥ 창고 이동(입고 예정). ①은 스냅샷(2차) 뒤 (IM-294 B).
 *       (유형, 대상)마다 실행 행 1개: 실행 중 행을 먼저 커밋(키 SCHED:유형:대상:기준일, 완료한 실행이 있으면 건너뜀, 실패한 실행이면 키 RETRY:실패한 실행:시각으로 다시, IC-337 A) → 비교·예외 등록·다시 찾기·완료를 한 트랜잭션(IC-343 A)
 *       → 실패면 따로 실패 행으로 (IM-295 A). 기준일 = 실행 일자 − 1, 비교 기준 시각 = 비교 트랜잭션 첫 읽기 직전 (IM-296 A).</li>
 *   <li>창고 이동 도착 기한 감시 (IM-298 A): 감시 신호 OVERDUE_INBOUND_PLAN (IC-438 B).</li>
 *   <li>새 예외가 있으면 감시 알림 SYS_BATCH_MONITOR_ALERT 1건 (사유 CHECK_VIOLATION, 구분 RECON:{예외를 만든 실행 ID}, IM-299 A). 앞 실행이 알리기 전에 멈췄으면 재실행이 대신 알린다.</li>
 * </ol>
 */
@Service
public class InventoryReconService {

    public static final String JOB = "INV_RECON";
    public static final String PICK_RULE = "PICK_SHORTAGE_OVER_THRESHOLD";
    public static final List<String> RULES = List.of(PICK_RULE, "GRADE_STANDARD_SET", "GRADE_STANDARD_OVERLAP", "GRADE_STANDARD_APPLY", "LEDGER_WAYBILL",   // 원장 운송장 대조 (IC-539 A, 구현 IM-334 A)
            "STOCK_ROW_MISSING", "STOCK_LOCATION");   // 현재고 행이 빠진 SKU, 대표 로케이션 조건 (구현 IM-620 A, 창고 WC-10 A)
    /** 비교 규칙 버전 (IC-342 A). 비교 대상·식을 바꾸면 올린다 */
    public static final String RULE_VER = "2026.12-2";
    public static final String OVERDUE = "OVERDUE_INBOUND_PLAN";
    private static final DateTimeFormatter KEY_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSSSSS");

    record Spec(String typeCd, String targetCd, Function<LocalDate, List<ReconDiff>> source) {}

    private final BatchRunner runner;
    private final DailyChecks checks;
    private final InventoryCheckMapper mapper;
    private final ReconMapper recon;
    private final BatchMapper batchMapper;
    private final BatchAlerts alerts;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final List<Spec> specs;
    private volatile Consumer<String> compareHook = t -> {};

    public InventoryReconService(BatchRunner runner, DailyChecks checks, InventoryCheckMapper mapper, ReconMapper recon, BatchMapper batchMapper,
                                 BatchAlerts alerts, Clock clock, PlatformTransactionManager tm) {
        this.runner = runner;
        this.checks = checks;
        this.mapper = mapper;
        this.recon = recon;
        this.batchMapper = batchMapper;
        this.alerts = alerts;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
        this.specs = List.of(
                new Spec("INTERNAL_RECONCILIATION_COMMITMENT", "STOCK", dt -> recon.commitmentDiffs()),
                new Spec("INTERNAL_RECONCILIATION_INBOUND_PLAN", "INBOUND_PLAN", recon::inboundPlanDiffs),
                new Spec("INTERNAL_RECONCILIATION_TRANSFER", "INBOUND_PLAN", recon::transferDiffs),
                new Spec("INTERNAL_RECONCILIATION_FREEBIE", "FREEBIE_STOCK", dt -> recon.freebieDiffs()));
    }

    /** 테스트 전용: 비교 트랜잭션 시작 직후 유형 코드를 받아 부르는 동작 (대사 하나의 실패를 만들 때) */
    public void setCompareHook(Consumer<String> hook) {
        this.compareHook = hook == null ? t -> {} : hook;
    }

    @Scheduled(cron = "${shop.batch.schedule.inv-recon:0 0 1 * * *}", scheduler = BatchScheduling.CHECK, zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow recon() {
        return runner.runCheck(JOB, ctx -> {
            checks.run(ctx, JOB, "재고 매일 검증", RULES, mapper::countCheck, mapper::check, this::mark, SumChecks.INVENTORY);
            reconcile(ctx);
        });
    }

    int mark(String rule) {
        if (!PICK_RULE.equals(rule)) return 0;
        Integer n = tx.execute(s -> {
            int c = 0;
            for (String k : mapper.allKeys(rule)) c += mapper.markPickShortageOver(new IdRow(Long.parseLong(k.substring(k.indexOf(':') + 1))));
            return c;
        });
        return n == null ? 0 : n;
    }

    // ---------------------------------------------------------------- 내부 대사

    private void reconcile(BatchContext ctx) {
        // 재실행은 원래 실행의 기준 일자로 다시 견준다. 자정을 넘겨 돌려도 그날 정리된 이동이 빠지지 않는다 (IM-296 A)
        LocalDate base = recon.findBatchBaseDt(ctx.runId());
        LocalDate dt = (base != null ? base : ctx.now().toLocalDate()).minusDays(1);
        Map<Long, Map<String, Integer>> news = new LinkedHashMap<>();   // 예외를 만든 배치 실행 → 유형별 새 예외 수
        ctx.each(specs, s -> "RECON:" + s.typeCd(), s -> {
            Result r = runOne(ctx, s, dt);
            if (r.newExceptions > 0 && r.batchRunId != null) news.computeIfAbsent(r.batchRunId, k -> new LinkedHashMap<>()).put(s.typeCd(), r.newExceptions);
            return r.outcome;
        });
        ctx.each(List.of(OVERDUE), k -> "SIGNAL:" + k, k -> {
            int[] sent = new int[1];
            Integer n = tx.execute(st -> {
                int c = signals();
                if (c > 0) {   // 신호 행에는 실행 번호가 없어 나중에 찾을 수 없다. 알림 요청을 신호와 한 트랜잭션에 넣는다
                    Map<String, Integer> all = new LinkedHashMap<>(news.getOrDefault(ctx.runId(), Map.of()));
                    all.put(OVERDUE, c);
                    sent[0] = alert(ctx.runId(), all);
                }
                return c;
            });
            if (sent[0] > 0) ctx.count("alerts");
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("type", OVERDUE);
            item.put("new", n == null ? 0 : n);
            ctx.note("signals", item);
            return Outcome.SUCCESS;
        });
        news.forEach((batchRunId, byType) -> {
            if (alert(batchRunId, byType) > 0) ctx.count("alerts");
        });
    }

    /**
     * 새 예외 알림 (IM-299 A). 발송 키는 예외를 만든 배치 실행 번호라 이미 요청한 알림은 다시 가지 않는다.
     * 앞 실행이 예외만 저장하고 멈췄으면 재실행이 그 실행 번호로 대신 알린다
     */
    private int alert(long batchRunId, Map<String, Integer> byType) {
        BatchJobRow job = batchMapper.findJob(JOB);
        String detail = "재고 예외 새로 " + byType.values().stream().mapToInt(Integer::intValue).sum() + "건: " + byType;
        Integer sent = tx.execute(st -> alerts.send(job.batchJobId, JOB, BatchAlerts.CHECK_VIOLATION, "RECON:" + batchRunId, batchRunId, detail));
        return sent == null ? 0 : sent;
    }

    /** @param batchRunId 새 예외를 만든 배치 실행. 건너뛴 대사면 앞서 완료한 실행의 것 */
    record Result(Outcome outcome, Long batchRunId, int newExceptions) {}

    /** 같은 기준일에 완료한 대사는 다시 하지 않고, 실패로 끝난 대사는 새 키(RETRY)의 새 실행으로 다시 견준다. 실패 행은 그대로 둔다 (IC-336 A, IC-337 A) */
    private Result runOne(BatchContext ctx, Spec s, LocalDate dt) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", s.typeCd());
        ReconMapper.NewRun run = new ReconMapper.NewRun();
        run.reconciliationTypeCd = s.typeCd();
        run.reconciliationTargetCd = s.targetCd();
        run.reconciliationDt = dt;
        run.reconciliationScopeCd = "ALL";
        run.startedAt = now();
        run.endedAt = run.startedAt;
        run.comparisonRuleVer = RULE_VER;
        run.batchRunId = ctx.runId();
        ReconRunRow done = tx.execute(st -> {
            recon.failStaleRunning(run);   // 멈춘 실행을 먼저 닫아야 그 행도 실패로 보고 다시 견준다
            ReconRunRow last = recon.findDoneOrLastRun(s.typeCd(), s.targetCd(), dt);
            if (last != null && "COMPLETED".equals(last.reconciliationRunStatusCd)) return last;
            if (last == null) {
                run.executionTriggerCd = "SCHEDULED";
                run.reconciliationRunKeyVal = "SCHED:" + s.typeCd() + ":" + s.targetCd() + ":" + dt;
            } else {
                run.executionTriggerCd = "RETRY";
                run.retryOfReconciliationRunId = last.reconciliationRunId;
                run.reconciliationRunKeyVal = "RETRY:" + last.reconciliationRunId + ":" + run.startedAt.format(KEY_TIME);
            }
            recon.insertRun(run);
            return null;
        });
        if (done != null) {
            item.put("skipped", "같은 기준일에 완료한 실행 있음");
            ctx.note("recons", item);
            return new Result(Outcome.SKIPPED, done.batchRunId, done.newExceptionCnt == null ? 0 : done.newExceptionCnt);
        }
        item.put("runId", run.reconciliationRunId);
        if (run.retryOfReconciliationRunId != null) item.put("retryOf", run.retryOfReconciliationRunId);
        try {
            tx.executeWithoutResult(st -> compare(s, run));
        } catch (RuntimeException e) {
            run.endedAt = now();
            run.failureReasonCd = e instanceof DataAccessException ? "RESULT_WRITE_FAILED" : "OTHER";
            String m = e.getClass().getSimpleName() + ": " + (e.getMessage() == null ? "" : e.getMessage().replaceAll("'[^']*'", "?"));
            run.failureCn = m.length() > 600 ? m.substring(0, 600) : m;
            tx.executeWithoutResult(st -> recon.failRun(run));
            item.put("failed", run.failureReasonCd);
            ctx.note("recons", item);
            return new Result(Outcome.failed(run.failureReasonCd), run.batchRunId, 0);
        }
        item.put("compared", run.actualComparisonCnt);
        item.put("differences", run.differenceCnt);
        item.put("new", run.newExceptionCnt);
        ctx.note("recons", item);
        return new Result(Outcome.SUCCESS, run.batchRunId, run.newExceptionCnt);
    }

    /** 비교·예외 등록·다시 찾기·완료 (한 트랜잭션, IC-343 A) */
    private void compare(Spec s, ReconRunRow run) {
        LocalDateTime cutoff = now();
        compareHook.accept(s.typeCd());
        List<ReconDiff> diffs = s.source().apply(run.reconciliationDt);
        int diffCnt = 0, newCnt = 0;
        long max = 0, total = 0;
        for (ReconDiff d : diffs) {
            if (d.firstBookQty == d.firstComparedQty) continue;
            diffCnt++;
            long abs = Math.abs((long) d.firstComparedQty - d.firstBookQty);
            max = Math.max(max, abs);
            total += abs;
            StockExceptionView ex = d.freebieStockId == null ? recon.lockChecking(s.typeCd(), d.stockId, d.inboundPlanId, d.bucketCd)
                    : recon.lockCheckingFreebie(s.typeCd(), d.freebieStockId, d.bucketCd);
            ReconExceptionWrite w = new ReconExceptionWrite();
            w.typeCd = s.typeCd();
            w.stockId = d.stockId;
            w.freebieStockId = d.freebieStockId;
            w.inboundPlanId = d.inboundPlanId;
            w.bucketCd = d.bucketCd;
            w.reconciliationDt = run.reconciliationDt;
            w.runId = run.reconciliationRunId;
            w.firstBookQty = d.firstBookQty;
            w.firstComparedQty = d.firstComparedQty;
            w.now = cutoff;
            if (ex == null) {
                recon.insertReconException(w);
                newCnt++;
            } else {
                w.stockExceptionId = ex.stockExceptionId;
                w.runDt = run.reconciliationDt;
                w.runCutoffAt = cutoff;
                recon.refindException(w);   // 지금 가리키는 실행이 더 늦으면 0행 (IC-344 A)
            }
        }
        run.comparisonCutoffAt = cutoff;
        run.endedAt = now();
        run.expectedComparisonCnt = diffs.size();
        run.actualComparisonCnt = diffs.size();
        run.skippedComparisonCnt = 0;
        run.differenceCnt = diffCnt;
        run.newExceptionCnt = newCnt;
        run.maxAbsDifferenceQty = max;
        run.totalAbsDifferenceQty = total;
        if (recon.completeRun(run) != 1) throw new IllegalStateException("대사 실행 " + run.reconciliationRunId + "이 실행 중이 아님");
    }

    /** 도착 확인 기한이 지났는데 다 오지 않은 열린 창고 이동마다 감시 신호 (확인 중 행이 있으면 다시 만들지 않음, IM-298 A) */
    private int signals() {
        LocalDateTime t = now();
        int c = 0;
        for (long planId : recon.overdueTransfers(t)) {
            if (recon.lockChecking(OVERDUE, null, planId, null) != null) continue;
            ReconExceptionWrite w = new ReconExceptionWrite();
            w.typeCd = OVERDUE;
            w.inboundPlanId = planId;
            w.now = t;
            recon.insertSignal(w);
            c++;
        }
        return c;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
