package com.shop.ai.agent;

import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.tool.*;
import com.shop.ai.answer.AiPhrases;

import com.shop.TestcontainersConfiguration;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.service.DiscountLimitService;
import com.shop.product.service.DiscountLimitService.ChangeInput;
import com.shop.product.service.DiscountLimitService.Changed;
import com.shop.product.service.PriceBatchService;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.PriceChangeService.CreateInput;
import com.shop.product.service.PriceChangeService.Created;
import com.shop.product.service.PriceChangeService.Line;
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

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 상품별 할인 한도 (STB-123): 승인 분리, 역할 조합 12가지, 우회 길 10가지, 예약·진행 중·주문에 주는 영향, 동시성. 파자마 스타일 3(정가 69,000원, 한도 30%, 회사 기본 40%) */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, DiscountLimitSeamIndependentTest.Clocks.class})
class DiscountLimitSeamIndependentTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDateTime D8 = LocalDateTime.of(2026, 12, 8, 0, 0);
    static final LocalDateTime D10 = LocalDateTime.of(2026, 12, 10, 0, 0);
    static final LocalDateTime D12 = LocalDateTime.of(2026, 12, 12, 0, 0);
    static final long MD = 7, APPROVER = 9;
    static final String PW = "Shop!Pass2026";
    static final long[] ADMINS = {7, 9, 12, 21};

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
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
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired PriceChangeService prices;
    @Autowired PriceBatchService batch;
    @Autowired DiscountLimitService limits;
    @Autowired com.shop.admin.service.AdminAuthorization authz;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired org.springframework.transaction.PlatformTransactionManager tm;

    static final Map<String, String> RESTORE = new LinkedHashMap<>();

    static {
        RESTORE.put("PRD_PRICE_HIST:PRICE_HIST_ID", "APPLIED_AT, ENDED_AT, REVOKED_AT, REVOKED_BY_ADMIN_USER_ID, PRICE_REVOCATION_REASON_CD,"
                + " PRICE_REVOCATION_REASON_CN, SUPERSEDED_BY_PRICE_HIST_ID");
        RESTORE.put("PRD_PRICE_CHANGE_REQUEST:PRICE_CHANGE_REQUEST_ID", "PRICE_CHANGE_APPROVAL_STATUS_CD, APPROVAL_DECIDED_BY_ADMIN_USER_ID, APPROVAL_DECIDED_AT,"
                + " APPROVAL_COMMENT_CN, REVOKED_AT, REVOKED_BY_ADMIN_USER_ID, PRICE_REVOCATION_REASON_CD, PRICE_REVOCATION_REASON_CN");
        RESTORE.put("PRD_STYLE:STYLE_ID", "LIST_PRICE_AMT, CURRENT_SALE_PRICE_AMT, CURRENT_DISCOUNT_RT, CURRENT_PRICE_HIST_ID, CURRENT_PRICE_APPLY_END_AT,"
                + " LOWEST_SALE_PRICE_AMT, MAX_DISPLAY_DISCOUNT_RT, NEXT_SALE_PRICE_AMT, NEXT_PRICE_APPLY_START_AT, PRICE_CACHE_UPDATED_AT");
        RESTORE.put("PRD_STYLE_COLOR:STYLE_COLOR_ID", "CURRENT_SALE_PRICE_AMT, CURRENT_PRICE_HIST_ID, NEXT_SALE_PRICE_AMT, NEXT_PRICE_APPLY_START_AT,"
                + " COMPARISON_BASE_PRICE_AMT, COMPARISON_PERIOD_START_AT, PRICE_CACHE_UPDATED_AT");
        RESTORE.put("PRD_SKU:SKU_ID", "EXTRA_PRICE_AMT, CURRENT_EXTRA_PRICE_HIST_ID, NEXT_EXTRA_PRICE_AMT, NEXT_EXTRA_PRICE_APPLY_START_AT, EXTRA_PRICE_CACHE_UPDATED_AT");
        RESTORE.put("SYS_BATCH_JOB:BATCH_JOB_ID", "LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, CURRENT_BATCH_RUN_ID, LAST_ALERTED_AT");
    }

    final Map<String, List<Map<String, Object>>> saved = new HashMap<>();
    final String updCols = ", UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT";
    long maxChange, maxHist, maxReq, maxRun, maxSession, maxCode, maxLog, maxAction;
    List<Map<String, Object>> savedAdmins;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxChange = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        maxHist = max("PRICE_HIST_ID", "PRD_PRICE_HIST");
        maxReq = max("PRICE_CHANGE_REQUEST_ID", "PRD_PRICE_CHANGE_REQUEST");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        RESTORE.forEach((k, cols) -> {
            String[] t = k.split(":");
            saved.put(k, jdbc.queryForList("SELECT " + t[1] + ", " + cols + updCols + " FROM " + t[0]));
        });
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 3, 7, 9, 12, 21)");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM PRD_DISCOUNT_LIMIT_CHANGE_REQUEST ORDER BY DISCOUNT_LIMIT_CHANGE_REQUEST_ID DESC");
        jdbc.update("UPDATE PRD_STYLE SET DISCOUNT_LIMIT_RT = 30, DISCOUNT_LIMIT_APPLY_END_AT = NULL WHERE STYLE_ID IN (3, 4, 5)");
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
        saved.forEach((k, rows) -> {
            String[] t = k.split(":");
            List<String> names = Arrays.stream((RESTORE.get(k) + updCols).split(",")).map(String::trim).toList();
            String set = String.join(", ", names.stream().map(n -> n + " = ?").toList());
            for (Map<String, Object> r : rows) {
                List<Object> args = new ArrayList<>(names.stream().map(r::get).toList());
                args.add(r.get(t[1]));
                jdbc.update("UPDATE " + t[0] + " SET " + set + " WHERE " + t[1] + " = ?", args.toArray());
            }
        });
        // 철회를 풀면 같은 시작 시각의 행과 UK가 겹칠 수 있어, 서로 가리키는 칸만 비운다
        jdbc.update("UPDATE PRD_PRICE_HIST SET SUPERSEDED_BY_PRICE_HIST_ID = NULL, PRICE_REVOCATION_REASON_CD = 'INPUT_ERROR'"
                + " WHERE PRICE_HIST_ID > ? AND PRICE_REVOCATION_REASON_CD = 'SUPERSEDED'", maxHist);
        jdbc.update("DELETE FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID > ? ORDER BY PRICE_HIST_ID DESC", maxHist);
        jdbc.update("DELETE FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_ID > ?", maxReq);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        for (Map<String, Object> r : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_LOGIN_AT = ?, LAST_AUTHENTICATION_FAILED_AT = ?,"
                            + " UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = ?",
                    r.get("PASSWORD_HASH"), r.get("MOBILE_PHONE_NUMBER_ENC"), r.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), r.get("LAST_LOGIN_AT"), r.get("LAST_AUTHENTICATION_FAILED_AT"),
                    r.get("UPDATED_BY_TYPE_CD"), r.get("UPDATED_BY"), r.get("UPDATED_AT"), r.get("ADMIN_USER_ID"));
    }


    /** 가 = 1, 나 = 3은 작성과 결재 권한, 다 = 7은 작성만, 라 = 9는 결재만 */
    static final long A = 1, B = 3, C = 7, D = 9;





















    private static ChangeInput in(Integer rt, LocalDateTime end, Integer seen, LocalDateTime seenEnd) { return new ChangeInput(rt, end, "OTHER", "시험 까닭", seen, seenEnd); }

    private Changed ask(long who, long style, Integer rt, LocalDateTime end, Integer seen, LocalDateTime seenEnd) { return as(who, () -> limits.change(who, true, style, in(rt, end, seen, seenEnd))); }

    /** 한도를 올려 적용까지 */
    private void raise(long style, int rt, long by, long approver) {
        Changed c = ask(by, style, rt, null, (Integer) style(style).get("DISCOUNT_LIMIT_RT"), null);
        assertThat(as(approver, () -> limits.approve(approver, c.id(), null)).statusCd()).isEqualTo("APPLIED");
    }

    /** 함께 출발. 업무 거절은 코드로, 교착 같은 다른 예외는 그대로 던진다 */
    private static List<Object> parallel(List<Callable<Object>> work) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(work.size());
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> fs = new ArrayList<>();
            for (Callable<Object> w : work) fs.add(ex.submit(() -> {
                go.await();
                try {
                    return w.call();
                } catch (BusinessException e) {
                    return e.code();
                }
            }));
            go.countDown();
            List<Object> out = new ArrayList<>();
            for (Future<Object> f : fs) out.add(f.get(60, TimeUnit.SECONDS));
            return out;
        } finally {
            ex.shutdownNow();
        }
    }

    // ---------------------------------------------------------------- 도우미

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

    private Created create(long admin, String title, Line... lines) {
        return create(admin, title, null, lines);
    }

    private Created create(long admin, String title, Map<Long, String> choices, Line... lines) {
        return as(admin, () -> prices.create(admin, new CreateInput(title, null, List.of(lines), choices)));
    }

    private static Line sale(long style, Long color, long amt, LocalDateTime start, LocalDateTime end) {
        return new Line("SALE_PRICE", style, color, null, won(amt), start, end, "MARKDOWN");
    }

    private static <T> T as(long admin, Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(admin), work);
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

    private String approval(String no) {
        return jdbc.queryForObject("SELECT PRICE_CHANGE_APPROVAL_STATUS_CD FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO = ?", String.class, no);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    private Map<String, Object> hist(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID = ?", id);
    }

    private Map<String, Object> style(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_STYLE WHERE STYLE_ID = ?", id);
    }

    private static BigDecimal won(long v) {
        return BigDecimal.valueOf(v);
    }

    private static long l(Object o) {
        return ((Number) o).longValue();
    }

    // ---------------------------------------------------------------- 23번: 27일 묶음(할인 한도)과 AI 화면이 같은 숫자를 말하는가

    @Autowired com.shop.product.service.StyleAdminService styles;
    @Autowired com.shop.common.code.CodeCache codes;
    @Autowired com.shop.admin.service.AdminSessionService sessions;
    @Autowired com.shop.member.service.MemberGuard members;
    @Autowired com.shop.stat.service.SimulationService simulation;

    private AiSubject.Admin session(long id) {
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'ADMIN', ?)", id, NOW.minusHours(1), NOW.plusHours(8), NOW.minusMinutes(5), NOW.minusHours(1), id);
        return new AiSubject.Admin(id, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, id));
    }

    @Test
    @DisplayName("[23] 한도를 30 → 50으로 올린 뒤의 45% 요청: 한도 안이고 특별 할인이라 결재를 받는다. 가격 결재 도우미의 글이 '한도 50%로 한도를 넘습니다'라고 하지 않는다")
    void specialDiscountInsideLimit() {
        raise(3, 50, A, B);
        Created c = create(C, "45%", sale(3, null, 37_950, D8, D10));
        assertThat(c.approvalStatusCd()).isEqualTo("PENDING");
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = 1", NOW.minusDays(1));
        AiEngineLimits l = new AiEngineLimits(new AiEngineLimits.Lane(2, 2), new AiEngineLimits.Lane(1, 1), 2, 1, java.time.Duration.ofMillis(500), java.time.Duration.ofSeconds(5), java.time.Duration.ofSeconds(2), false);
        AiToolGate gate = new AiToolGate(new AiCallPermits(l, tm), authz, new AiSubjects(sessions, members, clock), clock);
        var root = session(1);
        AiToolGate.Outcome o = ActorContext.callAs(root.actor(), () -> {
            try { return gate.call(root, AiToolGate.index(new PriceTools(prices, styles, codes, clock).all()), "price_request", Map.of("requestNo", c.requestNo())); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        });
        assertThat(o.ok()).isTrue();
        String text = new PricePhrases().write(new AiPhrases.Pick("APPROVAL_BASIS", null, "e"), o);
        System.out.println("[23] 가격 결재 도우미: " + text.replace('\n', '|') + " / 확인할 점 " + o.summary().get("checks") + " / 줄 " + o.rows());
        assertThat(text).contains("45%").contains("50%").doesNotContain("한도를 넘");
        assertThat(String.valueOf(o.summary().get("checks"))).doesNotContain("한도를 넘");
    }

    @Test
    @DisplayName("[23] 특별 한도 70%가 끝난 뒤의 할인 시뮬레이터: 지금 한도는 회사 기본 40%다. 정가에서 50% 넘게 내린 안을 한도 안이라고 하지 않는다")
    void simulatorAfterLimitEnded() {
        Map<String, Object> before = style(1);
        try {
            jdbc.update("UPDATE PRD_STYLE SET DISCOUNT_LIMIT_RT = 70, DISCOUNT_LIMIT_APPLY_END_AT = ? WHERE STYLE_ID = 1", D10);
            var ask = List.of(new com.shop.stat.service.SalesSimulation.Assumption(50, 0));
            String no = (String) before.get("STYLE_NO");
            var from = java.time.LocalDate.of(2026, 11, 8);
            var to = java.time.LocalDate.of(2026, 12, 5);
            var open = simulation.product(1, no, from, to, ask, null);
            assertThat(open.actual().discountLimitRt()).isEqualTo(70);
            clock.set(D12);
            var after = simulation.product(1, no, from, to, ask, null);
            System.out.println("[23] 시뮬레이터: 서버의 실제 한도 " + limits.state(1).effectiveRt() + "%, 화면의 한도 " + after.actual().discountLimitRt() + "%, 새 가격 " + after.scenarios().getFirst().prices());
            assertThat(limits.state(1).effectiveRt()).isEqualTo(40);
            assertThat(after.actual().discountLimitRt()).isEqualTo(40);
            assertThat(after.scenarios().getFirst().prices()).allMatch(p -> Boolean.TRUE.equals(p.overLimit()));
        } finally {
            jdbc.update("UPDATE PRD_STYLE SET DISCOUNT_LIMIT_RT = ?, DISCOUNT_LIMIT_APPLY_END_AT = ? WHERE STYLE_ID = 1", before.get("DISCOUNT_LIMIT_RT"), before.get("DISCOUNT_LIMIT_APPLY_END_AT"));
        }
    }
}
