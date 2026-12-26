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

/** 23번의 독립 시험: 강제 취소된 임직원과 계정 병합 (C-352 A). 기대값은 11:24에 고친 쪽 시험을 보기 전에 적음. 인증, 취소, 병합 모두 실제 서비스로. 원래 준비 부분은 임직원 자격과 종료 (C-332 A~C-336 A, C-351 A). 동의 글의 버전은 시험용이다. 끝나면 DB를 버린다 */
@SpringBootTest(properties = "shop.member.terms-versions.EMPLOYEE_RESALE_RESTRICTION=" + EmployeeMergeIndependentTest.VER)
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, EmployeeMergeIndependentTest.Config.class})
@DirtiesContext
class EmployeeMergeIndependentTest {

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

    @org.junit.jupiter.api.io.TempDir static java.nio.file.Path papers;
    @org.springframework.test.context.DynamicPropertySource
    static void evidenceRoot(org.springframework.test.context.DynamicPropertyRegistry r) { r.add("shop.member.merge.evidence-root", papers::toString); }
    @Autowired com.shop.member.merge.AccountMergeService merges;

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

    private long full() {
        long id = member();
        RowCopy.copy(jdbc, SEQ, "MBR_MEMBER_DETAIL", "MEMBER_ID = 1", new java.util.HashMap<>() {{ put("MEMBER_ID", id); put("DEFAULT_DELIVERY_ADDRESS_ID", null); put("NICKNAME_NM", null); }});
        jdbc.update("INSERT INTO MBR_MEMBER_ELIGIBILITY (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        jdbc.update("INSERT INTO MBR_MEMBER_SETTING (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        return id;
    }
    private long ask(long s, long t) {
        return merges.request(new com.shop.member.merge.AccountMergeService.Request(s, t, "s23-" + SEQ.incrementAndGet(), "CUSTOMER_SERVICE_DOCUMENT", now.minusMinutes(5), now.minusMinutes(5), "DUPLICATE_SIGNUP", "같은 사람의 두 계정",
                "BASIC_CERTIFICATE", "%PDF-1.4 fake paper for tests".getBytes(java.nio.charset.StandardCharsets.UTF_8), true), A);
    }
    private String approve(long id) {
        String seen = jdbc.queryForObject("SELECT LOWER(HEX(EVIDENCE_FILE_HASH)) FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", String.class, id);
        merges.approve(id, B, merges.preview(id).fingerprint(), seen);
        return jdbc.queryForObject("SELECT MERGE_STATUS_CD FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", String.class, id);
    }
    private void merge(long s, long t) { assertThat(approve(ask(s, t))).isEqualTo("COMPLETED"); }
    private void revoke(long m, String why) { decide(review(m, why), true, B); assertThat(usable(m)).isFalse(); }
    private String yn(long m) { return jdbc.queryForObject("SELECT EMPLOYEE_YN FROM MBR_MEMBER_ELIGIBILITY WHERE MEMBER_ID = ?", String.class, m); }

    @Test
    @DisplayName("[E1·E6] 강제 취소와 거짓 인증으로 끝난 남는 계정: 병합으로 자격을 얻지 못하고 스스로 인증도 못 한다. 취소 기록과 쓴 금액은 남고 한도는 닫힌 채다")
    void targetRevoked() {
        for (String why : List.of("ADMIN_REVOKED", "FALSE_VERIFICATION")) {
            long s = full(), t = full();
            employee(s);
            employee(t);
            jdbc.update("UPDATE MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT SET USED_DISCOUNT_AMT = CASE MEMBER_ID WHEN ? THEN 200000 ELSE 300000 END WHERE MEMBER_ID IN (?, ?)", s, s, t);
            revoke(t, why);
            merge(s, t);
            assertThat(yn(t) + yn(s)).as(why).isEqualTo("NN");
            assertThat(usable(t)).as(why).isFalse();
            assertThat(limit(t)).as(why).isEqualTo("ELIGIBILITY_ENDED");
            assertThat(jdbc.queryForObject("SELECT CAST(USED_DISCOUNT_AMT + MERGED_USED_DISCOUNT_AMT AS SIGNED) FROM MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT WHERE MEMBER_ID = ?", Long.class, t)).as(why).isEqualTo(500_000);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_EMPLOYEE_ELIGIBILITY_TERMINATION WHERE MEMBER_ID = ? AND TERMINATION_REASON_CD = ?", Integer.class, t, why)).isEqualTo(1);
            fails("EMPLOYEE_VERIFICATION_BLOCKED", () -> employees.requestCode(t, email()));
        }
    }

    @Test
    @DisplayName("[E2·E3·E5] 강제 취소된 계정이 합쳐지면 남는 계정도 막힌다: 미리 받아 둔 번호도 안 되고, 두 번 이어 합쳐도 이어지며, 그 뒤 다른 임직원 계정을 합쳐도 얻지 못한다")
    void sourceRevokedAndChained() {
        long a = full(), b = full(), c = full(), d = full();
        employee(a);
        revoke(a, "ADMIN_REVOKED");
        String waiting = code(b, email());
        merge(a, b);
        fails("EMPLOYEE_VERIFICATION_BLOCKED", () -> verify(b, waiting));
        merge(b, c);
        fails("EMPLOYEE_VERIFICATION_BLOCKED", () -> employees.requestCode(c, email()));
        employee(d);
        merge(d, c);
        assertThat(yn(c)).isEqualTo("N");
        assertThat(usable(c)).isFalse();
    }

    @Test
    @DisplayName("[E4] 기한 만료와 퇴사로 끝난 남는 계정에는 유효한 자격이 옮겨지고 한도도 열린다")
    void normallyEnded() {
        for (boolean resigned : new boolean[] {true, false}) {
            at(NOW);
            long s = full(), t = full();
            employee(t);
            if (resigned) asAdmin(() -> employees.resign(no(t), "퇴사", A));
            else {
                jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET EMPLOYEE_REVERIFICATION_DUE_DT = '2026-12-05' WHERE MEMBER_ID = ?", t);
                expire();
            }
            assertThat(yn(t)).isEqualTo("N");
            employee(s);
            merge(s, t);
            assertThat(yn(t) + yn(s)).as("퇴사 " + resigned).isEqualTo("YN");
            assertThat(usable(t)).isTrue();
            assertThat(limit(t)).isEqualTo("AVAILABLE");
        }
    }

    @Test
    @DisplayName("[E7] 남는 계정의 기한은 지났고 만료 작업은 아직: 합쳐지는 계정의 유효한 자격이 사라지지 않는다")
    void targetExpiredBeforeJob() {
        long s = full(), t = full();
        employee(t);
        employee(s);
        jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET EMPLOYEE_REVERIFICATION_DUE_DT = '2026-12-05' WHERE MEMBER_ID = ?", t);
        assertThat(usable(t)).isFalse();
        assertThat(usable(s)).isTrue();
        merge(s, t);
        System.out.println("[23] E7 병합 뒤 남는 계정 " + row("SELECT EMPLOYEE_YN, EMPLOYEE_REVERIFICATION_DUE_DT FROM MBR_MEMBER_ELIGIBILITY WHERE MEMBER_ID = ?", t) + ", 쓸 수 있음 " + usable(t));
        assertThat(usable(t)).isTrue();
    }

    @Test
    @DisplayName("[E8] 확인을 시작하는 것과 병합 승인이 함께 오면: 확인 중인 자격이 남는 계정으로 빠져나가지 않는다 (8번)")
    void reviewRace() throws Exception {
        for (int i = 0; i < 8; i++) {
            long s = full(), t = full();
            employee(s);
            long id = ask(s, t);
            List<Object> r = race(List.of(() -> (Object) review(s, "ADMIN_REVOKED"), () -> (Object) approve(id)));
            boolean reviewing = r.get(0) instanceof Long, merged = "COMPLETED".equals(r.get(1));
            assertThat(reviewing ^ merged).as(r.toString()).isTrue();
            assertThat(yn(t)).as(r.toString()).isEqualTo(merged ? "Y" : "N");
        }
    }

    @Test
    @DisplayName("[적기만 함] 취소된 계정을, 이미 다른 회사 이메일로 유효한 임직원인 계정에 합치면 어떻게 되는지. 승인된 규칙에 이 경우가 없다")
    void sourceRevokedTargetValid() {
        long s = full(), t = full();
        employee(s);
        employee(t);
        revoke(s, "FALSE_VERIFICATION");
        merge(s, t);
        System.out.println("[23] 정해지지 않은 경우: 거짓 인증으로 취소된 계정을 유효한 임직원 계정에 합친 뒤 쓸 수 있음 = " + usable(t));
    }
}
