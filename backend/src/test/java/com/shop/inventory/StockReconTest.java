package com.shop.inventory;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.StockExceptionView;
import com.shop.inventory.service.InventoryReconService;
import com.shop.inventory.service.StockExceptionService;
import com.shop.inventory.service.StockExceptionService.Close;
import com.shop.inventory.service.StockTransferService;
import com.shop.inventory.service.StockTransferService.TransferView;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 재고 대사 본체와 창고 이동 감시 (구현 IM-293 A~IM-301 A). 내부 대사 ② 예약·할당, ③ 입고 예정 확보, ⑥ 창고 이동을 돌리고 재고 예외·대사 실행·알림을 본다.
 * 시각은 이동 가능한 시계(첫날 2026-12-06 12:00 → 기준일 12-05). 이천 현재고 1(코트 블랙 M), 부산 현재고 6. 관리자 7 md.kim, 21 wh.ich(이천), 22 wh.bsn(부산).
 * 모두 커밋되므로 끝나면 이번 행을 지우고 현재고·작업 행을 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, StockReconTest.Clocks.class})
class StockReconTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime DAY1 = LocalDateTime.of(2026, 12, 6, 12, 0), DAY2 = LocalDateTime.of(2026, 12, 7, 1, 0), DAY4 = LocalDateTime.of(2026, 12, 9, 1, 0);
    static final long ICH = 1, BSN = 2, ICH_STOCK = 1, BSN_STOCK = 6;
    static final String PW = "Shop!Pass2026";
    static final String COMMIT = "INTERNAL_RECONCILIATION_COMMITMENT", PLAN = "INTERNAL_RECONCILIATION_INBOUND_PLAN", TRANSFER = "INTERNAL_RECONCILIATION_TRANSFER";

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();

        void set(LocalDateTime t) {
            at.set(t.atZone(KST).toInstant());
        }

        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(DAY1);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired InventoryReconService reconService;
    @Autowired StockExceptionService exceptions;
    @Autowired StockTransferService transfers;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxRecon, maxExc, maxPlan, maxLedger, maxSend, maxRun, maxSession, maxCode, maxLog, maxAction;
    List<Map<String, Object>> savedStocks, savedAdmins, savedJobs;

    @BeforeEach
    void save() {
        clock.set(DAY1);
        reconService.setCompareHook(null);
        maxRecon = max("RECONCILIATION_RUN_ID", "INV_RECONCILIATION_RUN");
        maxExc = max("STOCK_EXCEPTION_ID", "INV_STOCK_EXCEPTION");
        maxPlan = max("INBOUND_PLAN_ID", "INV_INBOUND_PLAN");
        maxLedger = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        savedStocks = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY, RESERVED_QTY, ALLOCATED_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT,"
                + " STOCK_QUANTITY_CHANGED_AT, LAST_PRODUCTION_INBOUND_AT, LAST_OUTBOUND_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM INV_STOCK");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 21, 22)");
        savedJobs = jdbc.queryForList("SELECT BATCH_JOB_ID, LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, CURRENT_BATCH_RUN_ID, LAST_ALERTED_AT, LAST_ALERT_REASON_CD,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_BATCH_JOB");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        reconService.setCompareHook(null);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxExc);
        jdbc.update("DELETE FROM INV_RECONCILIATION_RUN WHERE RECONCILIATION_RUN_ID > ?", maxRecon);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedger);
        jdbc.update("DELETE FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID > ?", maxPlan);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        restoreRows("INV_STOCK", "STOCK_ID", savedStocks);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        restoreRows("SYS_BATCH_JOB", "BATCH_JOB_ID", savedJobs);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    // ---------------------------------------------------------------- 통합

    @Test
    @DisplayName("테스트 데이터: 대사 4개 모두 완료·MATCHED 또는 NO_TARGET, 기준일 12-05·키 SCHED, 새 예외·알림 없음, 같은 날 다시 돌리면 건너뜀")
    void matchedOnTestdata() {
        BatchRunRow b = reconService.recon();
        assertThat(b.batchRunStatusCd).isEqualTo("SUCCEEDED");
        List<Map<String, Object>> runs = runs();
        assertThat(runs).hasSize(4);
        assertThat(runs).extracting(r -> r.get("RECONCILIATION_TYPE_CD")).containsExactlyInAnyOrder(
                COMMIT, PLAN, TRANSFER, "INTERNAL_RECONCILIATION_FREEBIE");
        assertThat(runs).allSatisfy(r -> {
            assertThat(r.get("RECONCILIATION_RUN_STATUS_CD")).isEqualTo("COMPLETED");
            assertThat(r.get("RUN_OUTCOME_CD")).isIn("MATCHED", "NO_TARGET");
            assertThat(r.get("RECONCILIATION_DT").toString()).isEqualTo("2026-12-05");
            assertThat((String) r.get("RECONCILIATION_RUN_KEY_VAL")).startsWith("SCHED:").endsWith(":2026-12-05");
            assertThat(((Number) r.get("BATCH_RUN_ID")).longValue()).isEqualTo(b.batchRunId);
        });
        assertThat(newExceptions()).isZero();
        assertThat(sends()).isZero();
        reconService.recon();
        assertThat(runs()).hasSize(4);
    }

    @Test
    @DisplayName("차이: ② 할당 +1, ③ 확보 수량 +1, ⑥ 출발 캐시 +1 → 예외 3건·실행 수치·알림 → 다음 날 다시 찾기(마지막 칸·행 버전) → 맞춘 뒤엔 행 유지·사라짐 표시 → 도착 기한 감시 → 처리")
    void differencesRefindAndSignals() {
        TransferView t = dispatched(3);
        jdbc.update("UPDATE INV_STOCK SET ALLOCATED_QTY = ALLOCATED_QTY + 1 WHERE STOCK_ID = ?", ICH_STOCK);
        jdbc.update("UPDATE INV_INBOUND_PLAN SET COMMITTED_QTY = 1, TRANSFER_SHIPPED_QTY = 4 WHERE INBOUND_PLAN_ID = ?", t.inboundPlanId());
        int alloc = qty("ALLOCATED_QTY", ICH_STOCK);
        reconService.recon();

        Map<String, Map<String, Object>> byType = runs().stream().collect(Collectors.toMap(r -> (String) r.get("RECONCILIATION_TYPE_CD"), r -> r));
        for (String type : List.of(COMMIT, PLAN, TRANSFER))
            assertThat(byType.get(type)).as(type).containsEntry("RUN_OUTCOME_CD", "DIFFERENCE_FOUND")
                    .containsEntry("DIFFERENCE_CNT", 1).containsEntry("NEW_EXCEPTION_CNT", 1).containsEntry("MAX_ABS_DIFFERENCE_QTY", 1L);
        StockExceptionView c = exc(COMMIT);
        assertThat(c.stockId).isEqualTo(ICH_STOCK);
        assertThat(c.reconciliationBucketCd).isEqualTo("ALLOCATED");
        assertThat(c.firstBookQty).isEqualTo(alloc);
        assertThat(c.firstComparedQty).isEqualTo(alloc - 1);
        assertThat(c.warehouseId).isEqualTo(ICH);
        assertThat(exc(PLAN)).satisfies(e -> {
            assertThat(e.inboundPlanId).isEqualTo(t.inboundPlanId());
            assertThat(e.reconciliationBucketCd).isEqualTo("INBOUND_PLAN_COMMITTED");
            assertThat(e.firstBookQty).isEqualTo(1);
            assertThat(e.firstComparedQty).isZero();
            assertThat(e.warehouseId).isEqualTo(ICH);
        });
        assertThat(exc(TRANSFER)).satisfies(e -> {
            assertThat(e.reconciliationBucketCd).isEqualTo("TRANSFER_SHIPPED");
            assertThat(e.firstBookQty).isEqualTo(4);
            assertThat(e.firstComparedQty).isEqualTo(3);
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND SEND_KEY_VAL LIKE '%:RECON:%'", Integer.class, maxSend)).isPositive();

        // 다음 날: 할당 +1 더 → 다시 찾음 (처음 칸 그대로, 마지막 칸·행 버전)
        clock.set(DAY2);
        jdbc.update("UPDATE INV_STOCK SET ALLOCATED_QTY = ALLOCATED_QTY + 1 WHERE STOCK_ID = ?", ICH_STOCK);
        reconService.recon();
        StockExceptionView c2 = exceptions.detail(c.stockExceptionId);
        assertThat(c2.firstBookQty).isEqualTo(alloc);
        assertThat(c2.lastBookQty).isEqualTo(alloc + 1);
        assertThat(c2.lastDifferenceQty).isEqualTo(-2);
        assertThat(c2.rowVer).isEqualTo(1);
        assertThat(c2.lastReconciliationRunId).isNotEqualTo(c.firstReconciliationRunId);
        assertThat(c2.reconciliationDt).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(c2.outdated).isFalse();
        assertThat(newExceptions()).isEqualTo(3);

        // 맞춘 뒤 (12-09): 예외는 확인 중 그대로, 최근 대사에서 사라짐 표시, 도착 기한(12-08 12:00) 지남 신호
        clock.set(DAY4);
        jdbc.update("UPDATE INV_STOCK SET ALLOCATED_QTY = ALLOCATED_QTY - 2 WHERE STOCK_ID = ?", ICH_STOCK);
        jdbc.update("UPDATE INV_INBOUND_PLAN SET COMMITTED_QTY = 0, TRANSFER_SHIPPED_QTY = 3 WHERE INBOUND_PLAN_ID = ?", t.inboundPlanId());
        reconService.recon();
        StockExceptionView c3 = exceptions.detail(c.stockExceptionId);
        assertThat(c3.stockExceptionStatusCd).isEqualTo("CHECKING");
        assertThat(c3.outdated).isTrue();
        StockExceptionView sig = exc(InventoryReconService.OVERDUE);
        assertThat(sig.inboundPlanId).isEqualTo(t.inboundPlanId());
        assertThat(sig.reconciliationBucketCd).isNull();
        reconService.recon();   // 같은 날 다시: 대사는 건너뛰고 신호는 다시 만들지 않음
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ? AND STOCK_EXCEPTION_TYPE_CD = ?",
                Integer.class, maxExc, InventoryReconService.OVERDUE)).isEqualTo(1);

        // 처리: 대사는 조정 없음, 신호는 처리 완료, 서로 바꾸면 409
        assertError(() -> as(21, () -> exceptions.close(sig.stockExceptionId, Close.NO_ADJUSTMENT, "x", sig.rowVer)), ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT);
        assertError(() -> as(21, () -> exceptions.close(c3.stockExceptionId, Close.RESOLVED, "x", c3.rowVer)), ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT);
        assertError(() -> as(21, () -> exceptions.close(c3.stockExceptionId, Close.NO_ADJUSTMENT, " ", c3.rowVer)), ErrorCode.STOCK_EXCEPTION_INPUT_INVALID);
        StockExceptionView done = as(21, () -> exceptions.close(sig.stockExceptionId, Close.RESOLVED, "운송사 확인, 12-09 도착 예정", sig.rowVer));
        assertThat(done.stockExceptionStatusCd).isEqualTo("RESOLVED");
        assertThat(done.processedByAdminUserId).isEqualTo(21L);
        assertThat(done.processedAt).isEqualTo(DAY4);
        assertError(() -> as(21, () -> exceptions.close(sig.stockExceptionId, Close.RESOLVED, "다시", done.rowVer)), ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT);
    }

    @Test
    @DisplayName("대사 하나 실패: ③만 실패 행(사유·내용, 새 예외 수 NULL), ②⑥은 완료. 다시 돌리면 실패한 것을 다시 견주는 것은 ReconRetryTest")
    void oneReconFails() {
        reconService.setCompareHook(t -> { if (PLAN.equals(t)) throw new IllegalStateException("시험 실패 'secret'"); });
        BatchRunRow b = reconService.recon();
        assertThat(b.failureCnt).isEqualTo(1);
        Map<String, Map<String, Object>> byType = runs().stream().collect(Collectors.toMap(r -> (String) r.get("RECONCILIATION_TYPE_CD"), r -> r));
        assertThat(byType.get(PLAN)).containsEntry("RECONCILIATION_RUN_STATUS_CD", "FAILED").containsEntry("FAILURE_REASON_CD", "OTHER")
                .containsEntry("NEW_EXCEPTION_CNT", null);
        assertThat((String) byType.get(PLAN).get("FAILURE_CN")).contains("시험 실패").doesNotContain("secret");
        assertThat(byType.get(COMMIT)).containsEntry("RECONCILIATION_RUN_STATUS_CD", "COMPLETED");
        assertThat(byType.get(TRANSFER)).containsEntry("RECONCILIATION_RUN_STATUS_CD", "COMPLETED");
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성: 관리자가 연 예외(행 버전 0)를 그 사이 배치가 다시 찾아 고치면 옛 행 버전 저장은 409, 다시 읽은 행 버전으로는 조정 없음")
    void staleRowVersionAfterRefind() {
        jdbc.update("UPDATE INV_STOCK SET ALLOCATED_QTY = ALLOCATED_QTY + 1 WHERE STOCK_ID = ?", ICH_STOCK);
        reconService.recon();
        StockExceptionView opened = exc(COMMIT);
        assertThat(opened.rowVer).isZero();
        clock.set(DAY2);
        reconService.recon();
        try {
            as(21, () -> exceptions.close(opened.stockExceptionId, Close.NO_ADJUSTMENT, "시차로 판단", opened.rowVer));
            throw new AssertionError("행 버전 충돌이 나지 않음");
        } catch (RowVersionConflictException expected) {
            // 기대한 충돌
        }
        StockExceptionView fresh = exceptions.detail(opened.stockExceptionId);
        StockExceptionView done = as(21, () -> exceptions.close(fresh.stockExceptionId, Close.NO_ADJUSTMENT, "시차로 판단", fresh.rowVer));
        assertThat(done.stockExceptionStatusCd).isEqualTo("NO_ADJUSTMENT");
        assertThat(done.rowVer).isEqualTo(fresh.rowVer + 1);
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 재고 권한 없는 MD 403, 부산 담당의 이천 예외 조정 없음 403, 이천 담당 목록·조정 없음 200, 대사 실행 목록 200")
    void http() throws Exception {
        jdbc.update("UPDATE INV_STOCK SET ALLOCATED_QTY = ALLOCATED_QTY + 1 WHERE STOCK_ID = ?", ICH_STOCK);
        reconService.recon();
        StockExceptionView e = exc(COMMIT);
        String hash = passwords.encode(PW);
        for (long id : new long[]{7, 21, 22})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        String body = "{\"handlingCn\": \"실사 결과 차이 없음\", \"rowVer\": " + e.rowVer + "}";
        String url = "/api/admin/stock-exceptions/" + e.stockExceptionId + "/no-adjustment";
        Login kim = login("md.kim", 7);
        mvc.perform(kim.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login bsn = login("wh.bsn", 22);
        mvc.perform(bsn.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        Login ich = login("wh.ich", 21);
        mvc.perform(ich.with(get("/api/admin/stock-exceptions?status=CHECKING")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.stockExceptionId == " + e.stockExceptionId + ")]").exists());
        mvc.perform(ich.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.stockExceptionStatusCd").value("NO_ADJUSTMENT"));
        mvc.perform(ich.with(get("/api/admin/stock-reconciliation-runs?from=2026-12-05&to=2026-12-05")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4)); // 밤 판 32281cdac: 기존 3종 + 사은품 대사
        // 끝난 작업만 1행씩: 403·400과 같은 키의 재전송은 남지 않는다
        assertThat(works()).containsExactly("재고 예외 조정 없음:INV_STOCK_EXCEPTION");
    }

    // ---------------------------------------------------------------- 도우미

    /** 부산 → 이천 이동을 등록하고 n장 출발 (넘길 확보 없음). 재고를 기록 없이 20장으로 채우므로 재고 = 기록 합계 규칙(STB-52)에도 걸린다 */
    private TransferView dispatched(int n) {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 20, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?), SOLD_OUT_AT = NULL WHERE STOCK_ID = ?",
                DAY1.minusDays(30), BSN_STOCK);
        TransferView t = as(22, () -> transfers.register(1, BSN, ICH, n + 2, LocalDate.of(2026, 12, 8)));
        as(22, () -> transfers.dispatch(t.inboundPlanId(), n));
        return t;
    }

    private List<Map<String, Object>> runs() {
        LocalDate dt = LocalDateTime.now(clock).toLocalDate().minusDays(1);
        return jdbc.queryForList("SELECT * FROM INV_RECONCILIATION_RUN WHERE RECONCILIATION_RUN_ID > ? AND RECONCILIATION_DT = ? ORDER BY RECONCILIATION_RUN_ID",
                maxRecon, dt);
    }

    private StockExceptionView exc(String type) {
        Long id = jdbc.queryForObject("SELECT MIN(STOCK_EXCEPTION_ID) FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ? AND STOCK_EXCEPTION_TYPE_CD = ?",
                Long.class, maxExc, type);
        assertThat(id).as(type + " 예외").isNotNull();
        return exceptions.detail(id);
    }

    private int newExceptions() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", Integer.class, maxExc);
    }

    private int sends() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND SEND_KEY_VAL LIKE 'SYS_BATCH_MONITOR_ALERT:%'",
                Integer.class, maxSend);
    }

    private int qty(String col, long id) {
        return jdbc.queryForObject("SELECT " + col + " FROM INV_STOCK WHERE STOCK_ID = ?", Integer.class, id);
    }

    private static <T> T as(long admin, java.util.function.Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(admin), work);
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

    private static void assertError(Runnable r, ErrorCode code) {
        try {
            r.run();
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return;
        }
        throw new AssertionError("오류가 나지 않음: " + code);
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

    /** 이 시험이 남긴 작업 로그: 작업:대상 테이블 (SY-7 A, STB-85) */
    private List<String> works() {
        return jdbc.queryForList("SELECT CONCAT(REFERENCE_JSON ->> '$.\"작업\"', ':', TARGET_TABLE_NM) FROM SYS_ADMIN_ACTION_LOG"
                + " WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID", String.class, maxAction);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }
}
