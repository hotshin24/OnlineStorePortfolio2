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
import com.shop.promotion.mapper.PromotionMapper.PolicySearch;
import com.shop.promotion.service.CouponIssueService;
import com.shop.promotion.service.CouponIssueService.Granted;
import com.shop.promotion.service.CouponOrderService;
import com.shop.promotion.service.CouponWalletService;
import com.shop.promotion.service.DiscountBudgetService;
import com.shop.promotion.service.DiscountPolicyService;
import com.shop.promotion.service.DiscountPolicyService.Detail;
import com.shop.promotion.service.DiscountPolicyService.PolicyInput;
import com.shop.promotion.service.DiscountPolicyService.RunningInput;
import com.shop.promotion.service.DiscountPolicyService.TargetInput;
import com.shop.promotion.service.MemberCouponAdminService;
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
 * 쿠폰 할인 정책, 발급, 쿠폰함. 결재 기준값(할인율 50%, 비용 1,000만 원, 쿠폰-3 A)의 시드 행이 아직 없어 시험이 직접 준다.
 * 테스트 데이터: 회원 1 PLATINUM, 2·3 정상, 4 탈퇴 유예. 관리자 1, 7.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, CouponPolicyTest.Config.class})
class CouponPolicyTest {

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
    @Autowired MemberCouponAdminService memberCoupons;
    @Autowired TransactionTemplate tx;
    @Autowired com.shop.promotion.service.PromotionBatchService batches;
    @Autowired com.shop.promotion.mapper.PromotionCheckMapper checks;
    @Autowired com.shop.promotion.mapper.PromotionMapper promotionMapper;
    @Autowired com.shop.promotion.service.CouponCodeLimiter limiter;
    @Autowired com.shop.promotion.service.CampaignService campaigns;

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
        jdbc.update("UPDATE SYS_BATCH_JOB SET CURRENT_BATCH_RUN_ID = NULL WHERE JOB_CD IN ('PRM_COUPON_EXPIRE', 'PRM_DAILY_CHECK')");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID IN (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD IN ('PRM_COUPON_EXPIRE', 'PRM_DAILY_CHECK'))");
        jdbc.update("DELETE FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID > ?", maxCoupon);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_BUDGET_LEDGER SET SOURCE_BUDGET_LEDGER_ID = NULL WHERE DISCOUNT_POLICY_ID > ?", maxPolicy);
        jdbc.update("DELETE FROM PRM_DISCOUNT_POLICY_TARGET WHERE DISCOUNT_POLICY_ID > ? AND TARGET_TYPE_CD <> 'BUNDLE_GROUP'", maxPolicy);
        for (String t : List.of("PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE", "PRM_DISCOUNT_POLICY_BUDGET_LEDGER", "PRM_MEMBER_COUPON", "PRM_DISCOUNT_POLICY_APPROVAL_HIST", "PRM_DISCOUNT_POLICY_TARGET",
                "PRM_DISCOUNT_POLICY_RULE", "PRM_DISCOUNT_POLICY")) jdbc.update("DELETE FROM " + t + " WHERE DISCOUNT_POLICY_ID > ?", maxPolicy);
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRM_CAMPAIGN' AND TARGET_ROW_ID > 1");
        jdbc.update("DELETE FROM PRM_CAMPAIGN WHERE CAMPAIGN_ID > 1");
        jdbc.update("DELETE FROM MBR_SANCTION WHERE SANCTION_REASON_CD = 'COUPONTEST'");
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxLog);
    }

    // ---------------------------------------------------------------- 정책과 결재

    @Test
    @DisplayName("결재 기준값이 없으면 정책을 저장하지 않는다")
    void noLimitNoSave() {
        limits.cost = null;
        assertError(() -> create(code("WELCOME26").build()), ErrorCode.DISCOUNT_APPROVAL_LIMIT_UNDECIDED);
        assertThat(count("PRM_DISCOUNT_POLICY")).isZero();
    }

    @Test
    @DisplayName("등록: 기준 안이면 결재 없이 예약, 번호는 달마다 이어지고 정의·규칙·대상이 함께 저장된다")
    void createWithoutApproval() {
        Detail a = create(code("WELCOME26").targets(new TargetInput("MEMBER_GRADE", "INCLUDE", 1, null)).build());
        Detail b = create(code("WELCOME27").build());
        assertThat(a.policy().discountPolicyNo).isEqualTo("PRM26120003");   // 테스트 데이터에 12월 정책이 2개 있다
        assertThat(b.policy().discountPolicyNo).isEqualTo("PRM26120004");
        assertThat(a.policy().approvalRequiredYn + a.policy().approvalStatusCd + a.policy().displayStatusCd).isEqualTo("NnullSCHEDULED");
        assertThat(a.targets()).singleElement().satisfies(t -> assertThat(t.targetApplyStartAt + t.targetCode).isEqualTo(START + "WELCOME"));
        assertThat(a.policy().registeredByAdminNm).isNotBlank();
        assertThat(policies.list(new PolicySearch("CART_COUPON", null, "SCHEDULED", "WELCOME2", NOW, END), 1, 50).totalCnt()).isEqualTo(2);
        assertThat(policies.list(new PolicySearch(null, null, "RUNNING", "WELCOME2", null, null), 1, 50).totalCnt()).isZero();
        assertThat(policies.list(new PolicySearch(null, null, null, null, null, null), 1, 2).items()).extracting(p -> p.discountPolicyNo).containsExactly("PRM26120004", "PRM26120003");
        assertThatThrownBy(() -> create(code("WELCOME26").build())).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThat(count("PRM_DISCOUNT_POLICY")).isEqualTo(2);   // 규칙이 막히면 정의도 남지 않는다
        assertError(() -> create(code("bad!").build()), ErrorCode.DISCOUNT_POLICY_INVALID);
        assertError(() -> create(code("WELCOME28").employeeExcluded().build()), ErrorCode.DISCOUNT_POLICY_INVALID);
    }

    @Test
    @DisplayName("결재: 한도 초과·계산 불가면 저장이 곧 요청. 본인 승인·대기 중 수정·남의 회수는 거절, 승인 뒤 이름은 그대로 조건은 재결재")
    void approval() {
        PolicyInput big = code("BIGG").max(3_000).build();   // 5,000원 × 3,000장 = 1,500만 원
        assertThat(policies.check(big)).isEqualTo(new DiscountPolicyService.Checked(true, "COST_EXCEEDED", "ISSUE_LIMIT", 15_000_000L));
        assertError(() -> create(big), ErrorCode.DISCOUNT_POLICY_INVALID);   // 사유 없음
        String no = create(code("BIGG").max(3_000).reason("연말 행사").build()).policy().discountPolicyNo;
        assertError(() -> as(1, () -> policies.approve(1, no, 0, null, null)), ErrorCode.DISCOUNT_POLICY_STATE);
        assertError(() -> as(1, () -> policies.update(1, no, 0, big, null)), ErrorCode.DISCOUNT_POLICY_STATE);
        assertError(() -> as(7, () -> policies.revokeRequest(7, no, 0, null)), ErrorCode.DISCOUNT_POLICY_STATE);
        List<String> all = List.of("PRM_DISCOUNT_POLICY:WRITE", "PRM_DISCOUNT_POLICY:APPROVE");
        var mine = policies.withActions(policies.detail(no), 1, all).actions();
        assertThat(mine.get("approve")).contains("스스로 결정할 수 없습니다");
        assertThat(mine).containsEntry("revokeRequest", null).doesNotContainEntry("update", null);
        assertThat(policies.withActions(policies.detail(no), 7, all).actions()).containsEntry("approve", null);
        assertThat(policies.withActions(policies.detail(no), 7, List.of("PRM_DISCOUNT_POLICY:READ")).actions()).isEmpty();
        assertThat(policies.withActions(policies.detail(no), 7, List.of("PRM_DISCOUNT_POLICY:WRITE")).actions()).containsKey("stop").doesNotContainKeys("grant", "stopAndRevoke");   // AD-61 A
        assertThat(policies.withActions(policies.detail(no), 1, List.of("PRM_DISCOUNT_POLICY:WRITE", "PRM_MEMBER_COUPON:WRITE", "PRM_MEMBER_COUPON:APPROVE")).actions()).containsKeys("grant", "stopAndRevoke");
        assertThatThrownBy(() -> as(7, () -> policies.approve(7, no, 9, null, null))).isInstanceOf(RowVersionConflictException.class);

        clock.set(START.plusMinutes(1));   // 승인 전에는 시작 시각이 지나도 쓸 수 없다
        assertError(() -> enter(3, "BIGG"), ErrorCode.COUPON_CODE_INVALID);
        clock.set(NOW);
        Detail ok = as(7, () -> policies.approve(7, no, 0, "확인", null));
        assertThat(ok.policy().displayStatusCd).isEqualTo("SCHEDULED");
        Detail renamed = as(1, () -> policies.update(1, no, 1, code("BIGG").max(3_000).name("새 이름").build(), null));
        assertThat(renamed.policy().approvalStatusCd).isEqualTo("APPROVED");
        assertThat(renamed.approvals()).hasSize(1);
        Detail more = as(1, () -> policies.update(1, no, 2, code("BIGG").max(4_000).reason("더 많이").build(), null));
        assertThat(more.policy().displayStatusCd).isEqualTo("APPROVAL_PENDING");
        assertThat(more.approvals().getFirst()).satisfies(a -> {
            assertThat(a.approvalRoundSn).isEqualTo(2);
            assertThat(a.approvalRequestTypeCd).isEqualTo("CHANGE_BEFORE_START");
            assertThat(a.requestedPolicyRowVer).isEqualTo(3);
        });
        assertThat(as(1, () -> policies.revokeRequest(1, no, 3, null)).policy().displayStatusCd).isEqualTo("APPROVAL_REVOKED");
        assertError(() -> as(1, () -> policies.update(1, no, 4, code("BIGG").max(10).build(), null)), ErrorCode.DISCOUNT_POLICY_STATE);

        assertThat(policies.check(code("X100").max(null).build()).approvalTriggerCd()).isEqualTo("COST_NOT_CALCULABLE");
        assertThat(policies.check(code("X123").rate("60", null).build()))
                .isEqualTo(new DiscountPolicyService.Checked(true, "RATE_EXCEEDED_COST_NOT_CALCULABLE", "NO_MAX_DISCOUNT", null));
    }

    @Test
    @DisplayName("반려: 사유 코드와 설명이 모두 있어야 하고, 고쳐서 다시 요청하면 2회차. 등록한 사람은 남이 요청해도 승인하지 못한다")
    void reject() {
        String no = create(code("NOPE").max(3_000).reason("연말").build()).policy().discountPolicyNo;
        assertError(() -> as(7, () -> policies.reject(7, no, 0, "COST_TOO_HIGH", " ", null)), ErrorCode.DISCOUNT_POLICY_INVALID);
        assertError(() -> as(7, () -> policies.reject(7, no, 0, "WHATEVER", "비쌈", null)), ErrorCode.DISCOUNT_POLICY_INVALID);
        assertError(() -> as(1, () -> policies.reject(1, no, 0, "COST_TOO_HIGH", "비쌈", null)), ErrorCode.DISCOUNT_POLICY_STATE);
        Detail d = as(7, () -> policies.reject(7, no, 0, "COST_TOO_HIGH", "장수를 줄이세요", null));
        assertThat(d.policy().displayStatusCd).isEqualTo("APPROVAL_REJECTED");
        assertThat(d.approvals().getFirst().rejectionReasonCd).isEqualTo("COST_TOO_HIGH");
        Detail again = as(7, () -> policies.update(7, no, 1, code("NOPE").max(2_500).reason("줄임").build(), null));
        assertThat(again.approvals().getFirst().approvalRequestTypeCd).isEqualTo("INITIAL_START");
        assertError(() -> as(1, () -> policies.approve(1, no, 2, null, null)), ErrorCode.DISCOUNT_POLICY_STATE);
        assertThat(as(3, () -> policies.approve(3, no, 2, null, null)).policy().approvalStatusCd).isEqualTo("APPROVED");
    }

    // ---------------------------------------------------------------- 발급

    @Test
    @DisplayName("코드 등록: 소문자도 받고 쿠폰·이력·누계·실적이 함께 남는다. 실적 기록에 회원 번호가 없다")
    void enterCode() {
        String no = create(code("WELCOME26").perMember(1, "ALL").build()).policy().discountPolicyNo;
        assertError(() -> enter(3, "WELCOME26"), ErrorCode.COUPON_CODE_INVALID);   // 시작 전
        clock.set(START);
        long id = ActorContext.callAs(Actor.member(3), () -> enter(3, " welcome26 "));
        assertThat(jdbc.queryForObject("SELECT ISSUE_KEY_VAL FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", String.class, id)).matches("CODE:\\d+:3:ALL:1");
        assertThat(jdbc.queryForObject("SELECT COUPON_EVENT_TYPE_CD FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID = ? AND AFTER_MEMBER_COUPON_ROW_VER = 0", String.class, id)).isEqualTo("ISSUED");
        assertThat(jdbc.queryForObject("SELECT CONCAT(CREATED_BY_TYPE_CD, ':', STAT_METRIC_CD, ':', METRIC_DELTA_VAL) FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE DISCOUNT_POLICY_DAILY_STAT_CHANGE_ID > ?", String.class, maxStat))
                .isEqualTo("SYSTEM:ISSUED_COUPON_CNT:1");
        assertThat(issued(no)).isEqualTo(1);
        assertThat(issue.enterCode(3, "WELCOME26", 0)).isEqualTo(new CouponIssueService.Entered(id, false, 1, false));   // 답이 끊겨 다시 보낸 것
        assertError(() -> enter(3, "WELCOME26", 1), ErrorCode.COUPON_LIMIT_REACHED);
        clock.set(END);
        assertError(() -> enter(1, "WELCOME26"), ErrorCode.COUPON_CODE_INVALID);   // 끝나는 시각부터
    }

    @Test
    @DisplayName("회원 조건: 등급, 가입 일수, 제재, 탈퇴 유예, 테스트 계정이면 까닭을 말하지 않고 거절")
    void eligibility() {
        create(code("GRADE1").targets(new TargetInput("MEMBER_GRADE", "INCLUDE", gradeOf(3), null)).build());
        create(code("NEWB").joinDays(120).build());
        create(code("ANYONE").build());
        create(code("FIRST").firstPurchase().build());
        clock.set(START);
        assertError(() -> enter(1, "GRADE1"), ErrorCode.COUPON_MEMBER_NOT_ELIGIBLE);
        assertThat(enter(3, "GRADE1")).isPositive();
        assertError(() -> enter(3, "NEWB"), ErrorCode.COUPON_MEMBER_NOT_ELIGIBLE);   // 2025-06 가입
        assertThat(enter(2, "NEWB")).isPositive();                                      // 2026-09-01 가입
        assertError(() -> enter(4, "ANYONE"), ErrorCode.COUPON_MEMBER_NOT_ELIGIBLE);
        Long buyer = jdbc.queryForObject("SELECT MIN(o.MEMBER_ID) FROM ORD_ORDER o JOIN ORD_ORDER_ITEM x ON x.ORDER_ID = o.ORDER_ID JOIN ORD_ORDER_ITEM_DETAIL i ON i.ORDER_ITEM_ID = x.ORDER_ITEM_ID JOIN MBR_MEMBER m ON m.MEMBER_ID = o.MEMBER_ID"
                + " WHERE i.ORDER_ITEM_STATUS_CD = 'PURCHASE_CONFIRMED' AND m.MEMBER_STATUS_CD = 'ACTIVE'", Long.class);
        assertThat(buyer).as("구매 확정이 있는 회원").isNotNull();
        assertError(() -> enter(buyer, "FIRST"), ErrorCode.COUPON_MEMBER_NOT_ELIGIBLE);
        jdbc.update("INSERT INTO MBR_SANCTION (MEMBER_ID, RESTRICTION_TYPE_CD, SANCTION_SOURCE_CD, SANCTION_REASON_CD, SANCTION_STATUS_CD, STATUS_CHANGED_AT, SANCTION_START_AT, SANCTION_END_AT,"
                + " REQUESTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (2, 'COUPON_POINT', 'ADMIN', 'COUPONTEST', 'ACTIVE', ?, ?, ?, 1, 'ADMIN', '1')", NOW, NOW, END);
        assertError(() -> enter(2, "ANYONE"), ErrorCode.COUPON_MEMBER_NOT_ELIGIBLE);
        assertThat(com.shop.member.sanction.SanctionGuard.CONNECTED).contains(com.shop.member.sanction.SanctionRules.Type.COUPON_POINT);   // 관리자가 걸 수 있는 제한
        jdbc.update("UPDATE MBR_MEMBER SET TEST_ACCOUNT_YN = 'Y' WHERE MEMBER_ID = 3");
        try {
            assertError(() -> enter(3, "ANYONE"), ErrorCode.COUPON_MEMBER_NOT_ELIGIBLE);
        } finally {
            jdbc.update("UPDATE MBR_MEMBER SET TEST_ACCOUNT_YN = 'N' WHERE MEMBER_ID = 3");
        }
    }

    @Test
    @DisplayName("틀린 코드는 30분에 10번까지. 그 뒤에는 맞는 코드도 429, 30분이 지나면 다시 받는다")
    void codeAttempts() {
        create(code("RIGHT").build());
        clock.set(START);
        for (int i = 0; i < 10; i++) assertError(() -> enter(3, "WRONG"), ErrorCode.COUPON_CODE_INVALID);
        assertError(() -> enter(3, "RIGHT"), ErrorCode.COUPON_CODE_TOO_MANY_ATTEMPTS);
        assertThat(enter(1, "RIGHT")).isPositive();   // 다른 회원은 상관없다
        clock.set(START.plusMinutes(31));
        assertThat(enter(3, "RIGHT")).isPositive();
    }

    @Test
    @DisplayName("동시성: 맞는 코드를 40번 함께 넣으면 쿠폰은 한 장이고 모두 그 쿠폰을 돌려받는다. 틀렸다는 답이 없고 틀린 횟수도 늘지 않는다. 틀린 코드 40번은 10번만 세고 나머지는 막는다")
    void codeTogether() throws Exception {
        create(code("RIGHT").build());
        clock.set(START);
        List<String> same = together(java.util.stream.IntStream.range(0, 40).<Callable<String>>mapToObj(i -> () -> outcome(() -> issue.enterCode(3, "RIGHT", 0))).toList());
        assertThat(same).containsOnly("OK");
        assertThat(count("PRM_MEMBER_COUPON")).isEqualTo(1);
        List<String> wrong = together(java.util.stream.IntStream.range(0, 40).<Callable<String>>mapToObj(i -> () -> outcome(() -> issue.enterCode(3, "WRONG" + i, 0))).toList());
        assertThat(wrong.stream().filter("COUPON_CODE_INVALID"::equals).count()).isEqualTo(10);
        assertThat(wrong.stream().filter("COUPON_CODE_TOO_MANY_ATTEMPTS"::equals).count()).isEqualTo(30);
    }

    @Test
    @DisplayName("관리자 지급: 한 명이 거절돼도 나머지는 받고, 같은 요청 키를 다시 보내면 또 주지 않는다")
    void grant() {
        String no = create(code("ANY1").build()).policy().discountPolicyNo;
        clock.set(START);
        UUID key = UUID.randomUUID();
        List<String> who = List.of(memberNo(3), memberNo(4), "M0000000000");
        assertThat(results(as(1, () -> issue.grant(1, no, key, who, "사과 보상", null)))).containsExactly("ISSUED", "COUPON_MEMBER_NOT_ELIGIBLE", "MEMBER_NOT_FOUND");
        assertThat(results(as(1, () -> issue.grant(1, no, key, who, "사과 보상", null)))).containsExactly("ALREADY_ISSUED", "COUPON_MEMBER_NOT_ELIGIBLE", "MEMBER_NOT_FOUND");
        assertThat(count("PRM_MEMBER_COUPON")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT CONCAT(EVENT_DETAIL_DESC, PROCESSED_BY_ADMIN_USER_ID) FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID > ?", String.class, maxCoupon)).isEqualTo("사과 보상1");
        assertThat(issued(no)).isEqualTo(1);
    }

    @Test
    @DisplayName("중지와 회수: 새 발급이 막히고 사용 가능 쿠폰이 회수된다. 회수가 끊겼으면 같은 요청으로 이어서 한다")
    void stop() {
        String no = create(code("STOPME").build()).policy().discountPolicyNo;
        clock.set(START);
        enter(1, "STOPME");
        enter(3, "STOPME");
        assertThat(policies.detail(no).availableCouponCnt()).isEqualTo(2);
        assertThat(as(7, () -> policies.stop(7, no, 0, "INPUT_ERROR", null, true, null)).revokedCnt()).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT CONCAT(c.COUPON_STATUS_CD, c.ROW_VER, h.AFTER_STATUS_CD, h.AFTER_MEMBER_COUPON_ROW_VER) FROM PRM_MEMBER_COUPON c JOIN PRM_MEMBER_COUPON_HIST h"
                + " ON h.MEMBER_COUPON_ID = c.MEMBER_COUPON_ID AND h.COUPON_EVENT_TYPE_CD = 'REVOKED' WHERE c.MEMBER_COUPON_ID > ?", String.class, maxCoupon)).containsExactly("REVOKED1REVOKED1", "REVOKED1REVOKED1");
        assertError(() -> enter(2, "STOPME"), ErrorCode.COUPON_CODE_INVALID);
        assertThat(as(7, () -> policies.stop(7, no, 1, "INPUT_ERROR", null, true, null)).revokedCnt()).isZero();
        assertError(() -> as(7, () -> policies.stop(7, no, 1, "INPUT_ERROR", null, false, null)), ErrorCode.DISCOUNT_POLICY_STATE);
        assertThat(wallet.list(3, true, null, 10).items()).first().satisfies(v -> assertThat(v.status()).isEqualTo("REVOKED"));
    }

    @Test
    @DisplayName("관리자 회원 쿠폰: 회원번호·정책 번호로 찾고, 한 장 회수하면 이력에 사유와 관리자가 남는다. 예약된 쿠폰과 옛 화면은 거절")
    void adminMemberCoupons() {
        String no = create(code("ADMC").build()).policy().discountPolicyNo;
        clock.set(START);
        long a = enter(3, "ADMC"), b = enter(1, "ADMC");
        var q = new MemberCouponAdminService.Search(memberNo(3), no, null, null, null, null);
        assertThat(memberCoupons.list(q, 1, 50).items()).singleElement().satisfies(c -> assertThat(c.memberCouponId + c.couponStatusCd + c.rowVer).isEqualTo(a + "AVAILABLE0"));
        assertThat(memberCoupons.list(new MemberCouponAdminService.Search(null, null, "AVAILABLE", "CODE_ENTRY", null, null), 1, 50).items())
                .extracting(c -> c.memberCouponId).contains(a, b);
        run(() -> orders.reserve(1, 900, List.of(b), START));
        assertError(() -> as(7, () -> { memberCoupons.revoke(7, b, 1, "잘못 지급", null); return 0; }), ErrorCode.COUPON_NOT_REVOCABLE);
        assertThatThrownBy(() -> as(7, () -> { memberCoupons.revoke(7, a, 5, "잘못 지급", null); return 0; })).isInstanceOf(RowVersionConflictException.class);
        as(7, () -> { memberCoupons.revoke(7, a, 0, " 잘못 지급 ", null); return 0; });
        assertThat(state(a)).isEqualTo("REVOKED1");
        assertThat(memberCoupons.history(a)).hasSize(2).last().satisfies(h -> {
            assertThat(h.couponEventReasonCd + h.eventDetailDesc).isEqualTo("ADMIN_REVOKED잘못 지급");
            assertThat(h.processedByAdminNm).isNotBlank();
        });
    }

    // ---------------------------------------------------------------- 주문이 부르는 상태 변경

    @Test
    @DisplayName("예약 → 사용 → 복원: 두 번 불러도 한 번만 바뀌고, 남의 쿠폰과 섞이면 아무것도 예약하지 않는다")
    void reserveUseRestore() {
        create(code("ORDERA").build());
        clock.set(START);
        long mine = enter(3, "ORDERA"), others = enter(1, "ORDERA");
        assertError(() -> run(() -> orders.reserve(3, 900, List.of(mine, others), START)), ErrorCode.COUPON_NOT_USABLE);
        assertThat(state(mine)).isEqualTo("AVAILABLE0");
        assertThat(run(() -> orders.reserve(3, 900, List.of(mine), START))).isEqualTo(1);
        assertThat(run(() -> orders.reserve(3, 900, List.of(mine), START))).isZero();
        assertError(() -> run(() -> orders.reserve(3, 901, List.of(mine), START)), ErrorCode.COUPON_NOT_USABLE);
        assertThat(run(() -> orders.use(900, START))).isEqualTo(1);
        assertThat(run(() -> orders.use(900, START))).isZero();
        assertThat(run(() -> orders.release(900, "PAYMENT_FAILED", START))).isZero();   // 승인 뒤에 온 만료·실패는 사용을 되돌리지 않는다
        assertThat(run(() -> orders.restore(900, List.of(mine), "ORDER_CANCELED", START))).isEqualTo(1);
        assertThat(run(() -> orders.restore(900, List.of(mine), "ORDER_CANCELED", START))).isZero();
        assertThat(state(mine)).isEqualTo("AVAILABLE3");
        assertThat(events(mine)).containsExactly("ISSUED", "RESERVED", "USED", "RESTORED");
        assertThat(metrics()).containsExactly("ISSUED_COUPON_CNT", "ISSUED_COUPON_CNT", "USED_COUPON_CNT", "RESTORED_COUPON_CNT");
    }

    @Test
    @DisplayName("예약 해제와 복원의 갈래: 회수된 정책이면 이어서 회수, 만료가 지났으면 해제는 만료·복원은 사용 그대로. 회수된 뒤에도 예약한 주문은 결제된다")
    void releaseRestorePaths() {
        String no = create(code("ORDERB").build()).policy().discountPolicyNo;
        clock.set(START);
        long a = enter(3, "ORDERB"), b = enter(3, "ORDERB", 1), c = enter(1, "ORDERB"), d = enter(2, "ORDERB");
        run(() -> orders.reserve(3, 901, List.of(a), START));
        run(() -> orders.reserve(3, 902, List.of(b), START));
        run(() -> orders.reserve(1, 903, List.of(c), START));
        run(() -> orders.reserve(2, 904, List.of(d), START));
        run(() -> orders.use(903, START));
        LocalDateTime late = START.plusDays(7);   // 받은 뒤 7일이면 만료
        run(() -> orders.release(904, "PAYMENT_EXPIRED", late));
        assertThat(state(d)).isEqualTo("EXPIRED2");
        assertThat(run(() -> orders.restore(903, List.of(c), "ORDER_RETURNED", late))).isZero();
        assertThat(state(c)).isEqualTo("USED2");
        assertThat(as(7, () -> policies.stop(7, no, 0, "INPUT_ERROR", null, true, null)).revokedCnt()).isZero();   // 예약·사용 중인 것은 건드리지 않는다
        assertThat(run(() -> orders.use(901, START))).isEqualTo(1);
        run(() -> orders.release(902, "PAYMENT_FAILED", START));
        assertThat(state(b)).isEqualTo("REVOKED3");
        assertThat(events(b)).containsExactly("ISSUED", "RESERVED", "RESERVATION_RELEASED", "REVOKED");
        run(() -> orders.restore(901, List.of(a), "ORDER_CANCELED", START));
        assertThat(events(a)).containsExactly("ISSUED", "RESERVED", "USED", "RESTORED", "REVOKED");
    }

    @Test
    @DisplayName("동시성: 같은 쿠폰을 두 주문이 함께 예약하면 하나만, 결제 승인과 만료가 겹치면 사용이나 해제 중 하나만")
    void orderRaces() throws Exception {
        create(code("ORDERC").build());
        clock.set(START);
        for (int i = 0; i < 6; i++) {
            long id = enter(3, "ORDERC", i), o1 = 1000 + i * 2, o2 = o1 + 1;
            assertThat(together(List.of(() -> outcome(() -> run(() -> orders.reserve(3, o1, List.of(id), START))),
                    () -> outcome(() -> run(() -> orders.reserve(3, o2, List.of(id), START)))))).containsExactlyInAnyOrder("OK", "COUPON_NOT_USABLE");
            long won = jdbc.queryForObject("SELECT RESERVED_ORDER_ID FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", Long.class, id);
            List<String> r = together(List.of(() -> "" + run(() -> orders.use(won, START)), () -> "" + run(() -> orders.release(won, "PAYMENT_EXPIRED", START))));
            assertThat(r).containsExactlyInAnyOrder("1", "0");
            assertThat(state(id)).isEqualTo("1".equals(r.getFirst()) ? "USED2" : "AVAILABLE2");
        }
    }

    @Test
    @DisplayName("예산: 예약 → 확정 → 일부 환원. 모자라면 거절만 기록, 다시 불러도 그대로, 다른 금액이면 409, 쓴 것보다 많이 환원 못 함, 다 쓰면 소진되고 환원하면 풀림")
    void budgetFlow() {
        long id = create(code("BUDG").budget(10_000).build()).policy().discountPolicyId;
        assertThat(ok(() -> budget.reserve(id, 1, 6_000, null, START))).isTrue();
        assertThat(ok(() -> budget.reserve(id, 1, 6_000, null, START))).isTrue();
        assertError(() -> ok(() -> budget.reserve(id, 1, 5_000, null, START)), ErrorCode.BUDGET_EVENT_CONFLICT);
        assertThat(ok(() -> budget.reserve(id, 2, 6_000, null, START))).isFalse();
        assertThat(ok(() -> budget.reserve(id, 2, 6_000, null, START))).isFalse();
        assertThat(sums(id)).isEqualTo("6000/0/N");
        assertThat(run(() -> budget.settle(1, 77, START))).isEqualTo(1);
        assertThat(run(() -> budget.settle(1, 77, START))).isZero();
        assertThat(run(() -> budget.release(1, "PAYMENT_EXPIRED", START))).isZero();   // 확정 뒤의 만료는 바꾸지 않는다
        assertThat(ok(() -> budget.reserve(id, 3, 4_000, null, START))).isTrue();
        assertThat(sums(id)).isEqualTo("4000/6000/N");                                    // 예약까지 차도 소진은 아니다
        run(() -> budget.release(3, "PAYMENT_FAILED", START));
        assertThat(run(() -> budget.settle(3, 78, START))).isZero();                      // 늦은 승인
        assertThat(ok(() -> budget.reserve(id, 4, 4_000, null, START))).isTrue();
        run(() -> budget.settle(4, 79, START));
        assertThat(sums(id)).isEqualTo("0/10000/Y");
        assertThat(policies.detail(policyNo(id)).policy().displayStatusCd).isEqualTo("BUDGET_EXHAUSTED");
        assertThat(ok(() -> budget.restore(id, 1, 501, 1, 2_000, "ORDER_RETURNED", START))).isTrue();
        assertThat(ok(() -> budget.restore(id, 1, 501, 1, 2_000, "ORDER_RETURNED", START))).isFalse();
        assertError(() -> ok(() -> budget.restore(id, 1, 501, 2, 4_001, "ORDER_RETURNED", START)), ErrorCode.BUDGET_EVENT_CONFLICT);
        assertThat(ok(() -> budget.restore(id, 1, 501, 3, 4_000, "ORDER_CANCELED", START))).isTrue();
        assertThat(sums(id)).isEqualTo("0/4000/N");
        assertThat(jdbc.queryForObject("SELECT CONCAT(SUM(RESERVED_DELTA_AMT), '/', SUM(USED_DELTA_AMT)) FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE DISCOUNT_POLICY_ID = ?", String.class, id)).isEqualTo("0/4000");
        assertThat(jdbc.queryForObject("SELECT CONCAT(CHANGE_SOURCE_TYPE_CD, ':', CREATED_BY_TYPE_CD) FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE DISCOUNT_POLICY_ID = ?", String.class, id))
                .isEqualTo("BUDGET_EVENT:SYSTEM");
        assertThat(policies.detail(policyNo(id)).policy().rowVer).isZero();   // 누계는 관리자의 저장과 부딪치지 않는다
    }

    @Test
    @DisplayName("예산 누계 SQL은 음수와 예산 초과를 0행으로 거절한다")
    void budgetUpdateRejectsInvalidTotals() {
        long id = create(code("BUDGUARD").budget(10_000).build()).policy().discountPolicyId;
        tx.executeWithoutResult(s -> {
            var b = promotionMapper.lockBudget(id);
            b.reservedAmt = 10_001;
            assertThat(promotionMapper.updateBudget(b)).isZero();
            b.reservedAmt = -1;
            assertThat(promotionMapper.updateBudget(b)).isZero();
            b.reservedAmt = 0; b.usedAmt = -1;
            assertThat(promotionMapper.updateBudget(b)).isZero();
        });
        assertThat(sums(id)).isEqualTo("0/0/N");
    }

    @Test
    @DisplayName("동시성: 남은 예산으로 한 건만 될 때 네 주문이 함께 예약하면 한 건만, 확정과 해제가 겹치면 하나만")
    void budgetRaces() throws Exception {
        for (int i = 0; i < 5; i++) {
            long id = create(code("BUDR" + i).budget(9_000).build()).policy().discountPolicyId, base = 100 + i * 10;
            List<Callable<String>> c = new ArrayList<>();
            for (int k = 0; k < 4; k++) {
                long order = base + k;
                c.add(() -> order + ":" + ok(() -> budget.reserve(id, order, 5_000, null, START)));
            }
            List<String> r = together(c);
            assertThat(r.stream().filter(x -> x.endsWith("true"))).hasSize(1);
            long won = Long.parseLong(r.stream().filter(x -> x.endsWith("true")).findFirst().orElseThrow().split(":")[0]);
            assertThat(together(List.of(() -> "" + run(() -> budget.settle(won, 1, START)), () -> "" + run(() -> budget.release(won, "PAYMENT_EXPIRED", START))))).containsExactlyInAnyOrder("1", "0");
            assertThat(sums(id)).isIn("0/5000/N", "0/0/N");
        }
    }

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

    @Test
    @DisplayName("동시성: 남은 1장을 세 회원이 함께 받으면 한 명만 받고 누계는 한도 그대로")
    void lastOne() throws Exception {
        for (int i = 0; i < 5; i++) {
            String cd = "LAST" + i, no = create(code(cd).max(1).build()).policy().discountPolicyNo;
            clock.set(START);
            List<String> r = together(List.of(() -> outcome(() -> enter(1, cd)), () -> outcome(() -> enter(2, cd)), () -> outcome(() -> enter(3, cd))));
            assertThat(r).containsExactlyInAnyOrder("OK", "COUPON_SOLD_OUT", "COUPON_SOLD_OUT");
            assertThat(issued(no)).isEqualTo(1);
            clock.set(NOW);
        }
        assertThat(count("PRM_MEMBER_COUPON")).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID > ?", Integer.class, maxCoupon)).isEqualTo(5);
    }

    @Test
    @DisplayName("동시성: 1인 2장 쿠폰을 같은 회원이 네 번 함께 눌러도 한 장만. 한 장 더 받겠다고 하면 그때 두 번째 장, 세 번째는 거절")
    void sameMember() throws Exception {
        for (int i = 0; i < 5; i++) {
            String cd = "ONCE" + i;
            create(code(cd).perMember(2, "MONTH").build());
            clock.set(START);
            Callable<String> first = () -> outcome(() -> enter(3, cd)), more = () -> outcome(() -> enter(3, cd, 1));
            assertThat(together(List.of(first, first, first, first))).containsExactlyInAnyOrder("OK", "EXISTING", "EXISTING", "EXISTING");
            assertThat(together(List.of(more, more, more, more))).containsExactlyInAnyOrder("OK", "EXISTING", "EXISTING", "EXISTING");
            assertThat(outcome(() -> enter(3, cd, 2))).isEqualTo("COUPON_LIMIT_REACHED");
            clock.set(NOW);
        }
    }

    @Test
    @DisplayName("첫 구매 쿠폰은 구매 확정 전이면 여러 장 받을 수 있다. 한 주문에만 쓰게 막는 일은 주문이 한다 (PM-195 A)")
    void firstPurchaseTwice() {
        create(code("FIRSTA").firstPurchase().build());
        create(code("FIRSTB").firstPurchase().perMember(1, "ALL").build());
        clock.set(START);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER o JOIN ORD_ORDER_ITEM x ON x.ORDER_ID = o.ORDER_ID JOIN ORD_ORDER_ITEM_DETAIL i ON i.ORDER_ITEM_ID = x.ORDER_ITEM_ID WHERE o.MEMBER_ID = 3 AND i.ORDER_ITEM_STATUS_CD = 'PURCHASE_CONFIRMED'",
                Integer.class)).isZero();
        enter(3, "FIRSTA");
        enter(3, "FIRSTA", 1);
        enter(3, "FIRSTB");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_MEMBER_COUPON WHERE MEMBER_ID = 3 AND COUPON_STATUS_CD = 'AVAILABLE' AND MEMBER_COUPON_ID > ?", Integer.class, maxCoupon)).isEqualTo(3);
    }

    // ---------------------------------------------------------------- 권한 (AD-61 A)

    @Autowired com.shop.notification.vendor.FakeNotificationVendorClient sms;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwords;
    @Autowired com.shop.common.crypto.FieldCipher cipher;

    @Test
    @DisplayName("HTTP 권한: MD는 지급까지, 회수와 이미 준 쿠폰까지 거두는 중지는 최고 관리자만. 창고 담당은 조회도 403. 거절된 요청은 아무것도 바꾸지 않고 된 작업만 회원 쿠폰 메뉴로 기록된다")
    void couponPermissions() throws Exception {
        String cols = "ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT";
        var admins = jdbc.queryForList("SELECT " + cols + " FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 7, 21)");
        java.util.Map<String, String> logs = java.util.Map.of("SYS_PII_ACCESS_LOG", "PII_ACCESS_LOG_ID", "SYS_ADMIN_SESSION", "ADMIN_SESSION_ID", "SYS_VERIFICATION_CODE", "VERIFICATION_CODE_ID",
                "SYS_NOTIFICATION_SEND", "NOTIFICATION_SEND_ID");
        java.util.Map<String, Long> max = new java.util.HashMap<>();
        logs.forEach((tb, id) -> max.put(tb, jdbc.queryForObject("SELECT COALESCE(MAX(" + id + "), 0) FROM " + tb, Long.class)));
        try {
            for (long id : new long[]{1, 7, 21})
                jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                        passwords.encode("Coupon-Test-1!"), cipher.encrypt(phone(id)), id);
            String no = create(code("PERM").build()).policy().discountPolicyNo;
            clock.set(START);
            var kim = login("md.kim", 7);
            var root = login("admin.root", 1);
            var wh = login("wh.ich", 21);
            String grants = "/api/admin/discount-policies/" + no + "/grants", stop = "/api/admin/discount-policies/" + no + "/stop";
            String body = "{\"requestKey\": \"" + UUID.randomUUID() + "\", \"memberNos\": [\"" + memberNo(3) + "\"], \"reason\": \"시험\"}";
            send(wh, "/api/admin/discount-policies/" + no + "/grants", body, 403);
            mvc.perform(wh.apply(get("/api/admin/member-coupons").param("policyNo", no)).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(status().isForbidden());
            assertThat(count("PRM_MEMBER_COUPON")).isZero();
            send(kim, grants, body, 200);
            mvc.perform(kim.apply(get("/api/admin/member-coupons").param("policyNo", no)).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(1));
            long id = jdbc.queryForObject("SELECT MAX(MEMBER_COUPON_ID) FROM PRM_MEMBER_COUPON", Long.class);
            String revoke = "/api/admin/member-coupons/" + id + "/revoke", why = "{\"rowVer\": 0, \"reason\": \"잘못 줌\"}";
            send(kim, revoke, why, 403);
            send(kim, stop, "{\"rowVer\": 0, \"reasonCd\": \"OTHER\", \"revokeIssued\": true}", 403);
            assertThat(state(id)).isEqualTo("AVAILABLE0");
            assertThat(policies.detail(no).policy().useYn).isEqualTo("Y");
            send(root, revoke, why, 204);
            assertThat(state(id)).isEqualTo("REVOKED1");
            send(kim, stop, "{\"rowVer\": 0, \"reasonCd\": \"OTHER\", \"revokeIssued\": false}", 200);   // 거두지 않는 중지는 할인 정책 쓰기로 된다
            assertThat(jdbc.queryForList("SELECT CONCAT(ADMIN_USER_ID, ' ', ACTION_TYPE_CD, ' ', SCREEN_FUNCTION_CD) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID",
                    String.class, maxLog)).endsWith("7 CREATE PRM_MEMBER_COUPON", "1 STATUS_CHANGE PRM_MEMBER_COUPON", "7 STATUS_CHANGE PRM_DISCOUNT_POLICY").noneMatch(l -> l.startsWith("21 "));
        } finally {
            clock.set(NOW);
            for (var r : admins) jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_LOGIN_AT = ?,"
                    + " LAST_AUTHENTICATION_FAILED_AT = ?, UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = ?", r.get("PASSWORD_HASH"), r.get("MOBILE_PHONE_NUMBER_ENC"),
                    r.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), r.get("LAST_LOGIN_AT"), r.get("LAST_AUTHENTICATION_FAILED_AT"), r.get("UPDATED_BY_TYPE_CD"), r.get("UPDATED_BY"), r.get("UPDATED_AT"),
                    r.get("ADMIN_USER_ID"));
            for (String tb : List.of("SYS_PII_ACCESS_LOG", "SYS_NOTIFICATION_SEND", "SYS_VERIFICATION_CODE", "SYS_ADMIN_SESSION")) jdbc.update("DELETE FROM " + tb + " WHERE " + logs.get(tb) + " > ?", max.get(tb));
        }
    }

    private void send(java.util.function.UnaryOperator<org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> who, String url, String body, int expected) throws Exception {
        var r = mvc.perform(who.apply(post(url)).contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertThat(r.getStatus()).as(url + " " + r.getContentAsString()).isEqualTo(expected);
        if (expected == 403) assertThat(r.getContentAsString()).contains("ADMIN_PERMISSION_DENIED");
    }

    private static String phone(long id) { return String.format("0109000%04d", id); }

    private java.util.function.UnaryOperator<org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> login(String loginId, long adminId) throws Exception {
        var r = mvc.perform(post("/api/admin/auth/login").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"" + loginId + "\", \"password\": \"Coupon-Test-1!\"}")).andReturn().getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        var session = r.getCookie("SHOP_ADMIN_SESSION");
        var csrf = r.getCookie("SHOP_ADMIN_CSRF");
        java.util.function.UnaryOperator<org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> with = b -> b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        mvc.perform(with.apply(post("/api/admin/auth/mfa")).contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}"))
                .andExpect(status().isNoContent());
        return with;
    }

    // ---------------------------------------------------------------- 캠페인

    private static com.shop.promotion.service.CampaignService.CampaignInput campaign(String name, Long budget, String utm, String result) {
        return new com.shop.promotion.service.CampaignService.CampaignInput(name, "SEASON_SALE", START, END, budget, null, null, 100, "목표", null, utm, 7L, result);
    }

    @Test
    @DisplayName("캠페인: 묶은 할인의 비용을 세 갈래로 더하고, 상한 없는 할인이 있으면 예산 안이라고 하지 않는다. 멈춘 할인은 쓴 금액만")
    void campaignCosts() {
        assertThat(campaigns.adminOptions()).extracting(a -> a.adminUserId()).contains(7L).doesNotContain(14L);   // 14는 퇴사한 관리자
        String c = as(7, () -> campaigns.create(7, campaign("연말", 10_000_000L, "26dec", null), null)).campaign().campaignNo;
        assertThat(c).isEqualTo("CMP26120001");
        String budget = as(1, () -> policies.create(1, plain("INSTANT_DISCOUNT", 3_000_000L, null, new TargetInput("STYLE", "INCLUDE", 1, null)), null)).policy().discountPolicyNo;
        String computed = create(code("CAMP1").max(1_000).build()).policy().discountPolicyNo;   // 5,000원 × 1,000장
        String uncapped = create(code("CAMP2").max(null).reason("한도 없음").build()).policy().discountPolicyNo;
        assertError(() -> assign(uncapped, 0, c), ErrorCode.CAMPAIGN_STATE);   // 결재 대기 중
        as(7, () -> policies.approve(7, uncapped, 0, null, null));
        assign(budget, 0, c);
        assign(computed, 0, c);
        var d = campaigns.detail(c);
        assertThat(d.compared()).isEqualTo(new com.shop.promotion.service.CampaignService.Compared(3_000_000, 5_000_000, 0, 8_000_000, 0, List.of(), "WITHIN"));
        assign(uncapped, 1, c);
        d = campaigns.detail(c);
        assertThat(d.compared().verdictCd() + d.compared().uncappedCnt()).isEqualTo("UNKNOWN1");
        assertThat(d.policies().getLast().costAmt).isNull();
        as(1, () -> policies.stop(1, computed, 1, "PLANNED_END", null, false, null));
        assertThat(campaigns.detail(c).compared().computedSumAmt()).isZero();
        assign(uncapped, 2, null);
        assertThat(campaigns.detail(c).policies()).hasSize(2);
        assertThatThrownBy(() -> assign(budget, 0, null)).isInstanceOf(RowVersionConflictException.class);
    }

    @Test
    @DisplayName("캠페인 상태: 기획 중 → 확정 → 종료, 취소는 사유와 함께. 끝난 캠페인에는 할인을 묶지 못하고 결과 요약만 고친다. 상태 이력이 남는다")
    void campaignStatus() {
        String c = as(7, () -> campaigns.create(7, campaign("봄", null, "27ss", null), null)).campaign().campaignNo;
        assertError(() -> as(7, () -> campaigns.create(7, campaign("봄", null, "27 SS", null), null)), ErrorCode.CAMPAIGN_INVALID);
        assertThatThrownBy(() -> as(7, () -> campaigns.create(7, campaign("봄 2", null, "27ss", null), null))).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertError(() -> as(7, () -> campaigns.changeStatus(7, c, 0, "CLOSED", null, null)), ErrorCode.CAMPAIGN_STATE);
        assertError(() -> as(7, () -> campaigns.changeStatus(7, c, 0, "CANCELED", " ", null)), ErrorCode.CAMPAIGN_INVALID);
        as(7, () -> campaigns.changeStatus(7, c, 0, "CONFIRMED", null, null));
        String p = create(code("CAMP3").build()).policy().discountPolicyNo;
        String q = create(code("CAMP4").build()).policy().discountPolicyNo;
        assign(p, 0, c);
        clock.set(START.plusMinutes(1));
        assertError(() -> as(7, () -> campaigns.changeStatus(7, c, 1, "CANCELED", "접음", null)), ErrorCode.CAMPAIGN_STATE);   // 진행 중인 할인이 있음
        as(7, () -> campaigns.changeStatus(7, c, 1, "CLOSED", null, null));
        var closed = as(7, () -> campaigns.update(7, c, 2, campaign("이름 바꿈", 1L, null, "목표를 넘김"), null)).campaign();
        assertThat(closed.campaignNm + closed.resultSummaryDesc + closed.utmCampaignVal).isEqualTo("봄목표를 넘김27ss");
        assertError(() -> assign(q, 0, c), ErrorCode.CAMPAIGN_STATE);
        assertThat(jdbc.queryForList("SELECT CONCAT(BEFORE_STATUS_CD, '>', AFTER_STATUS_CD) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRM_CAMPAIGN' AND TARGET_ROW_ID = ? ORDER BY STATUS_HIST_ID",
                String.class, closed.campaignId)).containsExactly("PLANNING>CONFIRMED", "CONFIRMED>CLOSED");
    }

    private void assign(String policyNo, long rowVer, String campaignNo) {
        as(7, () -> {
            campaigns.assign(7, policyNo, rowVer, campaignNo, null);
            return null;
        });
    }

    // ---------------------------------------------------------------- 쿠폰이 아닌 할인

    private static PolicyInput plain(String type, Long budget, String reason, TargetInput... targets) {
        return new PolicyInput(type, "관리", "고객 이름", null, "RATE", null, new BigDecimal("10"), null, 0, START, END, true, true, null, false, false, false,
                null, null, null, null, null, null, null, null, budget, List.of(targets), reason);
    }

    private static TargetInput group(int no, String nm, Integer min) { return new TargetInput("BUNDLE_GROUP", "INCLUDE", no, null, null, nm, min); }
    private static TargetInput member(long style, Integer no) { return new TargetInput("STYLE", "INCLUDE", style, null, no, null, null); }

    @Test
    @DisplayName("즉시 할인: 예산이 1,000만 원 안이면 결재 없이, 예산이 없으면 결재. 쿠폰 칸을 적거나 지급·회수하면 거절")
    void instantDiscount() {
        Detail d = create(plain("INSTANT_DISCOUNT", 10_000_000L, null, new TargetInput("STYLE", "INCLUDE", 1, null)));
        assertThat(d.policy().approvalRequiredYn + d.policy().displayStatusCd).isEqualTo("NSCHEDULED");
        assertThat(policies.check(plain("INSTANT_DISCOUNT", null, null))).isEqualTo(new DiscountPolicyService.Checked(true, "COST_NOT_CALCULABLE", "NO_BUDGET", null));
        assertThat(create(plain("INSTANT_DISCOUNT", null, "연말")).policy().approvalStatusCd).isEqualTo("PENDING");
        assertError(() -> create(plain("PAYMENT_METHOD_DISCOUNT", 1_000L, null)), ErrorCode.DISCOUNT_POLICY_INVALID);
        PolicyInput c = code("INST").build();
        assertError(() -> create(new PolicyInput("INSTANT_DISCOUNT", "관리", "이름", null, "FIXED_AMOUNT", 1_000L, null, null, 0, START, END, true, true, null, false, false, false,
                c.usagePeriodMethodCd(), null, 7, c.issueMethodCd(), c.publicCouponCd(), 10, null, null, 1_000L, List.of(), null)), ErrorCode.DISCOUNT_POLICY_INVALID);
        String no = d.policy().discountPolicyNo;
        clock.set(START.plusHours(1));
        as(7, () -> issue.grant(7, no, java.util.UUID.randomUUID(), List.of(memberNo(3)), "시험", null));
        assertThat(count("PRM_MEMBER_COUPON")).isZero();
        assertError(() -> as(1, () -> policies.stop(1, no, 0, "PLANNED_END", null, true, null)), ErrorCode.DISCOUNT_POLICY_INVALID);
        assertThat(as(1, () -> policies.change(1, no, 0, running(END.minusDays(1), null, 9_000_000L, null), null)).policy().budgetAmt).isEqualTo(9_000_000L);
        assertThat(as(1, () -> policies.stop(1, no, 1, "PLANNED_END", null, false, null)).revokedCnt()).isZero();
    }

    @Test
    @DisplayName("함께 구매: 묶음 둘 이상과 묶음마다 상품이 있어야 하고, 시작 뒤에는 묶음을 바꾸지 못하지만 상품은 더할 수 있다")
    void bundleDiscount() {
        TargetInput g1 = group(1, "재킷", 1), g2 = group(2, "팬츠", 2), a = member(1, 1), b = member(2, 2);
        for (List<TargetInput> bad : List.of(List.of(g1, a), List.of(g1, g2, a), List.of(g1, g2, a, member(2, null)), List.of(g1, g2, a, member(2, 3)),
                List.of(g1, group(2, "팬츠", null), a, b), List.of(g1, group(2, " ", 1), a, b), List.of(a, b)))
            assertError(() -> create(plain("BUNDLE_DISCOUNT", 1_000_000L, null, bad.toArray(new TargetInput[0]))), ErrorCode.DISCOUNT_POLICY_INVALID);
        assertError(() -> create(plain("INSTANT_DISCOUNT", 1_000_000L, null, g1, g2, a, b)), ErrorCode.DISCOUNT_POLICY_INVALID);

        Detail d = create(plain("BUNDLE_DISCOUNT", 1_000_000L, null, a, b, g2, g1));   // 순서가 섞여도 정의를 먼저 넣는다
        String no = d.policy().discountPolicyNo, pk = "PRM_DISCOUNT_POLICY:" + d.policy().discountPolicyId;
        assertThat(d.targets()).extracting(t -> t.targetTypeCd + "/" + t.definedBundleGroupNo + "/" + t.bundleGroupNm + "/" + t.bundleMinQty + "/" + t.bundleGroupNo)
                .containsExactlyInAnyOrder("BUNDLE_GROUP/1/재킷/1/null", "BUNDLE_GROUP/2/팬츠/2/null", "STYLE/null/null/null/1", "STYLE/null/null/null/2");
        assertThat(as(1, () -> policies.update(1, no, 0, plain("BUNDLE_DISCOUNT", 1_000_000L, null, g1, group(2, "바지", 1), a, b), null)).targets()).hasSize(4);
        TargetInput now2 = group(2, "바지", 1);
        clock.set(START.plusHours(1));
        assertError(() -> as(1, () -> policies.change(1, no, 1, running(END, null, 1_000_000L, List.of(g1, g2, a, b)), null)), ErrorCode.DISCOUNT_POLICY_INVALID);
        assertThat(as(1, () -> policies.change(1, no, 1, running(END, null, 1_000_000L, List.of(g1, now2, a, b, new TargetInput("BRAND", "INCLUDE", 1, null, 2, null, null))), null)).targets()).hasSize(5);
        assertThat(as(1, () -> policies.change(1, no, 2, running(END, null, 1_000_000L, List.of(g1, now2, a, new TargetInput("BRAND", "INCLUDE", 1, null, 2, null, null))), null)).targets()).hasSize(4);
        broken("BUNDLE_SHAPE", pk, START, "UPDATE PRM_DISCOUNT_POLICY_TARGET SET TARGET_APPLY_END_AT = TARGET_APPLY_START_AT + INTERVAL 1 HOUR WHERE BRAND_ID = 1 AND DISCOUNT_POLICY_ID = "
                + d.policy().discountPolicyId);
    }

    // ---------------------------------------------------------------- 시작 뒤 수정

    private static RunningInput running(LocalDateTime end, Integer max, Long budget, List<TargetInput> targets) {
        return new RunningInput("관리", "고객 이름", "유의", end, max, budget, targets, null);
    }

    @Test
    @DisplayName("시작 뒤 수정: 종료일, 발급 수 늘리기, 예산, 이름, 상품 대상 추가는 되고 변경 기록이 남는다. 줄이기·사유 없는 결재 변경·등급 조건은 거절")
    void changeRunning() {
        TargetInput coat = new TargetInput("STYLE", "EXCLUDE", 1, "NEW_ARRIVAL"), grade = new TargetInput("MEMBER_GRADE", "EXCLUDE", 1, "OTHER");
        Detail d = create(code("RUNA").max(10).budget(5_000_000).targets(coat).build());
        String no = d.policy().discountPolicyNo;
        long id = d.policy().discountPolicyId;
        assertError(() -> as(1, () -> policies.change(1, no, 0, running(END, 20, 5_000_000L, null), null)), ErrorCode.DISCOUNT_POLICY_STATE);   // 시작 전
        LocalDateTime at = START.plusHours(2), shorter = END.minusDays(3);
        clock.set(at);
        enter(3, "RUNA");
        ok(() -> budget.reserve(id, 1, 3_000_000, null, at));
        for (RunningInput bad : List.of(running(END, 9, 5_000_000L, null), running(END, 10, null, null), running(at, 10, 5_000_000L, null), running(END, 10, 2_999_999L, null),
                running(END, 10, 5_000_000L, List.of(coat, grade)), running(END, 10, 5_000_000L, List.of(coat, coat))))
            assertError(() -> as(1, () -> policies.change(1, no, 0, bad, null)), ErrorCode.DISCOUNT_POLICY_INVALID);
        assertError(() -> as(1, () -> policies.change(1, no, 0, running(END, 10, 10_000_001L, null), null)), ErrorCode.DISCOUNT_POLICY_INVALID);   // 결재가 필요한데 사유가 없음
        assertThat(policies.detail(no).policy().rowVer).isZero();

        Detail c = as(1, () -> policies.change(1, no, 0, running(shorter, 20, 3_000_000L, List.of(new TargetInput("STYLE", "EXCLUDE", 2, "LOW_MARGIN"))), null));
        assertThat(c.policy().policyEndAt + "/" + c.policy().maxIssueQty + "/" + c.policy().budgetAmt + "/" + c.policy().customerDisplayNm + "/" + c.policy().rowVer)
                .isEqualTo(shorter + "/20/3000000/고객 이름/1");
        assertThat(c.targets()).singleElement().satisfies(t -> assertThat(t.styleId + ":" + t.targetApplyStartAt).isEqualTo("2:" + at));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISCOUNT_POLICY_TARGET WHERE DISCOUNT_POLICY_ID = ? AND STYLE_ID = 1 AND TARGET_APPLY_END_AT = ?", Integer.class, id, at)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", Integer.class, maxChange)).isEqualTo(2);   // 정의 1행, 규칙 1행
        run(() -> budget.settle(1, 77, at));
        assertThat(sums(id)).isEqualTo("0/3000000/Y");
        as(1, () -> policies.change(1, no, 1, running(shorter, 20, 3_000_001L, null), null));
        assertThat(sums(id)).isEqualTo("0/3000000/N");   // 예산을 늘리면 소진이 풀린다
        assertThatThrownBy(() -> as(1, () -> policies.change(1, no, 1, running(shorter, 20, 3_000_001L, null), null))).isInstanceOf(RowVersionConflictException.class);
    }

    private static RunningInput asking(String code, LocalDateTime end, Integer max, Long budget, List<TargetInput> targets) {
        return new RunningInput("시험 " + code, "5,000원 할인", null, end, max, budget, targets, "늘림");
    }

    @Test
    @DisplayName("진행 중 할인의 연장 결재 (PM-198 A): 기다리는 동안은 원래 조건 그대로 발급되고, 승인하면 적용된다. 반려와 회수는 원래대로. 원래 종료일이 지나면 승인할 수 없다")
    void approveRunningChange() {
        String no = create(code("EXT1").max(10).budget(5_000_000).build()).policy().discountPolicyNo;
        long id = policies.detail(no).policy().discountPolicyId;
        clock.set(START.plusHours(1));
        RunningInput more = asking("EXT1", END.plusDays(5), 30, 20_000_000L, List.of(new TargetInput("STYLE", "EXCLUDE", 2, "LOW_MARGIN")));
        assertError(() -> as(12, () -> policies.change(12, no, 0, running(END, 10, 20_000_000L, null), null)), ErrorCode.DISCOUNT_POLICY_INVALID);   // 이름까지 바꿈
        Detail asked = as(12, () -> policies.change(12, no, 0, more, null));
        assertThat(asked.policy().policyEndAt + "/" + asked.policy().maxIssueQty + "/" + asked.policy().budgetAmt + "/" + asked.policy().displayStatusCd + "/" + asked.policy().rowVer)
                .isEqualTo(END + "/10/5000000/RUNNING/0");
        assertThat(asked.targets()).isEmpty();
        // 승인하는 사람이 알아보도록 요청에 든 대상의 코드와 이름을 준다. 결재가 끝나면 비운다
        var wanted = policies.withActions(asked, 7, List.of("PRM_DISCOUNT_POLICY:APPROVE")).pendingTargets();
        assertThat(wanted).singleElement().satisfies(t -> {
            assertThat(t.targetTypeCd() + "/" + t.inclusionTypeCd() + "/" + t.targetId() + "/" + t.exclusionReasonCd()).isEqualTo("STYLE/EXCLUDE/2/LOW_MARGIN");
            assertThat(t.targetCode()).isEqualTo(jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 2", String.class));
            assertThat(t.targetNm()).isEqualTo(jdbc.queryForObject("SELECT STYLE_NM FROM PRD_STYLE WHERE STYLE_ID = 2", String.class));
        });
        enter(3, "EXT1");   // 원래 조건으로 계속 발급된다
        assertThat(policies.list(new com.shop.promotion.mapper.PromotionMapper.PolicySearch(null, "PENDING", null, null, null, null), 1, 100).items()).extracting(p -> p.discountPolicyNo).contains(no);
        assertThat(checks.check("APPROVAL_LAST_ROUND", START.plusHours(1), 1000)).doesNotContain("PRM_DISCOUNT_POLICY:" + id);
        assertError(() -> as(12, () -> policies.change(12, no, 0, asking("EXT1", END, 11, 5_000_000L, null), null)), ErrorCode.DISCOUNT_POLICY_STATE);   // 기다리는 동안 다른 수정
        assertError(() -> as(12, () -> policies.approve(12, no, 0, null, null)), ErrorCode.DISCOUNT_POLICY_STATE);
        assertError(() -> as(1, () -> policies.approve(1, no, 0, null, null)), ErrorCode.DISCOUNT_POLICY_STATE);   // 등록한 관리자

        as(7, () -> policies.reject(7, no, 0, "COST_TOO_HIGH", "너무 큼", null));
        assertThat(policies.detail(no).policy().budgetAmt + "/" + policies.detail(no).policy().rowVer).isEqualTo("5000000/0");
        as(12, () -> policies.change(12, no, 0, more, null));
        as(12, () -> policies.revokeRequest(12, no, 0, null));
        as(12, () -> policies.change(12, no, 0, more, null));
        Detail done = as(7, () -> policies.approve(7, no, 0, null, null));
        assertThat(done.policy().policyEndAt + "/" + done.policy().maxIssueQty + "/" + done.policy().budgetAmt + "/" + done.policy().approvalStatusCd + "/" + done.policy().rowVer)
                .isEqualTo(END.plusDays(5) + "/30/20000000/APPROVED/1");
        assertThat(policies.withActions(done, 7, List.of("PRM_DISCOUNT_POLICY:APPROVE")).pendingTargets()).isEmpty();
        assertThat(done.targets()).hasSize(1);
        assertThat(checks.check("APPROVAL_LAST_ROUND", START.plusHours(1), 1000)).doesNotContain("PRM_DISCOUNT_POLICY:" + id);

        as(12, () -> policies.change(12, no, 1, asking("EXT1", END.plusDays(9), 30, 20_000_000L, null), null));
        clock.set(END.plusDays(5));
        assertError(() -> as(7, () -> policies.approve(7, no, 1, null, null)), ErrorCode.DISCOUNT_POLICY_STATE);
        assertThat(policies.detail(no).policy().displayStatusCd).isEqualTo("ENDED");
        as(7, () -> policies.reject(7, no, 1, "OTHER", "기간이 끝남", null));
    }

    @Test
    @DisplayName("연장 결재를 기다리는 할인도 멈출 수 있고, 멈춘 뒤에는 승인할 수 없고 반려만 된다")
    void stopWhileAsking() {
        String no = create(code("EXT2").max(10).budget(5_000_000).build()).policy().discountPolicyNo;
        clock.set(START.plusHours(1));
        as(12, () -> policies.change(12, no, 0, asking("EXT2", END, 10, 20_000_000L, null), null));
        as(1, () -> policies.stop(1, no, 0, "OTHER", null, false, null));
        assertError(() -> as(7, () -> policies.approve(7, no, 1, null, null)), ErrorCode.DISCOUNT_POLICY_STATE);
        as(7, () -> policies.reject(7, no, 1, "OTHER", "멈춘 할인", null));
    }

    @Test
    @DisplayName("시작 뒤 수정: 결재받은 할인은 승인값 안에서만 바뀐다. 제외를 더하면 그대로 승인, 제외를 풀거나 종료를 늘리려면 결재 사유가 있어야 한다")
    void changeRunningApproved() {
        TargetInput one = new TargetInput("STYLE", "EXCLUDE", 1, "NEW_ARRIVAL"), two = new TargetInput("STYLE", "EXCLUDE", 2, "NEW_ARRIVAL");
        String no = create(code("RUNB").max(3_000).targets(one).reason("연말").build()).policy().discountPolicyNo;
        as(7, () -> policies.approve(7, no, 0, null, null));
        clock.set(START.plusHours(1));
        assertThat(as(1, () -> policies.change(1, no, 1, running(END, 3_000, null, List.of(one, two)), null)).policy().approvalStatusCd).isEqualTo("APPROVED");
        assertError(() -> as(1, () -> policies.change(1, no, 2, running(END, 3_000, null, List.of(two)), null)), ErrorCode.DISCOUNT_POLICY_INVALID);
        assertError(() -> as(1, () -> policies.change(1, no, 2, running(END.plusDays(1), 3_000, null, null), null)), ErrorCode.DISCOUNT_POLICY_INVALID);
        assertError(() -> as(1, () -> policies.change(1, no, 2, running(END, 3_001, null, null), null)), ErrorCode.DISCOUNT_POLICY_INVALID);
        clock.set(START.plusHours(2));
        assertThat(as(1, () -> policies.change(1, no, 2, running(END, 3_000, null, List.of(one)), null)).targets()).hasSize(1);   // 승인받은 처음 대상까지는 되돌릴 수 있다
    }

    // ---------------------------------------------------------------- 만료 배치와 매일 검증

    @Test
    @DisplayName("만료 배치: 만료가 지난 사용 가능한 쿠폰만 만료되고 이력에 실행 번호가 남는다. 예약 중이면 그대로, 주문이 끝나 풀릴 때 만료된다")
    void expireBatch() {
        create(code("EXPB").build());
        clock.set(START);
        long done = enter(1, "EXPB"), held = enter(2, "EXPB"), left = enter(3, "EXPB");
        run(() -> orders.reserve(2, 900, List.of(held), START));
        LocalDateTime at = START.plusHours(1);
        jdbc.update("UPDATE PRM_MEMBER_COUPON SET EXPIRES_AT = ? WHERE MEMBER_COUPON_ID IN (?, ?)", at, done, held);
        clock.set(at);
        var run = batches.expire();
        assertThat(run.batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(state(done) + state(held) + state(left)).isEqualTo("EXPIRED1RESERVED1AVAILABLE0");
        assertThat(jdbc.queryForObject("SELECT BATCH_RUN_ID FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID = ? AND COUPON_EVENT_TYPE_CD = 'EXPIRED'", Long.class, done)).isEqualTo(run.batchRunId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE DISCOUNT_POLICY_DAILY_STAT_CHANGE_ID > ? AND STAT_METRIC_CD = 'EXPIRED_COUPON_CNT'",
                Integer.class, maxStat)).isEqualTo(1);
        run(() -> orders.release(900, "PAYMENT_EXPIRED", at));
        assertThat(state(held)).isEqualTo("EXPIRED2");
    }

    @Test
    @DisplayName("동시성: 주문이 회원 행을 잡고 쿠폰을 예약하는 동안 회수나 만료가 겹쳐도 교착 없이 하나만 된다 (D23-28)")
    void revokeVsOrder() throws Exception {
        for (int i = 0; i < 6; i++) {
            String cd = "RVO" + i;
            long policy = create(code(cd).build()).policy().discountPolicyId;
            clock.set(START);
            long id = enter(3, cd);
            jdbc.update("UPDATE PRM_MEMBER_COUPON SET EXPIRES_AT = ? WHERE MEMBER_COUPON_ID = ?", START.plusSeconds(1), id);
            String no = policyNo(policy);
            Callable<String> take = switch (i % 3) {
                case 0 -> () -> outcome(() -> as(7, () -> policies.stop(7, no, 0, "OTHER", null, true, null)));
                case 1 -> () -> outcome(() -> as(7, () -> { memberCoupons.revoke(7, id, 0, "시험", null); return 0; }));
                default -> () -> "" + ok(() -> orders.expire(id, 1, START.plusSeconds(1)));
            };
            CountDownLatch held = new CountDownLatch(1);
            List<String> r = together(List.of(() -> outcome(() -> tx.executeWithoutResult(s -> {
                jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID = 3 FOR UPDATE", Long.class);
                held.countDown();
                sleep(300);   // 회수하는 쪽이 쿠폰까지 갈 시간을 준다
                orders.reserve(3, 910, List.of(id), START);
            })), () -> { held.await(); return take.call(); }));
            assertThat(r.getFirst()).as("주문 " + i).isIn("OK", "COUPON_NOT_USABLE");
            assertThat(state(id)).as("쿠폰 " + i).isIn("RESERVED1", "REVOKED1", "EXPIRED1");
            assertThat(checks.check("COUPON_HIST_VERSION", START, 1000)).doesNotContain("PRM_MEMBER_COUPON:" + id);
            clock.set(NOW);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    @DisplayName("동시성: 만료 배치와 주문의 예약이 겹치면 하나만 되고, 이력은 행 버전과 맞다")
    void expireVsReserve() throws Exception {
        create(code("EXPR").build());
        clock.set(START);
        long id = enter(3, "EXPR");
        jdbc.update("UPDATE PRM_MEMBER_COUPON SET EXPIRES_AT = ? WHERE MEMBER_COUPON_ID = ?", START.plusSeconds(1), id);
        List<String> r = together(List.of(() -> outcome(() -> run(() -> orders.reserve(3, 901, List.of(id), START))),
                () -> "" + ok(() -> orders.expire(id, 1, START.plusSeconds(1)))));
        assertThat(r).isIn(List.of("OK", "false"), List.of("COUPON_NOT_USABLE", "true"));
        assertThat(state(id)).isEqualTo("OK".equals(r.getFirst()) ? "RESERVED1" : "EXPIRED1");
        assertThat(checks.check("COUPON_HIST_VERSION", START, 1000)).doesNotContain("PRM_MEMBER_COUPON:" + id);
    }

    @Test
    @DisplayName("매일 검증: 정상 자료는 걸리지 않고, 규칙마다 일부러 어긋나게 한 행을 잡는다")
    void dailyCheckRules() {
        Detail d = create(code("CHKA").budget(10_000_000).reason("연말").build());
        long policy = d.policy().discountPolicyId;
        clock.set(START);
        long a = enter(1, "CHKA"), b = enter(3, "CHKA");
        run(() -> orders.reserve(1, 1, List.of(a), START));
        run(() -> orders.use(1, START));
        ok(() -> budget.reserve(policy, 1, 1_000, null, START));
        run(() -> budget.settle(1, 77, START));
        String pk = "PRM_DISCOUNT_POLICY:" + policy, ck = "PRM_MEMBER_COUPON:" + b;
        LocalDateTime now = START;
        for (String rule : com.shop.promotion.service.PromotionBatchService.RULES)
            assertThat(checks.check(rule, now, 1000)).as("정상 자료 " + rule).doesNotContain(pk, ck, "PRM_MEMBER_COUPON:" + a);

        broken("COUPON_HIST_VERSION", ck, now, "UPDATE PRM_MEMBER_COUPON SET ROW_VER = 1 WHERE MEMBER_COUPON_ID = " + b);
        broken("COUPON_HIST_CHAIN", ck, now, "UPDATE PRM_MEMBER_COUPON SET COUPON_STATUS_CD = 'EXPIRED' WHERE MEMBER_COUPON_ID = " + b);
        broken("COUPON_HIST_CHAIN", "PRM_MEMBER_COUPON:" + a, now,
                "UPDATE PRM_MEMBER_COUPON_HIST SET COUPON_EVENT_TYPE_CD = 'EXPIRED', COUPON_EVENT_REASON_CD = NULL, AFTER_STATUS_CD = 'EXPIRED' WHERE AFTER_MEMBER_COUPON_ROW_VER = 1 AND MEMBER_COUPON_ID = " + a);
        broken("COUPON_RESERVED_ORDER", ck, now, "UPDATE PRM_MEMBER_COUPON SET COUPON_STATUS_CD = 'RESERVED', RESERVED_ORDER_ID = 1, RESERVED_AT = NOW(6) WHERE MEMBER_COUPON_ID = " + b);
        broken("COUPON_USED_ORDER", ck, now, "UPDATE PRM_MEMBER_COUPON SET COUPON_STATUS_CD = 'USED', USED_ORDER_ID = 987654, USED_AT = NOW(6) WHERE MEMBER_COUPON_ID = " + b);
        broken("COUPON_EXPIRE_MISSED", ck, now.plusDays(1), "UPDATE PRM_MEMBER_COUPON SET EXPIRES_AT = '" + now.plusHours(1) + "' WHERE MEMBER_COUPON_ID = " + b);
        broken("COUPON_REVOKE_MISSED", ck, now.plusHours(2), "UPDATE PRM_DISCOUNT_POLICY SET USE_YN = 'N', STOP_REASON_CD = 'OTHER', STOPPED_AT = '" + now
                + "', ISSUED_COUPON_REVOKED_YN = 'Y' WHERE DISCOUNT_POLICY_ID = " + policy);
        broken("ISSUED_QTY_CHANGE", pk, now, "UPDATE PRM_DISCOUNT_POLICY_RULE SET ISSUED_QTY = 3 WHERE DISCOUNT_POLICY_ID = " + policy);
        broken("ISSUED_QTY_ROWS", pk, now, "UPDATE PRM_DISCOUNT_POLICY_RULE SET ISSUED_QTY = 1 WHERE DISCOUNT_POLICY_ID = " + policy);
        broken("BUDGET_LEDGER_SUM", pk, now, "UPDATE PRM_DISCOUNT_POLICY_RULE SET BUDGET_USED_AMT = 2000 WHERE DISCOUNT_POLICY_ID = " + policy);
        broken("APPROVAL_LAST_ROUND", pk, now, "UPDATE PRM_DISCOUNT_POLICY SET APPROVAL_REQUIRED_YN = 'Y', APPROVAL_STATUS_CD = 'APPROVED' WHERE DISCOUNT_POLICY_ID = " + policy);

        ok(() -> budget.reserve(policy, 987_654, 1_000, null, START));   // 주문 없이 남은 예산 예약
        long ledger = jdbc.queryForObject("SELECT MAX(DISCOUNT_POLICY_BUDGET_LEDGER_ID) FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE DISCOUNT_POLICY_ID = ?", Long.class, policy);
        assertThat(checks.check("BUDGET_RESERVED_ORDER", now, 1000)).contains("PRM_DISCOUNT_POLICY_BUDGET_LEDGER:" + ledger);

        clock.set(NOW);
        String no = create(code("CHKB").max(3_000).reason("연말").build()).policy().discountPolicyNo;
        as(7, () -> policies.approve(7, no, 0, null, null));
        long round = jdbc.queryForObject("SELECT MAX(DISCOUNT_POLICY_APPROVAL_HIST_ID) FROM PRM_DISCOUNT_POLICY_APPROVAL_HIST", Long.class);
        broken("APPROVAL_SELF", "PRM_DISCOUNT_POLICY_APPROVAL_HIST:" + round, now, "UPDATE PRM_DISCOUNT_POLICY SET REGISTERED_BY_ADMIN_USER_ID = 7 WHERE DISCOUNT_POLICY_NO = '" + no + "'");

        assertThat(batches.dailyCheck().batchRunStatusCd).isEqualTo("SUCCEEDED");   // 위반이 있어도 실행은 성공이고 결과 요약에 남는다
    }

    /** 한 트랜잭션에서 어긋나게 하고 규칙이 잡는지 본 뒤 되돌린다. 고치기 전에는 걸리지 않아야 한다 */
    private void broken(String rule, String key, LocalDateTime now, String sql) {
        assertThat(checks.check(rule, now, 1000)).as("고치기 전 " + rule).doesNotContain(key);
        tx.executeWithoutResult(s -> {
            assertThat(jdbc.update(sql)).as(rule).isEqualTo(1);
            assertThat(checks.check(rule, now, 1000)).as(rule).contains(key);
            assertThat(checks.countCheck(rule, now)).isPositive();
            s.setRollbackOnly();
        });
    }

    @Test
    @DisplayName("승인자 제한 (AD-62 A): 한도 안에서 조금씩 나눠 키운 관리자도, 결재를 요청한 관리자도 승인하지 못한다. 줄이거나 이름만 고친 관리자는 된다. 승인되면 처음부터 다시 센다")
    void involvedCannotApprove() {
        String no = create(code("SPLIT").max(100).build()).policy().discountPolicyNo;   // 등록 1
        as(7, () -> policies.update(7, no, 0, code("SPLIT").max(1_000).build(), null));   // 넓힘 7 (한도 안, 결재 없음)
        as(9, () -> policies.update(9, no, 1, code("SPLIT").max(900).build(), null));     // 줄임 9
        as(12, () -> policies.update(12, no, 2, code("SPLIT").max(900).name("새 이름").build(), null));   // 이름만 12
        Detail d = as(3, () -> policies.update(3, no, 3, code("SPLIT").max(3_000).reason("연말").build(), null));   // 요청 3
        assertThat(d.policy().approvalStatusCd).isEqualTo("PENDING");
        for (long a : new long[]{1, 3, 7}) assertError(() -> as(a, () -> policies.approve(a, no, 4, null, null)), ErrorCode.DISCOUNT_POLICY_STATE);
        var can = policies.withActions(policies.detail(no), 7, List.of("PRM_DISCOUNT_POLICY:APPROVE")).actions();
        assertThat(can.get("approve")).contains("넓히거나");
        assertThat(policies.withActions(policies.detail(no), 12, List.of("PRM_DISCOUNT_POLICY:APPROVE")).actions().get("approve")).isNull();
        clock.set(NOW.plusMinutes(10));
        as(9, () -> policies.approve(9, no, 4, null, null));

        clock.set(NOW.plusMinutes(20));
        as(9, () -> policies.update(9, no, 5, code("SPLIT").max(4_000).reason("더").build(), null));
        assertError(() -> as(9, () -> policies.approve(9, no, 6, null, null)), ErrorCode.DISCOUNT_POLICY_STATE);
        // 앞 승인 전에 넓혔던 7은 이번에 관여하지 않았다
        assertThat(as(7, () -> policies.approve(7, no, 6, null, null)).policy().approvalStatusCd).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("승인자 제한: 요청을 회수하고 남이 다시 요청해도 처음 요청한 관리자는 승인하지 못한다")
    void formerRequesterCannotApprove() {
        String no = create(code("REASK").max(100).build()).policy().discountPolicyNo;
        as(7, () -> policies.update(7, no, 0, code("REASK").max(3_000).reason("연말").build(), null));
        as(7, () -> policies.revokeRequest(7, no, 1, null));
        as(3, () -> policies.update(3, no, 2, code("REASK").max(3_000).reason("다시").build(), null));
        assertError(() -> as(7, () -> policies.approve(7, no, 3, null, null)), ErrorCode.DISCOUNT_POLICY_STATE);
        assertThat(as(9, () -> policies.approve(9, no, 3, null, null)).policy().approvalStatusCd).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("결재받은 정책: 줄이면 승인 그대로, 승인값보다 커지면 재결재, 줄이고 다른 곳을 키워 한도 안이면 거절")
    void shrinkApproved() {
        String no = create(code("SHRINK").max(3_000).perMember(1, "ALL").reason("연말").build()).policy().discountPolicyNo;
        as(7, () -> policies.approve(7, no, 0, null, null));
        Detail less = as(1, () -> policies.update(1, no, 1, code("SHRINK").max(10).perMember(1, "ALL").build(), null));
        assertThat(less.policy().approvalStatusCd + less.policy().approvalRequiredYn + less.approvals().size()).isEqualTo("APPROVEDY1");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ? AND TARGET_TABLE_NM = 'PRM_DISCOUNT_POLICY_RULE'", Integer.class, maxChange)).isEqualTo(1);
        // 다시 승인값까지 되돌리는 것은 키운 것이 아니다
        assertThat(as(1, () -> policies.update(1, no, 2, code("SHRINK").max(3_000).perMember(1, "ALL").build(), null)).policy().approvalStatusCd).isEqualTo("APPROVED");
        assertError(() -> as(1, () -> policies.update(1, no, 3, code("SHRINK").max(10).build(), null)), ErrorCode.DISCOUNT_POLICY_STATE);   // 1인 한도를 없앰
        assertThat(as(1, () -> policies.update(1, no, 3, code("SHRINK").max(3_000).reason("한도 없앰").build(), null)).policy().approvalStatusCd).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("동시성: 발급과 중지·회수가 겹쳐도 사용 가능한 쿠폰이 남지 않는다")
    void issueVersusStop() throws Exception {
        for (int i = 0; i < 6; i++) {
            String cd = "RACE" + i, no = create(code(cd).build()).policy().discountPolicyNo;
            clock.set(START);
            List<String> r = together(List.of(() -> outcome(() -> enter(1, cd)), () -> outcome(() -> enter(3, cd)),
                    () -> outcome(() -> as(7, () -> policies.stop(7, no, 0, "OTHER", null, true, null)))));
            assertThat(r.get(2)).isEqualTo("OK");
            assertThat(r.subList(0, 2)).allMatch(x -> x.equals("OK") || x.equals("COUPON_CODE_INVALID"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_MEMBER_COUPON WHERE COUPON_STATUS_CD = 'AVAILABLE' AND MEMBER_COUPON_ID > ?", Integer.class, maxCoupon)).isZero();
            clock.set(NOW);
        }
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("쿠폰함 HTTP: 코드 등록 201, 끝난 쿠폰은 만료 배치 없이 ENDED로, 쪽 넘김, 남의 쿠폰은 보이지 않음, 로그인 없으면 401")
    void walletHttp() throws Exception {
        for (String c : List.of("AAAA", "BBBB", "CCCC")) create(code(c).build());
        clock.set(START);
        String body = mvc.perform(post("/api/members/me/coupons/code").header("Authorization", token(2)).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"aaaa\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.coupon.benefit.method").value("FIXED_AMOUNT")).andExpect(jsonPath("$.coupon.benefit.value").value(5000))
                .andExpect(jsonPath("$.issued").value(true)).andExpect(jsonPath("$.ownedCnt").value(1)).andExpect(jsonPath("$.coupon.issueRoute").value("CODE_ENTRY")).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("discountPolicyId");
        mvc.perform(post("/api/members/me/coupons/code").header("Authorization", token(2)).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"AAAA\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.issued").value(false)).andExpect(jsonPath("$.canReceiveMore").value(true));
        enter(2, "BBBB");
        enter(2, "CCCC");
        mvc.perform(post("/api/members/me/coupons/code").header("Authorization", token(2)).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"none\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COUPON_CODE_INVALID"));
        String p1 = mvc.perform(get("/api/members/me/coupons?group=AVAILABLE&size=2").header("Authorization", token(2))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.totalCount").value(3)).andReturn().getResponse().getContentAsString();
        String cursor = JsonPath.read(p1, "$.nextCursor");
        String p2 = mvc.perform(get("/api/members/me/coupons?group=AVAILABLE&size=2&cursor=" + cursor).header("Authorization", token(2)))
                .andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.nextCursor").doesNotExist()).andReturn().getResponse().getContentAsString();
        List<Object> ids = new ArrayList<>(JsonPath.<List<Object>>read(p1, "$.items[*].memberCouponId"));
        ids.addAll(JsonPath.<List<Object>>read(p2, "$.items[*].memberCouponId"));
        assertThat(ids).doesNotHaveDuplicates().hasSize(3);
        mvc.perform(get("/api/members/me/coupons").header("Authorization", token(1))).andExpect(jsonPath("$.items[?(@.name == '5,000원 할인')]").isEmpty());
        mvc.perform(get("/api/members/me/coupons?cursor=zzz").header("Authorization", token(2))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/members/me/coupons")).andExpect(status().isUnauthorized());
        clock.set(START.plusDays(10));
        mvc.perform(get("/api/members/me/coupons?group=ENDED").header("Authorization", token(2))).andExpect(jsonPath("$.items.length()").value(4))
                .andExpect(jsonPath("$.items[0].status").value("EXPIRED"));
        mvc.perform(get("/api/admin/discount-policies").header("Authorization", token(2))).andExpect(status().isUnauthorized());
    }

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
        } catch (RowVersionConflictException e) {
            return "CONFLICT";
        }
    }

    private static void assertError(Runnable r, ErrorCode code) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).as(e.getMessage()).isEqualTo(code));
    }
}
