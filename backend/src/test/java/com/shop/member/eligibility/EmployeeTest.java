package com.shop.member.eligibility;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.SalesChannel;
import com.shop.member.RowCopy;
import com.shop.member.eligibility.EmployeeMapper.Termination;
import com.shop.member.eligibility.EmployeeService.Result;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.payment.pg.FakePgClient;
import com.shop.payment.pg.PgUnknownResultException;
import com.shop.payment.service.PaymentBatchService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.system.service.CodeAdminService;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 임직원 자격과 종료 (C-332 A~C-336 A, C-351 A). 동의 글의 버전은 시험용이다. 끝나면 DB를 버린다 */
@SpringBootTest(properties = "shop.member.terms-versions.EMPLOYEE_RESALE_RESTRICTION=" + EmployeeTest.VER)
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, EmployeeTest.Config.class})
@DirtiesContext
class EmployeeTest {

    static final String VER = "2027-01-01", DOMAIN = "monowave.test";
    static final long A = 21, B = 1;   // 올리는 관리자, 정하는 관리자
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final AtomicLong SEQ = new AtomicLong(System.nanoTime() % 1_000_000 * 1000);

    static class MovableClock extends Clock {
        static final ZoneId KST = ZoneId.of("Asia/Seoul");
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired EmployeeService employees;
    @Autowired EmployeeTerminationService terminations;
    @Autowired EmployeeEmailDomains domains;
    @Autowired CodeAdminService codes;
    @Autowired FakeNotificationVendorClient vendor;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired PaymentBatchService paymentBatch;
    @Autowired FakePgClient pg;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;

    static boolean ready;
    LocalDateTime now;

    @BeforeEach
    void prepare() {
        if (!ready) {
            asAdmin(() -> codes.addValue("EMPLOYEE_EMAIL_DOMAIN", Map.of("codeCd", "HEADQUARTERS", "codeNm", DOMAIN, "codeEnglishNm", "Headquarters")));
            ready = true;
        }
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 30, SOLD_OUT_AT = NULL WHERE SKU_ID = 1");
        at(NOW);
    }

    @Autowired FakeEmployeeDemoController demo;

    @Test
    void demoCodeCompletesEmployeeVerification() {
        long first = member(), second = member();
        employees.requestCode(first, email());
        assertThat(demo.code(FakeEmployeeDemoControllerTest.jwt(second)).getBody().code()).isNull();
        String shown = demo.code(FakeEmployeeDemoControllerTest.jwt(first)).getBody().code();
        assertThat(shown).matches("[0-9]{6}");
        assertThat(verify(first, shown)).isEqualTo(Result.VERIFIED);
        assertThat(employees.view(first).employee()).isTrue();
        assertThat(employees.view(second).employee()).isFalse();
        assertThat(demo.code(FakeEmployeeDemoControllerTest.jwt(first)).getBody().code()).isNull();
    }

    // ---------------------------------------------------------------- 준비

    /** 하루 한 번 작업이라 앞 시험의 실행을 지우고 돌린다. 건너뛰면 아무것도 확인하지 못하므로 끝까지 돌았는지 본다 */
    private com.shop.batch.BatchRunRow expire() {
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID = (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = 'MBR_EMPLOYEE_EXPIRY')");
        com.shop.batch.BatchRunRow run = employees.expire();
        assertThat(run.batchRunStatusCd).isEqualTo("SUCCEEDED");
        return run;
    }
    private void at(LocalDateTime t) { now = t; clock.set(t); }
    private static <T> T asAdmin(java.util.function.Supplier<T> w) { return ActorContext.callAs(Actor.admin(A), w); }
    private long member() { return RowCopy.copy(jdbc, SEQ, "MBR_MEMBER", "MEMBER_ID = 1", Map.of()); }
    private String no(long m) { return jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, m); }
    private static String email() { return "e" + SEQ.incrementAndGet() + "@" + DOMAIN; }
    private String code(long m, String email) {
        employees.requestCode(m, email);
        return vendor.lastCode(email);
    }
    private Result verify(long m, String code) { return employees.verify(m, code, true, VER, "PC", "127.0.0.1"); }
    private String employee(long m) {
        String e = email();
        assertThat(verify(m, code(m, e))).isEqualTo(Result.VERIFIED);
        return e;
    }
    private boolean usable(long m) { return Boolean.TRUE.equals(tx.execute(s -> employees.usable(m))); }
    private long review(long m, String reason) { return asAdmin(() -> terminations.review(no(m), reason, "지인의 주소라는 신고", "신고 접수 기록 확인", A)); }
    private Termination decide(long id, boolean accept, long admin) { return ActorContext.callAs(Actor.admin(admin), () -> terminations.decide(id, accept, "근거를 확인함", 0, admin)); }
    private static void fails(String code, ThrowingCallable c) { assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code().name()).isEqualTo(code)); }
    private Map<String, Object> row(String sql, Object... args) { return jdbc.queryForMap(sql, args); }
    private String limit(long m) { return jdbc.queryForObject("SELECT LIMIT_STATUS_CD FROM MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT WHERE MEMBER_ID = ? AND DISCOUNT_YEAR_VAL = 2026", String.class, m); }
    private List<String> history(String table, long id) {
        return jdbc.queryForList("SELECT CONCAT(COALESCE(BEFORE_STATUS_CD, '-'), '>', AFTER_STATUS_CD) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = ? AND TARGET_ROW_ID = ? ORDER BY STATUS_HIST_ID", String.class, table, id);
    }
    private int sends(long m, String type) { return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE MEMBER_ID = ? AND NOTIFICATION_TYPE_CD = ?", Integer.class, m, type); }

    // 근거: ord_content.py 주문 6-9 A, C34-004 5항 — 결제 전 임직원 할인은 주문 한도 참조와 예약 금액을 함께 갖춘다.
    /** 회원 1의 코트 한 벌. 등급 할인을 임직원 할인으로 바꿔 적는다(할인 계산은 이 시험의 대상이 아니다) */
    private long discountedOrder() {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "101동 1001호", "DOOR", null, null, null, null);
        String orderNo = orders.create(1, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(1L, 1)), 351_820L, ad, "TERMS-2026-11")).orderNo();
        long id = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
        long limit = jdbc.queryForObject("SELECT EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID FROM MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT WHERE MEMBER_ID = 1 AND DISCOUNT_YEAR_VAL = 2026", Long.class);
        assertThat(jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = d.ORDER_ITEM_ID SET d.EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID = ?, d.ITEM_EMPLOYEE_DISCOUNT_AMT = d.ITEM_GRADE_DISCOUNT_AMT, d.ITEM_GRADE_DISCOUNT_AMT = 0"
                + " WHERE i.ORDER_ID = ? AND d.ITEM_GRADE_DISCOUNT_AMT > 0", limit, id)).isEqualTo(1);
        jdbc.update("UPDATE ORD_ORDER SET EMPLOYEE_DISCOUNT_AMT = GRADE_DISCOUNT_AMT, GRADE_DISCOUNT_AMT = 0 WHERE ORDER_ID = ?", id);
        // 근거: ord_content.py OC-264 A — 임직원 여부·재인증 기한·쿠폰 적립금 제재·최근 12개월 실적은 자격 행에서 함께 복사한다.
        assertThat(jdbc.update("UPDATE ORD_MEMBER_ORDER_DETAIL d JOIN ORD_ORDER o ON o.ORDER_ID = d.ORDER_ID JOIN MBR_MEMBER_ELIGIBILITY e ON e.MEMBER_ID = o.MEMBER_ID JOIN MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT l ON l.EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID = ? SET d.ORDER_EMPLOYEE_YN = e.EMPLOYEE_YN, d.ORDER_EMPLOYEE_REVERIFICATION_DUE_DT = e.EMPLOYEE_REVERIFICATION_DUE_DT, d.ORDER_COUPON_POINT_RESTRICTED_YN = e.COUPON_POINT_RESTRICTED_YN, d.ORDER_RECENT_TWELVE_MONTH_PURCHASE_CONFIRMED_AMT = e.RECENT_TWELVE_MONTH_PURCHASE_CONFIRMED_AMT, d.EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID = l.EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID, d.ORDER_EMPLOYEE_ANNUAL_LIMIT_AMT = l.ANNUAL_DISCOUNT_LIMIT_AMT, d.EMPLOYEE_USED_BEFORE_ORDER_AMT = l.USED_DISCOUNT_AMT, d.EMPLOYEE_DISCOUNT_RESULT_CD = 'APPLIED' WHERE d.ORDER_ID = ?", limit, id)).isEqualTo(1);
        assertThat(jdbc.update("UPDATE MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT l JOIN ORD_ORDER o ON o.ORDER_ID = ? SET l.RESERVED_DISCOUNT_AMT = l.RESERVED_DISCOUNT_AMT + o.EMPLOYEE_DISCOUNT_AMT WHERE l.EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID = ?", id, limit)).isEqualTo(1);
        return id;
    }
    private Map<String, Object> order(long id) { return row("SELECT * FROM ORD_ORDER WHERE ORDER_ID = ?", id); }
    private String startPayment(long id) { return payments.start(1, (String) order(id).get("ORDER_NO"), SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo(); }
    private void pay(long id) { payments.confirm(1, startPayment(id), new PaymentConfirmRequest("pk-" + UUID.randomUUID(), 351_820L)); }

    private static <T> List<Object> race(List<Callable<T>> work) throws Exception {
        CyclicBarrier gate = new CyclicBarrier(work.size());
        List<Object> out = new ArrayList<>();
        try (ExecutorService ex = Executors.newFixedThreadPool(work.size())) {
            List<Future<T>> fs = work.stream().map(w -> ex.submit(() -> { gate.await(); return w.call(); })).toList();
            for (Future<T> f : fs) {
                try { out.add(f.get()); } catch (ExecutionException e) { out.add(e.getCause() instanceof BusinessException b ? b.code().name() : e.getCause()); }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- 인증

    @Test
    @DisplayName("회사 이메일 주소: 글자까지 똑같을 때만. 비슷한 주소, 아래 주소, 뒤에 붙인 주소, + 별칭, 누구나 만드는 이메일은 거절. 목록에 틀린 주소를 넣지 못하고, 멈춘 주소로는 새로 인증하지 못한다")
    void domainExact() {
        assertThat(domains.accepts("kim@" + DOMAIN)).isTrue();
        for (String bad : List.of("kim@monowave.test.evil.com", "kim@evil-monowave.test", "kim@mail.monowave.test", "kim@monowave.tes", "kim+1@monowave.test", "kim@gmail.com", "@monowave.test", "kim@a@monowave.test", "kim", "김@monowave.test", "kim@monowave.test."))
            assertThat(domains.accepts(bad)).as(bad).isFalse();
        for (String bad : List.of("gmail.com", "@monowave.test", "Monowave.test", "test", "a b.com", "*.monowave.test"))
            fails("CODE_INPUT_INVALID", () -> asAdmin(() -> codes.addValue("EMPLOYEE_EMAIL_DOMAIN", Map.of("codeCd", "BAD", "codeNm", bad, "codeEnglishNm", "Bad"))));
        long m = member();
        String e = email();
        employees.requestCode(m, " " + e.toUpperCase(Locale.ROOT) + " ");
        String c = vendor.lastCode(e);
        jdbc.update("UPDATE SYS_CODE SET USE_YN = 'N' WHERE CODE_GROUP_CD = 'EMPLOYEE_EMAIL_DOMAIN'");
        cache.reload();
        try {
            fails("EMPLOYEE_EMAIL_NOT_ALLOWED", () -> verify(m, c));
        } finally {
            jdbc.update("UPDATE SYS_CODE SET USE_YN = 'Y' WHERE CODE_GROUP_CD = 'EMPLOYEE_EMAIL_DOMAIN'");
            cache.reload();
        }
        assertThat(verify(m, c)).isEqualTo(Result.VERIFIED);
    }

    @Autowired com.shop.common.code.CodeCache cache;

    @Test
    @DisplayName("인증: 자격 1년, 그해 한도 전액, 동의 글의 판, 이력. 회사 이메일 원문은 자격에 남지 않는다. 동의하지 않거나 글이 바뀌었으면 409, 다시 인증하면 기한이 늘고 이력은 Y>Y")
    void verified() {
        long m = member();
        String e = email(), c = code(m, e);
        fails("EMPLOYEE_TERMS_REQUIRED", () -> employees.verify(m, c, false, VER, "PC", null));
        fails("EMPLOYEE_TERMS_REQUIRED", () -> employees.verify(m, c, true, "2020-01-01", "PC", null));
        assertThat(usable(m)).isFalse();
        assertThat(verify(m, c)).isEqualTo(Result.VERIFIED);
        assertThat(verify(m, c)).as("쓴 번호").isEqualTo(Result.EXPIRED);
        EmployeeService.View v = employees.view(m);
        assertThat(v.employee()).isTrue();
        assertThat(v.reverificationDueDt()).isEqualTo(LocalDate.of(2027, 12, 6));
        assertThat(v.limit().remainingAmt()).isEqualByComparingTo("2000000");
        assertThat(usable(m)).isTrue();
        assertThat(row("SELECT AGREED_YN, TERMS_VER, CONSENT_PATH_CD FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = 'EMPLOYEE_RESALE_RESTRICTION' AND CURRENT_YN = 'Y'", m))
                .containsEntry("AGREED_YN", "Y").containsEntry("TERMS_VER", VER);
        at(NOW.plusDays(300));
        employee(m);
        assertThat(employees.view(m).reverificationDueDt()).isEqualTo(NOW.plusDays(300).toLocalDate().plusYears(1));
        assertThat(history("MBR_MEMBER_ELIGIBILITY", m)).containsExactly("N>Y", "Y>Y");
    }

    @Test
    @DisplayName("번호: 1분 안에 다시 못 받고, 틀린 횟수는 다시 받아도 이어 세어 5번이면 그날은 막힌다. 10분이 지나면 만료")
    void codeLimits() {
        long m = member();
        String e = email(), c = code(m, e), wrong = c.equals("000000") ? "111111" : "000000";
        fails("VERIFICATION_TOO_SOON", () -> employees.requestCode(m, e));
        for (int i = 0; i < 3; i++) assertThat(verify(m, wrong)).isEqualTo(Result.INVALID);
        at(now.plusMinutes(2));
        String c2 = code(m, e), wrong2 = c2.equals("000000") ? "111111" : "000000";
        assertThat(verify(m, wrong2)).isEqualTo(Result.INVALID);
        assertThat(verify(m, wrong2)).as("다섯 번째").isEqualTo(Result.EXPIRED);
        assertThat(verify(m, c2)).isEqualTo(Result.EXPIRED);
        at(now.plusMinutes(2));
        fails("VERIFICATION_TOO_SOON", () -> employees.requestCode(m, e));
        long other = member();
        String late = code(other, email());
        at(now.plusMinutes(11));
        assertThat(verify(other, late)).isEqualTo(Result.EXPIRED);
    }

    @Test
    @DisplayName("같은 회사 이메일로 두 계정이 동시에 확인해도 하나만 임직원이 된다")
    void oneEmailOneMember() throws Exception {
        for (int round = 0; round < 4; round++) {
            long a = member(), b = member();
            String e = email(), ca = code(a, e), cb = code(b, e);
            List<Object> r = race(List.<Callable<Result>>of(() -> verify(a, ca), () -> verify(b, cb)));
            assertThat(r).containsExactlyInAnyOrder(Result.VERIFIED, "EMPLOYEE_EMAIL_IN_USE");
            assertThat(usable(a) ^ usable(b)).isTrue();
        }
    }

    // ---------------------------------------------------------------- 끝내기

    @Test
    @DisplayName("만료: 기한 날까지는 쓸 수 있고 다음 날부터 작업이 늦어도 쓸 수 없다. 14일 전에 한 번, 끝난 날 한 번 알린다. 다시 인증하면 같은 해 한도를 다시 연다")
    void expires() {
        long m = member();
        employee(m);
        jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET EMPLOYEE_REVERIFICATION_DUE_DT = '2026-12-20' WHERE MEMBER_ID = ?", m);
        at(LocalDateTime.of(2026, 12, 5, 0, 15));
        expire();
        assertThat(sends(m, "MBR_EMPLOYEE_REVERIFICATION_DUE")).isZero();
        at(LocalDateTime.of(2026, 12, 7, 0, 15));
        expire();
        at(LocalDateTime.of(2026, 12, 8, 0, 15));
        expire();
        assertThat(sends(m, "MBR_EMPLOYEE_REVERIFICATION_DUE")).isEqualTo(1);
        at(LocalDateTime.of(2026, 12, 20, 23, 59));
        assertThat(usable(m)).isTrue();
        at(LocalDateTime.of(2026, 12, 21, 0, 1));
        assertThat(usable(m)).isFalse();
        expire();
        assertThat(row("SELECT TERMINATION_REASON_CD, TERMINATION_STATUS_CD, REQUESTED_BY_ADMIN_USER_ID FROM MBR_EMPLOYEE_ELIGIBILITY_TERMINATION WHERE MEMBER_ID = ?", m))
                .containsEntry("TERMINATION_REASON_CD", "EXPIRED").containsEntry("TERMINATION_STATUS_CD", "TERMINATED").containsEntry("REQUESTED_BY_ADMIN_USER_ID", null);
        assertThat(limit(m)).isEqualTo("ELIGIBILITY_ENDED");
        assertThat(sends(m, "MBR_EMPLOYEE_ELIGIBILITY_ENDED")).isEqualTo(1);
        employee(m);
        assertThat(limit(m)).isEqualTo("AVAILABLE");
        assertThat(history("MBR_MEMBER_ELIGIBILITY", m)).containsExactly("N>Y", "Y>N", "N>Y");
    }

    @Test
    @DisplayName("퇴사: 바로 끝나고 까닭과 관리자가 남는다. 임직원이 아니면 409. 회사 이메일은 풀려 다른 계정이 쓸 수 있다")
    void resigned() {
        long m = member();
        String e = employee(m);
        fails("INVALID_REQUEST", () -> asAdmin(() -> employees.resign(no(m), " ", A)));
        long id = asAdmin(() -> employees.resign(no(m), "3월 퇴사", A));
        assertThat(row("SELECT * FROM MBR_EMPLOYEE_ELIGIBILITY_TERMINATION WHERE EMPLOYEE_ELIGIBILITY_TERMINATION_ID = ?", id))
                .containsEntry("TERMINATION_REASON_CD", "RESIGNED").containsEntry("REQUESTED_BY_ADMIN_USER_ID", A).containsEntry("EMPLOYEE_REVERIFICATION_DUE_DT", java.sql.Date.valueOf("2027-12-06"));
        assertThat(usable(m)).isFalse();
        fails("EMPLOYEE_STATE_CONFLICT", () -> asAdmin(() -> employees.resign(no(m), "다시", A)));
        long next = member();
        assertThat(verify(next, code(next, e))).isEqualTo(Result.VERIFIED);
    }

    @Test
    @DisplayName("다시 인증 (C-352 A): 만료와 퇴사 뒤에는 정상 인증으로 다시 얻고 쓴 금액은 그대로다. 거짓 인증과 강제 취소 뒤에는 스스로 얻지 못한다. 앞의 기록은 바뀌지 않는다")
    void verifyAgain() {
        for (String why : List.of("EXPIRED", "RESIGNED", "FALSE_VERIFICATION", "ADMIN_REVOKED")) {
            at(NOW);
            long m = member();
            employee(m);
            jdbc.update("UPDATE MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT SET USED_DISCOUNT_AMT = 70000 WHERE MEMBER_ID = ?", m);
            boolean blocked = false;
            switch (why) {
                case "EXPIRED" -> {
                    jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET EMPLOYEE_REVERIFICATION_DUE_DT = '2026-12-07' WHERE MEMBER_ID = ?", m);
                    at(LocalDateTime.of(2026, 12, 8, 1, 0));
                    jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID = (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = 'MBR_EMPLOYEE_EXPIRY')");
                    expire();
                }
                case "RESIGNED" -> asAdmin(() -> employees.resign(no(m), "퇴사", A));
                default -> {
                    decide(review(m, why), true, B);
                    blocked = true;
                }
            }
            at(now.plusMinutes(5));
            assertThat(usable(m)).as(why).isFalse();
            Map<String, Object> ended = row("SELECT * FROM MBR_EMPLOYEE_ELIGIBILITY_TERMINATION WHERE MEMBER_ID = ?", m);
            assertThat(ended).containsEntry("TERMINATION_REASON_CD", why).containsEntry("TERMINATION_STATUS_CD", "TERMINATED");
            if (blocked) {
                fails("EMPLOYEE_VERIFICATION_BLOCKED", () -> employees.requestCode(m, email()));
            } else {
                employee(m);
                assertThat(usable(m)).as(why).isTrue();
                assertThat(jdbc.queryForObject("SELECT STATUS_CHANGE_REASON_CN FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'MBR_MEMBER_ELIGIBILITY' AND TARGET_ROW_ID = ? ORDER BY STATUS_HIST_ID DESC LIMIT 1", String.class, m)).contains(why);
            }
            assertThat(row("SELECT * FROM MBR_EMPLOYEE_ELIGIBILITY_TERMINATION WHERE MEMBER_ID = ?", m)).as("앞의 기록").isEqualTo(ended);
            assertThat(jdbc.queryForObject("SELECT USED_DISCOUNT_AMT FROM MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT WHERE MEMBER_ID = ?", java.math.BigDecimal.class, m)).as(why + " 쓴 금액").isEqualByComparingTo("70000");
        }
    }

    @Test
    @DisplayName("의심과 확정: 올리면 새 할인과 다시 인증만 막히고 만료 작업도 건드리지 않는다. 올린 사람은 정하지 못한다. 받아들이지 않으면 다시 열리고, 받아들이면 끝나 스스로 다시 인증하지 못한다")
    void reviewThenDecide() {
        long m = member();
        employee(m);
        fails("INVALID_REQUEST", () -> review(m, "RESIGNED"));
        long id = review(m, "FALSE_VERIFICATION");
        assertThat(usable(m)).isFalse();
        assertThat(employees.view(m).reviewing()).isTrue();
        assertThat(limit(m)).isEqualTo("AVAILABLE");
        fails("EMPLOYEE_VERIFICATION_BLOCKED", () -> employees.requestCode(m, email()));
        fails("EMPLOYEE_STATE_CONFLICT", () -> review(m, "ADMIN_REVOKED"));
        fails("EMPLOYEE_STATE_CONFLICT", () -> asAdmin(() -> employees.resign(no(m), "퇴사로 피하기", A)));
        fails("EMPLOYEE_SELF_DECISION", () -> decide(id, true, A));
        assertThat(decide(id, false, B).terminationStatusCd).isEqualTo("REJECTED");
        assertThat(usable(m)).isTrue();
        fails("EMPLOYEE_STATE_CONFLICT", () -> decide(id, true, B));

        long second = review(m, "FALSE_VERIFICATION");
        jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET EMPLOYEE_REVERIFICATION_DUE_DT = '2026-12-01' WHERE MEMBER_ID = ?", m);
        expire();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_EMPLOYEE_ELIGIBILITY_TERMINATION WHERE MEMBER_ID = ? AND TERMINATION_REASON_CD = 'EXPIRED'", Integer.class, m)).isZero();
        assertThat(decide(second, true, B).terminatedAt).isNotNull();
        assertThat(history("MBR_EMPLOYEE_ELIGIBILITY_TERMINATION", second)).containsExactly("->REVIEWING", "REVIEWING>TERMINATED");
        assertThat(limit(m)).isEqualTo("ELIGIBILITY_ENDED");
        fails("EMPLOYEE_VERIFICATION_BLOCKED", () -> employees.requestCode(m, email()));
    }

    @Test
    @DisplayName("이미 한 주문: 확정하기 전에는 그대로. 확정하면 결제 전은 닫고, 결제한 것은 보류하고, 보낸 것은 수와 금액만 적는다. 결과를 모르던 결제가 뒤늦게 승인되면 그때 보류한다. 새 결제는 시작하지 못한다")
    void ordersSettled() {
        employee(1);
        long unpaid = discountedOrder(), paid = discountedOrder(), shipped = discountedOrder(), unknown = discountedOrder();
        pay(paid);
        pay(shipped);
        jdbc.update("UPDATE ORD_ORDER SET ORDER_STATUS_CD = 'SHIPPED' WHERE ORDER_ID = ?", shipped);
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = d.ORDER_ITEM_ID SET d.ORDER_ITEM_STATUS_CD = 'SHIPPED', d.FIRST_SHIPPED_AT = ? WHERE i.ORDER_ID = ?", now, shipped);
        String waiting = startPayment(unknown), key = "pk-" + UUID.randomUUID();
        pg.prepare(key, r -> { throw new PgUnknownResultException("read timeout"); });
        payments.confirm(1, waiting, new PaymentConfirmRequest(key, 351_820L));

        long id = review(1, "FALSE_VERIFICATION");
        assertThat(order(unpaid).get("ORDER_STATUS_CD")).isEqualTo("PAYMENT_PENDING");
        assertThat(order(paid).get("HOLD_REASON_CD")).isNull();

        Termination t = decide(id, true, B);
        assertThat(order(unpaid).get("ORDER_STATUS_CD")).isEqualTo("PAYMENT_EXPIRED");
        assertThat(order(paid)).containsEntry("HOLD_REASON_CD", "EMPLOYEE_ELIGIBILITY_REVIEW");
        assertThat(order(shipped).get("HOLD_REASON_CD")).isNull();
        assertThat(order(unknown).get("ORDER_STATUS_CD")).isEqualTo("PAYMENT_PENDING");
        assertThat(t.paymentPendingOrderCnt).isEqualTo(1);
        assertThat(t.heldOrderCnt).isEqualTo(1);
        assertThat(t.shippedOrderCnt).isEqualTo(1);
        assertThat(t.shippedDiscountAmt).isEqualByComparingTo((BigDecimal) order(shipped).get("EMPLOYEE_DISCOUNT_AMT"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID IN (?, ?)", Integer.class, paid, shipped)).as("돈은 움직이지 않음").isZero();
        fails("ORDER_NOT_PAYABLE", () -> startPayment(unknown));

        pg.prepareInquiry(key, r -> FakePgClient.cardApproval(new FakePgClient.Request(r.pgCd(), r.paymentKey(), r.orderId(), 351_820L), now.atZone(MovableClock.KST).toOffsetDateTime()));
        at(now.plusMinutes(3));
        paymentBatch.inquireUnknownApprovals();
        assertThat(order(unknown)).as("결제가 끝나면 출고 요청까지 만들어진다").containsEntry("ORDER_STATUS_CD", "SHIPMENT_REQUESTED").containsEntry("HOLD_YN", "Y").containsEntry("HOLD_REASON_CD", "EMPLOYEE_ELIGIBILITY_REVIEW");
        assertThat(jdbc.queryForObject("SELECT MIN(ACTIVE_HOLD_CNT) FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Integer.class, unknown)).as("출고 요청도 함께 멈춘다").isEqualTo(1);
    }

    @Test
    @DisplayName("동시에: 두 관리자가 함께 정해도 한 번만 끝난다. 확인 시작과 다시 인증이 겹쳐도 확인 중이면 할인이 없다")
    void together() throws Exception {
        for (int round = 0; round < 4; round++) {
            long m = member();
            employee(m);
            long id = review(m, "ADMIN_REVOKED");
            List<Object> r = race(List.<Callable<String>>of(() -> decide(id, true, B).terminationStatusCd, () -> decide(id, false, 22).terminationStatusCd));
            assertThat(r).contains("EMPLOYEE_STATE_CONFLICT").doesNotHaveDuplicates();
            assertThat(history("MBR_EMPLOYEE_ELIGIBILITY_TERMINATION", id)).hasSize(2);

            long n = member();
            employee(n);
            at(now.plusMinutes(2));
            String c = code(n, email());
            race(List.<Callable<Object>>of(() -> verify(n, c), () -> review(n, "FALSE_VERIFICATION")));
            assertThat(employees.view(n).reviewing()).isTrue();
            assertThat(usable(n)).isFalse();
        }
    }
}
