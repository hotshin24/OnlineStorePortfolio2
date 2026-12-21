package com.shop.inventory;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.service.StockCommitmentService.ReserveLine;
import com.shop.inventory.service.GradeStandardService;
import com.shop.inventory.service.GradeStandardService.Input;
import com.shop.inventory.service.StockCommitmentService;
import com.shop.inventory.service.StockRowService;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 재고 등급 기준 발행·적용·취소·미리 보기 (구현 IM-632 A~IM-638 A). 테스트 데이터의 "등급 없음" 기준(ID 4)은 안전 재고 2·리오더 3(보관 센터도 같음), 적용 완료.
 * 등급 없음 현재고 중 SKU 9(이천·부산)에 수량을 넣어 본다. 작성 권한은 물류 21, 승인 권한은 최고 관리자 1.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class GradeStandardTest {

    static final long SKU = 9, ICH = 1, BSN = 2, REQ = 21, ROOT = 1, BASE = 4;
    static final String PW = "Shop!Pass2026";
    static final String STOCK_COLS = "STOCK_ID, SOLD_OUT_AT, FIRST_GENERAL_ORDERABLE_AT, NORMAL_QTY, RESERVED_QTY, STOCK_QUANTITY_CHANGED_AT, SAFETY_STOCK_QTY, SAFETY_STOCK_MANUAL_YN,"
            + " REORDER_POINT_QTY, REORDER_POINT_MANUAL_YN, STOCK_GRADE_CD, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT";

    @Autowired JdbcTemplate jdbc;
    @Autowired GradeStandardService service;
    @Autowired StockCommitmentService commitments;
    @Autowired StockRowService rows;
    @Autowired TransactionTemplate tx;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxStd, maxSession, maxCode, maxLog, maxRun;
    List<Map<String, Object>> savedStocks, savedStd, savedAdmins, savedJob;

    @BeforeEach
    void save() {
        maxStd = max("STOCK_GRADE_STANDARD_ID", "INV_STOCK_GRADE_STANDARD");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        savedStocks = jdbc.queryForList("SELECT " + STOCK_COLS + " FROM INV_STOCK");
        savedStd = jdbc.queryForList("SELECT STOCK_GRADE_STANDARD_ID, APPLY_START_DT, APPLY_END_DT, USE_YN, DEFAULTS_APPLIED_AT, DEFAULTS_APPLIED_STOCK_CNT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT"
                + " FROM INV_STOCK_GRADE_STANDARD");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 7, 21)");
        savedJob = jdbc.queryForList("SELECT BATCH_JOB_ID, CURRENT_BATCH_RUN_ID, LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT"
                + " FROM SYS_BATCH_JOB WHERE JOB_CD = 'INV_GRADE_STANDARD_APPLY'");
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 5, SAFETY_STOCK_QTY = 2, REORDER_POINT_QTY = 3, FIRST_GENERAL_ORDERABLE_AT = '2026-12-01 10:00:00' WHERE SKU_ID = 9 AND WAREHOUSE_ID = 1");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID >= 9000");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID >= 9000");
        jdbc.update("DELETE FROM INV_STOCK_GRADE_STANDARD WHERE STOCK_GRADE_STANDARD_ID > ? ORDER BY STOCK_GRADE_STANDARD_ID DESC", maxStd);
        restoreRows("INV_STOCK_GRADE_STANDARD", "STOCK_GRADE_STANDARD_ID", savedStd);
        restoreRows("INV_STOCK", "STOCK_ID", savedStocks);
        restoreRows("SYS_BATCH_JOB", "BATCH_JOB_ID", savedJob);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    private static LocalDate today() {
        return LocalDate.now();
    }

    private static Input in(LocalDate start, int safety, Integer reorder, int storageSafety, Integer storageReorder) {
        return new Input(start, safety, reorder, storageSafety, storageReorder, "DEFAULT_QTY_CHANGE", null, null, BASE);
    }

    private Map<String, Object> publish(Input in) {
        return ActorContext.callAs(Actor.admin(ROOT), () -> service.register(ROOT, REQ, in));
    }

    private String stock(long warehouseId) {
        return jdbc.queryForObject("SELECT CONCAT_WS(':', SAFETY_STOCK_QTY, COALESCE(REORDER_POINT_QTY, 'NULL'), GENERAL_ORDERABLE_QTY, IF(SOLD_OUT_AT IS NULL, 'ON', 'OUT')) FROM INV_STOCK"
                + " WHERE SKU_ID = 9 AND WAREHOUSE_ID = ?", String.class, warehouseId);
    }

    @Test
    @DisplayName("오늘 시작: 미리 보기와 같은 결과로 바로 적용, 품절 시작 일시, 수동 지정·A등급 현재고는 그대로, 생성은 요청 관리자·승인은 부른 관리자, 직전 버전은 어제로 끝남")
    void publishToday() {
        jdbc.update("UPDATE INV_STOCK SET SAFETY_STOCK_MANUAL_YN = 'Y', SAFETY_STOCK_QTY = 1 WHERE SKU_ID = 10 AND WAREHOUSE_ID = 1");
        List<Map<String, Object>> graded = jdbc.queryForList("SELECT STOCK_ID, SAFETY_STOCK_QTY, REORDER_POINT_QTY FROM INV_STOCK WHERE STOCK_GRADE_CD IS NOT NULL ORDER BY STOCK_ID");
        assertThat(graded).isNotEmpty();
        Map<String, Object> pv = service.preview(5, null, 0, null);
        assertThat((List<?>) pv.get("newSoldOutSkus")).anySatisfy(r -> assertThat(((Map<?, ?>) r).get("skuId")).isEqualTo(9L));
        assertThat(stock(ICH)).isEqualTo("2:3:3:ON");   // 미리 보기는 바꾸지 않는다

        Map<String, Object> r = publish(in(today(), 5, null, 0, null));
        assertThat(r.get("versionStatus")).isEqualTo("CURRENT");
        assertThat(r.get("createdBy")).isEqualTo("21");
        assertThat(r.get("approvedByAdminUserId")).isEqualTo(1L);
        assertThat(((Number) r.get("defaultsAppliedStockCnt")).longValue()).isEqualTo(((Number) pv.get("changedStockCnt")).longValue()).isPositive();
        assertThat(stock(ICH)).isEqualTo("5:NULL:0:OUT");
        assertThat(stock(BSN)).startsWith("0:NULL:");
        assertThat(jdbc.queryForObject("SELECT CONCAT(SAFETY_STOCK_QTY, ':', COALESCE(REORDER_POINT_QTY, 'NULL')) FROM INV_STOCK WHERE SKU_ID = 10 AND WAREHOUSE_ID = 1", String.class)).isEqualTo("1:NULL");
        assertThat(jdbc.queryForList("SELECT STOCK_ID, SAFETY_STOCK_QTY, REORDER_POINT_QTY FROM INV_STOCK WHERE STOCK_GRADE_CD IS NOT NULL ORDER BY STOCK_ID")).isEqualTo(graded);
        assertThat(service.detail(BASE).get("versionStatus")).isEqualTo("ENDED");
        assertThat(service.detail(BASE).get("applyEndDt").toString()).isEqualTo(today().minusDays(1).toString());

        // 새 SKU의 현재고 행은 새 기본값
        jdbc.update("DELETE FROM INV_STOCK WHERE SKU_ID = 11 AND WAREHOUSE_ID = 1");
        ActorContext.callAs(Actor.admin(REQ), () -> tx.execute(s -> { rows.createForSku(11); return null; }));
        assertThat(jdbc.queryForObject("SELECT SAFETY_STOCK_QTY FROM INV_STOCK WHERE SKU_ID = 11 AND WAREHOUSE_ID = 1", Integer.class)).isEqualTo(5);
        jdbc.update("UPDATE INV_STOCK SET STOCK_ID = ? WHERE SKU_ID = 11 AND WAREHOUSE_ID = 1", savedId(11, ICH));

        // 같은 날 다시는 안 되고(같은 시작일), 내일부터 낮추면 된다. 배치가 적용하면 품절이 풀린다
        long id = ((Number) r.get("gradeStandardId")).longValue();
        assertError(() -> publish(new Input(today(), 1, null, 0, null, "DEFAULT_QTY_CHANGE", null, null, id)), ErrorCode.GRADE_STANDARD_CONFLICT);
        publish(new Input(today().plusDays(1), 1, 2, 0, null, "DEFAULT_QTY_CHANGE", null, null, id));
        assertThat(stock(ICH)).isEqualTo("5:NULL:0:OUT");
        shiftDays(1);
        assertThat(run()).isEqualTo("SUCCEEDED");
        assertThat(stock(ICH)).isEqualTo("1:2:4:ON");
    }

    @Test
    @DisplayName("미래 버전: 등록만 하고 현재고는 그대로, 시작일 배치가 한 번만 적용, 빠진 날은 다음 날 적용, 시작한 버전은 취소할 수 없음")
    void publishFuture() {
        Map<String, Object> r = publish(in(today().plusDays(3), 4, 6, 1, 2));
        long id = ((Number) r.get("gradeStandardId")).longValue();
        assertThat(r.get("versionStatus")).isEqualTo("SCHEDULED");
        assertThat(r.get("defaultsAppliedAt")).isNull();
        assertThat(stock(ICH)).isEqualTo("2:3:3:ON");
        assertThat(service.detail(BASE).get("versionStatus")).isEqualTo("CURRENT");
        assertThat(run()).isEqualTo("SUCCEEDED");   // 아직 시작 전: 바뀌는 것 없음
        assertThat(stock(ICH)).isEqualTo("2:3:3:ON");
        assertError(() -> publish(in(today().plusDays(9), 3, null, 0, null)), ErrorCode.GRADE_STANDARD_CONFLICT);   // 시작 전 버전은 하나만

        shiftDays(4);   // 시작 다음 날 처음 도는 배치
        assertThat(run()).isEqualTo("SUCCEEDED");
        assertThat(stock(ICH)).isEqualTo("4:6:1:ON");
        assertThat(stock(BSN)).startsWith("1:2:");
        Object at = service.detail(id).get("defaultsAppliedAt");
        jdbc.update("UPDATE INV_STOCK SET SAFETY_STOCK_QTY = 3 WHERE SKU_ID = 9 AND WAREHOUSE_ID = 1");
        run();
        assertThat(stock(ICH)).startsWith("3:");   // 이미 적용한 버전은 다시 적용하지 않는다
        assertThat(service.detail(id).get("defaultsAppliedAt")).isEqualTo(at);
        assertError(() -> cancel(id), ErrorCode.GRADE_STANDARD_CONFLICT);
    }

    @Test
    @DisplayName("시작 전 취소: 사용 안 함으로 남고 직전 버전이 계속 유효, 같은 시작일은 다시 쓸 수 없고 다른 날은 됨, 두 번 취소 409")
    void cancelFuture() {
        long id = ((Number) publish(in(today().plusDays(3), 30, null, 0, null)).get("gradeStandardId")).longValue();
        assertThat(cancel(id).get("versionStatus")).isEqualTo("CANCELED");
        assertThat(service.detail(BASE).get("applyEndDt")).isNull();
        assertError(() -> cancel(id), ErrorCode.GRADE_STANDARD_CONFLICT);
        assertError(() -> cancel(BASE), ErrorCode.GRADE_STANDARD_CONFLICT);
        assertError(() -> cancel(1), ErrorCode.GRADE_STANDARD_NOT_FOUND);   // A 등급 기준은 1차에 조회만
        assertError(() -> publish(in(today().plusDays(3), 3, null, 0, null)), ErrorCode.GRADE_STANDARD_CONFLICT);
        assertThat(publish(in(today().plusDays(2), 3, null, 0, null)).get("versionStatus")).isEqualTo("SCHEDULED");
        shiftDays(4);
        assertThat(run()).isEqualTo("SUCCEEDED");
        assertThat(stock(ICH)).isEqualTo("3:NULL:2:ON");   // 취소한 30이 아니라 3
    }

    @Test
    @DisplayName("입력 검사: 지난 날짜, 음수, 사유와 상세, 재검토 예정일, 화면에서 본 버전, 자기 승인. 조회는 네 등급과 재검토 지난 기준")
    void validation() {
        assertError(() -> publish(in(today().minusDays(1), 3, null, 0, null)), ErrorCode.GRADE_STANDARD_INVALID);
        assertError(() -> publish(in(today(), -1, null, 0, null)), ErrorCode.GRADE_STANDARD_INVALID);
        for (String reason : new String[]{"INITIAL", "BAND_CHANGE", "OTHER", "CORRECTION"})
            assertError(() -> publish(new Input(today(), 3, null, 0, null, reason, " ", null, BASE)), ErrorCode.GRADE_STANDARD_INVALID);
        assertError(() -> publish(new Input(today().plusDays(2), 3, null, 0, null, "DEFAULT_QTY_CHANGE", null, today(), BASE)), ErrorCode.GRADE_STANDARD_INVALID);
        assertError(() -> publish(new Input(today(), 3, null, 0, null, "DEFAULT_QTY_CHANGE", null, null, 3L)), ErrorCode.GRADE_STANDARD_CONFLICT);
        assertError(() -> service.register(ROOT, ROOT, in(today(), 3, null, 0, null)), ErrorCode.STOCK_SELF_APPROVAL);
        assertError(() -> service.list("D", false), ErrorCode.GRADE_STANDARD_INVALID);
        assertThat(service.list(null, false).stream().map(x -> x.get("standardGradeCd")).distinct().toList()).containsExactly("A", "B", "C", "NONE");
        assertThat(service.list("A", false)).hasSize(2);
        jdbc.update("UPDATE INV_STOCK_GRADE_STANDARD SET REVIEW_DUE_DT = '2026-11-30' WHERE STOCK_GRADE_STANDARD_ID = 4");
        try {
            assertThat(service.list(null, true)).singleElement().satisfies(x -> assertThat(x.get("gradeStandardId")).isEqualTo(BASE));
        } finally {
            jdbc.update("UPDATE INV_STOCK_GRADE_STANDARD SET REVIEW_DUE_DT = NULL WHERE STOCK_GRADE_STANDARD_ID = 4");
        }
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성 ①: 안전 재고를 올리는 적용과 주문 확보가 동시에 → 어느 쪽이 먼저든 남은 수량과 품절 시작 일시가 맞음")
    void concurrentApplyAndReserve() throws Exception {
        for (int n = 0; n < 5; n++) {
            resetBase();
            jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID >= 9000");
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 5, RESERVED_QTY = 0, SAFETY_STOCK_QTY = 2, SOLD_OUT_AT = NULL WHERE SKU_ID = 9 AND WAREHOUSE_ID = 1");
            long item = 9001 + n;
            List<String> r = run2(() -> outcome(() -> publish(in(today(), 4, null, 0, null))),
                    () -> outcome(() -> tx.execute(s -> commitments.reserve(List.of(new ReserveLine(item, SKU, 2))))));
            assertThat(r.get(0)).isEqualTo("OK");
            assertThat(r.get(1)).isIn("OK", "OUT_OF_STOCK");
            // 확보가 먼저면 5 − 2 − 4 → 0 품절, 적용이 먼저면 확보는 거절되고 1장이 남는다
            assertThat(stock(ICH)).isEqualTo("OK".equals(r.get(1)) ? "4:NULL:0:OUT" : "4:NULL:1:ON");
        }
    }

    @Test
    @DisplayName("동시성 ②: 같은 시작일로 두 번 저장 → 하나만 되고 유효한 버전은 하나")
    void concurrentPublish() throws Exception {
        for (int n = 0; n < 5; n++) {
            resetBase();
            List<String> r = run2(() -> outcome(() -> publish(in(today(), 3, null, 0, null))), () -> outcome(() -> publish(in(today(), 3, null, 0, null))));
            assertThat(r).containsExactlyInAnyOrder("OK", "GRADE_STANDARD_CONFLICT");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_GRADE_STANDARD WHERE STANDARD_GRADE_CD = 'NONE' AND USE_YN = 'Y' AND APPLY_START_DT <= CURRENT_DATE"
                    + " AND (APPLY_END_DT IS NULL OR APPLY_END_DT >= CURRENT_DATE)", Integer.class)).isEqualTo(1);
        }
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 조회 권한 없으면 403, 작성 권한만으로 발행·취소 403, 요청 관리자 권한 검사, 빠진 조건 400, 발행 201과 작업 로그, 취소")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{1, 7, 21})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt(phone(id)), id);
        Login root = login(1), kim = login(7), ich = login(21);
        String url = "/api/admin/stock-grade-standards";
        mvc.perform(kim.with(get(url))).andExpect(status().isForbidden());
        mvc.perform(ich.with(get(url + "?grade=NONE"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].applyStartDt").value("2026-10-31"));
        mvc.perform(ich.with(get(url + "/options"))).andExpect(status().isOk()).andExpect(jsonPath("$.reasons.length()").value(3))   // 관리자 11 고를 값 (IM-661 A)
                .andExpect(jsonPath("$.codes.STANDARD_GRADE.length()").value(4));
        mvc.perform(ich.with(get(url + "/preview"))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.detail").value("필수 값이 없습니다: safetyQty"));
        mvc.perform(ich.with(get(url + "/preview?safetyQty=5&storageSafetyQty=0"))).andExpect(status().isOk()).andExpect(jsonPath("$.newSoldOutSkuCnt").isNumber());
        String body = "{\"applyStartDt\": \"" + today().plusDays(3) + "\", \"safetyQty\": 4, \"reorderQty\": 6, \"storageSafetyQty\": 0, \"reasonCd\": \"DEFAULT_QTY_CHANGE\","
                + " \"previousId\": 4, \"requestedByAdminUserId\": %s}";
        mvc.perform(ich.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body.formatted("21"))).andExpect(status().isForbidden());
        mvc.perform(root.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body.formatted("null"))).andExpect(status().isBadRequest());
        mvc.perform(root.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body.formatted("7"))).andExpect(status().isBadRequest());
        mvc.perform(root.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body.formatted("21"))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.versionStatus").value("SCHEDULED")).andExpect(jsonPath("$.approvedByAdminUserId").value(1));
        long id = max("STOCK_GRADE_STANDARD_ID", "INV_STOCK_GRADE_STANDARD");
        mvc.perform(ich.with(post(url + "/" + id + "/cancel")).contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"오입력\"}")).andExpect(status().isForbidden());
        mvc.perform(root.with(post(url + "/" + id + "/cancel")).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(root.with(post(url + "/" + id + "/cancel")).contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"오입력\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.versionStatus").value("CANCELED"));
        assertThat(jdbc.queryForList("SELECT ACTION_TYPE_CD FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'INV_STOCK_GRADE_STANDARD' AND TARGET_ROW_ID = ? ORDER BY ADMIN_ACTION_LOG_ID", String.class, id))
                .containsExactly("CREATE", "STATUS_CHANGE");
    }

    // ---------------------------------------------------------------- 도우미

    /** 날짜가 n일 지난 것처럼 테스트가 만든 버전과 직전 버전의 기간을 당긴다 */
    private void shiftDays(int n) {
        jdbc.update("UPDATE INV_STOCK_GRADE_STANDARD SET APPLY_START_DT = DATE_SUB(APPLY_START_DT, INTERVAL ? DAY), APPLY_END_DT = DATE_SUB(APPLY_END_DT, INTERVAL ? DAY)"
                + " WHERE STANDARD_GRADE_CD = 'NONE' ORDER BY APPLY_START_DT", n, n);
    }

    private void resetBase() {
        jdbc.update("DELETE FROM INV_STOCK_GRADE_STANDARD WHERE STOCK_GRADE_STANDARD_ID > ? ORDER BY STOCK_GRADE_STANDARD_ID DESC", maxStd);
        restoreRows("INV_STOCK_GRADE_STANDARD", "STOCK_GRADE_STANDARD_ID", savedStd);
    }

    /** 하루 한 번 작업이라 앞 실행 행을 지우고 다시 돌린다 */
    private String run() {
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        BatchRunRow r = service.applyDue();
        return jdbc.queryForObject("SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, r.batchRunId);
    }

    private Map<String, Object> cancel(long id) {
        return ActorContext.callAs(Actor.admin(ROOT), () -> service.cancel(id));
    }

    private Object savedId(long skuId, long warehouseId) {
        Set<Object> now = new HashSet<>(jdbc.queryForList("SELECT STOCK_ID FROM INV_STOCK", Long.class));
        return savedStocks.stream().map(r -> r.get("STOCK_ID")).filter(i -> !now.contains(i)).findFirst().orElseThrow();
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

    private static String outcome(Runnable r) {
        try {
            r.run();
            return "OK";
        } catch (BusinessException e) {
            return e.code().name();
        }
    }

    private static <T> List<T> run2(Callable<T> a, Callable<T> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<T> fa = ex.submit(() -> { go.await(); return a.call(); });
            Future<T> fb = ex.submit(() -> { go.await(); return b.call(); });
            go.countDown();
            return List.of(fa.get(60, TimeUnit.SECONDS), fb.get(60, TimeUnit.SECONDS));
        } finally {
            ex.shutdownNow();
        }
    }

    private static BusinessException assertError(Runnable r, ErrorCode code) {
        try {
            r.run();
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return e;
        }
        throw new AssertionError("오류가 나지 않음: " + code);
    }

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login(long adminId) throws Exception {
        String loginId = jdbc.queryForObject("SELECT LOGIN_ID FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = ?", String.class, adminId);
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

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

}
