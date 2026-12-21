package com.shop.inventory;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.service.StockCommitmentService;
import com.shop.inventory.service.StockDefectService;
import com.shop.inventory.service.StockDefectService.Kind;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 불량 전환·해제와 정정 (구현 IM-855 A·IM-856 A·IM-858 A). 테스트 데이터 현재고 1 = 이천(창고 1)의 코트 블랙 M(SKU 1).
 * 시험마다 이 행을 정상 10·불량 2·예약 3·할당 5(판매 가능 2)로 맞추고, 모두 커밋되므로 끝나면 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class StockDefectTest {

    static final long STOCK = 1, ADMIN = 21;
    static final String PW = "Shop!Pass2026";

    @Autowired JdbcTemplate jdbc;
    @Autowired StockDefectService defects;
    @Autowired StockCommitmentService commitments;
    @Autowired PlatformTransactionManager tm;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxLedger, maxSession, maxCode, maxLog, maxAction, maxCommit;
    List<Map<String, Object>> savedStocks, savedAdmins;

    @BeforeEach
    void save() {
        maxLedger = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxCommit = max("STOCK_COMMITMENT_ID", "INV_STOCK_COMMITMENT");
        savedStocks = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY, RESERVED_QTY, ALLOCATED_QTY, SAFETY_STOCK_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT,"
                + " STOCK_QUANTITY_CHANGED_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM INV_STOCK");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 21, 22)");
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 10, DEFECTIVE_QTY = 2, RESERVED_QTY = 3, ALLOCATED_QTY = 5, SAFETY_STOCK_QTY = 0, SOLD_OUT_AT = NULL WHERE STOCK_ID = ?", STOCK);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_ID > ?", maxCommit);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? AND (REVERSED_STOCK_LEDGER_ID IS NOT NULL OR REPOSTED_FROM_STOCK_LEDGER_ID IS NOT NULL)", maxLedger);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedger);
        restoreRows("INV_STOCK", "STOCK_ID", savedStocks);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    // ---------------------------------------------------------------- 통합

    @Test
    @DisplayName("불량 전환 2 → 판매 가능 0이라 품절, 원장 1행과 불량 사유, 실물 합계 그대로. 재검수로 1 해제 → 품절 풀림. 같은 키 재요청은 처음 결과, 다른 내용 409")
    void transferAndRelease() {
        String key = key();
        var r = as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 2, "STAIN", " B-11 선반 얼룩 ", key));
        assertThat(r.replayed()).isFalse();
        assertThat(qty()).isEqualTo("8/4/3/5");
        assertThat(jdbc.queryForObject("SELECT SOLD_OUT_AT IS NOT NULL FROM INV_STOCK WHERE STOCK_ID = ?", Boolean.class, STOCK)).isTrue();
        assertThat(ledgers()).containsExactly("DEFECT_TRANSFER:" + key + ":1 -2 2 STAIN B-11 선반 얼룩");
        assertThat(jdbc.queryForObject("SELECT PHYSICAL_TOTAL_DELTA_QTY FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID = ?", Integer.class, r.stockLedgerId())).isZero();

        var again = as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 2, "STAIN", "B-11 선반 얼룩", key.toUpperCase()));
        assertThat(again.replayed()).isTrue();
        assertThat(again.stockLedgerId()).isEqualTo(r.stockLedgerId());
        assertError(() -> as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 1, "STAIN", "B-11 선반 얼룩", key)), ErrorCode.STOCK_DEFECT_KEY_REUSED);
        assertThat(qty()).isEqualTo("8/4/3/5");

        as(ADMIN, () -> defects.move(Kind.DEFECT_RELEASE, STOCK, 1, null, "밝은 조명에서 얼룩 아님", key()));
        assertThat(qty()).isEqualTo("9/3/3/5");
        assertThat(jdbc.queryForObject("SELECT SOLD_OUT_AT FROM INV_STOCK WHERE STOCK_ID = ?", Object.class, STOCK)).isNull();
        assertThat(ledgers().get(1)).endsWith(" 1 -1 - 밝은 조명에서 얼룩 아님");
    }

    @Test
    @DisplayName("거부: 주문에 잡힌 수량까지는 못 옮김 409, 있는 불량보다 많은 해제 409, 사유·불량 사유 없음 400, 키 없음 400, 없는 현재고 404, 관리자 아님 403. 아무것도 안 바뀜")
    void rejections() {
        assertError(() -> as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 3, "STAIN", "얼룩", key())), ErrorCode.STOCK_NOT_ENOUGH);
        assertError(() -> as(ADMIN, () -> defects.move(Kind.DEFECT_RELEASE, STOCK, 3, null, "재검수", key())), ErrorCode.STOCK_NOT_ENOUGH);
        assertError(() -> as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 1, "STAIN", " ", key())), ErrorCode.STOCK_DEFECT_INVALID);
        assertError(() -> as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 1, null, "얼룩", key())), ErrorCode.STOCK_DEFECT_INVALID);
        assertError(() -> as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 1, "NOPE", "얼룩", key())), ErrorCode.STOCK_DEFECT_INVALID);
        assertError(() -> as(ADMIN, () -> defects.move(Kind.DEFECT_RELEASE, STOCK, 1, "STAIN", "재검수", key())), ErrorCode.STOCK_DEFECT_INVALID);
        assertError(() -> as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 0, "STAIN", "얼룩", key())), ErrorCode.STOCK_DEFECT_INVALID);
        assertError(() -> as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 1, "STAIN", "얼룩", "no")), ErrorCode.STOCK_DEFECT_KEY_REQUIRED);
        assertError(() -> as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, 99_999, 1, "STAIN", "얼룩", key())), ErrorCode.STOCK_NOT_FOUND);
        assertError(() -> ActorContext.callAs(Actor.member(1), () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 1, "STAIN", "얼룩", key())), ErrorCode.ADMIN_ACTOR_REQUIRED);
        assertThat(qty()).isEqualTo("10/2/3/5");
        assertThat(ledgers()).isEmpty();
    }

    @Test
    @DisplayName("정정: 전환 2를 1로(정정·재기록 행, 순차이만), 두 번째·정정 행 정정 409, 해제 취소(0), 정정하면 모자라면 409, 다른 사유 원장 404")
    void correction() {
        long id = as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 2, "SEWING", "봉제 풀림", key())).stockLedgerId();
        assertError(() -> as(ADMIN, () -> defects.correct(id, 2, "같은 수량")), ErrorCode.STOCK_DEFECT_INVALID);
        assertError(() -> as(ADMIN, () -> defects.correct(id, 3, "더 많음")), ErrorCode.STOCK_NOT_ENOUGH);   // 판매 가능 0
        var c = as(ADMIN, () -> defects.correct(id, 1, "1벌만 불량"));
        assertThat(qty()).isEqualTo("9/3/3/5");
        assertThat(ledgers().subList(1, 3)).containsExactly("REVERSAL:" + id + " 2 -2 SEWING 1벌만 불량", "REPOST:" + id + " -1 1 SEWING 1벌만 불량");
        assertError(() -> as(ADMIN, () -> defects.correct(id, 0, "다시")), ErrorCode.STOCK_DEFECT_CORRECTED);
        assertError(() -> as(ADMIN, () -> defects.correct(c.repostLedgerId(), 0, "다시")), ErrorCode.STOCK_DEFECT_CORRECTED);

        long rel = as(ADMIN, () -> defects.move(Kind.DEFECT_RELEASE, STOCK, 3, null, "재검수", key())).stockLedgerId();
        assertThat(qty()).isEqualTo("12/0/3/5");
        var cancel = as(ADMIN, () -> defects.correct(rel, 0, "취소"));
        assertThat(cancel.repostLedgerId()).isNull();
        assertThat(qty()).isEqualTo("9/3/3/5");
        // 해제한 상품이 이미 팔렸으면 되돌릴 수 없음
        long rel2 = as(ADMIN, () -> defects.move(Kind.DEFECT_RELEASE, STOCK, 3, null, "재검수", key())).stockLedgerId();
        jdbc.update("UPDATE INV_STOCK SET RESERVED_QTY = 7, SOLD_OUT_AT = NOW(6) WHERE STOCK_ID = ?", STOCK);
        assertError(() -> as(ADMIN, () -> defects.correct(rel2, 0, "취소")), ErrorCode.STOCK_NOT_ENOUGH);
        Long other = jdbc.queryForObject("SELECT MIN(STOCK_LEDGER_ID) FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_REASON_CD = 'OPENING_STOCK'", Long.class);
        assertError(() -> as(ADMIN, () -> defects.correct(other, 1, "기초 재고")), ErrorCode.STOCK_DEFECT_NOT_FOUND);
        // 원장 합계 = 현재고 증감
        assertThat(jdbc.queryForObject("SELECT CONCAT(SUM(NORMAL_DELTA_QTY), '/', SUM(DEFECTIVE_DELTA_QTY)) FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", String.class, maxLedger))
                .isEqualTo("2/-2");
        assertThat(qty()).isEqualTo("12/0/7/5");
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성 ① 불량 전환 2와 주문 예약 2가 동시에: 판매 가능 2를 두고 하나만 성공")
    void concurrentWithOrder() throws Exception {
        TransactionTemplate tx = new TransactionTemplate(tm);
        List<String> out = run2(() -> outcome(() -> as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 2, "STAIN", "얼룩", key()))),
                () -> outcome(() -> tx.executeWithoutResult(s -> commitments.reserve(List.of(new StockCommitmentService.ReserveLine(9_101L, 1L, 2))))));
        assertThat(out).filteredOn("OK"::equals).hasSize(1);
        assertThat(out.contains("STOCK_NOT_ENOUGH") ? qty() : "").isIn("", "10/2/5/5");
        assertThat(out.contains("OUT_OF_STOCK") ? qty() : "").isIn("", "8/4/3/5");
        assertThat(jdbc.queryForObject("SELECT NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY FROM INV_STOCK WHERE STOCK_ID = ?", Integer.class, STOCK)).isZero();
    }

    @Test
    @DisplayName("동시성 ② 같은 요청 키 두 번: 원장 1행, 하나는 처음 결과")
    void concurrentSameKey() throws Exception {
        String key = key();
        List<Boolean> out = run2(() -> as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 1, "FABRIC", "원단 흠", key)).replayed(),
                () -> as(ADMIN, () -> defects.move(Kind.DEFECT_TRANSFER, STOCK, 1, "FABRIC", "원단 흠", key)).replayed());
        assertThat(out).containsExactlyInAnyOrder(true, false);
        assertThat(ledgers()).hasSize(1);
        assertThat(qty()).isEqualTo("9/3/3/5");
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 쓰기 권한 없는 MD 403, 부산 담당 403, 이천 담당 201 → 같은 키 200 → 정정, 작업 로그 2건")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{7, 21, 22})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt(phone(id)), id);
        String url = "/api/admin/stocks/1/defect-transfers", key = key(), body = "{\"qty\": 2, \"defectReasonCd\": \"STAIN\", \"reasonNoteCn\": \"얼룩\"}";
        Login kim = login("md.kim", 7), bsn = login("wh.bsn", 22), ich = login("wh.ich", 21);
        mvc.perform(kim.with(post(url)).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(bsn.with(post(url)).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        mvc.perform(ich.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STOCK_DEFECT_KEY_REQUIRED"));
        mvc.perform(ich.with(post(url)).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.defectiveQty").value(4));
        mvc.perform(ich.with(post(url)).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        long id = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        mvc.perform(bsn.with(post("/api/admin/stock-defects/" + id + "/correction")).contentType(MediaType.APPLICATION_JSON).content("{\"qty\": 0, \"reasonNoteCn\": \"오입력\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(ich.with(post("/api/admin/stock-defects/" + id + "/correction")).contentType(MediaType.APPLICATION_JSON).content("{\"qty\": 0, \"reasonNoteCn\": \"오입력\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.defectiveQty").value(2));
        mvc.perform(ich.with(post("/api/admin/stocks/1/defect-releases")).header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"qty\": 5, \"reasonNoteCn\": \"재검수\"}")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STOCK_NOT_ENOUGH"));
        assertThat(jdbc.queryForList("SELECT ACTION_TYPE_CD FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID", String.class, maxAction))
                .containsExactly("CREATE", "UPDATE");
    }

    // ---------------------------------------------------------------- 도우미

    private static String key() {
        return UUID.randomUUID().toString();
    }

    /** 정상/불량/예약/할당 */
    private String qty() {
        return jdbc.queryForObject("SELECT CONCAT_WS('/', NORMAL_QTY, DEFECTIVE_QTY, RESERVED_QTY, ALLOCATED_QTY) FROM INV_STOCK WHERE STOCK_ID = ?", String.class, STOCK);
    }

    private List<String> ledgers() {
        return jdbc.queryForList("SELECT CONCAT_WS(' ', LEDGER_KEY_VAL, NORMAL_DELTA_QTY, DEFECTIVE_DELTA_QTY, COALESCE(DEFECT_REASON_CD, '-'), REASON_NOTE_CN)"
                + " FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? ORDER BY STOCK_LEDGER_ID", String.class, maxLedger);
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

    private static <T> T as(long admin, Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(admin), work);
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

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    private static long l(Object o) {
        return ((Number) o).longValue();
    }

}
