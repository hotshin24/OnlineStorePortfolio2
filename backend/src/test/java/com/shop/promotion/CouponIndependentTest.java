package com.shop.promotion;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.security.JwtProperties;
import com.shop.common.security.JwtService;
import com.shop.common.security.TokenAudience;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.promotion.service.CouponIssueService;
import com.shop.promotion.service.CouponIssueService.Granted;
import com.shop.promotion.service.CouponOrderService;
import com.shop.promotion.service.CouponWalletService;
import com.shop.promotion.service.DiscountBudgetService;
import com.shop.promotion.service.DiscountPolicyService;
import com.shop.promotion.service.DiscountPolicyService.Detail;
import com.shop.promotion.service.DiscountPolicyService.PolicyInput;
import com.shop.promotion.service.DiscountPolicyService.TargetInput;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 23번의 독립 시험: 쿠폰과 할인 예산. 기대값은 확정설계_마케팅전시 3장·8-1·9-3의 글에서 따로 만든 모형이다.
 * 자료를 만드는 도우미만 20번의 CouponPolicyTest와 같다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, CouponIndependentTest.Config.class})
class CouponIndependentTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDateTime START = NOW.plusHours(1), END = NOW.plusDays(30);

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    static class Limits extends PromotionPolicy {
        volatile Long cost = 10_000_000L;
        Limits(CodeCache c) { super(c); }
        @Override public Optional<BigDecimal> approvalDiscountRtLimit() { return Optional.of(new BigDecimal(50)); }
        @Override public Optional<Long> approvalBudgetAmtLimit() { return Optional.ofNullable(cost); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
        @Bean @Primary Limits limits(CodeCache c) { return new Limits(c); }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired Limits limits;
    @Autowired MockMvc mvc;
    @Autowired JwtProperties jwtProps;
    @Autowired DiscountPolicyService policies;
    @Autowired CouponIssueService issue;
    @Autowired CouponWalletService wallet;
    @Autowired CouponOrderService orders;
    @Autowired DiscountBudgetService budget;
    @Autowired TransactionTemplate tx;
    @Autowired com.shop.promotion.service.CouponCodeLimiter limiter;

    long maxChange, maxLog, maxPolicy, maxCoupon, maxStat;

    @BeforeEach
    void save() {
        clock.set(NOW);
        limits.cost = 10_000_000L;
        maxChange = jdbc.queryForObject("SELECT COALESCE(MAX(DATA_CHANGE_LOG_ID), 0) FROM SYS_DATA_CHANGE_LOG", Long.class);
        maxPolicy = jdbc.queryForObject("SELECT COALESCE(MAX(DISCOUNT_POLICY_ID), 0) FROM PRM_DISCOUNT_POLICY", Long.class);
        maxCoupon = jdbc.queryForObject("SELECT COALESCE(MAX(MEMBER_COUPON_ID), 0) FROM PRM_MEMBER_COUPON", Long.class);
        maxStat = jdbc.queryForObject("SELECT COALESCE(MAX(DISCOUNT_POLICY_DAILY_STAT_CHANGE_ID), 0) FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE", Long.class);
        ((java.util.Map<?, ?>) ReflectionTestUtils.getField(limiter, "attempts")).clear();
        maxLog = jdbc.queryForObject("SELECT COALESCE(MAX(ADMIN_ACTION_LOG_ID), 0) FROM SYS_ADMIN_ACTION_LOG", Long.class);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID > ?", maxCoupon);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_BUDGET_LEDGER SET SOURCE_BUDGET_LEDGER_ID = NULL WHERE DISCOUNT_POLICY_ID > ?", maxPolicy);
        for (String t : List.of("PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE", "PRM_DISCOUNT_POLICY_BUDGET_LEDGER", "PRM_MEMBER_COUPON", "PRM_DISCOUNT_POLICY_APPROVAL_HIST", "PRM_DISCOUNT_POLICY_TARGET",
                "PRM_DISCOUNT_POLICY_RULE", "PRM_DISCOUNT_POLICY")) jdbc.update("DELETE FROM " + t + " WHERE DISCOUNT_POLICY_ID > ?", maxPolicy);
        jdbc.update("DELETE FROM MBR_SANCTION WHERE SANCTION_REASON_CD = 'COUPONTEST'");
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxLog);
    }

    // ---------------------------------------------------------------- 정책과 결재

    // ---------------------------------------------------------------- 발급

    // ---------------------------------------------------------------- 주문이 부르는 상태 변경

    private boolean ok(java.util.function.BooleanSupplier work) {
        return tx.execute(s -> work.getAsBoolean());
    }

    private String sums(long policyId) {
        return jdbc.queryForObject("SELECT CONCAT(BUDGET_RESERVED_AMT, '/', BUDGET_USED_AMT, '/', IF(BUDGET_EXHAUSTED_AT IS NULL, 'N', 'Y')) FROM PRM_DISCOUNT_POLICY_RULE WHERE DISCOUNT_POLICY_ID = ?",
                String.class, policyId);
    }

    private String policyNo(long id) {
        return jdbc.queryForObject("SELECT DISCOUNT_POLICY_NO FROM PRM_DISCOUNT_POLICY WHERE DISCOUNT_POLICY_ID = ?", String.class, id);
    }

    private int run(java.util.function.IntSupplier work) {
        return tx.execute(s -> work.getAsInt());
    }

    private String state(long couponId) {
        return jdbc.queryForObject("SELECT CONCAT(COUPON_STATUS_CD, ROW_VER) FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", String.class, couponId);
    }

    private List<String> events(long couponId) {
        return jdbc.queryForList("SELECT COUPON_EVENT_TYPE_CD FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID = ? ORDER BY AFTER_MEMBER_COUPON_ROW_VER", String.class, couponId);
    }

    private List<String> metrics() {
        return jdbc.queryForList("SELECT STAT_METRIC_CD FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE DISCOUNT_POLICY_DAILY_STAT_CHANGE_ID > ? ORDER BY DISCOUNT_POLICY_DAILY_STAT_CHANGE_ID", String.class, maxStat);
    }

    // ---------------------------------------------------------------- 동시성

    // ---------------------------------------------------------------- HTTP

    // ---- 결재

    record Change(String what, java.util.function.UnaryOperator<PolicyInput> to, boolean asksAgain) {}

    /** 승인받은 정책에서 한 칸만 바꾼다. 다음 값은 모두 여전히 결재가 필요한 비용(1,500만 원 이상)이라 재결재로 간다 */
    @Test
    @DisplayName("[23] 결재받은 뒤 한 칸씩 바꾸면: 고객에게 유리해지는 것은 모두 재결재, 줄이는 것과 이름은 승인 그대로")
    void everyFieldAfterApproval() {
        List<Change> all = changes();
        List<String> wrong = new ArrayList<>();
        int n = 0;
        for (Change c : all) {
            PolicyInput base = new PolicyInput("CART_COUPON", "시험", "5,000원 할인", null, "FIXED_AMOUNT", 5_000L, null, null, 50_000, START, END, false, false, 3_000, true, false, true,
                    "DAYS_AFTER_ISSUE", null, 7, "CODE_ENTRY", "FIELD" + ++n, 4_000, 2, "ALL", null, List.of(new TargetInput("MEMBER_GRADE", "INCLUDE", 1, null)), "연말 행사");
            String no = create(base).policy().discountPolicyNo;
            as(7, () -> policies.approve(7, no, 0, null, null));
            PolicyInput to = c.to.apply(base);
            String got;
            try {
                got = as(1, () -> policies.update(1, no, 1, to, null)).policy().approvalStatusCd;
            } catch (BusinessException e) {
                got = e.code().name();
            }
            if (!(c.asksAgain ? "PENDING" : "APPROVED").equals(got)) wrong.add(c.what + " → " + got);
        }
        assertThat(wrong).isEmpty();
    }

    private static List<Change> changes() {
        return List.of(
                new Change("이름", x -> with(x, "customerDisplayNm", "다른 이름"), false),
                new Change("유의 사항", x -> with(x, "noticeDesc", "다른 안내"), false),
                new Change("할인 금액 +1", x -> with(x, "discountAmt", 5_001L), true),
                new Change("할인 금액 −1", x -> with(x, "discountAmt", 4_999L), false),
                new Change("정액 → 정률", x -> with(with(with(x, "discountAmt", null), "benefitMethodCd", "RATE"), "discountRt", new BigDecimal("5")), true),
                new Change("최소 구매 −1", x -> with(x, "minPurchaseAmt", 49_999L), true),
                new Change("최소 구매 +1", x -> with(x, "minPurchaseAmt", 50_001L), false),
                new Change("시작 앞당김", x -> with(x, "startAt", START.minusMinutes(30)), true),
                new Change("시작 늦춤", x -> with(x, "startAt", START.plusMinutes(30)), false),
                new Change("종료 늦춤", x -> with(x, "endAt", END.plusSeconds(1)), true),
                new Change("종료 앞당김", x -> with(x, "endAt", END.minusDays(1)), false),
                new Change("등급 할인과 겹침 허용", x -> with(x, "gradeStackable", true), true),
                new Change("임직원 할인과 겹침 허용", x -> with(x, "employeeStackable", true), true),
                new Change("가입 일수 늘림", x -> with(x, "newMemberJoinDayCnt", 3_001), true),
                new Change("가입 일수 조건 없앰", x -> with(x, "newMemberJoinDayCnt", null), true),
                new Change("가입 일수 줄임", x -> with(x, "newMemberJoinDayCnt", 2_999), false),
                new Change("첫 구매 조건 없앰", x -> with(x, "firstPurchaseOnly", false), true),
                new Change("재가입 제한 없앰", x -> with(x, "rejoinRestrictionApplied", false), true),
                new Change("사용 일수 늘림", x -> with(x, "usageDayCnt", 8), true),
                new Change("사용 일수 줄임", x -> with(x, "usageDayCnt", 6), false),
                new Change("고정 종료로", x -> with(with(with(x, "usageDayCnt", null), "usagePeriodMethodCd", "FIXED_END"), "usageEndAt", END), true),
                new Change("코드 바꿈", x -> with(x, "publicCouponCd", "OTHERCODE"), true),
                new Change("관리자 지급으로", x -> with(with(x, "publicCouponCd", null), "issueMethodCd", "ADMIN_GRANT"), true),
                new Change("발급 수 +1", x -> with(x, "maxIssueQty", 4_001), true),
                new Change("발급 수 없앰", x -> with(x, "maxIssueQty", null), true),
                new Change("발급 수 −1", x -> with(x, "maxIssueQty", 3_999), false),
                new Change("1인 +1", x -> with(x, "perMemberLimitQty", 3), true),
                new Change("1인 −1", x -> with(x, "perMemberLimitQty", 1), false),
                new Change("1인 기간 해마다", x -> with(x, "perMemberLimitPeriodCd", "YEAR"), true),
                new Change("1인 한도 없앰", x -> with(with(x, "perMemberLimitQty", null), "perMemberLimitPeriodCd", null), true),
                new Change("대상 등급 더함", x -> with(x, "targets", List.of(new TargetInput("MEMBER_GRADE", "INCLUDE", 1, null), new TargetInput("MEMBER_GRADE", "INCLUDE", 2, null))), true),
                new Change("대상 없앰(모두)", x -> with(x, "targets", List.of()), true));
    }

    /** 결재가 필요 없는 작은 정책에서 7번이 한 칸만 바꾸고, 3번이 발급 수를 키워 결재를 요청한다. 7번이 할인을 키웠을 때만 승인하지 못한다 */
    @Test
    @DisplayName("[23] 한 칸씩: 할인을 키운 관리자는 남이 요청해도 승인하지 못하고, 줄이거나 이름만 고친 관리자는 승인한다 (AD-62 A)")
    void whoeverWidenedCannotApprove() {
        List<String> wrong = new ArrayList<>();
        int n = 0;
        for (Change c : changes()) {
            String cd = "WHO" + ++n;
            PolicyInput base = new PolicyInput("CART_COUPON", "시험", "5,000원 할인", null, "FIXED_AMOUNT", 5_000L, null, null, 50_000, START, END, false, false, 3_000, true, false, true,
                    "DAYS_AFTER_ISSUE", null, 7, "CODE_ENTRY", cd, 4_000, 2, "ALL", null, List.of(new TargetInput("MEMBER_GRADE", "INCLUDE", 1, null)), "연말 행사");
            limits.cost = 1_000_000_000L;   // 처음에는 결재가 필요 없다
            String no = create(base).policy().discountPolicyNo;
            PolicyInput to = c.to.apply(base);
            try {
                if ("PENDING".equals(as(7, () -> policies.update(7, no, 0, to, null)).policy().approvalStatusCd)) as(7, () -> policies.revokeRequest(7, no, ver(no), null));
                limits.cost = 1_000L;       // 이제 어떤 정책도 결재가 필요하다
                var d = as(3, () -> policies.update(3, no, ver(no), to, null));
                if (!"PENDING".equals(d.policy().approvalStatusCd)) { wrong.add(c.what + ": 결재로 가지 않음 " + d.policy().approvalStatusCd); continue; }
                String can = policies.withActions(policies.detail(no), 7, List.of("PRM_DISCOUNT_POLICY:APPROVE")).actions().get("approve");
                String got;
                try { got = as(7, () -> policies.approve(7, no, ver(no), null, null)).policy().approvalStatusCd; } catch (BusinessException e) { got = e.code().name(); }
                if (!(c.asksAgain ? "DISCOUNT_POLICY_STATE" : "APPROVED").equals(got)) wrong.add(c.what + " → " + got);
                if ((can == null) != "APPROVED".equals(got)) wrong.add(c.what + ": 화면의 단추와 서버가 다름 " + can + " / " + got);
            } catch (BusinessException e) {
                wrong.add(c.what + ": " + e.code() + " " + e.getMessage());
            }
        }
        assertThat(wrong).isEmpty();
    }

    private long ver(String no) { return jdbc.queryForObject("SELECT ROW_VER FROM PRM_DISCOUNT_POLICY WHERE DISCOUNT_POLICY_NO = ?", Long.class, no); }

    /** 레코드의 한 칸만 바꾼 사본 */
    private static PolicyInput with(PolicyInput in, String name, Object value) {
        try {
            var parts = PolicyInput.class.getRecordComponents();
            Object[] v = new Object[parts.length];
            Class<?>[] t = new Class<?>[parts.length];
            boolean found = false;
            for (int i = 0; i < parts.length; i++) {
                t[i] = parts[i].getType();
                boolean me = parts[i].getName().equals(name);
                found |= me;
                v[i] = me ? value : parts[i].getAccessor().invoke(in);
            }
            if (!found) throw new IllegalArgumentException(name);
            return PolicyInput.class.getDeclaredConstructor(t).newInstance(v);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("[23] 조건을 정해 결재를 요청했던 사람은, 다른 담당자가 같은 조건으로 다시 요청해도 승인하지 못한다")
    void approverWhoWroteTheTerms() {
        String no = create(code("WASH").build()).policy().discountPolicyNo;                                   // 1번이 결재 없는 정책을 등록
        as(7, () -> policies.update(7, no, 0, code("WASH").max(9_000).reason("늘림").build(), null));          // 7번이 4,500만 원으로 키워 요청
        as(7, () -> policies.revokeRequest(7, no, 1, null));
        as(3, () -> policies.update(3, no, 2, code("WASH").max(9_000).reason("같은 조건으로 다시").build(), null)); // 3번이 값을 바꾸지 않고 요청
        assertError(() -> as(7, () -> policies.approve(7, no, 3, null, null)), ErrorCode.DISCOUNT_POLICY_STATE);
    }

    @Test
    @DisplayName("[23] 결재 전·반려·회수한 정책은 어떤 길로도 쿠폰이 나가지 않는다")
    void nothingBeforeApproval() {
        clock.set(NOW);
        String[] no = new String[3];
        for (int i = 0; i < 3; i++) no[i] = create(code("CLOSED" + i).max(9_000).reason("연말").build()).policy().discountPolicyNo;
        as(7, () -> policies.reject(7, no[1], 0, "COST_TOO_HIGH", "비쌈", null));
        as(1, () -> policies.revokeRequest(1, no[2], 0, null));
        clock.set(START.plusMinutes(1));
        for (int i = 0; i < 3; i++) {
            String c = "CLOSED" + i, n = no[i];
            assertError(() -> enter(3, c), ErrorCode.COUPON_CODE_INVALID);
            assertThat(results(as(7, () -> issue.grant(7, n, UUID.randomUUID(), List.of(memberNo(3)), "보상", null)))).containsExactly("COUPON_NOT_ISSUABLE");
        }
        assertThat(count("PRM_MEMBER_COUPON")).isZero();
    }

    // ---- 동시

    @Test
    @DisplayName("[23] 같은 코드를 여섯 명이 함께 등록하면 하나만 되고, 막힌 것은 정의·규칙·결재 행을 남기지 않는다. 번호는 겹치지 않는다")
    void sameCodeTogether() throws Exception {
        for (int round = 0; round < 6; round++) {
            String c = "SAME" + round;
            int before = count("PRM_DISCOUNT_POLICY");
            List<Callable<String>> work = new ArrayList<>();
            for (int k = 0; k < 6; k++) {
                long admin = k % 2 == 0 ? 1 : 7;
                boolean big = k > 2;
                String mine = k == 5 ? c + "X" : c;
                work.add(() -> {
                    try {
                        as(admin, () -> policies.create(admin, code(mine).max(big ? 9_000 : 10).reason("함께").build(), null));
                        return "OK";
                    } catch (org.springframework.dao.DuplicateKeyException e) {
                        return "DUP";
                    }
                });
            }
            List<String> r = together(work);
            assertThat(r.subList(0, 5)).as(r.toString()).containsOnlyOnce("OK").filteredOn("DUP"::equals).hasSize(4);
            assertThat(r.get(5)).isEqualTo("OK");
            assertThat(count("PRM_DISCOUNT_POLICY")).isEqualTo(before + 2);
            assertThat(count("PRM_DISCOUNT_POLICY_RULE")).isEqualTo(before + 2);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISCOUNT_POLICY p WHERE p.DISCOUNT_POLICY_ID > ? AND (p.APPROVAL_STATUS_CD <=> 'PENDING') !="
                + " EXISTS (SELECT 1 FROM PRM_DISCOUNT_POLICY_APPROVAL_HIST a WHERE a.DISCOUNT_POLICY_ID = p.DISCOUNT_POLICY_ID)", Integer.class, maxPolicy)).isZero();
    }

    /** 실제 표 네 곳이 서로 맞는가 */
    private void consistent() {
        String mine = " FROM PRM_MEMBER_COUPON c WHERE c.MEMBER_COUPON_ID > " + maxCoupon;
        assertThat(jdbc.queryForObject("SELECT COUNT(*)" + mine + " AND c.ROW_VER + 1 <> (SELECT COUNT(*) FROM PRM_MEMBER_COUPON_HIST h WHERE h.MEMBER_COUPON_ID = c.MEMBER_COUPON_ID)", Integer.class))
                .as("이력 행 수 = 행 버전 + 1").isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*)" + mine + " AND c.COUPON_STATUS_CD <> (SELECT h.AFTER_STATUS_CD FROM PRM_MEMBER_COUPON_HIST h WHERE h.MEMBER_COUPON_ID = c.MEMBER_COUPON_ID"
                + " ORDER BY h.AFTER_MEMBER_COUPON_ROW_VER DESC LIMIT 1)", Integer.class)).as("마지막 이력 = 지금 상태").isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_MEMBER_COUPON_HIST b JOIN PRM_MEMBER_COUPON_HIST a ON a.MEMBER_COUPON_ID = b.MEMBER_COUPON_ID"
                + " AND a.AFTER_MEMBER_COUPON_ROW_VER = b.AFTER_MEMBER_COUPON_ROW_VER - 1 WHERE b.MEMBER_COUPON_ID > ? AND NOT (a.AFTER_STATUS_CD <=> b.BEFORE_STATUS_CD)", Integer.class, maxCoupon))
                .as("이력의 앞뒤가 이어짐").isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISCOUNT_POLICY_RULE r WHERE r.DISCOUNT_POLICY_ID > ? AND (r.ISSUED_QTY <> (SELECT COUNT(*) FROM PRM_MEMBER_COUPON c"
                + " WHERE c.DISCOUNT_POLICY_ID = r.DISCOUNT_POLICY_ID) OR r.ISSUED_QTY > COALESCE(r.MAX_ISSUE_QTY, 1000000))", Integer.class, maxPolicy)).as("발급 누계 = 쿠폰 수 ≤ 한도").isZero();
    }

    @Test
    @DisplayName("[23] 쿠폰 상태를 1,500번 아무렇게나 바꿔도 따로 만든 모형과 같다. 이력, 발급 누계, 실적 기록도 맞는다")
    void randomWalk() {
        java.util.Random rnd = new java.util.Random(2312);
        String[] no = new String[4];
        long[] member = {1, 2, 3};
        for (int p = 0; p < 4; p++) no[p] = create(code("WALK" + p).build()).policy().discountPolicyNo;
        LocalDateTime now = START;
        clock.set(now);
        class M { long id, member; int policy; String st = "AVAILABLE"; long order; LocalDateTime end; }
        List<M> all = new ArrayList<>();
        boolean[] stopped = new boolean[4], revoked = new boolean[4];
        int[][] owned = new int[4][4];
        long used = 0, restored = 0, expired = 0, gone = 0;
        for (int step = 0; step < 1_500; step++) {
            LocalDateTime t = now;
            int op = rnd.nextInt(100);
            if (op < 22 || all.isEmpty()) {
                int p = rnd.nextInt(4);
                long m = member[rnd.nextInt(3)];
                int had = owned[p][(int) m];
                if (stopped[p]) { assertError(() -> enter(m, "WALK" + p, had), ErrorCode.COUPON_CODE_INVALID); limiterReset(); continue; }
                M c = new M();
                c.id = enter(m, "WALK" + p, had);
                c.member = m; c.policy = p; c.end = t.plusDays(7);
                owned[p][(int) m]++;
                all.add(c);
            } else if (op < 48) {   // 한두 장을 한 주문에
                M a = all.get(rnd.nextInt(all.size())), b = rnd.nextInt(3) == 0 ? all.get(rnd.nextInt(all.size())) : a;
                long order = 700_000 + rnd.nextInt(60), who = rnd.nextInt(12) == 0 ? member[rnd.nextInt(3)] : a.member;
                List<M> want = a == b ? List.of(a) : List.of(a, b);
                boolean ok = want.stream().allMatch(c -> c.member == who && (c.st.equals("RESERVED") && c.order == order
                        || c.st.equals("AVAILABLE") && t.isBefore(c.end) && !revoked[c.policy]));
                List<Long> ids = want.stream().map(c -> c.id).toList();
                if (!ok) assertError(() -> run(() -> orders.reserve(who, order, ids, t)), ErrorCode.COUPON_NOT_USABLE);
                else {
                    long fresh = want.stream().filter(c -> c.st.equals("AVAILABLE")).count();
                    assertThat(run(() -> orders.reserve(who, order, ids, t))).isEqualTo((int) fresh);
                    want.forEach(c -> { c.st = "RESERVED"; c.order = order; });
                }
            } else if (op < 64) {
                long order = 700_000 + rnd.nextInt(60);
                List<M> hit = all.stream().filter(c -> c.st.equals("RESERVED") && c.order == order).toList();
                assertThat(run(() -> orders.use(order, t))).isEqualTo(hit.size());
                hit.forEach(c -> c.st = "USED");
                used += hit.size();
            } else if (op < 80) {
                long order = 700_000 + rnd.nextInt(60);
                List<M> hit = all.stream().filter(c -> c.st.equals("RESERVED") && c.order == order).toList();
                assertThat(run(() -> orders.release(order, "PAYMENT_EXPIRED", t))).isEqualTo(hit.size());
                for (M c : hit) {
                    c.order = 0;
                    if (!t.isBefore(c.end)) { c.st = "EXPIRED"; expired++; }
                    else if (revoked[c.policy]) { c.st = "REVOKED"; gone++; }
                    else c.st = "AVAILABLE";
                }
            } else if (op < 93) {
                M a = all.get(rnd.nextInt(all.size()));
                long order = a.order == 0 ? 700_000 : a.order;
                List<M> hit = all.stream().filter(c -> c == a && c.st.equals("USED") && c.order == order && t.isBefore(c.end)).toList();
                assertThat(run(() -> orders.restore(order, List.of(a.id), "ORDER_RETURNED", t))).isEqualTo(hit.size());
                for (M c : hit) {
                    c.order = 0;
                    restored++;
                    if (revoked[c.policy]) { c.st = "REVOKED"; gone++; } else c.st = "AVAILABLE";
                }
            } else if (op < 98) {
                now = now.plusHours(3 + rnd.nextInt(6));
                clock.set(now);
            } else if (step > 500) {
                int p = rnd.nextInt(3);   // 하나는 끝까지 둔다
                if (stopped[p]) continue;
                boolean take = rnd.nextBoolean();
                as(7, () -> policies.stop(7, no[p], 0, "OTHER", null, take, null));
                stopped[p] = true;
                revoked[p] = take;
                if (take) for (M c : all) if (c.policy == p && c.st.equals("AVAILABLE")) { c.st = "REVOKED"; gone++; }
            }
            if (step % 50 == 49) for (M c : all)
                assertThat(jdbc.queryForObject("SELECT CONCAT(COUPON_STATUS_CD, ':', COALESCE(RESERVED_ORDER_ID, USED_ORDER_ID, 0)) FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", String.class, c.id))
                        .as(step + "번째 뒤 쿠폰 " + c.id).isEqualTo(c.st + ":" + (c.st.equals("RESERVED") || c.st.equals("USED") ? c.order : 0));
        }
        consistent();
        java.util.Map<String, Integer> m = new java.util.TreeMap<>();
        metrics().stream().filter(java.util.Objects::nonNull).forEach(x -> m.merge(x, 1, Integer::sum));
        System.out.println("[23] 쿠폰 " + all.size() + "장, 실적 " + m + ", 끝 상태 " + all.stream().collect(java.util.stream.Collectors.groupingBy(c -> c.st, java.util.TreeMap::new, java.util.stream.Collectors.counting())));
        assertThat(m.get("ISSUED_COUPON_CNT")).isEqualTo(all.size());
        assertThat((long) m.getOrDefault("USED_COUPON_CNT", 0)).isEqualTo(used);
        assertThat((long) m.getOrDefault("RESTORED_COUPON_CNT", 0)).isEqualTo(restored);
        assertThat((long) m.getOrDefault("EXPIRED_COUPON_CNT", 0)).isEqualTo(expired);
        assertThat((long) m.getOrDefault("REVOKED_COUPON_CNT", 0)).isEqualTo(gone);
    }

    private void limiterReset() {
        ((java.util.Map<?, ?>) ReflectionTestUtils.getField(limiter, "attempts")).clear();
    }

    @Test
    @DisplayName("[23] 발급, 두 주문의 예약, 결제와 만료, 반품 복원, 중지·회수가 한꺼번에 섞여도 교착 없이 표들이 서로 맞는다 (10번)")
    void couponStorm() throws Exception {
        for (int round = 0; round < 10; round++) {
            String c = "STORM" + round;
            clock.set(NOW);
            String no = create(code(c).max(4).perMember(2, "ALL").build()).policy().discountPolicyNo;
            clock.set(START);
            long a = enter(3, c), b = enter(1, c), base = 710_000 + round * 10;
            run(() -> orders.reserve(1, base + 5, List.of(b), START));
            if (round % 2 == 0) run(() -> orders.use(base + 5, START));
            List<Callable<String>> w = new ArrayList<>();
            w.add(() -> outcome(() -> enter(2, c)));
            w.add(() -> outcome(() -> enter(3, c, 1)));
            w.add(() -> outcome(() -> enter(1, c, 1)));
            w.add(() -> outcome(() -> held(3, () -> orders.reserve(3, base + 1, List.of(a), START))));
            w.add(() -> outcome(() -> held(3, () -> orders.reserve(3, base + 2, List.of(a), START))));
            w.add(() -> outcome(() -> held(1, () -> orders.use(base + 5, START))));
            w.add(() -> outcome(() -> held(1, () -> orders.release(base + 5, "PAYMENT_EXPIRED", START))));
            w.add(() -> outcome(() -> held(1, () -> orders.restore(base + 5, List.of(b), "ORDER_CANCELED", START))));
            boolean stop = round % 3 != 0;
            if (stop) w.add(() -> outcome(() -> as(7, () -> policies.stop(7, no, 0, "OTHER", null, true, null))));
            List<String> r;
            try {
                r = together(w);
            } catch (Exception e) {
                String dump = innodb();
                int at = dump.indexOf("LATEST DETECTED DEADLOCK");
                throw new AssertionError("교착 " + round + "\n" + (at < 0 ? "기록 없음" : dump.substring(at, Math.min(dump.length(), at + 14_000)).replaceAll("(?m)^ \\d+: len .*\\R", "")), e);
            }
            // BusinessException이 아닌 오류(교착 등)면 여기서 실패한다
            assertThat(r.subList(3, 5)).as(r.toString()).satisfies(x -> assertThat(x.stream().filter("OK"::equals).count()).isLessThanOrEqualTo(1));
            consistent();
            if (stop) assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_MEMBER_COUPON c JOIN PRM_DISCOUNT_POLICY p ON p.DISCOUNT_POLICY_ID = c.DISCOUNT_POLICY_ID WHERE p.DISCOUNT_POLICY_NO = ?"
                    + " AND c.COUPON_STATUS_CD = 'AVAILABLE'", Integer.class, no)).as("회수한 뒤 쓸 수 있는 쿠폰").isZero();
            limiterReset();
        }
    }

    @Test
    @DisplayName("[23] 예산 두 개에 주문 60건이 여덟 갈래로 예약·확정·해제·환원을 함께 해도: 누계 = 원장의 합, 어느 순간에도 예산을 넘지 않고, 주문마다 확정과 해제 중 하나뿐이다")
    void budgetStorm() throws Exception {
        long p1 = create(code("BSTORM1").budget(100_000).build()).policy().discountPolicyId, p2 = create(code("BSTORM2").budget(70_000).build()).policy().discountPolicyId;
        List<Callable<String>> work = new ArrayList<>();
        java.util.concurrent.locks.ReentrantLock[] orderLock = new java.util.concurrent.locks.ReentrantLock[60];   // 주문 행 잠금 자리
        java.util.Arrays.setAll(orderLock, x -> new java.util.concurrent.locks.ReentrantLock());
        for (int k = 0; k < 8; k++) {
            int lane = k;
            work.add(() -> {
                java.util.Random r = new java.util.Random(100 + lane);
                for (int n = 0; n < 45; n++) {
                    long order = 720_000 + r.nextInt(60);
                    long amt1 = 3_000 + order % 7 * 1_000, amt2 = 2_000 + order % 5 * 1_000;   // 주문마다 금액은 하나
                    var held = orderLock[(int) (order - 720_000)];
                    held.lock();
                    try {
                    switch (r.nextInt(5)) {
                        case 0, 1 -> tx.execute(s -> { budget.reserve(p1, order, amt1, null, START); return budget.reserve(p2, order, amt2, null, START); });
                        case 2 -> run(() -> budget.settle(order, 1, START));
                        case 3 -> { if (order % 3 == 0) run(() -> budget.release(order, "PAYMENT_EXPIRED", START)); }
                        default -> tx.execute(s -> {
                            budget.lockForOrder(order);
                            int q = 1 + r.nextInt(2);
                            for (long p : new long[]{p1, p2})   // 거절된 할인은 주문에 적히지 않으므로 환원도 없다
                                if (jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE DISCOUNT_POLICY_ID = ? AND ORDER_ID = ? AND BUDGET_EVENT_TYPE_CD = 'RESERVED'", Integer.class, p, order) > 0)
                                    budget.restore(p, order, order * 10, q, p == p1 ? 1_000 : 500, "ORDER_RETURNED", START);
                            return true;
                        });
                    }
                    } finally {
                        held.unlock();
                    }
                }
                return "OK";
            });
        }
        assertThat(together(work)).containsOnly("OK");
        for (long p : new long[]{p1, p2}) {
            assertThat(sums(p)).startsWith(jdbc.queryForObject("SELECT CONCAT(SUM(RESERVED_DELTA_AMT), '/', SUM(USED_DELTA_AMT), '/') FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE DISCOUNT_POLICY_ID = ?", String.class, p));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE DISCOUNT_POLICY_ID = ? AND (RESERVED_AFTER_AMT + USED_AFTER_AMT > BUDGET_AMT OR RESERVED_AFTER_AMT < 0"
                    + " OR USED_AFTER_AMT < 0)", Integer.class, p)).as("예산을 넘은 순간").isZero();
            List<String> odd = jdbc.queryForList("SELECT CONCAT(ORDER_ID, ' ', GROUP_CONCAT(BUDGET_EVENT_TYPE_CD)) FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE DISCOUNT_POLICY_ID = ? GROUP BY ORDER_ID"
                    + " HAVING SUM(BUDGET_EVENT_TYPE_CD = 'RESERVED') > 1 OR SUM(BUDGET_EVENT_TYPE_CD IN ('SETTLED', 'RELEASED')) > SUM(BUDGET_EVENT_TYPE_CD = 'RESERVED') OR SUM(RESERVED_DELTA_AMT) < 0 OR SUM(USED_DELTA_AMT) < 0",
                    String.class, p);
            assertThat(odd).isEmpty();
            // 원장을 번호 순으로 따라가면 행마다 적힌 누계가 이어진다
            long rv = 0, us = 0;
            for (var row : jdbc.queryForList("SELECT RESERVED_DELTA_AMT r, USED_DELTA_AMT u, RESERVED_AFTER_AMT ra, USED_AFTER_AMT ua FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE DISCOUNT_POLICY_ID = ?"
                    + " ORDER BY DISCOUNT_POLICY_BUDGET_LEDGER_ID", p)) {
                rv += ((Number) row.get("r")).longValue();
                us += ((Number) row.get("u")).longValue();
                assertThat(List.of(((Number) row.get("ra")).longValue(), ((Number) row.get("ua")).longValue())).isEqualTo(List.of(rv, us));
            }
        }
        System.out.println("[23] 예산 원장 " + jdbc.queryForList("SELECT BUDGET_EVENT_TYPE_CD t, COUNT(*) n FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE DISCOUNT_POLICY_ID IN (?, ?) GROUP BY 1", p1, p2));
    }

    /** 주문이 하듯 회원 행을 먼저 잠근 뒤 부른다 */
    private int held(long member, java.util.function.IntSupplier work) {
        return tx.execute(s -> {
            jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID = ? FOR UPDATE", Long.class, member);
            return work.getAsInt();
        });
    }

    @Test
    @DisplayName("[23] 관리자가 행사를 멈추고 쿠폰을 회수하는 순간 그 쿠폰으로 주문해도 둘 다 끝난다 (교착 없음)")
    void revokeWhileOrdering() throws Exception {
        clock.set(NOW);
        String no = create(code("REVORD").build()).policy().discountPolicyNo;
        clock.set(START);
        long c = enter(3, "REVORD");
        CountDownLatch memberHeld = new CountDownLatch(1);
        List<String> r = together(List.of(
                () -> {
                    try {
                        return outcome(() -> held(3, () -> {
                            memberHeld.countDown();
                            try { Thread.sleep(1_500); } catch (InterruptedException e) { throw new IllegalStateException(e); }   // 그 사이 회수가 쿠폰을 잡는다
                            return orders.reserve(3, 740_001, List.of(c), START);
                        }));
                    } catch (org.springframework.dao.PessimisticLockingFailureException e) { return "교착"; }
                },
                () -> {
                    memberHeld.await(5, TimeUnit.SECONDS);
                    try {
                        return outcome(() -> as(7, () -> policies.stop(7, no, 0, "OTHER", null, true, null)));
                    } catch (org.springframework.dao.PessimisticLockingFailureException e) { return "교착"; }
                }));
        assertThat(r).as("주문, 회수").doesNotContain("교착");
        consistent();
    }

    /** 교착 기록은 관리 계정만 읽는다. Testcontainers의 root 비밀번호는 시험 계정과 같다 */
    private String innodb() throws Exception {
        String url = jdbc.execute((java.sql.Connection c) -> c.getMetaData().getURL());
        try (var c = java.sql.DriverManager.getConnection(url, "root", "test"); var r = c.createStatement().executeQuery("SHOW ENGINE INNODB STATUS")) {
            r.next();
            return r.getString("Status");
        }
    }

    // ---- 도우미 (20번의 것과 같다)

    // ---------------------------------------------------------------- 도우미

    /** 정액 5,000원, 1,000장(500만 원), 받은 뒤 7일 */
    static class In {
        String code, name = "5,000원 할인", method = "FIXED_AMOUNT", period, reason;
        Long amt = 5_000L, maxAmt;
        BigDecimal rt;
        Integer max = 1_000, per, joinDays;
        boolean first, emp;
        Long budget;
        List<TargetInput> targets = List.of();
        In max(Integer v) { max = v; return this; }
        In budget(long v) { budget = v; return this; }
        In reason(String v) { reason = v; return this; }
        In name(String v) { name = v; return this; }
        In perMember(int n, String p) { per = n; period = p; return this; }
        In joinDays(int n) { joinDays = n; return this; }
        In firstPurchase() { first = true; return this; }
        In employeeExcluded() { emp = true; return this; }
        In rate(String r, Long m) { method = "RATE"; amt = null; rt = new BigDecimal(r); maxAmt = m; return this; }
        In targets(TargetInput... t) { targets = List.of(t); return this; }
        PolicyInput build() {
            return new PolicyInput("CART_COUPON", "시험 " + code, name, null, method, amt, rt, maxAmt, 50_000, START, END, true, true, joinDays, first, emp, false,
                    "DAYS_AFTER_ISSUE", null, 7, "CODE_ENTRY", code, max, per, period, budget, targets, reason);
        }
    }

    /** 처음 넣는 코드. 새로 받지 못하면 EXISTING을 던져 결과에 드러나게 한다 */
    private long enter(long memberId, String code) {
        return enter(memberId, code, 0);
    }

    private long enter(long memberId, String code, int owned) {
        CouponIssueService.Entered e = issue.enterCode(memberId, code, owned);
        if (!e.issued()) throw new Existing();
        return e.memberCouponId();
    }

    static class Existing extends RuntimeException {}

    private static In code(String c) {
        In i = new In();
        i.code = c;
        return i;
    }

    private Detail create(PolicyInput in) {
        return as(1, () -> policies.create(1, in, null));
    }

    private static <T> T as(long adminId, java.util.function.Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(adminId), work);
    }

    private long gradeOf(long memberId) {
        return jdbc.queryForObject("SELECT GRADE_ID FROM MBR_MEMBER WHERE MEMBER_ID = ?", Long.class, memberId);
    }

    private String memberNo(long id) {
        return jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, id);
    }

    private int issued(String policyNo) {
        return jdbc.queryForObject("SELECT r.ISSUED_QTY FROM PRM_DISCOUNT_POLICY p JOIN PRM_DISCOUNT_POLICY_RULE r ON r.DISCOUNT_POLICY_ID = p.DISCOUNT_POLICY_ID WHERE p.DISCOUNT_POLICY_NO = ?",
                Integer.class, policyNo);
    }

    /** 이 시험이 만든 정책에 딸린 행 수 */
    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE DISCOUNT_POLICY_ID > ?", Integer.class, maxPolicy);
    }

    private static List<String> results(List<Granted> g) {
        return g.stream().map(Granted::resultCd).toList();
    }

    private String token(long memberId) {
        return "Bearer " + new JwtService(jwtProps, clock).issue(TokenAudience.MEMBER, memberId).value();
    }

    private static List<String> together(List<Callable<String>> work) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(work.size());
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<String>> f = work.stream().map(w -> ex.submit(() -> { go.await(); return w.call(); })).toList();
            go.countDown();
            List<String> out = new ArrayList<>();
            for (Future<String> x : f) out.add(x.get(30, TimeUnit.SECONDS));
            return out;
        } finally {
            ex.shutdownNow();
        }
    }

    private static String outcome(Runnable r) {
        try {
            r.run();
            return "OK";
        } catch (BusinessException e) {
            return e.code().name();
        } catch (Existing e) {
            return "EXISTING";
        }
    }

    private static void assertError(Runnable r, ErrorCode code) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).as(e.getMessage()).isEqualTo(code));
    }
}
