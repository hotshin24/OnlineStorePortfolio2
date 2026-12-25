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
@Import({TestcontainersConfiguration.class, ReconRetryTest.Clocks.class})
class ReconRetryTest {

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
        MovableClock reconRetryClock() { return new MovableClock(); }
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

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("첫 실행에서 실패한 대사는 재시도에서 다시 견준다: 할당이 1 어긋난 채 실패했으면 재시도가 차이를 찾아 재고 예외 1건을 남긴다")
    void failedReconIsComparedAgain() {
        breakAllocation();
        failing.add(COMMIT);
        BatchRunRow first = reconService.recon();
        assertThat(first.batchRunStatusCd).isEqualTo("PARTIALLY_FAILED");
        assertThat(statuses(COMMIT)).containsExactly("FAILED");
        assertThat(exceptions(COMMIT)).as("실패한 대사는 예외를 남기지 않는다").isZero();

        failing.clear();
        compared.clear();
        BatchRunRow retry = retry(first, RETRY);

        assertThat(compared).as("재시도에서 견준 대사").contains(COMMIT);
        assertThat(completed(COMMIT)).as("기준일 12-06의 완료한 실행").hasSize(1);
        assertThat(completed(COMMIT).getFirst()).containsEntry("RUN_OUTCOME_CD", "DIFFERENCE_FOUND").containsEntry("DIFFERENCE_CNT", 1).containsEntry("NEW_EXCEPTION_CNT", 1);
        assertThat(exceptions(COMMIT)).isEqualTo(1);
        assertThat(retry.batchRunStatusCd).isEqualTo("SUCCEEDED");
    }

    @Test
    @DisplayName("성공한 대사는 재시도에서 다시 하지 않는다: 실패한 입고 예정 대사만 다시 견주고, 완료한 두 대사의 실행과 재고 예외는 그대로")
    void completedReconsAreNotRepeated() {
        breakAllocation();
        failing.add(PLAN);
        BatchRunRow first = reconService.recon();
        List<Map<String, Object>> done = List.of(completed(COMMIT).getFirst(), completed(TRANSFER).getFirst());
        List<Map<String, Object>> exceptions = exceptionRows();
        assertThat(exceptions).hasSize(1);

        failing.clear();
        compared.clear();
        retry(first, RETRY);

        assertThat(compared).as("재시도에서 견준 대사").containsExactly(PLAN);
        assertThat(completed(PLAN)).hasSize(1);
        assertThat(List.of(completed(COMMIT).getFirst(), completed(TRANSFER).getFirst())).isEqualTo(done);
        assertThat(statuses(COMMIT)).containsExactly("COMPLETED");
        assertThat(statuses(TRANSFER)).containsExactly("COMPLETED");
        assertThat(exceptionRows()).as("이미 찾은 재고 예외").isEqualTo(exceptions);
    }

    @Test
    @DisplayName("재시도에서도 실패하면 성공으로 적지 않는다. 그다음 재시도가 견주어 끝내야 성공이다")
    void failedRetryIsNotSuccess() {
        failing.add(PLAN);
        BatchRunRow first = reconService.recon();

        compared.clear();
        BatchRunRow second = retry(first, RETRY);
        assertThat(compared).containsExactly(PLAN);
        assertThat(completed(PLAN)).isEmpty();
        assertThat(second.batchRunStatusCd).as("두 번째도 견주지 못한 재시도").isIn("FAILED", "PARTIALLY_FAILED");
        assertThat(storedStatus(second)).isEqualTo(second.batchRunStatusCd);

        failing.clear();
        compared.clear();
        BatchRunRow third = retry(second, LAST);
        assertThat(compared).containsExactly(PLAN);
        assertThat(completed(PLAN)).hasSize(1);
        assertThat(third.batchRunStatusCd).isEqualTo("SUCCEEDED");
    }

    @Test
    @DisplayName("재시도가 성공이면 세 대사 모두 그 기준일의 완료한 실행이 있어야 한다: 세 대사가 모두 실패한 뒤의 재시도")
    void successMeansEverythingCompared() {
        failing.addAll(ALL);
        BatchRunRow first = reconService.recon();
        for (String t : ALL) assertThat(completed(t)).as(t).isEmpty();
        assertThat(first.batchRunStatusCd).isNotEqualTo("SUCCEEDED");

        failing.clear();
        compared.clear();
        BatchRunRow retry = retry(first, RETRY);

        assertThat(compared).containsExactlyInAnyOrderElementsOf(ALL);
        for (String t : ALL) assertThat(completed(t)).as(t).hasSize(1);
        assertThat(retry.batchRunStatusCd).isEqualTo("SUCCEEDED");
    }

    @Test
    @DisplayName("재시도의 기록 (IC-336 A·IC-337 A): 새 키의 실행이고 계기는 실패 재실행, 다시 돌린 실행은 실패한 그 실행이다. 실패한 실행의 기록은 지우거나 고치지 않는다")
    void retryIsRecordedAsRetry() {
        failing.add(PLAN);
        BatchRunRow first = reconService.recon();
        Map<String, Object> failed = runs(PLAN).getFirst();
        assertThat(failed).containsEntry("RECONCILIATION_RUN_STATUS_CD", "FAILED").containsEntry("EXECUTION_TRIGGER_CD", "SCHEDULED");

        failing.clear();
        retry(first, RETRY);

        List<Map<String, Object>> runs = runs(PLAN);
        assertThat(runs).hasSize(2);
        assertThat(runs.getFirst()).as("실패한 실행").isEqualTo(failed);
        Map<String, Object> again = runs.getLast();
        assertThat(again).containsEntry("RECONCILIATION_RUN_STATUS_CD", "COMPLETED").containsEntry("EXECUTION_TRIGGER_CD", "RETRY")
                .containsEntry("RETRY_OF_RECONCILIATION_RUN_ID", failed.get("RECONCILIATION_RUN_ID"));
        assertThat(again.get("RECONCILIATION_RUN_KEY_VAL")).isNotEqualTo(failed.get("RECONCILIATION_RUN_KEY_VAL"));
        assertThat((String) again.get("RECONCILIATION_RUN_KEY_VAL")).startsWith("RETRY:" + failed.get("RECONCILIATION_RUN_ID") + ":");
        assertThat(again.get("RECONCILIATION_DT").toString()).as("같은 기준일").isEqualTo(BASE_DT);
    }

    @Test
    @DisplayName("배치 감시가 하는 자동 재시도도 같다: 실패 20분 뒤 감시가 돌면 사람 없이 실패한 대사만 다시 견준다")
    void automaticRetryByMonitor() throws Exception {
        // 시험 자료에 있는 다른 작업의 실패가 함께 재시도되지 않게 한다
        jdbc.update("UPDATE SYS_BATCH_JOB SET AUTO_RETRY_CNT = 0, AUTO_RETRY_INTERVAL_MINUTE_CNT = NULL WHERE JOB_CD <> ?", InventoryReconService.JOB);
        assertThat(jdbc.queryForObject("SELECT AUTO_RETRY_CNT FROM SYS_BATCH_JOB WHERE JOB_CD = ?", Integer.class, InventoryReconService.JOB)).as("자동 재시도 횟수").isPositive();
        failing.add(PLAN);
        BatchRunRow first = reconService.recon();

        failing.clear();
        compared.clear();
        clock.set(RETRY);
        monitor.monitor();
        Map<String, Object> retry = null;
        for (int i = 0; i < 300 && retry == null; i++) {
            List<Map<String, Object>> r = jdbc.queryForList("SELECT BATCH_RUN_STATUS_CD, EXECUTED_BY_ADMIN_USER_ID FROM SYS_BATCH_RUN"
                    + " WHERE RERUN_OF_BATCH_RUN_ID = ? AND BATCH_RUN_STATUS_CD <> 'RUNNING'", first.batchRunId);
            if (r.isEmpty()) Thread.sleep(100); else retry = r.getFirst();
        }
        assertThat(retry).as("감시가 시작한 재시도").isNotNull().containsEntry("EXECUTED_BY_ADMIN_USER_ID", null);
        assertThat(compared).containsExactly(PLAN);
        assertThat(completed(PLAN)).hasSize(1);
        assertThat(retry).containsEntry("BATCH_RUN_STATUS_CD", "SUCCEEDED");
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
