package com.shop.batch.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchJobs;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.admin.BatchViews.Accepted;
import com.shop.batch.admin.BatchViews.JobView;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.order.service.OrderDailyCheckService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 배치 운영 API (배치 BT-57 A, 구현 IM-429 A~IM-437 A). 시각 2026-12-06(일) 12:00 KST 고정, 정기 실행은 꺼 두고 작업을 직접·API로 부른다.
 * 관리자 1 admin.root(최고 관리자), 21 wh.ich(물류, 배치 권한 없음). 작업 수·테스트 데이터 실행 번호는 시드가 바뀌어도 되게 DB에서 찾는다
 * (실행 중 행, 건너뜀 행, 재실행 한 쌍).
 * 실행 행·작업 행은 커밋되므로 끝나면 이번 실행 행을 지우고 작업 행을 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, BatchAdminTest.FixedClock.class})
class BatchAdminTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDate TODAY = NOW.toLocalDate();
    static final long ROOT = 1;
    static final String PW = "Shop!Pass2026";
    static final String CHECK = "ORD_DAILY_CHECK";

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(ZonedDateTime.of(NOW, KST).toInstant(), KST);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired BatchAdminService service;
    @Autowired BatchJobs jobs;
    @Autowired BatchRunner runner;
    @Autowired OrderDailyCheckService orderCheck;
    @Autowired @Qualifier("batchManualExecutor") ThreadPoolTaskExecutor executor;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxRun, maxSession, maxCode, maxSend;
    List<Map<String, Object>> savedJobs, savedAdmins;

    @BeforeEach
    void save() {
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        savedJobs = jdbc.queryForList("SELECT BATCH_JOB_ID, USE_YN, USE_STATUS_CHANGED_AT, STOP_REASON_CN, LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, CURRENT_BATCH_RUN_ID, LAST_ALERTED_AT,"
                + " LAST_ALERT_REASON_CD, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_BATCH_JOB");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 21)");
    }

    @AfterEach
    void restore() throws Exception {
        idle();
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ? ORDER BY BATCH_RUN_ID DESC", maxRun);
        restoreRows("SYS_BATCH_JOB", "BATCH_JOB_ID", savedJobs);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    // ---------------------------------------------------------------- 조회

    @Test
    @DisplayName("작업 목록: 작업 행 전부, 코드가 있는 작업만 runnable(앱 배치 37개, 이름으로 부르는 DB 프로시저 20개, 소셜 연결 폐기 재시도 IM-929 A, 회원 보관 정리 BT-78 A, 재판매 의심 보류 알림 IM-853 C, 알림 기한 감시 IM-534 A, 시스템 매일 검증 IM-547 A, 공통코드 매일 검증 IM-566 A), 마지막 실행과 실행 이력·재실행 묶음 조회")
    void listJobs() {
        List<JobView> list = service.jobs();
        assertThat(list).hasSize(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_JOB WHERE DELETED_AT IS NULL", Integer.class));
        assertThat(jobs.codes()).hasSize(37);
        assertThat(list.stream().filter(j -> j.runnable).map(j -> j.jobCd).toList())
                .allMatch(c -> jobs.contains(c) || BatchAdminService.PROCEDURES.containsKey(c));
        // 작업 행이 서버 코드보다 먼저 온 것 (3차 상품평, 18번이 만든다). 코드가 오면 이 목록에서 빼야 통과한다. 그 밖의 작업은 모두 코드가 있다 (구현 IM-600 A~IM-610 A)
        assertThat(list).filteredOn(j -> !j.runnable).extracting(j -> j.jobCd).containsExactlyInAnyOrder(
                "PRM_REVIEW_AGGREGATE", "PRM_REVIEW_PURGE", "PRM_REVIEW_DAILY_CHECK", "PRM_REVIEW_HELPFUL_APPLY", "PRM_REVIEW_TEMP_MEASURE_MONITOR",
                // 고객센터, 상품 알림, 기획전 (3차, 9번의 V97·V101·V104). 서버를 만드는 세션이 뺀다
                "CLM_INQUIRY_DEADLINE_MONITOR", "CLM_INQUIRY_AUTO_CLOSE", "CLM_INQUIRY_PURGE", "MBR_PRODUCT_NOTIFICATION_SEND", "MBR_PRODUCT_NOTIFICATION_PURGE",
                "PRM_DISPLAY_PUBLISH", "PRM_DISPLAY_PURGE", "PRM_DISPLAY_DAILY_CHECK");
        assertThat(BatchAdminService.PROCEDURES).hasSize(20);
        long running = runningRun();
        String runningJob = jdbc.queryForObject("SELECT j.JOB_CD FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"
                + " WHERE r.BATCH_RUN_ID = ?", String.class, running);
        assertThat(list.stream().filter(j -> runningJob.equals(j.jobCd)).findFirst().orElseThrow().lastRun.batchRunId).isEqualTo(running);
        assertThat(service.job(runningJob).recentRuns).extracting(r -> r.batchRunId).contains(running);
        Map<String, Object> pair = jdbc.queryForMap("SELECT BATCH_RUN_ID, RERUN_OF_BATCH_RUN_ID FROM SYS_BATCH_RUN WHERE RERUN_OF_BATCH_RUN_ID IS NOT NULL"
                + " ORDER BY BATCH_RUN_ID LIMIT 1");
        long child = ((Number) pair.get("BATCH_RUN_ID")).longValue(), parent = ((Number) pair.get("RERUN_OF_BATCH_RUN_ID")).longValue();
        assertThat(service.run(child).rerunOfBatchRunId).isEqualTo(parent);
        assertThat(service.run(parent).reruns).extracting(r -> r.batchRunId).contains(child);
        LocalDate d = jdbc.queryForObject("SELECT DATE(STARTED_AT) FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", LocalDate.class, child);
        assertThat(service.runs(null, null, d, d, 1, 50).totalCnt())
                .isEqualTo(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_RUN WHERE DATE(STARTED_AT) = ?", Long.class, d));
        assertError(() -> service.runs(null, null, LocalDate.of(2026, 1, 1), TODAY, null, null), ErrorCode.BATCH_QUERY_INVALID);
    }

    // ---------------------------------------------------------------- 수동 실행

    @Test
    @DisplayName("앱 배치 수동 실행: 계기 MANUAL·관리자·기준 일자 오늘, 같은 날 다시 수동 실행 409, 기준 일자 검사")
    void manualAppRun() throws Exception {
        Accepted a = service.manualRun(CHECK, null, ROOT);
        assertThat(a.executionTriggerCd()).isEqualTo("MANUAL");
        assertThat(a.baseDt()).isEqualTo(TODAY);
        idle();
        Map<String, Object> r = lastRun(CHECK);
        assertThat(r.get("EXECUTION_TRIGGER_CD")).isEqualTo("MANUAL");
        assertThat(((Number) r.get("EXECUTED_BY_ADMIN_USER_ID")).longValue()).isEqualTo(ROOT);
        assertThat(r.get("BASE_DT").toString()).isEqualTo("2026-12-06");
        assertThat(r.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
        assertError(() -> service.manualRun(CHECK, null, ROOT), ErrorCode.BATCH_ALREADY_RAN);
        assertError(() -> service.manualRun("PRD_DAILY_CHECK", TODAY.minusDays(1), ROOT), ErrorCode.BATCH_BASE_DATE_INVALID);
        assertError(() -> service.manualRun("PAY_MONITOR", TODAY, ROOT), ErrorCode.BATCH_BASE_DATE_INVALID);
        assertError(() -> service.manualRun("SYS_STAT_DAILY_AGGREGATE", TODAY, ROOT), ErrorCode.BATCH_BASE_DATE_INVALID);
        assertError(() -> service.manualRun("NO_SUCH_JOB", null, ROOT), ErrorCode.BATCH_JOB_NOT_FOUND);
        // 코드가 없는 작업: 1차에는 없어 작업 코드를 잠시 바꿔 시험한다 (끝나면 restore가 되돌림)
        jdbc.update("UPDATE SYS_BATCH_JOB SET JOB_CD = 'TEST_NO_CODE' WHERE JOB_CD = 'ORD_TEN_YEAR_PURGE'");
        try {
            assertError(() -> service.manualRun("TEST_NO_CODE", null, ROOT), ErrorCode.BATCH_JOB_NOT_IMPLEMENTED);
        } finally {
            jdbc.update("UPDATE SYS_BATCH_JOB SET JOB_CD = 'ORD_TEN_YEAR_PURGE' WHERE JOB_CD = 'TEST_NO_CODE'");
        }
        String runningJob = jdbc.queryForObject("SELECT j.JOB_CD FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"
                + " WHERE r.BATCH_RUN_ID = ?", String.class, runningRun());
        assertError(() -> service.manualRun(runningJob, null, ROOT), ErrorCode.BATCH_JOB_RUNNING);
        jdbc.update("UPDATE SYS_BATCH_JOB SET USE_YN = 'N', USE_STATUS_CHANGED_AT = NOW(6), STOP_REASON_CN = '테스트 중지' WHERE JOB_CD = 'PAY_DAILY_CHECK'");
        assertError(() -> service.manualRun("PAY_DAILY_CHECK", null, ROOT), ErrorCode.BATCH_JOB_DISABLED);
    }

    @Test
    @DisplayName("정기 앱 배치: 하루 한 번 작업은 기준 일자 오늘을 채우고, 같은 날 두 번째 정기 실행은 건너뜀 행만")
    void scheduledBaseDate() {
        BatchRunRow first = orderCheck.dailyCheck();
        assertThat(first.executionTriggerCd).isEqualTo("SCHEDULED");
        assertThat(first.baseDt).isEqualTo(TODAY);
        assertThat(first.batchRunStatusCd).isEqualTo("SUCCEEDED");
        BatchRunRow second = orderCheck.dailyCheck();
        assertThat(second.batchRunStatusCd).isEqualTo("SKIPPED");
        assertThat(second.errorSummaryCn).contains("같은 기준 일자");
        BatchRunRow monitor = runner.run("PAY_MONITOR", ctx -> { });
        assertThat(monitor.baseDt).isNull();
    }

    @Test
    @DisplayName("DB 이벤트 작업 수동 실행: 프로시저가 계기 MANUAL·관리자·기준 일자를 남김, 같은 날 다시 409")
    void manualDbRun() throws Exception {
        service.manualRun("SYS_RETENTION_PURGE", null, ROOT);
        idle();
        Map<String, Object> r = lastRun("SYS_RETENTION_PURGE");
        assertThat(r.get("EXECUTION_TRIGGER_CD")).isEqualTo("MANUAL");
        assertThat(((Number) r.get("EXECUTED_BY_ADMIN_USER_ID")).longValue()).isEqualTo(ROOT);
        assertThat(r.get("BASE_DT").toString()).isEqualTo("2026-12-06");
        assertThat(r.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
        assertError(() -> service.manualRun("SYS_RETENTION_PURGE", null, ROOT), ErrorCode.BATCH_ALREADY_RAN);
    }

    // ---------------------------------------------------------------- 재실행

    @Test
    @DisplayName("재실행: 원래 실행을 가리키고 차수 + 1·기준 일자 복사, 같은 실행 다시 409, 마지막 시도만, 실행 중·건너뜀 409, DB 이벤트도")
    void rerun() throws Exception {
        service.manualRun(CHECK, null, ROOT);
        idle();
        long a = ((Number) lastRun(CHECK).get("BATCH_RUN_ID")).longValue();
        Accepted acc = service.rerun(a, ROOT);
        assertThat(acc.executionTriggerCd()).isEqualTo("RERUN");
        idle();
        Map<String, Object> b = lastRun(CHECK);
        assertThat(b.get("EXECUTION_TRIGGER_CD")).isEqualTo("RERUN");
        assertThat(((Number) b.get("RERUN_OF_BATCH_RUN_ID")).longValue()).isEqualTo(a);
        assertThat(((Number) b.get("ATTEMPT_SN")).intValue()).isEqualTo(2);
        assertThat(b.get("BASE_DT").toString()).isEqualTo("2026-12-06");
        assertThat(b.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
        assertError(() -> service.rerun(a, ROOT), ErrorCode.BATCH_RUN_NOT_RERUNNABLE);
        long bId = ((Number) b.get("BATCH_RUN_ID")).longValue();
        service.rerun(bId, ROOT);
        idle();
        assertThat(((Number) lastRun(CHECK).get("ATTEMPT_SN")).intValue()).isEqualTo(3);
        assertError(() -> service.rerun(runningRun(), ROOT), ErrorCode.BATCH_RUN_NOT_RERUNNABLE);   // 실행 중
        long skipped = jdbc.queryForObject("SELECT MIN(BATCH_RUN_ID) FROM SYS_BATCH_RUN WHERE BATCH_RUN_STATUS_CD = 'SKIPPED'", Long.class);
        assertError(() -> service.rerun(skipped, ROOT), ErrorCode.BATCH_RUN_NOT_RERUNNABLE);   // 건너뜀
        assertError(() -> service.rerun(999_999, ROOT), ErrorCode.BATCH_RUN_NOT_FOUND);
        // DB 이벤트 작업도 프로시저가 원래 실행·차수를 남긴다 (IM-433 A)
        service.manualRun("SYS_NOTIFICATION_PURGE", null, ROOT);
        idle();
        long p = ((Number) lastRun("SYS_NOTIFICATION_PURGE").get("BATCH_RUN_ID")).longValue();
        service.rerun(p, ROOT);
        idle();
        Map<String, Object> pr = lastRun("SYS_NOTIFICATION_PURGE");
        assertThat(pr.get("EXECUTION_TRIGGER_CD")).isEqualTo("RERUN");
        assertThat(((Number) pr.get("RERUN_OF_BATCH_RUN_ID")).longValue()).isEqualTo(p);
        assertThat(((Number) pr.get("ATTEMPT_SN")).intValue()).isEqualTo(2);
        assertThat(pr.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성: 같은 작업 수동 실행 두 건 → 실제 실행은 하나, 다른 하나는 409 또는 건너뜀 행")
    void concurrentManualRuns() throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> fs = new ArrayList<>();
        for (int i = 0; i < 2; i++) fs.add(ex.submit(() -> { go.await(); return outcome(() -> service.manualRun(CHECK, null, ROOT)); }));
        go.countDown();
        List<String> outs = new ArrayList<>();
        for (Future<String> f : fs) outs.add(f.get(30, TimeUnit.SECONDS));
        ex.shutdown();
        idle();
        assertThat(outs).contains("OK");
        assertThat(Set.of("OK", "BATCH_ALREADY_RAN", "BATCH_JOB_RUNNING")).containsAll(outs);
        List<String> statuses = jdbc.queryForList("SELECT r.BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"
                + " WHERE j.JOB_CD = ? AND r.BATCH_RUN_ID > ?", String.class, CHECK, maxRun);
        assertThat(statuses.stream().filter(s -> !"SKIPPED".equals(s)).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성: 정기 실행이 도는 중 수동 실행 409, 끝난 뒤에는 같은 날이라 409(재실행만)")
    void manualWhileScheduled() throws Exception {
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        ExecutorService ex = Executors.newSingleThreadExecutor();
        Future<BatchRunRow> f = ex.submit(() -> runner.run(CHECK, ctx -> {
            started.countDown();
            try { release.await(30, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }));
        assertThat(started.await(30, TimeUnit.SECONDS)).isTrue();
        assertError(() -> service.manualRun(CHECK, null, ROOT), ErrorCode.BATCH_JOB_RUNNING);
        release.countDown();
        assertThat(f.get(30, TimeUnit.SECONDS).batchRunStatusCd).isEqualTo("SUCCEEDED");
        ex.shutdown();
        assertError(() -> service.manualRun(CHECK, null, ROOT), ErrorCode.BATCH_ALREADY_RAN);
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 배치 권한 없는 물류 담당 403, 최고 관리자 조회 200·수동 실행 202")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{1, 21})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        Login wh = login("wh.ich", 21);
        mvc.perform(wh.with(get("/api/admin/batch-jobs"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login root = login("admin.root", 1);
        mvc.perform(root.with(get("/api/admin/batch-jobs"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_JOB WHERE DELETED_AT IS NULL", Integer.class)));
        mvc.perform(root.with(get("/api/admin/batch-runs/" + runningRun()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.batchRunStatusCd").value("RUNNING"));
        mvc.perform(root.with(post("/api/admin/batch-jobs/" + CHECK + "/runs")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.executionTriggerCd").value("MANUAL"));
        idle();
        mvc.perform(root.with(post("/api/admin/batch-jobs/" + CHECK + "/runs")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BATCH_ALREADY_RAN"));
    }

    // ---------------------------------------------------------------- 도우미

    /** 수동 실행 스레드가 맡은 일을 모두 끝낼 때까지 */
    private void idle() throws InterruptedException {
        for (int i = 0; i < 600; i++) {
            var pool = executor.getThreadPoolExecutor();
            if (pool.getActiveCount() == 0 && pool.getQueue().isEmpty()) return;
            Thread.sleep(50);
        }
        throw new AssertionError("수동 실행이 끝나지 않음");
    }

    /** 테스트 데이터의 실행 중 행 (배치 감시 사례) */
    private long runningRun() {
        return jdbc.queryForObject("SELECT MIN(BATCH_RUN_ID) FROM SYS_BATCH_RUN WHERE BATCH_RUN_STATUS_CD = 'RUNNING'", Long.class);
    }

    private Map<String, Object> lastRun(String jobCd) {
        return jdbc.queryForMap("SELECT r.* FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"
                + " WHERE j.JOB_CD = ? ORDER BY r.BATCH_RUN_ID DESC LIMIT 1", jobCd);
    }

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login(String loginId, long adminId) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}")).andExpect(status().isNoContent());
        return l;
    }

    private static String phone(long id) {
        return String.format("0109000%04d", id);
    }

    private static String outcome(Runnable r) {
        try {
            r.run();
            return "OK";
        } catch (BusinessException e) {
            return e.code().name();
        }
    }

    private static void assertError(Runnable r, ErrorCode code) {
        try {
            r.run();
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return;
        }
        throw new AssertionError("오류가 나지 않음: " + code);
    }

    private void restoreRows(String table, String pk, List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            List<String> cols = r.keySet().stream().filter(c -> !c.equals(pk)).toList();
            List<Object> args = new ArrayList<>(cols.stream().map(r::get).toList());
            args.add(r.get(pk));
            jdbc.update("UPDATE " + table + " SET " + String.join(", ", cols.stream().map(c -> c + " = ?").toList()) + " WHERE " + pk + " = ?", args.toArray());
        }
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }
}
