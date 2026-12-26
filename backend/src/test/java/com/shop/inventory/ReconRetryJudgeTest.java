package com.shop.inventory;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchLaunch;
import com.shop.batch.BatchMonitorService;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.inventory.service.InventoryReconService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실패한 재고 대사의 자동 재시도 (재고 IC-336 A·IC-337 A, 구현 IM-295 A·IM-296 A: tools/pdfgen/policy/inv_content.py 551~553줄, db/migration/V8__inv.sql 478·495줄).
 * 대사는 (유형, 대상)마다 따로 끝난다. 실패한 대사만 새 실행으로 다시 견주고, 완료한 대사는 그대로 둔다. 견주지 않은 대사를 성공으로 보이지 않는다.
 * 12-07 01:00 정기 실행이 실패하고 01:20에 재시도한다(기준일 12-06). 차이는 이천 현재고 1의 할당 수량을 1 늘려 만든다.
 * 무엇을 다시 견줬는지는 대사 서비스가 시험용으로 열어 둔 비교 동작(setCompareHook)이 받은 유형으로 본다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ReconRetryJudgeTest.Clocks.class})
class ReconRetryJudgeTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime FIRST = LocalDateTime.of(2026, 12, 7, 1, 0), RETRY = LocalDateTime.of(2026, 12, 7, 1, 20), LAST = LocalDateTime.of(2026, 12, 7, 1, 40);
    static final String BASE_DT = "2026-12-06";
    static final long ICH_STOCK = 1;
    static final String COMMIT = "INTERNAL_RECONCILIATION_COMMITMENT", PLAN = "INTERNAL_RECONCILIATION_INBOUND_PLAN", TRANSFER = "INTERNAL_RECONCILIATION_TRANSFER";
    static final List<String> ALL = List.of(COMMIT, PLAN, TRANSFER);

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>(FIRST.atZone(KST).toInstant());

        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }

        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MovableClock judgeReconClock() { return new MovableClock(); }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired InventoryReconService reconService;
    @Autowired BatchMonitorService monitor;

    /** 비교를 시작한 유형 (차례대로), 비교를 실패시킬 유형 */
    final List<String> compared = new CopyOnWriteArrayList<>();
    final Set<String> failing = ConcurrentHashMap.newKeySet();

    long maxRecon, maxExc, maxSend, maxRun;
    List<Map<String, Object>> savedStocks, savedJobs;

    @BeforeEach
    void save() {
        clock.set(FIRST);
        maxRecon = max("RECONCILIATION_RUN_ID", "INV_RECONCILIATION_RUN");
        maxExc = max("STOCK_EXCEPTION_ID", "INV_STOCK_EXCEPTION");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        savedStocks = jdbc.queryForList("SELECT STOCK_ID, ALLOCATED_QTY, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM INV_STOCK");
        savedJobs = jdbc.queryForList("SELECT BATCH_JOB_ID, AUTO_RETRY_CNT, AUTO_RETRY_INTERVAL_MINUTE_CNT, LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, CURRENT_BATCH_RUN_ID,"
                + " LAST_ALERTED_AT, LAST_ALERT_REASON_CD, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_BATCH_JOB");
        compared.clear();
        failing.clear();
        reconService.setCompareHook(t -> {
            compared.add(t);
            if (failing.contains(t)) throw new IllegalStateException("시험이 만든 대사 실패");
        });
    }

    @AfterEach
    void restore() {
        reconService.setCompareHook(null);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxExc);
        jdbc.update("DELETE FROM INV_RECONCILIATION_RUN WHERE RECONCILIATION_RUN_ID > ?", maxRecon);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ? ORDER BY BATCH_RUN_ID DESC", maxRun);   // 재실행이 원래 실행을 가리킨다
        restoreRows("INV_STOCK", "STOCK_ID", savedStocks);
        restoreRows("SYS_BATCH_JOB", "BATCH_JOB_ID", savedJobs);
    }

    /** 앞 실행이 이 알림을 요청한 수 (받는 관리자마다 1건) */
    private int alerts(BatchRunRow r) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND SEND_ATTEMPT_SN = 1 AND SEND_KEY_VAL LIKE ?",
                Integer.class, maxSend, "SYS_BATCH_MONITOR_ALERT:%:CHECK_VIOLATION:RECON:" + r.batchRunId + ":%");
    }

    private int allAlerts() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND SEND_KEY_VAL LIKE 'SYS_BATCH_MONITOR_ALERT:%:RECON:%'", Integer.class, maxSend);
    }

    @Test
    @DisplayName("[판정] 앞 실행이 예외를 남기고 알림 전에 죽었으면 재시도가 한 번 알리고, 실행 중으로 남은 대사는 실패로 닫고 다시 견준다")
    void crashBeforeAlert() {
        breakAllocation();
        reconService.setCompareHook(t -> {
            compared.add(t);
            if (PLAN.equals(t)) throw new StackOverflowError("시험: 프로세스가 죽은 것처럼");   // RuntimeException이 아니라 대사의 실패 처리를 지나친다
        });
        BatchRunRow first = null;
        try { first = reconService.recon(); } catch (Throwable e) { System.out.println("[판정] 밖으로 나온 오류 " + e.getClass().getSimpleName()); }
        if (first == null) {
            first = new BatchRunRow();
            first.batchRunId = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
            first.baseDt = java.time.LocalDate.of(2026, 12, 7);
            first.attemptSn = 1;
        }
        System.out.println("[판정] 앞 실행 " + storedStatus(first) + ", 대사 " + statuses(COMMIT) + statuses(PLAN) + statuses(TRANSFER) + ", 알림 " + allAlerts());
        assertThat(exceptions(COMMIT)).isEqualTo(1);
        int before = alerts(first);
        jdbc.update("UPDATE SYS_BATCH_RUN SET BATCH_RUN_STATUS_CD = 'ABORTED', ENDED_AT = LAST_PROGRESS_AT WHERE BATCH_RUN_ID = ? AND BATCH_RUN_STATUS_CD = 'RUNNING'", first.batchRunId);
        jdbc.update("UPDATE SYS_BATCH_JOB SET LOCK_EXPIRES_AT = NULL, LOCK_OWNER_INSTANCE_NM = NULL, CURRENT_BATCH_RUN_ID = NULL WHERE JOB_CD = ?", InventoryReconService.JOB);
        reconService.setCompareHook(compared::add);
        compared.clear();
        BatchRunRow retry = retry(first, RETRY);
        assertThat(compared).contains(PLAN).doesNotContain(COMMIT);
        assertThat(completed(PLAN)).hasSize(1);
        assertThat(statuses(PLAN)).doesNotContain("RUNNING");
        assertThat(exceptions(COMMIT)).isEqualTo(1);
        assertThat(alerts(first)).as("예외를 만든 실행의 알림 (재시도 전 " + before + ")").isPositive();
        assertThat(alerts(retry)).as("재시도가 새로 찾은 것은 없다").isZero();
        int sent = allAlerts();
        retry(retry, LAST);
        assertThat(allAlerts()).as("한 번 더 돌려도 다시 알리지 않는다").isEqualTo(sent);
    }

    @Test
    @DisplayName("[판정] 앞 실행이 이미 알렸으면 재시도는 같은 예외를 다시 알리지 않는다")
    void alertIsNotRepeated() {
        breakAllocation();
        failing.add(PLAN);
        BatchRunRow first = reconService.recon();
        int sent = alerts(first);
        assertThat(sent).isPositive();
        failing.clear();
        BatchRunRow again = retry(first, RETRY);
        assertThat(alerts(first)).isEqualTo(sent);
        assertThat(alerts(again)).isZero();
    }

    @Test
    @DisplayName("[판정] 자정을 넘긴 재시도도 처음 기준일(12-06)로 견주고, 그날의 정기 실행은 새 기준일(12-07)로 따로 돈다")
    void retryAfterMidnight() {
        failing.add(PLAN);
        BatchRunRow first = reconService.recon();
        failing.clear();
        retry(first, LocalDateTime.of(2026, 12, 8, 0, 10));
        assertThat(statuses(PLAN)).containsExactly("FAILED", "COMPLETED");
        clock.set(LocalDateTime.of(2026, 12, 8, 1, 0));
        reconService.recon();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_RECONCILIATION_RUN WHERE RECONCILIATION_RUN_ID > ? AND RECONCILIATION_DT = '2026-12-07' AND RECONCILIATION_RUN_STATUS_CD = 'COMPLETED'"
                + " AND EXECUTION_TRIGGER_CD = 'SCHEDULED'", Integer.class, maxRecon)).isEqualTo(3);
        assertThat(statuses(PLAN)).as("앞 기준일은 그대로").containsExactly("FAILED", "COMPLETED");
    }

    // ---------------------------------------------------------------- 도우미

    /** 이천 현재고의 할당이 확보 합계보다 1 많게 */
    private void breakAllocation() {
        jdbc.update("UPDATE INV_STOCK SET ALLOCATED_QTY = ALLOCATED_QTY + 1 WHERE STOCK_ID = ?", ICH_STOCK);
    }

    /** 자동 재시도와 같은 계기로 다시 돌린다 (배치 BT-15 A) */
    private BatchRunRow retry(BatchRunRow of, LocalDateTime at) {
        clock.set(at);
        BatchRunRow r = BatchRunner.withLaunch(BatchLaunch.autoRetry(of.baseDt, of.batchRunId, of.attemptSn), reconService::recon);
        assertThat(r).as("재시도가 시작됨").isNotNull();
        assertThat(r.batchRunStatusCd).as(r.errorSummaryCn).isNotEqualTo("SKIPPED");
        return r;
    }

    private List<Map<String, Object>> runs(String type) {
        return jdbc.queryForList("SELECT * FROM INV_RECONCILIATION_RUN WHERE RECONCILIATION_RUN_ID > ? AND RECONCILIATION_TYPE_CD = ? AND RECONCILIATION_DT = ?"
                + " ORDER BY RECONCILIATION_RUN_ID", maxRecon, type, BASE_DT);
    }

    private List<Map<String, Object>> completed(String type) {
        return runs(type).stream().filter(r -> "COMPLETED".equals(r.get("RECONCILIATION_RUN_STATUS_CD"))).toList();
    }

    private List<Object> statuses(String type) {
        return runs(type).stream().map(r -> r.get("RECONCILIATION_RUN_STATUS_CD")).toList();
    }

    private String storedStatus(BatchRunRow r) {
        return jdbc.queryForObject("SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, r.batchRunId);
    }

    private int exceptions(String type) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ? AND STOCK_EXCEPTION_TYPE_CD = ?", Integer.class, maxExc, type);
    }

    private List<Map<String, Object>> exceptionRows() {
        return jdbc.queryForList("SELECT * FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ? AND STOCK_EXCEPTION_TYPE_CD IN (?, ?, ?) ORDER BY STOCK_EXCEPTION_ID",
                maxExc, COMMIT, PLAN, TRANSFER);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    private void restoreRows(String table, String pk, List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            List<String> cols = r.keySet().stream().filter(c -> !c.equals(pk)).toList();
            List<Object> args = new ArrayList<>();
            cols.forEach(c -> args.add(r.get(c)));
            args.add(r.get(pk));
            jdbc.update("UPDATE " + table + " SET " + cols.stream().map(c -> c + " = ?").collect(Collectors.joining(", ")) + " WHERE " + pk + " = ?", args.toArray());
        }
    }
}
