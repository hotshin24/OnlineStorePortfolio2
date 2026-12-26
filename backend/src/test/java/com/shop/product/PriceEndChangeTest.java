package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.service.PriceBatchService;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.PriceChangeService.CreateInput;
import com.shop.product.service.PriceChangeService.Created;
import com.shop.product.service.PriceChangeService.Decided;
import com.shop.product.service.PriceChangeService.EndChange;
import com.shop.product.service.PriceChangeService.EndChangeResult;
import com.shop.product.service.PriceChangeService.EndChangeWithdrawn;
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

/**
 * 가격 종료 변경 (IM-158 A~IM-165 A). 시각은 2026-12-06(일) 12:00 KST, 정기 실행은 꺼 두고 배치는 직접 부른다.
 * 테스트 데이터: 파자마 스타일 3·4·5(정가 = 판매가 69,000·39,000·29,000원, 한도 30%, 판매가 행 14·16·18, 정가 행 13·15·17, 컬러 4·5·6),
 * MD 7 md.kim(브랜드 1·2), 결재 9 qa.park(전체). 모두 커밋되므로 끝나면 넣은 행을 지우고 가격 행·요청·캐시·관리자 행을 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PriceEndChangeTest.Clocks.class})
class PriceEndChangeTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDateTime D8 = LocalDateTime.of(2026, 12, 8, 0, 0);
    static final LocalDateTime D10 = LocalDateTime.of(2026, 12, 10, 0, 0);
    static final LocalDateTime D12 = LocalDateTime.of(2026, 12, 12, 0, 0);
    static final long MD = 7, APPROVER = 9, APPROVER2 = 3;
    static final String PW = "Shop!Pass2026";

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
    @Autowired com.shop.product.mapper.ProductDisplayMapper daily;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    static final Map<String, String> RESTORE = new LinkedHashMap<>();

    static {
        RESTORE.put("PRD_PRICE_HIST:PRICE_HIST_ID", "APPLY_END_AT, INITIAL_APPLY_END_AT, APPLY_END_CHANGE_REQUEST_ID, APPLY_END_CHANGED_AT,"
                + " APPLIED_AT, ENDED_AT, REVOKED_AT, REVOKED_BY_ADMIN_USER_ID, PRICE_REVOCATION_REASON_CD, PRICE_REVOCATION_REASON_CN, SUPERSEDED_BY_PRICE_HIST_ID");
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
    long maxHist, maxReq, maxEnd, maxRun, maxSession, maxCode, maxLog, maxAction, maxChange;
    List<Map<String, Object>> savedAdmins;

    @BeforeEach
    void save() {
        LimitSeed.raise(jdbc, 3, 4, 5);   // 기준 30%, 한도 99% (STB-123)
        clock.set(NOW);
        maxHist = max("PRICE_HIST_ID", "PRD_PRICE_HIST");
        maxReq = max("PRICE_CHANGE_REQUEST_ID", "PRD_PRICE_CHANGE_REQUEST");
        maxEnd = max("PRICE_APPLY_END_CHANGE_ID", "PRD_PRICE_APPLY_END_CHANGE");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxChange = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        RESTORE.forEach((k, cols) -> {
            String[] t = k.split(":");
            saved.put(k, jdbc.queryForList("SELECT " + t[1] + ", " + cols + updCols + " FROM " + t[0]));
        });
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 9)");
    }

    @AfterEach
    void restore() {
        LimitSeed.restore(jdbc);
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
        jdbc.update("UPDATE PRD_PRICE_APPLY_END_CHANGE SET RETRY_OF_PRICE_APPLY_END_CHANGE_ID = NULL WHERE PRICE_APPLY_END_CHANGE_ID > ?", maxEnd);
        jdbc.update("DELETE FROM PRD_PRICE_APPLY_END_CHANGE WHERE PRICE_APPLY_END_CHANGE_ID > ?", maxEnd);
        jdbc.update("UPDATE PRD_PRICE_HIST SET SUPERSEDED_BY_PRICE_HIST_ID = NULL, REVOKED_AT = NULL, REVOKED_BY_ADMIN_USER_ID = NULL,"
                + " PRICE_REVOCATION_REASON_CD = NULL, PRICE_REVOCATION_REASON_CN = NULL, APPLY_END_CHANGE_REQUEST_ID = NULL, APPLY_END_CHANGED_AT = NULL,"
                + " INITIAL_APPLY_END_AT = NULL WHERE PRICE_HIST_ID > ?", maxHist);
        jdbc.update("DELETE FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID > ? ORDER BY PRICE_HIST_ID DESC", maxHist);
        jdbc.update("DELETE FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_ID > ?", maxReq);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        for (Map<String, Object> r : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_LOGIN_AT = ?, LAST_AUTHENTICATION_FAILED_AT = ?,"
                            + " UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = ?",
                    r.get("PASSWORD_HASH"), r.get("MOBILE_PHONE_NUMBER_ENC"), r.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), r.get("LAST_LOGIN_AT"), r.get("LAST_AUTHENTICATION_FAILED_AT"),
                    r.get("UPDATED_BY_TYPE_CD"), r.get("UPDATED_BY"), r.get("UPDATED_AT"), r.get("ADMIN_USER_ID"));
    }

    // ---------------------------------------------------------------- 컬러 종료 변경

    @Test
    @DisplayName("컬러 특가 연장·앞당기기·처음 종료 정하기: 결재 없으면 요청 완료 때 반영, 처음 고지한 종료는 처음 바꿀 때만, 배치가 새 종료에 끝냄")
    void colorTypes() {
        long special = create(MD, "컬러 특가", sale(3, 4L, 55_200, D8, D10)).priceHistIds().getFirst();
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(color(4).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(55_200);

        Created ext = createEnd(MD, "연장", null, end(special, D12, "CAMPAIGN_PLAN"));
        assertThat(ext.approvalStatusCd()).isEqualTo("NOT_REQUIRED");
        assertThat(ext.targetStyleCnt()).isEqualTo(1);
        assertThat(ext.targetPriceRowCnt()).isEqualTo(1);
        assertThat(ext.maxRequestedDiscountRt()).isEqualTo(20);
        EndChangeResult r = ext.endChanges().getFirst();
        assertThat(r.applyEndChangeTypeCd()).isEqualTo("EXTEND");
        assertThat(r.statusCd()).isEqualTo("APPLIED");
        Map<String, Object> e = endRow(r.priceApplyEndChangeId());
        assertThat(e.get("BEFORE_APPLY_END_AT")).isEqualTo(D10);
        assertThat(e.get("OVER_LIMIT_YN")).isEqualTo("N");
        assertThat(e.get("EXTENDED_MAX_DISCOUNT_RT")).isEqualTo(20);
        assertThat(l(e.get("DISCOUNT_BASIS_LIST_PRICE_HIST_ID"))).isEqualTo(13);
        assertThat(e.get("DISCOUNT_LIMIT_SOURCE_CD")).isNotNull();
        assertThat(hist(special).get("APPLY_END_AT")).isEqualTo(D12);
        assertThat(hist(special).get("INITIAL_APPLY_END_AT")).isEqualTo(D10);
        assertThat(l(hist(special).get("APPLY_END_CHANGE_REQUEST_ID"))).isEqualTo(reqId(ext.requestNo()));

        Created sh = createEnd(MD, "앞당기기", null, end(special, D10.plusHours(12), "STOCK_SHORTAGE"));
        assertThat(sh.endChanges().getFirst().applyEndChangeTypeCd()).isEqualTo("SHORTEN");
        assertThat(sh.endChanges().getFirst().statusCd()).isEqualTo("APPLIED");
        assertThat(hist(special).get("APPLY_END_AT")).isEqualTo(D10.plusHours(12));
        assertThat(hist(special).get("INITIAL_APPLY_END_AT")).isEqualTo(D10);   // 처음 값 그대로
        assertThat(endRow(sh.endChanges().getFirst().priceApplyEndChangeId()).get("EXTENDED_MAX_DISCOUNT_RT")).isNull();   // 앞당기기는 한도 검사 없음

        clock.set(D10.plusHours(12).plusMinutes(1));
        batch.applyPrices();
        assertThat(hist(special).get("ENDED_AT")).isNotNull();
        assertThat(l(color(4).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(69_000);

        long open = create(MD, "종료 없는 컬러 특가", sale(5, 6L, 25_000, D12, null)).priceHistIds().getFirst();
        Created set = createEnd(MD, "종료 정하기", null, end(open, D12.plusDays(3), "CAMPAIGN_PLAN"));
        assertThat(set.endChanges().getFirst().applyEndChangeTypeCd()).isEqualTo("SET_END");
        assertThat(hist(open).get("APPLY_END_AT")).isEqualTo(D12.plusDays(3));
        assertThat(hist(open).get("INITIAL_APPLY_END_AT")).isNull();
    }

    @Test
    @DisplayName("한도 초과 연장은 결재 대기, 그사이 다른 요청이 종료를 바꾸면 승인 때 그 행만 반영하지 않음(기준값 변경) · 재요청 원래 행 (PC-184 A, IM-162 A)")
    void approvalAndBaseChanged() {
        long special = approvedSpecial(4, 5L, 23_000);
        Created ext = createEnd(MD, "41% 연장", null, end(special, D12, "STOCK_CLEARANCE"));
        assertThat(ext.approvalStatusCd()).isEqualTo("PENDING");
        assertThat(ext.overLimitStyleCnt()).isEqualTo(1);
        assertThat(ext.maxRequestedDiscountRt()).isEqualTo(42);
        assertThat(ext.endChanges().getFirst().statusCd()).isEqualTo("PENDING");
        assertThat(endRow(ext.endChanges().getFirst().priceApplyEndChangeId()).get("OVER_LIMIT_YN")).isEqualTo("Y");
        assertThat(hist(special).get("APPLY_END_AT")).isEqualTo(D10);

        Created sh = createEnd(MD, "앞당기기", null, end(special, D10.minusHours(12), "STOCK_SHORTAGE"));
        assertThat(sh.approvalStatusCd()).isEqualTo("NOT_REQUIRED");

        Decided d = as(APPROVER, () -> prices.approve(APPROVER, ext.requestNo(), null));
        assertThat(d.approvalStatusCd()).isEqualTo("APPROVED");
        assertThat(d.endChanges()).singleElement().satisfies(x -> {
            assertThat(x.statusCd()).isEqualTo("NOT_APPLIED");
            assertThat(x.failureReasonCd()).isEqualTo("BASE_CHANGED");
        });
        long row = ext.endChanges().getFirst().priceApplyEndChangeId();
        assertThat(endRow(row).get("OBSERVED_APPLY_END_AT")).isEqualTo(D10.minusHours(12));
        assertThat(l(endRow(row).get("OBSERVED_APPLY_END_CHANGE_REQUEST_ID"))).isEqualTo(reqId(sh.requestNo()));
        assertThat(hist(special).get("APPLY_END_AT")).isEqualTo(D10.minusHours(12));
        @SuppressWarnings("unchecked") List<Map<String, Object>> ends = (List<Map<String, Object>>) prices.detail(ext.requestNo()).get("endChanges");
        assertThat(ends).singleElement().satisfies(m -> {
            assertThat(m.get("applyFailureReasonCd")).isEqualTo("BASE_CHANGED");
            assertThat(m.get("observedEndChangeRequestNo")).isEqualTo(sh.requestNo());
        });

        Created retry = createEnd(MD, "다시 연장", null, new EndChange(special, D12, "STOCK_CLEARANCE", null, row));
        assertThat(l(endRow(retry.endChanges().getFirst().priceApplyEndChangeId()).get("RETRY_OF_PRICE_APPLY_END_CHANGE_ID"))).isEqualTo(row);
        long applied = sh.endChanges().getFirst().priceApplyEndChangeId();
        assertError(() -> createEnd(MD, "x", null, new EndChange(special, D12.plusDays(1), "STOCK_CLEARANCE", null, applied)), ErrorCode.PRICE_REQUEST_INVALID);
    }

    @Test
    @DisplayName("다른 요청으로 연장한 특가를 새 판매가가 끝내면 연장 복귀 예약도 함께 철회된다 (STB-80)")
    void newPriceSupersedesExtendedRestore() {
        long special = create(MD, "특가", sale(3, null, 55_200, D8, D10)).priceHistIds().getFirst();
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        Created ext = createEnd(MD, "연장", null, end(special, D12.plusDays(5), "STOCK_CLEARANCE"));
        long back = ext.priceHistIds().getFirst();
        long next = create(MD, "새 가격", sale(3, null, 62_100, D12, null)).priceHistIds().getFirst();
        for (LocalDateTime t : List.of(D12, D12.plusDays(5))) {
            clock.set(t.plusMinutes(1));
            batch.applyPrices();
            assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).as(t.toString()).isEqualTo(62_100);
        }
        assertThat(hist(back)).containsEntry("PRICE_REVOCATION_REASON_CD", "SUPERSEDED").containsEntry("SUPERSEDED_BY_PRICE_HIST_ID", next);
    }

    @Test
    @DisplayName("특가를 끝낸 새 판매가에 종료를 처음 정하면 끝난 특가 가격이 아니라 그 특가가 돌아갈 가격으로 돌아간다 (STB-80), 특가를 연장했던 경우도 같다")
    void setEndAfterSpecialReturnsToRegularPrice() {
        long special = create(MD, "특가", sale(3, null, 55_200, D8, D12)).priceHistIds().getFirst();
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        createEnd(MD, "특가 연장", null, end(special, D12.plusDays(5), "STOCK_CLEARANCE"));
        long next = create(MD, "새 가격", sale(3, null, 62_100, D10, null)).priceHistIds().getFirst();
        clock.set(D10.plusMinutes(1));
        batch.applyPrices();
        Created e = createEnd(MD, "처음 종료", null, end(next, D12, "CAMPAIGN_PLAN"));
        Map<String, Object> back = hist(e.endChanges().getFirst().restorePriceHistId());
        assertThat(l(back.get("SALE_PRICE_AMT"))).isEqualTo(69_000);
        assertThat(l(back.get("PREVIOUS_PRICE_HIST_ID"))).isNotEqualTo(special);
        for (LocalDateTime t : List.of(D12, D12.plusDays(5))) {
            clock.set(t.plusMinutes(1));
            batch.applyPrices();
            assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).as(t.toString()).isEqualTo(69_000);
        }
    }

    @Test
    @DisplayName("긴 특가 안의 짧은 특가를 끝낸 새 판매가에 종료를 처음 정해도 긴 특가 가격이 아니라 원래 가격으로 돌아간다 (STB-80)")
    void setEndAfterNestedSpecials() {
        create(MD, "긴 특가", sale(3, null, 55_200, D8, D12.plusDays(8)));
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        create(MD, "짧은 특가", sale(3, null, 48_300, D10, D12));
        clock.set(D10.plusMinutes(1));
        batch.applyPrices();
        long next = create(MD, "새 가격", sale(3, null, 62_100, D10.plusDays(1), null)).priceHistIds().getFirst();
        clock.set(D10.plusDays(1).plusMinutes(1));
        batch.applyPrices();
        Created e = createEnd(MD, "처음 종료", null, end(next, D12.plusDays(1), "CAMPAIGN_PLAN"));
        assertThat(l(hist(e.endChanges().getFirst().restorePriceHistId()).get("SALE_PRICE_AMT"))).isEqualTo(69_000);
        for (LocalDateTime t : List.of(D12.plusDays(1), D12.plusDays(8))) {
            clock.set(t.plusMinutes(1));
            batch.applyPrices();
            assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).as(t.toString()).isEqualTo(69_000);
        }
    }

    @Test
    @DisplayName("연장 구간이 다른 컬러 특가 예약과 겹치면 409, 기존 철회는 400, 모두 제외면 400, 겹치지 않는 시각까지는 반영 (PC-186 A, IM-161 A)")
    void overlap() {
        long a = create(MD, "A", sale(3, 4L, 55_200, D8, D10)).priceHistIds().getFirst();
        long b = create(MD, "B", sale(3, 4L, 58_000, D12, D12.plusDays(2))).priceHistIds().getFirst();
        BusinessException e = assertError(() -> createEnd(MD, "A 연장", null, end(a, D12.plusDays(1), "CAMPAIGN_PLAN")), ErrorCode.PRICE_SCHEDULE_OVERLAP);
        @SuppressWarnings("unchecked") List<Map<String, Object>> o = (List<Map<String, Object>>) e.properties().get("overlaps");
        assertThat(o).singleElement().satisfies(m -> {
            assertThat(m.get("endChangePriceHistId")).isEqualTo(a);
            assertThat(m.get("existingPriceHistId")).isEqualTo(b);
        });
        assertError(() -> createEnd(MD, "A 연장", Map.of(3L, "WITHDRAW_EXISTING"), end(a, D12.plusDays(1), "CAMPAIGN_PLAN")), ErrorCode.PRICE_REQUEST_INVALID);
        assertError(() -> createEnd(MD, "A 연장", Map.of(3L, "EXCLUDE"), end(a, D12.plusDays(1), "CAMPAIGN_PLAN")), ErrorCode.PRICE_REQUEST_INVALID);
        Created ok = createEnd(MD, "A 연장", null, end(a, D12, "CAMPAIGN_PLAN"));
        assertThat(ok.endChanges().getFirst().statusCd()).isEqualTo("APPLIED");
    }

    @Test
    @DisplayName("입력 검증: 복귀 행 대상, 같은 종료, 시작보다 이른 종료, 기타 사유 상세, 같은 대상 두 번")
    void validation() {
        Created s = create(MD, "스타일 특가", sale(3, null, 55_200, D8, D10));
        long special = s.priceHistIds().get(0), back = s.priceHistIds().get(1);
        assertError(() -> createEnd(MD, "x", null, end(back, D12, "CAMPAIGN_PLAN")), ErrorCode.PRICE_REQUEST_INVALID);
        assertError(() -> createEnd(MD, "x", null, end(special, D10, "CAMPAIGN_PLAN")), ErrorCode.PRICE_REQUEST_INVALID);
        long color = create(MD, "컬러 특가", sale(5, 6L, 25_000, D8, D10)).priceHistIds().getFirst();
        assertError(() -> createEnd(MD, "x", null, end(color, D8.minusHours(1), "STOCK_SHORTAGE")), ErrorCode.PRICE_REQUEST_INVALID);
        assertError(() -> createEnd(MD, "x", null, end(color, D12, "OTHER")), ErrorCode.PRICE_REQUEST_INVALID);
        assertError(() -> createEnd(MD, "x", null, end(color, D12, "CAMPAIGN_PLAN"), end(color, D12.plusDays(1), "CAMPAIGN_PLAN")), ErrorCode.PRICE_REQUEST_INVALID);
        assertThat(max("PRICE_APPLY_END_CHANGE_ID", "PRD_PRICE_APPLY_END_CHANGE")).isEqualTo(maxEnd);
    }

    // ---------------------------------------------------------------- 스타일 전체 특가 연장

    /** 매일 검증: 제대로 된 연장·앞당기기 행은 통과하고, 대체 칸이 비면 잡는다 (STB-45) */
    private void missingReplacedIsCaught(long restoreId, long oldBack) {
        String key = "PRD_PRICE_HIST:" + restoreId;
        assertThat(daily.check("EXTENSION_SHAPE", 1000)).doesNotContain(key);
        jdbc.update("UPDATE PRD_PRICE_HIST SET REPLACED_RESTORE_PRICE_HIST_ID = NULL WHERE PRICE_HIST_ID = ?", restoreId);
        assertThat(daily.check("EXTENSION_SHAPE", 1000)).contains(key);
        jdbc.update("UPDATE PRD_PRICE_HIST SET REPLACED_RESTORE_PRICE_HIST_ID = ? WHERE PRICE_HIST_ID = ?", oldBack, restoreId);
    }

    @Test
    @DisplayName("스타일 전체 특가 연장(결재 없음): 새 복귀 행, 기존 복귀 행 할인 연장 철회, 특가 종료 변경, 반영된 연장은 요청·복귀 행 철회 409, 배치가 새 종료에 복귀")
    void styleExtension() {
        Created s = create(MD, "스타일 특가", sale(3, null, 55_200, D8, D10));
        long special = s.priceHistIds().get(0), oldBack = s.priceHistIds().get(1);
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();

        Created e = createEnd(MD, "연장", null, end(special, D12, "CAMPAIGN_PLAN"));
        assertThat(e.approvalStatusCd()).isEqualTo("NOT_REQUIRED");
        EndChangeResult r = e.endChanges().getFirst();
        assertThat(r.priceApplyEndChangeId()).isNull();
        assertThat(r.statusCd()).isEqualTo("APPLIED");
        assertThat(e.targetPriceRowCnt()).isEqualTo(1);
        assertThat(e.styles().getFirst().salePriceHistId()).isEqualTo(special);
        assertThat(e.styles().getFirst().maxDiscountRt()).isEqualByComparingTo("20.00");
        Map<String, Object> nb = hist(r.restorePriceHistId());
        assertThat(nb.get("PRICE_CHANGE_REASON_CD")).isEqualTo("RESTORE");
        assertThat(l(nb.get("SALE_PRICE_AMT"))).isEqualTo(69_000);
        assertThat(l(nb.get("PREVIOUS_PRICE_HIST_ID"))).isEqualTo(14);
        assertThat(nb.get("APPLY_START_AT")).isEqualTo(D12);
        assertThat(l(nb.get("EXTENDED_SALE_PRICE_HIST_ID"))).isEqualTo(special);
        assertThat(l(nb.get("REPLACED_RESTORE_PRICE_HIST_ID"))).isEqualTo(oldBack);
        missingReplacedIsCaught(r.restorePriceHistId(), oldBack);
        assertThat(hist(oldBack).get("PRICE_REVOCATION_REASON_CD")).isEqualTo("DISCOUNT_EXTENDED");
        assertThat(l(hist(oldBack).get("REVOKED_BY_ADMIN_USER_ID"))).isEqualTo(MD);
        assertThat(hist(special).get("APPLY_END_AT")).isEqualTo(D12);
        assertThat(hist(special).get("INITIAL_APPLY_END_AT")).isEqualTo(D10);

        assertError(() -> as(MD, () -> prices.withdrawRequest(MD, e.requestNo(), "PLAN_CHANGED", null)), ErrorCode.PRICE_REQUEST_STATE_CONFLICT);
        assertError(() -> as(MD, () -> prices.withdrawRow(MD, r.restorePriceHistId(), "PLAN_CHANGED", null)), ErrorCode.PRICE_REQUEST_STATE_CONFLICT);

        clock.set(D10.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(55_200);
        clock.set(D12.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(69_000);
        assertThat(hist(special).get("ENDED_AT")).isNotNull();
    }

    @Test
    @DisplayName("스타일 전체 특가 앞당기기 (PC-345 A, 구현 IM-324 A·IM-325 A): 결재 없이 반영, 새 복귀 행은 기존 복귀 금액, 기존 복귀 행은 대체 철회, 변경 로그, 지난 시각 409")
    void styleShorten() {
        Created s = create(MD, "스타일 특가", sale(3, null, 55_200, D8, D12));
        long special = s.priceHistIds().get(0), oldBack = s.priceHistIds().get(1);
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        // 반영 마감(새 종료)이 지났으면 409
        assertError(() -> createEnd(MD, "x", null, end(special, D8.plusSeconds(30), "CAMPAIGN_PLAN")), ErrorCode.PRICE_REQUEST_STATE_CONFLICT);

        Created e = createEnd(MD, "앞당기기", null, end(special, D10, "CAMPAIGN_PLAN"));
        assertThat(e.approvalStatusCd()).isEqualTo("NOT_REQUIRED");
        EndChangeResult r = e.endChanges().getFirst();
        assertThat(r.applyEndChangeTypeCd()).isEqualTo("SHORTEN");
        assertThat(r.statusCd()).isEqualTo("APPLIED");
        Map<String, Object> nb = hist(r.restorePriceHistId());
        assertThat(nb.get("PRICE_CHANGE_REASON_CD")).isEqualTo("RESTORE");
        assertThat(l(nb.get("SALE_PRICE_AMT"))).isEqualTo(69_000);
        assertThat(nb.get("APPLY_START_AT")).isEqualTo(D10);
        assertThat(l(nb.get("EXTENDED_SALE_PRICE_HIST_ID"))).isEqualTo(special);
        assertThat(l(nb.get("REPLACED_RESTORE_PRICE_HIST_ID"))).isEqualTo(oldBack);
        missingReplacedIsCaught(r.restorePriceHistId(), oldBack);
        assertThat(hist(oldBack).get("PRICE_REVOCATION_REASON_CD")).isEqualTo("SUPERSEDED");
        assertThat(l(hist(oldBack).get("SUPERSEDED_BY_PRICE_HIST_ID"))).isEqualTo(r.restorePriceHistId());
        assertThat(hist(special).get("APPLY_END_AT")).isEqualTo(D10);
        assertThat(hist(special).get("INITIAL_APPLY_END_AT")).isEqualTo(D12);
        // 데이터 변경 로그 (SY-69 A, 구현 IM-327 A)
        Map<String, Object> log = jdbc.queryForMap("SELECT * FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'PRD_PRICE_HIST' AND TARGET_ROW_ID = ? AND DATA_CHANGE_LOG_ID > ?",
                special, maxChange);
        assertThat(String.valueOf(log.get("BEFORE_VALUE_JSON"))).contains("2026-12-12");
        assertThat(String.valueOf(log.get("AFTER_VALUE_JSON"))).contains("2026-12-10");
        assertThat(log.get("CREATED_BY")).isEqualTo(String.valueOf(MD));

        clock.set(D10.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(69_000);
        assertThat(hist(special).get("ENDED_AT")).isNotNull();
    }

    @Test
    @DisplayName("스타일 전체 특가 처음 종료 정하기 (PC-345 A): 대체할 복귀 행 없이 특가 시작 직전 판매가로 복귀, 돌아갈 판매가가 없으면 400")
    void styleSetEnd() {
        // 처음 판매가(14)에는 직전 판매가가 없다
        assertError(() -> createEnd(MD, "x", null, end(14, D12, "CAMPAIGN_PLAN")), ErrorCode.PRICE_REQUEST_INVALID);

        Created s = create(MD, "종료 없는 마크다운", sale(3, null, 59_000, D8, null));
        assertThat(s.priceHistIds()).hasSize(1);
        long special = s.priceHistIds().getFirst();
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        Created e = createEnd(MD, "처음 종료", null, end(special, D12, "CAMPAIGN_PLAN"));
        EndChangeResult r = e.endChanges().getFirst();
        assertThat(r.applyEndChangeTypeCd()).isEqualTo("SET_END");
        assertThat(r.statusCd()).isEqualTo("APPLIED");
        Map<String, Object> nb = hist(r.restorePriceHistId());
        assertThat(l(nb.get("SALE_PRICE_AMT"))).isEqualTo(69_000);
        assertThat(l(nb.get("PREVIOUS_PRICE_HIST_ID"))).isEqualTo(14);
        assertThat(l(nb.get("EXTENDED_SALE_PRICE_HIST_ID"))).isEqualTo(special);
        assertThat(nb.get("REPLACED_RESTORE_PRICE_HIST_ID")).isNull();
        // 매일 검증: 대체할 복귀 행이 없는 것은 맞는 모양이고, 복귀 행이 아닌 행을 가리키면 잡는다 (STB-45)
        String key = "PRD_PRICE_HIST:" + r.restorePriceHistId();
        assertThat(daily.check("EXTENSION_SHAPE", 1000)).doesNotContain(key);
        jdbc.update("UPDATE PRD_PRICE_HIST SET REPLACED_RESTORE_PRICE_HIST_ID = ? WHERE PRICE_HIST_ID = ?", special, r.restorePriceHistId());
        assertThat(daily.check("EXTENSION_SHAPE", 1000)).contains(key);
        jdbc.update("UPDATE PRD_PRICE_HIST SET REPLACED_RESTORE_PRICE_HIST_ID = NULL WHERE PRICE_HIST_ID = ?", r.restorePriceHistId());
        assertThat(hist(special).get("APPLY_END_AT")).isEqualTo(D12);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'PRD_PRICE_HIST' AND TARGET_ROW_ID = ? AND DATA_CHANGE_LOG_ID > ?",
                Integer.class, special, maxChange)).isEqualTo(1);
        clock.set(D12.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(69_000);
    }

    @Test
    @DisplayName("동시성 ③ 같은 스타일 전체 특가를 같은 시각으로 앞당기는 두 요청: 하나만 반영, 다른 하나는 같은 종료라 400, 살아 있는 복귀 행은 하나")
    void concurrentShorten() throws Exception {
        long special = create(MD, "스타일 특가", sale(3, null, 55_200, D8, D12)).priceHistIds().getFirst();
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        List<Object> out = parallel(() -> tryCreateEnd(special), () -> tryCreateEnd(special));
        assertThat(out).containsExactlyInAnyOrder("OK", "PRICE_REQUEST_INVALID");
        assertThat(hist(special).get("APPLY_END_AT")).isEqualTo(D10);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_PRICE_HIST WHERE STYLE_ID = 3 AND PRICE_CHANGE_REASON_CD = 'RESTORE'"
                + " AND APPLIED_AT IS NULL AND REVOKED_AT IS NULL AND PRICE_HIST_ID > ?", Integer.class, maxHist)).isEqualTo(1);
    }

    private String tryCreateEnd(long special) {
        try {
            createEnd(MD, "앞당기기", null, end(special, D10, "CAMPAIGN_PLAN"));
            return "OK";
        } catch (BusinessException be) {
            return be.code().name();
        }
    }

    @Test
    @DisplayName("스타일 전체 특가 연장(결재 필요): 반려면 기존 복귀 행이 남아 원래 종료에 복귀, 승인이면 승인자가 기존 복귀 행을 할인 연장으로 철회 (PC-277 A)")
    void styleExtensionApproval() {
        long special = approvedSpecial(4, null, 23_000);
        long oldBack = jdbc.queryForObject("SELECT PRICE_HIST_ID FROM PRD_PRICE_HIST WHERE PRICE_CHANGE_REASON_CD = 'RESTORE' AND STYLE_ID = 4 AND PRICE_HIST_ID > ?",
                Long.class, maxHist);
        Created e1 = createEnd(MD, "연장 1", null, end(special, D12, "CAMPAIGN_PLAN"));
        assertThat(e1.approvalStatusCd()).isEqualTo("PENDING");
        assertThat(e1.maxRequestedDiscountRt()).isEqualTo(42);
        as(APPROVER, () -> prices.reject(APPROVER, e1.requestNo(), "연장 불가"));
        assertThat(hist(e1.endChanges().getFirst().restorePriceHistId()).get("PRICE_REVOCATION_REASON_CD")).isEqualTo("APPROVAL_REJECTED");
        assertThat(hist(oldBack).get("REVOKED_AT")).isNull();
        assertThat(hist(special).get("APPLY_END_AT")).isEqualTo(D10);

        Created e2 = createEnd(MD, "연장 2", null, end(special, D12, "CAMPAIGN_PLAN"));
        Decided d = as(APPROVER, () -> prices.approve(APPROVER, e2.requestNo(), null));
        assertThat(d.endChanges()).singleElement().satisfies(x -> assertThat(x.statusCd()).isEqualTo("APPLIED"));
        assertThat(hist(oldBack).get("PRICE_REVOCATION_REASON_CD")).isEqualTo("DISCOUNT_EXTENDED");
        assertThat(l(hist(oldBack).get("REVOKED_BY_ADMIN_USER_ID"))).isEqualTo(APPROVER);
        assertThat(hist(special).get("APPLY_END_AT")).isEqualTo(D12);
        clock.set(D10.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(4).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(23_000);
    }

    // ---------------------------------------------------------------- 행 단위 철회 (IM-163 A)

    @Test
    @DisplayName("종료 변경 행 단위 철회: 대기 행만, 할인 연장 사유 400, 마지막 대기 행을 철회하면 요청도 철회")
    void withdrawRow() {
        long s5 = create(MD, "파자마 5 컬러 특가", sale(5, 6L, 25_000, D8, D10)).priceHistIds().getFirst();
        long s4 = approvedSpecial(4, 5L, 23_000);
        Created c = createEnd(MD, "두 컬러 연장", null, end(s4, D12, "CAMPAIGN_PLAN"), end(s5, D12, "CAMPAIGN_PLAN"));
        assertThat(c.approvalStatusCd()).isEqualTo("PENDING");
        assertThat(c.targetStyleCnt()).isEqualTo(2);
        assertThat(c.overLimitStyleCnt()).isEqualTo(1);
        long r4 = c.endChanges().get(0).priceApplyEndChangeId(), r5 = c.endChanges().get(1).priceApplyEndChangeId();
        EndChangeWithdrawn w = as(MD, () -> prices.withdrawEndChange(MD, r5, "PLAN_CHANGED", null));
        assertThat(w.requestClosed()).isFalse();
        assertThat(endRow(r5).get("APPLY_END_CHANGE_STATUS_CD")).isEqualTo("REVOKED");
        assertError(() -> as(MD, () -> prices.withdrawEndChange(MD, r5, "PLAN_CHANGED", null)), ErrorCode.PRICE_REQUEST_STATE_CONFLICT);
        assertError(() -> as(MD, () -> prices.withdrawEndChange(MD, r4, "DISCOUNT_EXTENDED", null)), ErrorCode.PRICE_REQUEST_INVALID);
        EndChangeWithdrawn w2 = as(MD, () -> prices.withdrawEndChange(MD, r4, "PLAN_CHANGED", null));
        assertThat(w2.requestClosed()).isTrue();
        assertThat(jdbc.queryForObject("SELECT REVOKED_AT FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO = ?", LocalDateTime.class, c.requestNo()))
                .isNotNull();
        assertError(() -> as(APPROVER, () -> prices.approve(APPROVER, c.requestNo(), null)), ErrorCode.PRICE_REQUEST_STATE_CONFLICT);
    }

    // ---------------------------------------------------------------- 동시성 (IM-165 A)

    @Test
    @DisplayName("동시성 ① 같은 컬러 특가를 연장하는 두 결재 대기 요청을 동시에 승인: 하나만 반영, 다른 하나는 기준값 변경")
    void concurrentApprovals() throws Exception {
        long special = approvedSpecial(4, 5L, 23_000);
        Created a = createEnd(MD, "A", null, end(special, D12, "CAMPAIGN_PLAN"));
        Created b = createEnd(MD, "B", null, end(special, D12.plusDays(1), "CAMPAIGN_PLAN"));
        List<Object> out = parallel(() -> as(APPROVER, () -> prices.approve(APPROVER, a.requestNo(), null)),
                () -> as(APPROVER2, () -> prices.approve(APPROVER2, b.requestNo(), null)));
        List<String> st = new ArrayList<>();
        for (Object o : out) st.add(((Decided) o).endChanges().getFirst().statusCd() + ":" + ((Decided) o).endChanges().getFirst().failureReasonCd());
        assertThat(st).containsExactlyInAnyOrder("APPLIED:null", "NOT_APPLIED:BASE_CHANGED");
        LocalDateTime end = (LocalDateTime) hist(special).get("APPLY_END_AT");
        assertThat(end).isIn(D12, D12.plusDays(1));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_PRICE_APPLY_END_CHANGE WHERE PRICE_HIST_ID = ? AND APPLY_END_CHANGE_STATUS_CD = 'APPLIED'",
                Integer.class, special)).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성 ② 스타일 전체 연장 승인과 MD의 특가 철회: 어느 순서든 특가·복귀 행이 모두 철회되고 살아 있는 복귀 행이 남지 않음")
    void concurrentApproveAndWithdraw() throws Exception {
        Created s = create(MD, "파자마 4 특가", sale(4, null, 23_000, D8, D10));
        as(APPROVER, () -> prices.approve(APPROVER, s.requestNo(), null));
        long special = s.priceHistIds().getFirst();
        Created e = createEnd(MD, "연장", null, end(special, D12, "CAMPAIGN_PLAN"));
        ExecutorService ex = Executors.newFixedThreadPool(2);
        String approveResult;
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<String> fa = ex.submit(() -> {
                go.await();
                try {
                    as(APPROVER, () -> prices.approve(APPROVER, e.requestNo(), null));
                    return "OK";
                } catch (BusinessException be) {
                    return be.code().name();
                }
            });
            Future<?> fw = ex.submit(() -> { go.await(); return as(MD, () -> prices.withdrawRow(MD, special, "PLAN_CHANGED", null)); });
            go.countDown();
            approveResult = fa.get(60, TimeUnit.SECONDS);
            fw.get(60, TimeUnit.SECONDS);
        } finally {
            ex.shutdownNow();
        }
        assertThat(approveResult).isIn("OK", "PRICE_REQUEST_STATE_CONFLICT");
        assertThat(hist(special).get("REVOKED_AT")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_PRICE_HIST WHERE STYLE_ID = 4 AND PRICE_CHANGE_REASON_CD = 'RESTORE'"
                + " AND APPLIED_AT IS NULL AND REVOKED_AT IS NULL AND PRICE_HIST_ID > ?", Integer.class, maxHist)).isZero();
        assertThat(style(4).get("NEXT_SALE_PRICE_AMT")).isNull();
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: MD가 종료 변경 요청 201 → 상세 endChanges → 행 단위 철회 200으로 요청 닫힘")
    void http() throws Exception {
        long special = approvedSpecial(4, 5L, 23_000);
        String hash = passwords.encode(PW);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                hash, cipher.encrypt(phone(MD)), MD);
        Login kim = login("md.kim", MD);
        String body = "{\"title\": \"파자마 4 컬러 연장\", \"endChanges\": [{\"priceHistId\": " + special
                + ", \"newApplyEndAt\": \"2026-12-12T00:00:00\", \"reasonCd\": \"CAMPAIGN_PLAN\"}]}";
        MvcResult r = mvc.perform(kim.with(post("/api/admin/price-change-requests")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.approvalStatusCd").value("PENDING"))
                .andExpect(jsonPath("$.endChanges[0].applyEndChangeTypeCd").value("EXTEND")).andReturn();
        String no = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.requestNo");
        Number id = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.endChanges[0].priceApplyEndChangeId");
        mvc.perform(kim.with(get("/api/admin/price-change-requests/" + no)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.endChanges.length()").value(1))
                .andExpect(jsonPath("$.endChanges[0].overLimitYn").value("Y"));
        mvc.perform(kim.with(post("/api/admin/price-end-changes/" + id + "/withdraw")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reasonCd\": \"PLAN_CHANGED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requestClosed").value(true));
        // 된 작업만 1행씩, 거절된 요청은 남지 않음 (STB-85)
        assertThat(actionLogs()).containsExactly("CREATE PRD_PRICE_CHANGE_REQUEST 가격 변경 요청", "STATUS_CHANGE PRD_PRICE_APPLY_END_CHANGE 종료 변경 철회");
    }

    /** 이 시험이 남긴 관리자 작업 로그: 유형, 대상 테이블, 작업 (STB-85) */
    private List<String> actionLogs() {
        return jdbc.queryForList("SELECT CONCAT(ACTION_TYPE_CD, ' ', TARGET_TABLE_NM, ' ', REFERENCE_JSON->>'$.\"작업\"') FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID",
                String.class, maxAction);
    }

    // ---------------------------------------------------------------- 도우미

    /** 결재받고 D8에 반영된 특가 (41%, 한도 30% 초과). 시계는 D8 + 1분으로 둔다 */
    private long approvedSpecial(long style, Long color, long amt) {
        Created c = create(MD, "특가 " + style, sale(style, color, amt, D8, D10));
        as(APPROVER, () -> prices.approve(APPROVER, c.requestNo(), null));
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        assertThat(hist(c.priceHistIds().getFirst()).get("APPLIED_AT")).isNotNull();
        return c.priceHistIds().getFirst();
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

    private Created create(long admin, String title, Line... lines) {
        return as(admin, () -> prices.create(admin, new CreateInput(title, null, List.of(lines), null)));
    }

    private Created createEnd(long admin, String title, Map<Long, String> choices, EndChange... ends) {
        return as(admin, () -> prices.create(admin, new CreateInput(title, null, List.of(), choices, List.of(ends))));
    }

    private static Line sale(long style, Long color, long amt, LocalDateTime start, LocalDateTime end) {
        return new Line("SALE_PRICE", style, color, null, BigDecimal.valueOf(amt), start, end, "MARKDOWN");
    }

    private static EndChange end(long histId, LocalDateTime newEnd, String reason) {
        return new EndChange(histId, newEnd, reason, null, null);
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

    private List<Object> parallel(Callable<?> a, Callable<?> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<?> fa = ex.submit(() -> { go.await(); return a.call(); });
            Future<?> fb = ex.submit(() -> { go.await(); return b.call(); });
            go.countDown();
            return List.of(fa.get(60, TimeUnit.SECONDS), fb.get(60, TimeUnit.SECONDS));
        } finally {
            ex.shutdownNow();
        }
    }

    private long reqId(String no) {
        return jdbc.queryForObject("SELECT PRICE_CHANGE_REQUEST_ID FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO = ?", Long.class, no);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    private Map<String, Object> hist(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID = ?", id);
    }

    private Map<String, Object> endRow(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_PRICE_APPLY_END_CHANGE WHERE PRICE_APPLY_END_CHANGE_ID = ?", id);
    }

    private Map<String, Object> style(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_STYLE WHERE STYLE_ID = ?", id);
    }

    private Map<String, Object> color(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = ?", id);
    }

    private static long l(Object o) {
        return ((Number) o).longValue();
    }
}
