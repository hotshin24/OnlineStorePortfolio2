package com.shop.batch.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchMonitorService;
import com.shop.batch.admin.BatchAdminService.Settings;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.admin.BatchViews.Accepted;
import com.shop.batch.admin.BatchViews.JobView;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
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
 * 배치 작업 운영 칸 (배치 BT-10 A·BT-12 A, 구현 IM-654 A~IM-657 A): 사용 중지·재개, 한도·담당 관리자, 하루 1행 건너뜀, 멈춘 작업 알림.
 * 시각은 2026-12-06(일) 12:00 KST에서 시작해 옮긴다. 테스트 데이터의 서면 재발송 작업은 12-05 08:55부터 멈춰 있다(담당 관리자 7).
 * 커밋된 실행·발송·작업 로그 행을 지우고 작업 행을 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, BatchJobSettingsTest.Clocks.class})
class BatchJobSettingsTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String PW = "Shop!Pass2026";
    static final String JOB = "PAY_MONITOR", STOPPED = "ORD_WRITTEN_NOTICE_RESEND";

    static class MovableClock extends Clock {
        final java.util.concurrent.atomic.AtomicReference<java.time.Instant> at = new java.util.concurrent.atomic.AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public java.time.Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired BatchAdminService service;
    @Autowired BatchRunner runner;
    @Autowired BatchMonitorService monitor;
    @Autowired @Qualifier("batchManualExecutor") ThreadPoolTaskExecutor executor;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxRun, maxSession, maxCode, maxSend, maxLog;
    List<Map<String, Object>> savedJobs, savedRuns, savedAdmins;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxLog = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        savedJobs = jdbc.queryForList("SELECT BATCH_JOB_ID, USE_YN, USE_STATUS_CHANGED_AT, STOP_REASON_CN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT,"
                + " RESPONSIBLE_ADMIN_USER_ID, LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, CURRENT_BATCH_RUN_ID, LAST_ALERTED_AT,"
                + " LAST_ALERT_REASON_CD, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_BATCH_JOB");
        savedRuns = jdbc.queryForList("SELECT BATCH_RUN_ID, BATCH_RUN_STATUS_CD, ENDED_AT, ERROR_SUMMARY_CN, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_BATCH_RUN"
                + " WHERE BATCH_RUN_STATUS_CD = 'RUNNING'");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 21)");
    }

    @AfterEach
    void restore() throws Exception {
        idle();
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ? ORDER BY BATCH_RUN_ID DESC", maxRun);
        restoreRows("SYS_BATCH_JOB", "BATCH_JOB_ID", savedJobs);
        restoreRows("SYS_BATCH_RUN", "BATCH_RUN_ID", savedRuns);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    @Test
    @DisplayName("중지: 사유 필수, 감시는 못 멈춤, 멈춘 동안 건너뜀은 하루 1행(다음 날 다시 1행), 수동 실행 409. 재개하면 다시 돌고 사유가 비며 옛 화면의 재개는 409")
    void stopAndResume() {
        JobView before = service.job(JOB);
        assertThat(before.stoppable).isTrue();
        assertThat(service.job("BATCH_MONITOR").stoppable).isFalse();
        assertError(() -> service.stop("BATCH_MONITOR", "점검", null), ErrorCode.BATCH_JOB_STOP_NOT_ALLOWED);
        assertError(() -> service.stop(JOB, "  ", before.useStatusChangedAt), ErrorCode.BATCH_SETTING_INVALID);
        assertError(() -> service.stop(JOB, "가".repeat(501), before.useStatusChangedAt), ErrorCode.BATCH_SETTING_INVALID);
        JobView stopped = service.stop(JOB, " PG 점검 ", before.useStatusChangedAt);
        assertThat(stopped.useYn).isEqualTo("N");
        assertThat(stopped.stopReasonCn).isEqualTo("PG 점검");
        assertThat(stopped.useStatusChangedAt).isEqualTo(NOW);
        assertError(() -> service.stop(JOB, "또", stopped.useStatusChangedAt), ErrorCode.BATCH_JOB_CHANGED);

        assertThat(runner.run(JOB, ctx -> { }).batchRunStatusCd).isEqualTo("SKIPPED");
        clock.set(NOW.plusMinutes(5));
        assertThat(runner.run(JOB, ctx -> { })).isNull();
        assertThat(skips(JOB)).isEqualTo(1);
        clock.set(NOW.plusDays(1));
        assertThat(runner.run(JOB, ctx -> { }).batchRunStatusCd).isEqualTo("SKIPPED");
        assertThat(skips(JOB)).isEqualTo(2);
        assertError(() -> service.manualRun(JOB, null, 1), ErrorCode.BATCH_JOB_DISABLED);

        assertError(() -> service.resume(JOB, before.useStatusChangedAt), ErrorCode.BATCH_JOB_CHANGED);   // 중지 전 화면
        JobView on = service.resume(JOB, stopped.useStatusChangedAt);
        assertThat(on.useYn).isEqualTo("Y");
        assertThat(on.stopReasonCn).isNull();
        assertThat(runner.run(JOB, ctx -> { }).batchRunStatusCd).isEqualTo("SUCCEEDED");
    }

    @Test
    @DisplayName("재개 직후에는 멈춘 동안을 빠진 실행으로 알리지 않고, 재개 뒤 기대 간격 + 여유가 지나도 안 돌면 알림")
    void noMissedRunAfterResume() {
        long job = jobId(JOB);   // 5분마다
        runner.run(JOB, ctx -> { });
        JobView s = service.stop(JOB, "점검", service.job(JOB).useStatusChangedAt);
        clock.set(NOW.plusHours(5));
        service.resume(JOB, s.useStatusChangedAt);
        monitor.monitor();
        assertThat(sends(job, "MISSED_RUN")).isZero();
        clock.set(NOW.plusHours(6));
        monitor.monitor();
        assertThat(sends(job, "MISSED_RUN")).isPositive();
    }

    @Test
    @DisplayName("멈춘 지 24시간이 지나면 담당 관리자에게 하루 한 번: 같은 날 다시 감시해도 1건, 다음 24시간에 1건 더, 24시간 전이면 없음, 재개하면 없음")
    void stoppedReminder() {
        long old = jobId(STOPPED), fresh = jobId(JOB);
        service.stop(JOB, "방금 멈춤", service.job(JOB).useStatusChangedAt);
        BatchRunRow r = monitor.monitor();
        assertThat(sends(old, "STOPPED_TOO_LONG")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, r.batchRunId)).contains("stopped_too_long");
        assertThat(jdbc.queryForObject("SELECT ADMIN_USER_ID FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ?", Long.class,
                "SYS_BATCH_MONITOR_ALERT:" + old + ":STOPPED_TOO_LONG:%")).isEqualTo(7);
        assertThat(sends(fresh, "STOPPED_TOO_LONG")).isZero();
        clock.set(NOW.plusMinutes(5));
        monitor.monitor();
        assertThat(sends(old, "STOPPED_TOO_LONG")).isEqualTo(1);
        clock.set(NOW.plusHours(24));
        monitor.monitor();
        assertThat(sends(old, "STOPPED_TOO_LONG")).isEqualTo(2);
        assertThat(sends(fresh, "STOPPED_TOO_LONG")).isPositive();
        service.resume(STOPPED, service.job(STOPPED).useStatusChangedAt);
        clock.set(NOW.plusHours(48));
        monitor.monitor();
        assertThat(sends(old, "STOPPED_TOO_LONG")).isEqualTo(2);
    }

    @Test
    @DisplayName("한도·담당 관리자: 범위와 순서, 사용 중인 관리자만, 바뀐 값 없음 400, 담당 비우기")
    void settings() {
        JobView j = service.job(JOB);
        Settings seen = new Settings(j.executionLimitMinuteCnt, j.noProgressLimitMinuteCnt, j.responsibleAdminUserId);
        for (Settings bad : List.of(new Settings(0, 1, null), new Settings(1441, 10, null), new Settings(10, 11, null), new Settings(10, 0, null),
                new Settings(20, 10, 14L), new Settings(20, 10, 999_999L), seen))   // 14 퇴사 관리자
            assertError(() -> service.updateSettings(JOB, bad, seen), ErrorCode.BATCH_SETTING_INVALID);
        JobView n = service.updateSettings(JOB, new Settings(1440, 30, 7L), seen);
        assertThat(n.executionLimitMinuteCnt).isEqualTo(1440);
        assertThat(n.noProgressLimitMinuteCnt).isEqualTo(30);
        assertThat(n.responsibleAdminUserId).isEqualTo(7L);
        assertThat(n.responsibleAdminNm).isNotBlank();   // 담당 관리자 이름 (구현 IM-719 A)
        assertThat(service.activeAdmins()).anySatisfy(a -> assertThat(a.get("adminUserId")).isEqualTo(7L))
                .noneSatisfy(a -> assertThat(a.get("adminUserId")).isEqualTo(14L));   // 퇴사 14는 고를 값에 없음
        runner.run(JOB, ctx -> { });   // 실행이 작업 행 수정 일시를 바꿔도 충돌로 보지 않는다
        n = service.updateSettings(JOB, new Settings(20, 10, null), new Settings(1440, 30, 7L));
        assertThat(n.responsibleAdminUserId).isNull();
    }

    @Test
    @DisplayName("동시성: 실행이 도는 중 중지하면 그 실행은 끝까지 돌고 다음부터 건너뜀, 시작과 중지가 겹쳐도 오류 없이 멈춘 상태로 끝남")
    void stopWhileRunning() throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<BatchRunRow> f = ex.submit(() -> runner.run(JOB, ctx -> {
                started.countDown();
                try { release.await(30, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }));
            assertThat(started.await(30, TimeUnit.SECONDS)).isTrue();
            JobView s = service.stop(JOB, "점검", service.job(JOB).useStatusChangedAt);
            release.countDown();
            assertThat(f.get(30, TimeUnit.SECONDS).batchRunStatusCd).isEqualTo("SUCCEEDED");
            assertThat(service.job(JOB).lockExpiresAt).isNull();
            assertThat(runner.run(JOB, ctx -> { }).batchRunStatusCd).isEqualTo("SKIPPED");
            LocalDateTime seen = s.useStatusChangedAt;
            for (int i = 1; i <= 10; i++) {
                clock.set(NOW.plusMinutes(i));
                LocalDateTime on = service.resume(JOB, seen).useStatusChangedAt;
                CountDownLatch go = new CountDownLatch(1);
                Future<BatchRunRow> run = ex.submit(() -> { go.await(); return runner.run(JOB, ctx -> { }); });
                Future<JobView> stop = ex.submit(() -> { go.await(); return service.stop(JOB, "점검", on); });
                go.countDown();
                BatchRunRow r = run.get(30, TimeUnit.SECONDS);
                assertThat(r == null || "SUCCEEDED".equals(r.batchRunStatusCd)).isTrue();
                seen = stop.get(30, TimeUnit.SECONDS).useStatusChangedAt;
                JobView j = service.job(JOB);
                assertThat(j.useYn).isEqualTo("N");
                assertThat(j.currentBatchRunId).isNull();
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ? AND BATCH_RUN_STATUS_CD = 'RUNNING'", Long.class, maxRun)).isZero();
        } finally {
            ex.shutdownNow();
        }
    }

    @Test
    @DisplayName("동시성: 두 관리자가 같은 화면에서 한도를 고치면 한 명만 되고 다른 한 명은 409")
    void concurrentSettings() throws Exception {
        JobView j = service.job(JOB);
        Settings seen = new Settings(j.executionLimitMinuteCnt, j.noProgressLimitMinuteCnt, j.responsibleAdminUserId);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> fs = new ArrayList<>();
        for (int limit : new int[]{101, 102})
            fs.add(ex.submit(() -> { go.await(); return outcome(() -> service.updateSettings(JOB, new Settings(limit, 5, null), seen)); }));
        go.countDown();
        List<String> outs = new ArrayList<>();
        for (Future<String> f : fs) outs.add(f.get(30, TimeUnit.SECONDS));
        ex.shutdown();
        assertThat(outs).containsExactlyInAnyOrder("OK", "BATCH_JOB_CHANGED");
    }

    @Test
    @DisplayName("HTTP: 권한 없는 물류 담당 403, 최고 관리자 중지·재개·한도 200, 작업 로그 3행(대상 작업 행, 중지 사유)")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{1, 21})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        String url = "/api/admin/batch-jobs/" + JOB;
        mvc.perform(login("wh.ich", 21).with(post(url + "/stop")).contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"x\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login root = login("admin.root", 1);
        MvcResult r = mvc.perform(root.with(post(url + "/stop")).contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"PG 점검\", \"seenUseStatusChangedAt\": null}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.useYn").value("N")).andReturn();
        String at = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.useStatusChangedAt");
        mvc.perform(root.with(post(url + "/resume")).contentType(MediaType.APPLICATION_JSON).content("{\"seenUseStatusChangedAt\": \"" + at + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.useYn").value("Y"));
        JobView j = service.job(JOB);
        mvc.perform(root.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url + "/settings")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"to\": {\"executionLimitMinuteCnt\": 33, \"noProgressLimitMinuteCnt\": 3, \"responsibleAdminUserId\": 7}, \"seen\": {\"executionLimitMinuteCnt\": "
                        + j.executionLimitMinuteCnt + ", \"noProgressLimitMinuteCnt\": " + j.noProgressLimitMinuteCnt + ", \"responsibleAdminUserId\": " + j.responsibleAdminUserId + "}}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.executionLimitMinuteCnt").value(33));
        List<Map<String, Object>> logs = jdbc.queryForList("SELECT * FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID", maxLog);
        assertThat(logs).extracting(l -> l.get("ACTION_TYPE_CD")).containsExactly("STATUS_CHANGE", "STATUS_CHANGE", "UPDATE");
        assertThat(logs).allSatisfy(l -> assertThat(((Number) l.get("TARGET_ROW_ID")).longValue()).isEqualTo(j.batchJobId));
        assertThat(logs.get(0).get("REFERENCE_JSON").toString()).contains("PG 점검");
        assertThat(logs.get(2).get("REFERENCE_JSON").toString()).contains("before").contains("after");
    }

    // ---------------------------------------------------------------- 도우미

    private long jobId(String cd) {
        return jdbc.queryForObject("SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = ?", Long.class, cd);
    }

    private long skips(String cd) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID = ? AND BATCH_RUN_ID > ? AND BATCH_RUN_STATUS_CD = 'SKIPPED'", Long.class, jobId(cd), maxRun);
    }

    private long sends(long jobId, String reason) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ?", Long.class, "SYS_BATCH_MONITOR_ALERT:" + jobId + ":" + reason + ":%");
    }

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
