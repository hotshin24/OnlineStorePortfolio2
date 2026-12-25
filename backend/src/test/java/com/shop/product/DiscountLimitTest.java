package com.shop.product;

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
@Import({TestcontainersConfiguration.class, DiscountLimitTest.Clocks.class})
class DiscountLimitTest {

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

    @Test
    @DisplayName("늘리는 변경: 승인 전에는 한도가 그대로, 자기 승인 403, 다른 사람이 승인하면 적용되고 전후 값·사람·때·까닭과 변경 기록이 남는다. 대기는 하나뿐, 철회는 요청한 사람만, 반려는 의견 필수")
    void lifecycle() {
        Changed c = ask(A, 3, 50, null, 30, null);
        assertThat(c.statusCd() + c.directionCd()).isEqualTo("PENDINGEXPAND");
        assertThat(style(3).get("DISCOUNT_LIMIT_RT")).isEqualTo(30);
        assertError(() -> ask(B, 3, 60, null, 30, null), ErrorCode.DISCOUNT_LIMIT_CONFLICT);
        assertError(() -> as(A, () -> limits.approve(A, c.id(), null)), ErrorCode.DISCOUNT_LIMIT_SELF_APPROVAL);
        assertError(() -> as(B, () -> { limits.reject(B, c.id(), " "); return 0; }), ErrorCode.DISCOUNT_LIMIT_INVALID);
        assertError(() -> as(B, () -> { limits.revoke(B, c.id()); return 0; }), ErrorCode.ADMIN_PERMISSION_DENIED);
        as(B, () -> limits.approve(B, c.id(), "시즌오프라 승인"));
        assertError(() -> as(D, () -> limits.approve(D, c.id(), null)), ErrorCode.DISCOUNT_LIMIT_CONFLICT);
        Map<String, Object> r = jdbc.queryForMap("SELECT * FROM PRD_DISCOUNT_LIMIT_CHANGE_REQUEST WHERE DISCOUNT_LIMIT_CHANGE_REQUEST_ID = ?", c.id());
        assertThat(r).containsEntry("BEFORE_DISCOUNT_LIMIT_RT", 30).containsEntry("AFTER_DISCOUNT_LIMIT_RT", 50).containsEntry("SPECIAL_DISCOUNT_BASIS_LIMIT_RT", 30)
                .containsEntry("REQUESTED_BY_ADMIN_USER_ID", A).containsEntry("DECIDED_BY_ADMIN_USER_ID", B).containsEntry("APPLIED_AT", NOW).containsEntry("LIMIT_CHANGE_REASON_CN", "시험 까닭");
        var s = limits.state(3);
        assertThat(s.limitRt() + "/" + s.effectiveRt() + "/" + s.companyDefaultRt() + "/" + s.basisRt()).isEqualTo("50/50/40/30");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ? AND TARGET_TABLE_NM = 'PRD_STYLE' AND CHANGED_COLUMN_JSON LIKE '%DISCOUNT_LIMIT_RT%'", Integer.class, maxChange)).isEqualTo(1);

        assertError(() -> ask(A, 3, 60, null, 30, null), ErrorCode.DISCOUNT_LIMIT_CONFLICT);   // 화면에서 본 값이 옛 값
        assertError(() -> ask(A, 3, 50, null, 50, null), ErrorCode.DISCOUNT_LIMIT_INVALID);
        assertError(() -> as(A, () -> limits.change(A, true, 3, new ChangeInput(60, null, "OTHER", " ", 50, null))), ErrorCode.DISCOUNT_LIMIT_INVALID);
        Changed again = ask(A, 3, 60, null, 50, null);
        as(A, () -> { limits.revoke(A, again.id()); return 0; });
        Changed third = ask(A, 3, 60, null, 50, null);
        as(B, () -> { limits.reject(B, third.id(), "너무 큼"); return 0; });
        assertThat(style(3).get("DISCOUNT_LIMIT_RT")).isEqualTo(50);
        assertThat(limits.state(3).history()).extracting(m -> m.get("statusCd")).containsExactly("REJECTED", "REVOKED", "APPLIED");
    }

    @Test
    @DisplayName("역할 조합 12가지: 한도 30 → 50(가가 요청, 나가 승인)에서 45% 할인은 세 사람이 모두 다르고 결재 권한이 있을 때만 승인된다. 25%는 누구나 결재 없이 나간다")
    void roleMatrix() {
        raise(3, 50, A, B);
        List<String> ok = new ArrayList<>();
        for (long who : new long[]{A, B, C})
            for (long by : new long[]{A, B, C, D}) {
                Created c = create(who, "특별 할인", sale(3, null, 37_950, D8, D10));
                assertThat(c.approvalStatusCd()).isEqualTo("PENDING");
                try {
                    authz.requirePermission(by, "PRD_PRICE_CHANGE", "APPROVE");
                    as(by, () -> prices.approve(by, c.requestNo(), null));
                    ok.add(who + ">" + by);
                } catch (BusinessException e) {
                    assertThat(e.code()).isIn(ErrorCode.PRICE_SELF_APPROVAL, ErrorCode.PRICE_LIMIT_PARTY_APPROVAL, ErrorCode.ADMIN_PERMISSION_DENIED);
                }
                as(who, () -> prices.withdrawRequest(who, c.requestNo(), "INPUT_ERROR", null));
                Created low = create(who, "보통 할인", sale(3, null, 51_750, D8, D10));
                assertThat(low.approvalStatusCd()).isEqualTo("NOT_REQUIRED");
                as(who, () -> prices.withdrawRequest(who, low.requestNo(), "INPUT_ERROR", null));
            }
        assertThat(ok).containsExactly("1>9", "3>9", "7>9");
    }

    @Test
    @DisplayName("한도를 넘는 할인은 누구도 요청할 수 없고 아무것도 남지 않는다: 새 특가, 컬러 특가, 정가를 올려 할인율을 키우는 요청, 종료 연장")
    void overLimitRefused() {
        for (long who : new long[]{A, B, C}) {
            BusinessException e = assertError(() -> create(who, "35%", sale(3, null, 44_850, D8, D10)), ErrorCode.PRICE_DISCOUNT_LIMIT_EXCEEDED);
            assertThat(e.getMessage()).contains("한도를 먼저 올리세요").contains("35.00%").contains("30%");
        }
        assertError(() -> create(C, "컬러 35%", sale(3, 4L, 44_850, D8, D10)), ErrorCode.PRICE_DISCOUNT_LIMIT_EXCEEDED);
        assertThat(max("PRICE_HIST_ID", "PRD_PRICE_HIST")).isEqualTo(maxHist);
        create(C, "30%", sale(3, null, 48_300, D8, D12));
        assertError(() -> create(C, "정가 인상", new Line("LIST_PRICE", 3L, null, null, won(75_000), D10, null, "PRICE_INCREASE")), ErrorCode.PRICE_DISCOUNT_LIMIT_EXCEEDED);
    }

    @Test
    @DisplayName("나눠 올리기 30 → 40 → 50: 기준은 30%로 남고, 두 번의 요청자와 승인자는 아무도 45%를 승인할 수 없다")
    void stepwise() {
        raise(3, 40, A, B);
        raise(3, 50, B, D);
        assertThat(limits.state(3).basisRt()).isEqualTo(30);
        Created c = create(C, "45%", sale(3, null, 37_950, D8, D10));
        for (long by : new long[]{A, B, D}) assertError(() -> as(by, () -> prices.approve(by, c.requestNo(), null)), ErrorCode.PRICE_LIMIT_PARTY_APPROVAL);
        assertThat(approval(c.requestNo())).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("50%로 올린 뒤 승인 없이 49%로 낮춰도 기준은 30%라 45%는 여전히 결재를 기다리고, 원래대로 낮췄다 다시 올리면 새 두 사람이 당사자다")
    void reduceDoesNotLiftBasis() {
        raise(3, 50, A, B);
        assertThat(ask(B, 3, 49, null, 50, null).statusCd()).isEqualTo("APPLIED");
        assertThat(create(C, "45%", sale(3, null, 37_950, D8, D10)).approvalStatusCd()).isEqualTo("PENDING");
        ask(B, 3, 30, null, 49, null);
        raise(3, 50, C, D);
        Created c = create(A, "45% 다음", sale(3, null, 37_950, D10, D12));
        assertError(() -> as(D, () -> prices.approve(D, c.requestNo(), null)), ErrorCode.PRICE_LIMIT_PARTY_APPROVAL);
        as(B, () -> prices.approve(B, c.requestNo(), null));
        assertThat(approval(c.requestNo())).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("줄이는 변경은 결재 권한이 있어야 하고, 끝나는 때를 늦추거나 회사 기본(40%)으로 되돌리는 것도 커지면 늘림이다")
    void direction() {
        assertError(() -> as(C, () -> limits.change(C, false, 3, in(20, null, 30, null))), ErrorCode.ADMIN_PERMISSION_DENIED);
        assertThat(as(C, () -> limits.preview(3, in(null, null, 30, null))).directionCd()).isEqualTo("EXPAND");
        assertThat(limits.preview(3, in(20, D10, 30, null)).directionCd()).as("20%로 줄지만 끝난 뒤 회사 기본 40%가 되어 커짐").isEqualTo("EXPAND");
        Changed c = ask(A, 3, 50, D10, 30, null);
        as(B, () -> limits.approve(B, c.id(), null));
        assertThat(limits.preview(3, in(50, D12, 50, D10)).directionCd()).isEqualTo("EXPAND");
        assertThat(limits.preview(3, in(50, D8, 50, D10)).directionCd()).isEqualTo("REDUCE");
        assertError(() -> ask(A, 3, 50, NOW, 50, D10), ErrorCode.DISCOUNT_LIMIT_INVALID);
    }

    @Test
    @DisplayName("끝나는 때: 그 뒤까지 이어지는 45%는 거절하고 그때 끝나는 45%는 받는다. 지나면 회사 기본 40%로 돌아가고 화면에 끝남으로 보인다")
    void endAt() {
        Changed c = ask(A, 3, 50, D10, 30, null);
        as(B, () -> limits.approve(B, c.id(), null));
        assertError(() -> create(C, "끝이 없음", sale(3, null, 37_950, D8, null)), ErrorCode.PRICE_DISCOUNT_LIMIT_EXCEEDED);
        assertError(() -> create(C, "하루 더", sale(3, null, 37_950, D8, D10.plusDays(1))), ErrorCode.PRICE_DISCOUNT_LIMIT_EXCEEDED);
        assertThat(create(C, "맞춤", sale(3, null, 37_950, D8, D10)).approvalStatusCd()).isEqualTo("PENDING");
        clock.set(D10);
        var s = limits.state(3);
        assertThat(s.ended() + "/" + s.limitRt() + "/" + s.effectiveRt()).isEqualTo("true/50/40");
        assertError(() -> create(C, "45%", sale(3, null, 37_950, D12, null)), ErrorCode.PRICE_DISCOUNT_LIMIT_EXCEEDED);
    }

    @Test
    @DisplayName("한도를 낮추면: 진행 중 45%는 끝날 때까지 이어지고, 승인받은 예약도 적용하는 때에 막히며 까닭과 다시 요청하라는 안내가 남는다. 이미 만든 주문은 그대로다")
    void reduceImpact() {
        raise(3, 50, A, B);
        Created run = create(C, "진행 중", sale(3, null, 37_950, D8, D12));
        as(D, () -> prices.approve(D, run.requestNo(), null));
        Created later = create(C, "예약", sale(3, null, 37_950, D12, D12.plusDays(2)));
        as(D, () -> prices.approve(D, later.requestNo(), null));
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(37_950);
        List<Map<String, Object>> orders = jdbc.queryForList("SELECT * FROM ORD_ORDER_ITEM ORDER BY ORDER_ITEM_ID"), money = jdbc.queryForList("SELECT * FROM ORD_ORDER ORDER BY ORDER_ID");

        Changed c = ask(B, 3, 30, null, 50, null);
        assertThat(c.impact().items()).extracting(i -> i.running()).containsExactlyInAnyOrder(true, false);
        assertThat(jdbc.queryForMap("SELECT RUNNING_OVER_LIMIT_CNT AS R, RESERVED_OVER_LIMIT_CNT AS S FROM PRD_DISCOUNT_LIMIT_CHANGE_REQUEST WHERE DISCOUNT_LIMIT_CHANGE_REQUEST_ID = ?", c.id())).containsEntry("R", 1).containsEntry("S", 1);
        clock.set(D10);
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).as("진행 중은 그대로").isEqualTo(37_950);
        clock.set(D12.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).as("끝나면 원래 가격").isEqualTo(69_000);
        Map<String, Object> h = hist(later.priceHistIds().getFirst());
        assertThat(h).containsEntry("APPLIED_AT", null).containsEntry("PRICE_REVOCATION_REASON_CD", "DISCOUNT_BASIS_AUTO_REVOKED");
        assertThat((String) h.get("PRICE_REVOCATION_REASON_CN")).contains("30%").contains("다시 요청");
        assertThat(jdbc.queryForList("SELECT * FROM ORD_ORDER_ITEM ORDER BY ORDER_ITEM_ID")).usingRecursiveComparison().isEqualTo(orders);
        assertThat(jdbc.queryForList("SELECT * FROM ORD_ORDER ORDER BY ORDER_ID")).usingRecursiveComparison().isEqualTo(money);
    }

    @Test
    @DisplayName("옛 규칙으로 기다리던 요청: 한도를 넘으면 승인할 수 없고, 한도를 올린 두 사람은 올린 뒤에도 승인할 수 없으며, 다른 사람은 승인할 수 있다")
    void oldPending() {
        raise(3, 50, A, B);
        Created c = create(C, "45%", sale(3, null, 37_950, D8, D10));
        // 옛 규칙으로 받은 요청과 같은 모양: 한도 30%, 올린 이력 없음, 결재 대기
        jdbc.update("DELETE FROM PRD_DISCOUNT_LIMIT_CHANGE_REQUEST");
        jdbc.update("UPDATE PRD_STYLE SET DISCOUNT_LIMIT_RT = 30 WHERE STYLE_ID = 3");
        assertError(() -> as(D, () -> prices.approve(D, c.requestNo(), null)), ErrorCode.PRICE_DISCOUNT_LIMIT_EXCEEDED);
        raise(3, 50, B, D);
        assertError(() -> as(D, () -> prices.approve(D, c.requestNo(), null)), ErrorCode.PRICE_LIMIT_PARTY_APPROVAL);
        assertError(() -> as(B, () -> prices.approve(B, c.requestNo(), null)), ErrorCode.PRICE_LIMIT_PARTY_APPROVAL);
        as(A, () -> prices.approve(A, c.requestNo(), null));
        assertThat(approval(c.requestNo())).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("승인한 사람이 나중에 한도를 다시 올린 당사자가 되면 그 예약은 적용하는 때에 막힌다")
    void approverBecomesParty() {
        raise(3, 50, A, B);
        Created c = create(C, "45%", sale(3, null, 37_950, D8, D10));
        as(D, () -> prices.approve(D, c.requestNo(), null));
        ask(B, 3, 30, null, 50, null);
        raise(3, 50, A, D);
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        assertThat((String) hist(c.priceHistIds().getFirst()).get("PRICE_REVOCATION_REASON_CN")).contains("당사자");
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(69_000);
    }

    @Test
    @DisplayName("요청한 뒤 한도가 바뀌면 승인은 409, DB도 자기 승인과 승인 없는 늘림을 막는다")
    void staleApproval() {
        Changed c = ask(A, 3, 50, null, 30, null);
        ask(B, 3, 20, null, 30, null);
        assertError(() -> as(D, () -> limits.approve(D, c.id(), null)), ErrorCode.DISCOUNT_LIMIT_CONFLICT);
        assertThat(style(3).get("DISCOUNT_LIMIT_RT")).isEqualTo(20);
        String set = "UPDATE PRD_DISCOUNT_LIMIT_CHANGE_REQUEST SET LIMIT_CHANGE_STATUS_CD = 'APPLIED', APPLIED_AT = NOW(6)";
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(set + " WHERE DISCOUNT_LIMIT_CHANGE_REQUEST_ID = ?", c.id())).hasMessageContaining("CK_PRD_DISCOUNT_LIMIT_CHANGE_REQUEST_DIRECTION");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(set + ", DECIDED_AT = NOW(6), DECIDED_BY_ADMIN_USER_ID = REQUESTED_BY_ADMIN_USER_ID WHERE DISCOUNT_LIMIT_CHANGE_REQUEST_ID = ?", c.id()))
                .hasMessageContaining("CK_PRD_DISCOUNT_LIMIT_CHANGE_REQUEST_NOT_SELF_DECISION");
    }

    @Test
    @DisplayName("줄이기를 끼워도 당사자는 남는다: 끝나는 때를 정해 회사 기본으로 커지게 한 두 사람은, 그 뒤 승인 없이 조금 줄여도 끝난 뒤의 특별 할인을 서로 승인할 수 없다")
    void reduceKeepsParties() {
        Changed c = ask(A, 3, 30, D10, 30, null);   // 지금은 30%지만 D10 뒤 회사 기본 40%
        assertThat(c.directionCd()).isEqualTo("EXPAND");
        as(B, () -> limits.approve(B, c.id(), null));
        assertThat(ask(A, 3, 29, D10, 30, D10).directionCd()).isEqualTo("REDUCE");
        assertThat(ask(B, 3, 28, D10, 29, D10).directionCd()).isEqualTo("REDUCE");
        clock.set(D10);
        Created x = create(B, "38%", sale(3, null, 42_780, D12, D12.plusDays(2)));
        assertThat(x.approvalStatusCd()).isEqualTo("PENDING");
        assertError(() -> as(A, () -> prices.approve(A, x.requestNo(), null)), ErrorCode.PRICE_LIMIT_PARTY_APPROVAL);
        as(D, () -> prices.approve(D, x.requestNo(), null));
        clock.set(D12.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(42_780);
    }

    @Test
    @DisplayName("지금 할인보다 작은 예약도 낮춘 한도를 넘으면 막힌다: 컬러 45%에 이어지는 컬러 40%, 스타일 전체 45% 중에 시작하는 컬러 40%")
    void smallerReservationBlocked() {
        raise(3, 50, A, B);
        Created deep = create(C, "컬러 45%", sale(3, 4L, 37_950, D8, D10)), next = create(C, "컬러 40%", sale(3, 4L, 41_400, D10, D12));
        for (Created c : List.of(deep, next)) as(D, () -> prices.approve(D, c.requestNo(), null));
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        ask(B, 3, 30, null, 50, null);
        clock.set(D10.plusMinutes(1));
        batch.applyPrices();
        assertThat(hist(next.priceHistIds().getFirst())).containsEntry("APPLIED_AT", null).containsEntry("PRICE_REVOCATION_REASON_CD", "DISCOUNT_BASIS_AUTO_REVOKED");
        assertThat(l(jdbc.queryForMap("SELECT * FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = 4").get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(69_000);

        raise(3, 50, A, B);
        Created all = create(C, "전체 45%", sale(3, null, 37_950, D12, D12.plusDays(4))), color = create(C, "그 안의 컬러 40%", sale(3, 4L, 41_400, D12.plusDays(1), D12.plusDays(9)));
        for (Created c : List.of(all, color)) as(D, () -> prices.approve(D, c.requestNo(), null));
        clock.set(D12.plusMinutes(1));
        batch.applyPrices();
        ask(B, 3, 30, null, 50, null);
        clock.set(D12.plusDays(1).plusMinutes(1));
        batch.applyPrices();
        assertThat(hist(color.priceHistIds().getFirst()).get("APPLIED_AT")).isNull();
        assertThat(hist(all.priceHistIds().getFirst()).get("ENDED_AT")).as("진행 중은 이어짐").isNull();
    }

    @Test
    @DisplayName("승인받은 정가 인상도 적용할 때 앞날의 한도까지 본다: 한도가 먼저 끝나 회사 기본을 넘게 되면 막힌다")
    void listRaiseLooksAhead() {
        raise(3, 50, A, B);
        Created sale = create(C, "40% 계속", sale(3, null, 41_400, D8, null));
        as(D, () -> prices.approve(D, sale.requestNo(), null));
        Created list = create(C, "정가 인상", new Line("LIST_PRICE", 3L, null, null, won(75_000), D10, null, "PRICE_INCREASE"));   // 44.8%
        assertThat(list.approvalStatusCd()).isEqualTo("PENDING");
        as(D, () -> prices.approve(D, list.requestNo(), null));
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        assertThat(ask(B, 3, 50, D12, 50, null).directionCd()).isEqualTo("REDUCE");
        clock.set(D10.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(41_400);
        assertThat(l(style(3).get("LIST_PRICE_AMT"))).isEqualTo(69_000);
        assertThat((String) hist(list.priceHistIds().getFirst()).get("PRICE_REVOCATION_REASON_CN")).contains("40%");
    }

    @Test
    @DisplayName("한도 기간과 할인 기간: 걸치면 두 한도를 모두 지켜야 하고, 승인받은 뒤 한도의 끝을 당기면 적용할 때 막힌다")
    void periodsCross() {
        Changed c = ask(A, 3, 50, D10, 30, null);
        as(B, () -> limits.approve(B, c.id(), null));
        assertThat(create(C, "35% 걸침", sale(3, 4L, 44_850, D8, D12)).approvalStatusCd()).as("50%와 40% 모두 안쪽").isEqualTo("PENDING");
        assertError(() -> create(C, "45% 끝나는 순간 시작", sale(3, null, 37_950, D10, D12)), ErrorCode.PRICE_DISCOUNT_LIMIT_EXCEEDED);
        Created ok = create(C, "45% 끝까지", sale(3, null, 37_950, D8, D10));
        as(D, () -> prices.approve(D, ok.requestNo(), null));
        assertThat(ask(B, 3, 50, D8.plusDays(1), 50, D10).directionCd()).isEqualTo("REDUCE");
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        assertThat(hist(ok.priceHistIds().getFirst()).get("APPLIED_AT")).isNull();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(69_000);
    }

    @Test
    @DisplayName("회사 기본으로 돌아가기: 저절로 돌아가도, 요청해 되돌려도 원래 한도 30%를 넘는 35%는 특별 할인이고, 앞뒤로 올린 사람이 모두 당사자다")
    void backToCompany() {
        Changed c = ask(A, 3, 50, D8, 30, null);
        as(B, () -> limits.approve(B, c.id(), null));
        clock.set(D8);
        assertThat(limits.state(3).effectiveRt() + "/" + limits.state(3).basisRt()).isEqualTo("40/30");
        Created x = create(C, "35%", sale(3, null, 44_850, D10, D12));
        for (long by : new long[]{A, B}) assertError(() -> as(by, () -> prices.approve(by, x.requestNo(), null)), ErrorCode.PRICE_LIMIT_PARTY_APPROVAL);
        assertThat(ask(B, 3, null, null, 50, D8).directionCd()).as("이미 회사 기본이라 커지지 않음").isEqualTo("REDUCE");
        assertThat(limits.state(3).basisRt()).isEqualTo(30);
        Changed again = ask(C, 3, 45, null, null, null);
        as(D, () -> limits.approve(D, again.id(), null));
        for (long by : new long[]{A, B, D}) assertError(() -> as(by, () -> prices.approve(by, x.requestNo(), null)), ErrorCode.PRICE_LIMIT_PARTY_APPROVAL);

        ask(B, 3, 30, null, 45, null);
        Changed company = ask(A, 3, null, null, 30, null);
        assertThat(company.directionCd()).isEqualTo("EXPAND");
        as(B, () -> limits.approve(B, company.id(), null));
        assertThat(limits.state(3).effectiveRt() + "/" + limits.state(3).basisRt()).isEqualTo("40/30");
        assertError(() -> as(A, () -> prices.approve(A, x.requestNo(), null)), ErrorCode.PRICE_LIMIT_PARTY_APPROVAL);
        as(D, () -> prices.approve(D, x.requestNo(), null));
        assertThat(approval(x.requestNo())).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("동시성 ① 같은 늘림을 두 사람이 승인하고 한 사람이 낮추고 요청자가 철회: 하나씩 처리되고 교착이 없으며 한도는 마지막 적용 값과 같다")
    void limitTogether() throws Exception {
        for (int i = 0; i < 5; i++) {
            Changed c = ask(A, 3, 50, null, 30, null);
            List<Object> out = parallel(List.of(() -> as(B, () -> limits.approve(B, c.id(), null)), () -> as(D, () -> limits.approve(D, c.id(), null)),
                    () -> ask(B, 3, 20, null, 30, null), () -> as(A, () -> { limits.revoke(A, c.id()); return "REVOKED"; })));
            assertThat(out.stream().filter(o -> o instanceof ErrorCode).toList()).allMatch(o -> o == ErrorCode.DISCOUNT_LIMIT_CONFLICT);
            Integer last = jdbc.queryForObject("SELECT AFTER_DISCOUNT_LIMIT_RT FROM PRD_DISCOUNT_LIMIT_CHANGE_REQUEST WHERE LIMIT_CHANGE_STATUS_CD = 'APPLIED' ORDER BY DISCOUNT_LIMIT_CHANGE_REQUEST_ID DESC LIMIT 1", Integer.class);
            assertThat(style(3).get("DISCOUNT_LIMIT_RT")).isEqualTo(last);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_DISCOUNT_LIMIT_CHANGE_REQUEST WHERE LIMIT_CHANGE_STATUS_CD = 'APPLIED'", Integer.class)).isEqualTo(1);
            jdbc.update("DELETE FROM PRD_DISCOUNT_LIMIT_CHANGE_REQUEST ORDER BY DISCOUNT_LIMIT_CHANGE_REQUEST_ID DESC");
            jdbc.update("UPDATE PRD_STYLE SET DISCOUNT_LIMIT_RT = 30 WHERE STYLE_ID = 3");
        }
    }

    @Test
    @DisplayName("동시성 ② 한도 낮추기와 특별 할인 승인: 먼저 낮춰졌으면 승인은 409, 먼저 승인됐어도 적용하는 때에 막힌다. 교착이 없다")
    void reduceVersusApprove() throws Exception {
        raise(3, 50, A, B);
        Created c = create(C, "45%", sale(3, null, 37_950, D8, D10));
        List<Object> out = parallel(List.of(() -> ask(B, 3, 30, null, 50, null), () -> as(D, () -> prices.approve(D, c.requestNo(), null))));
        assertThat(out.getFirst()).isNotInstanceOf(ErrorCode.class);
        assertThat(out.stream().filter(o -> o instanceof ErrorCode).toList()).allMatch(o -> o == ErrorCode.PRICE_DISCOUNT_LIMIT_EXCEEDED);
        assertThat(style(3).get("DISCOUNT_LIMIT_RT")).isEqualTo(30);
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(69_000);
    }

    @Test
    @DisplayName("동시성 ③ 승인받은 특별 할인의 적용과 한도 낮추기: 먼저 적용됐으면 이어지고, 먼저 낮춰졌으면 막힌다. 교착이 없다")
    void reduceVersusApply() throws Exception {
        raise(3, 50, A, B);
        Created c = create(C, "45%", sale(3, null, 37_950, D8, D10));
        as(D, () -> prices.approve(D, c.requestNo(), null));
        clock.set(D8.plusMinutes(1));
        List<Object> out = parallel(List.of(() -> ask(B, 3, 30, null, 50, null), () -> { batch.applyPrices(); return "BATCH"; }));
        assertThat(out).noneMatch(o -> o instanceof ErrorCode);
        Map<String, Object> h = hist(c.priceHistIds().getFirst());
        boolean applied = h.get("APPLIED_AT") != null;
        assertThat(h.get("REVOKED_AT") == null).isEqualTo(applied);
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(applied ? 37_950 : 69_000);
    }

    @Test
    @DisplayName("HTTP: MD는 늘려 달라고 요청하고 줄이지는 못함, 권한 없는 관리자 403, 담당 브랜드 밖 403, 결재자가 목록에서 보고 승인, 회사 기본 한도는 관리자 API로 못 고침")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : ADMINS)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        Login wh = login("wh.ich", 21), choi = login("md.choi", 12), kim = login("md.kim", 7), park = login("qa.park", 9);
        String url = "/api/admin/styles/3/discount-limit", body = "{\"limitRt\": 50, \"endAt\": null, \"reasonCd\": \"SEASON_OFF\", \"reasonCn\": \"시즌오프\", \"seenLimitRt\": 30, \"seenEndAt\": null}";
        mvc.perform(kim.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body.replace("50", "20"))).andExpect(status().isForbidden());
        for (Login x : List.of(wh, choi)) mvc.perform(x.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(kim.with(post(url + "/preview")).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.directionCd").value("EXPAND"));
        String made = mvc.perform(kim.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.statusCd").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        long id = l(com.jayway.jsonpath.JsonPath.read(made, "$.id"));
        mvc.perform(kim.with(post("/api/admin/discount-limit-changes/" + id + "/approve")).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mvc.perform(park.with(get("/api/admin/discount-limit-changes/pending"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(park.with(post("/api/admin/discount-limit-changes/" + id + "/approve")).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk()).andExpect(jsonPath("$.statusCd").value("APPLIED"));
        mvc.perform(kim.with(get(url))).andExpect(status().isOk()).andExpect(jsonPath("$.effectiveRt").value(50)).andExpect(jsonPath("$.basisRt").value(30)).andExpect(jsonPath("$.history.length()").value(1));
        assertThat(jdbc.queryForObject("SELECT ADMIN_VALUE_EDIT_YN FROM SYS_CODE WHERE CODE_GROUP_CD = 'PRODUCT_POLICY' AND CODE_CD = 'MAX_DISCOUNT_RATE_DEFAULT'", String.class)).isEqualTo("N");
    }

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
}
