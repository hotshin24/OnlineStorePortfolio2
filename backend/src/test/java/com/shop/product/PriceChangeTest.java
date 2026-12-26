package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 가격 변경 요청·결재 (IM-147 A~IM-157 A). 시각은 2026-12-06(일) 12:00 KST, 정기 실행은 꺼 두고 배치는 직접 부른다.
 * 테스트 데이터: 파자마 스타일 3·4·5(정가 = 판매가 69,000·39,000·29,000원, 한도 30%, 판매가 행 14·16·18, 정가 행 13·15·17, 컬러 4·5·6, SKU 6·7·8),
 * MD 7 md.kim(브랜드 1·2), 결재 9 qa.park(전체), 12 md.choi(MD, 브랜드 3만), 21 wh.ich(가격 권한 없음).
 * 모두 커밋되므로 끝나면 넣은 행을 지우고 가격 행·요청·캐시·관리자 행을 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PriceChangeTest.Clocks.class})
class PriceChangeTest {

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
    long maxHist, maxReq, maxRun, maxSession, maxCode, maxLog, maxAction;
    List<Map<String, Object>> savedAdmins;

    @BeforeEach
    void save() {
        LimitSeed.raise(jdbc, 3, 4, 5);   // 기준 30%, 한도 99% (STB-123)
        clock.set(NOW);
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
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 9, 12, 21)");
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

    // ---------------------------------------------------------------- 서비스 사례

    @Test
    @DisplayName("결재 없는 스타일 전체 특가: 복귀 행 자동 생성, 결재 근거, 다음 예약가 캐시, 배치 반영·복귀")
    void createWithoutApproval() {
        Created c = create(MD, "파자마 3 특가 20%", sale(3, null, 55_200, D8, D10));
        assertThat(c.requestNo()).isEqualTo("PCR-20261206-001");
        assertThat(prices.detail(c.requestNo()).get("uploadFile")).isEqualTo(false);   // 화면 요청은 원본 파일 없음 (IM-785 A)
        assertThat(c.approvalStatusCd()).isEqualTo("NOT_REQUIRED");
        assertThat(c.targetStyleCnt()).isEqualTo(1);
        assertThat(c.targetPriceRowCnt()).isEqualTo(2);
        assertThat(c.maxRequestedDiscountRt()).isEqualTo(20);
        assertThat(c.styles().getFirst().maxDiscountRt()).isEqualByComparingTo("20.00");
        assertThat(c.styles().getFirst().listPriceHistId()).isEqualTo(13L);
        Map<String, Object> back = hist(c.priceHistIds().get(1));
        assertThat(back.get("PRICE_CHANGE_REASON_CD")).isEqualTo("RESTORE");
        assertThat(l(back.get("SALE_PRICE_AMT"))).isEqualTo(69_000);
        assertThat(l(back.get("PREVIOUS_PRICE_HIST_ID"))).isEqualTo(14);
        assertThat(back.get("APPLY_START_AT")).isEqualTo(D10);
        Map<String, Object> req = jdbc.queryForMap("SELECT * FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO = ?", c.requestNo());
        assertThat(req.get("PRICE_CHANGE_REQUEST_STATUS_CD")).isEqualTo("REQUESTED");
        assertThat(req.get("CREATED_BY_TYPE_CD")).isEqualTo("ADMIN");
        assertThat((String) req.get("APPROVAL_BASIS_JSON")).contains("\"근거 정가 행 ID\": 13").contains("\"한도 초과\": \"N\"");
        assertThat(l(style(3).get("NEXT_SALE_PRICE_AMT"))).isEqualTo(55_200);
        assertThat(style(3).get("NEXT_PRICE_APPLY_START_AT")).isEqualTo(D8);
        assertThat(hist(c.priceHistIds().getFirst()).get("MARKDOWN_ROUND_SN")).isEqualTo(1);

        // 두 번째 요청은 같은 날 다음 번호 (IM-151 A)
        Created c2 = create(MD, "파자마 5 추가 금액", new Line("SKU_EXTRA_PRICE", 5L, null, 8L, won(1_000), D8, null, "EXTRA_PRICE_CHANGE"));
        assertThat(c2.requestNo()).isEqualTo("PCR-20261206-002");
        assertThat(c2.styles()).isEmpty();
        assertThat(l(jdbc.queryForObject("SELECT NEXT_EXTRA_PRICE_AMT FROM PRD_SKU WHERE SKU_ID = 8", Long.class))).isEqualTo(1_000);

        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(55_200);
        clock.set(D10.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(3).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(69_000);
    }

    /** t 1분 뒤에 배치를 돌린 뒤의 파자마 3 판매가 */
    private long priceAt(LocalDateTime t) {
        clock.set(t.plusMinutes(1));
        batch.applyPrices();
        return l(style(3).get("CURRENT_SALE_PRICE_AMT"));
    }

    @Test
    @DisplayName("진행 중인 특가 위에 새 판매가를 걸면 옛 특가의 복귀 예약이 새 가격을 덮지 않는다 (STB-80): 종료 없는 새 가격, 정가를 낮추는 요청도 막지 않음")
    void newPriceKeepsAfterOldSpecialEnd() {
        Created a = create(MD, "특가", sale(3, null, 55_200, D8, D12.plusDays(8)));
        long back = a.priceHistIds().get(1);
        assertThat(priceAt(D8)).isEqualTo(55_200);
        Created b = create(MD, "새 가격", sale(3, null, 62_100, D10, null));
        assertThat(hist(back).get("REVOKED_AT")).as("새 가격이 시작하기 전에는 그대로").isNull();
        // 12-20 뒤의 판매가는 62,100원이므로 정가를 65,000원으로 내려도 판매가가 정가보다 높아지지 않는다
        Created list = create(MD, "정가 인하", new Line("LIST_PRICE", 3L, null, null, won(65_000), D12.plusDays(10), null, "LIST_PRICE_DECREASE"));
        as(MD, () -> prices.withdrawRequest(MD, list.requestNo(), "INPUT_ERROR", null));

        assertThat(priceAt(D10)).isEqualTo(62_100);
        assertThat(hist(back)).containsEntry("PRICE_REVOCATION_REASON_CD", "SUPERSEDED").containsEntry("REVOKED_BY_ADMIN_USER_ID", MD)
                .containsEntry("SUPERSEDED_BY_PRICE_HIST_ID", b.priceHistIds().getFirst());
        assertThat(priceAt(D12.plusDays(8))).as("옛 특가의 종료일이 지나도 새 가격").isEqualTo(62_100);
        assertThat(hist(b.priceHistIds().getFirst()).get("ENDED_AT")).isNull();
    }

    @Test
    @DisplayName("더 늦게 끝나는 새 특가는 자기 종료일까지, 새 가격이 철회되면 옛 특가의 복귀 예약이 그대로 산다, 배치가 밀려 함께 처리해도 같다 (STB-80)")
    void longerSpecialAndWithdrawnAndLateBatch() {
        Created a = create(MD, "특가", sale(3, null, 55_200, D8, D12));
        assertThat(priceAt(D8)).isEqualTo(55_200);
        Created gone = create(MD, "철회할 새 가격", sale(3, null, 60_000, D10, null));
        as(MD, () -> prices.withdrawRequest(MD, gone.requestNo(), "INPUT_ERROR", null));
        create(MD, "더 긴 특가", sale(3, null, 62_100, D10, D12.plusDays(5)));
        // 배치가 멈췄다가 옛 특가의 종료 뒤에 한 번에 돈다
        assertThat(priceAt(D12.plusDays(1))).isEqualTo(62_100);
        assertThat(hist(a.priceHistIds().get(1))).containsEntry("PRICE_REVOCATION_REASON_CD", "SUPERSEDED");
        assertThat(priceAt(D12.plusDays(5))).as("새 특가가 끝나면 원래 판매가").isEqualTo(69_000);
    }

    @Test
    @DisplayName("새 가격이 철회되면 옛 특가는 제날짜에 원래 가격으로 돌아온다, 긴 특가 안의 짧은 특가는 긴 특가 가격을 거쳐 원래 가격으로 돌아온다 (STB-80)")
    void nestedSpecialStillReturns() {
        Created a = create(MD, "긴 특가", sale(3, null, 55_200, D8, D12.plusDays(8)));
        assertThat(priceAt(D8)).isEqualTo(55_200);
        Created gone = create(MD, "철회할 새 가격", sale(3, null, 60_000, D10, null));
        as(MD, () -> prices.withdrawRequest(MD, gone.requestNo(), "INPUT_ERROR", null));
        create(MD, "짧은 특가", sale(3, null, 48_300, D10, D12));
        assertThat(priceAt(D10)).isEqualTo(48_300);
        assertThat(priceAt(D12)).as("짧은 특가가 끝나면 아직 진행 중인 긴 특가 가격").isEqualTo(55_200);
        assertThat(hist(a.priceHistIds().get(1)).get("REVOKED_AT")).isNull();
        assertThat(priceAt(D12.plusDays(8))).as("긴 특가의 종료일에 원래 판매가").isEqualTo(69_000);
    }

    @Test
    @DisplayName("한도 초과는 결재 대기, 자기 결재 403, 승인 뒤에만 반영 · 정가 인상도 걸친 판매가 할인율로 결재 (PC-268 A)")
    void approvalFlow() {
        Created c = create(MD, "파자마 4 41%", sale(4, null, 23_000, D8, null));
        assertThat(c.approvalStatusCd()).isEqualTo("PENDING");
        assertThat(c.approvalRequired()).isTrue();
        assertThat(c.overLimitStyleCnt()).isEqualTo(1);
        assertThat(c.maxRequestedDiscountRt()).isEqualTo(42);   // 41.03% 올림
        assertThat(style(4).get("NEXT_SALE_PRICE_AMT")).isNull();   // 결재 대기는 다음 예약가가 아님
        assertThat(c.priceHistIds()).hasSize(1);                    // 종료 없음 → 복귀 행 없음

        // 관리자 09 목록 (IM-627 A): 내가 결재할 것은 요청자가 아닌 결재 대기, 품번 검색, 이름
        var waiting = prices.list(APPROVER, "ACTIVE", null, true, null, null, null, 1, 50);
        assertThat(waiting.items()).extracting(m -> m.get("requestNo")).contains(c.requestNo());
        assertThat(prices.list(MD, "ACTIVE", null, true, null, null, null, 1, 50).items()).extracting(m -> m.get("requestNo")).doesNotContain(c.requestNo());
        var byStyle = prices.list(MD, "ACTIVE", "PENDING", false, null, null, (String) style(4).get("STYLE_NO"), 1, 1);
        assertThat(byStyle.totalCnt()).isEqualTo(1);
        assertThat(byStyle.items().getFirst().get("requestedByAdminNm")).isNotNull();
        assertThat(byStyle.items().getFirst().get("firstStyleNo")).isEqualTo(style(4).get("STYLE_NO"));
        // 스타일 가격 행 (IM-628 A): 결재 대기 행도 요청 번호·결재 상태와 함께
        assertThat(prices.stylePrices(4)).anyMatch(m -> c.requestNo().equals(m.get("requestNo")) && "PENDING".equals(m.get("approvalStatusCd")));

        clock.set(NOW.plusHours(1));
        batch.applyPrices();
        assertThat(hist(c.priceHistIds().getFirst()).get("APPLIED_AT")).isNull();
        assertError(() -> as(MD, () -> prices.approve(MD, c.requestNo(), null)), ErrorCode.PRICE_SELF_APPROVAL);
        as(APPROVER, () -> prices.approve(APPROVER, c.requestNo(), "시즌오프 승인"));
        assertError(() -> as(APPROVER, () -> prices.approve(APPROVER, c.requestNo(), null)), ErrorCode.PRICE_REQUEST_STATE_CONFLICT);
        assertThat(l(style(4).get("NEXT_SALE_PRICE_AMT"))).isEqualTo(23_000);
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(4).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(23_000);

        Created up = create(MD, "파자마 3 정가 인상", new Line("LIST_PRICE", 3L, null, null, won(99_000), D10, null, "PRICE_INCREASE"));
        assertThat(up.maxRequestedDiscountRt()).isEqualTo(31);   // 69,000 / 99,000 = 30.30%
        assertThat(up.approvalStatusCd()).isEqualTo("PENDING");
        assertThat(up.styles().getFirst().salePriceHistId()).isEqualTo(14L);
    }

    @Test
    @DisplayName("입력 검증 400: 판매가 > 정가, 10원 단위, 지난 시작, 다른 스타일 컬러, 같은 줄 두 번")
    void validation() {
        assertError(() -> create(MD, "x", sale(5, null, 30_000, D8, null)), ErrorCode.PRICE_REQUEST_INVALID);
        assertError(() -> create(MD, "x", sale(5, null, 20_005, D8, null)), ErrorCode.PRICE_REQUEST_INVALID);
        assertError(() -> create(MD, "x", sale(5, null, 20_000, NOW, null)), ErrorCode.PRICE_REQUEST_INVALID);
        assertError(() -> create(MD, "x", sale(5, 4L, 20_000, D8, null)), ErrorCode.PRICE_REQUEST_INVALID);
        assertError(() -> create(MD, "x", sale(5, null, 20_000, D8, null), sale(5, null, 21_000, D8, null)), ErrorCode.PRICE_REQUEST_INVALID);
        assertError(() -> create(MD, "x", new Line("LIST_PRICE", 5L, null, null, won(30_000), D8, D10, "PRICE_INCREASE")), ErrorCode.PRICE_REQUEST_INVALID);
        assertThat(max("PRICE_CHANGE_REQUEST_ID", "PRD_PRICE_CHANGE_REQUEST")).isEqualTo(maxReq);
    }

    @Test
    @DisplayName("기존 예약과 겹치면 409, 제외만 남으면 400, 기존 철회면 대체 행과 복귀 행 연쇄 (PC-58 A, IM-152 A)")
    void overlap() {
        Created a = create(MD, "A", sale(3, null, 55_200, D8, D10));
        long aSale = a.priceHistIds().get(0), aBack = a.priceHistIds().get(1);
        BusinessException e = assertError(() -> create(MD, "B", sale(3, null, 62_100, D8.plusDays(1), D12)), ErrorCode.PRICE_SCHEDULE_OVERLAP);
        @SuppressWarnings("unchecked") List<Map<String, Object>> o = (List<Map<String, Object>>) e.properties().get("overlaps");
        assertThat(o).singleElement().satisfies(m -> assertThat(m.get("existingPriceHistId")).isEqualTo(aSale));
        assertError(() -> create(MD, "B", Map.of(3L, "EXCLUDE"), sale(3, null, 62_100, D8.plusDays(1), D12)), ErrorCode.PRICE_REQUEST_INVALID);

        Created b = create(MD, "B", Map.of(3L, "WITHDRAW_EXISTING"), sale(3, null, 62_100, D8.plusDays(1), D12));
        assertThat(b.supersededPriceHistIds()).containsExactlyInAnyOrder(aSale, aBack);
        for (long id : List.of(aSale, aBack)) {
            assertThat(hist(id).get("PRICE_REVOCATION_REASON_CD")).isEqualTo("SUPERSEDED");
            assertThat(l(hist(id).get("SUPERSEDED_BY_PRICE_HIST_ID"))).isEqualTo(b.priceHistIds().getFirst());
            assertThat(l(hist(id).get("REVOKED_BY_ADMIN_USER_ID"))).isEqualTo(MD);
        }
        assertThat(l(hist(b.priceHistIds().get(1)).get("PREVIOUS_PRICE_HIST_ID"))).isEqualTo(14);
        assertThat(l(style(3).get("NEXT_SALE_PRICE_AMT"))).isEqualTo(62_100);
    }

    @Test
    @DisplayName("승인 재검사: 결재 대기 중 정가 인상 요청으로 할인율이 커지면 409, 요청은 결재 대기 그대로 (IM-155 A)")
    void approvalBasisChanged() {
        Created c = create(MD, "파자마 4 41%", sale(4, null, 23_000, D10, null));
        Created up = create(MD, "파자마 4 정가 인상", new Line("LIST_PRICE", 4L, null, null, won(45_000), D8, null, "PRICE_INCREASE"));
        assertThat(up.approvalStatusCd()).isEqualTo("PENDING");
        BusinessException e = assertError(() -> as(APPROVER, () -> prices.approve(APPROVER, c.requestNo(), null)), ErrorCode.PRICE_APPROVAL_BASIS_CHANGED);
        @SuppressWarnings("unchecked") List<Map<String, Object>> s = (List<Map<String, Object>>) e.properties().get("styles");
        assertThat(s).singleElement().satisfies(m -> {
            assertThat(m.get("reason")).isEqualTo("DISCOUNT_GREW");
            assertThat((BigDecimal) m.get("currentDiscountRt")).isEqualByComparingTo("48.89");
        });
        assertThat(approval(c.requestNo())).isEqualTo("PENDING");
        // MD가 할인 근거 변경으로 철회
        as(MD, () -> prices.withdrawRequest(MD, c.requestNo(), "DISCOUNT_BASIS_CHANGED", null));
        assertThat(hist(c.priceHistIds().getFirst()).get("PRICE_REVOCATION_REASON_CD")).isEqualTo("DISCOUNT_BASIS_CHANGED");
    }

    @Test
    @DisplayName("반려: 의견 필수, 미반영 행을 결재 반려로 철회")
    void reject() {
        Created c = create(MD, "파자마 4 특가", sale(4, null, 23_000, D8, D10));
        assertError(() -> as(APPROVER, () -> prices.reject(APPROVER, c.requestNo(), " ")), ErrorCode.PRICE_REQUEST_INVALID);
        as(APPROVER, () -> prices.reject(APPROVER, c.requestNo(), "할인 폭 과다"));
        assertThat(approval(c.requestNo())).isEqualTo("REJECTED");
        for (long id : c.priceHistIds()) {
            assertThat(hist(id).get("PRICE_REVOCATION_REASON_CD")).isEqualTo("APPROVAL_REJECTED");
            assertThat(l(hist(id).get("REVOKED_BY_ADMIN_USER_ID"))).isEqualTo(APPROVER);
        }
        assertError(() -> as(MD, () -> prices.withdrawRequest(MD, c.requestNo(), "PLAN_CHANGED", null)), ErrorCode.PRICE_REQUEST_STATE_CONFLICT);
    }

    @Test
    @DisplayName("철회: 복귀 행만은 409, 특가 행 철회는 복귀 행 연쇄, 정가 철회로 판매가 > 정가면 409 (PC-287 A), 요청 철회")
    void withdraw() {
        Created a = create(MD, "특가", sale(3, null, 55_200, D8, D10));
        assertError(() -> as(MD, () -> prices.withdrawRow(MD, a.priceHistIds().get(1), "PLAN_CHANGED", null)), ErrorCode.PRICE_REQUEST_STATE_CONFLICT);
        as(MD, () -> prices.withdrawRow(MD, a.priceHistIds().get(0), "PLAN_CHANGED", null));
        assertThat(hist(a.priceHistIds().get(1)).get("PRICE_REVOCATION_REASON_CD")).isEqualTo("PLAN_CHANGED");
        assertThat(style(3).get("NEXT_SALE_PRICE_AMT")).isNull();

        Created list = create(MD, "정가 인상", new Line("LIST_PRICE", 5L, null, null, won(39_000), D8, null, "PRICE_INCREASE"));
        Created s = create(MD, "판매가 인상", new Line("SALE_PRICE", 5L, null, null, won(35_000), D10, null, "PRICE_INCREASE"));
        BusinessException e = assertError(() -> as(MD, () -> prices.withdrawRow(MD, list.priceHistIds().getFirst(), "PLAN_CHANGED", null)),
                ErrorCode.PRICE_LIST_WITHDRAW_BLOCKED);
        assertThat(e.properties().get("salePriceRows").toString()).contains("priceHistId=" + s.priceHistIds().getFirst());
        assertError(() -> as(MD, () -> prices.withdrawRequest(MD, list.requestNo(), "OTHER", null)), ErrorCode.PRICE_REQUEST_INVALID);
        as(MD, () -> prices.withdrawRequest(MD, s.requestNo(), "INPUT_ERROR", null));
        as(MD, () -> prices.withdrawRequest(MD, list.requestNo(), "OTHER", "정가 동결"));
        Map<String, Object> r = jdbc.queryForMap("SELECT * FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO = ?", list.requestNo());
        assertThat(r.get("PRICE_REVOCATION_REASON_CN")).isEqualTo("정가 동결");
        assertThat(l(r.get("REVOKED_BY_ADMIN_USER_ID"))).isEqualTo(MD);
    }

    // ---------------------------------------------------------------- 동시성 (IM-157 A)

    @Test
    @DisplayName("동시성 ① 같은 스타일의 승인과 반영 배치: 잠금 순서대로 둘 다 끝나고 특가는 승인 뒤 시작 시각에만 반영")
    void concurrentApproveAndApply() throws Exception {
        Created extra = create(MD, "파자마 4 추가 금액", new Line("SKU_EXTRA_PRICE", 4L, null, 7L, won(1_000), NOW.plusMinutes(30), null, "EXTRA_PRICE_CHANGE"));
        Created c = create(MD, "파자마 4 41%", sale(4, null, 23_000, D8, null));
        clock.set(NOW.plusHours(1));
        List<Object> out = both(() -> batch.applyPrices(), () -> as(APPROVER, () -> prices.approve(APPROVER, c.requestNo(), null)), true);
        assertThat(out).hasSize(2);
        assertThat(approval(c.requestNo())).isEqualTo("APPROVED");
        assertThat(hist(extra.priceHistIds().getFirst()).get("APPLIED_AT")).isNotNull();
        assertThat(hist(c.priceHistIds().getFirst()).get("APPLIED_AT")).isNull();
        assertThat(l(style(4).get("NEXT_SALE_PRICE_AMT"))).isEqualTo(23_000);
        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        assertThat(l(style(4).get("CURRENT_SALE_PRICE_AMT"))).isEqualTo(23_000);
    }

    @Test
    @DisplayName("동시성 ② 같은 요청 승인 두 번: 한 번만 승인, 다른 하나는 409")
    void concurrentDoubleApprove() throws Exception {
        Created c = create(MD, "파자마 4 41%", sale(4, null, 23_000, D8, null));
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<String>> fs = new ArrayList<>();
            for (long admin : List.of(APPROVER, 3L))
                fs.add(ex.submit(() -> {
                    go.await();
                    try {
                        as(admin, () -> prices.approve(admin, c.requestNo(), null));
                        return "OK";
                    } catch (BusinessException e) {
                        return e.code().name();
                    }
                }));
            go.countDown();
            List<String> r = new ArrayList<>();
            for (Future<String> f : fs) r.add(f.get(60, TimeUnit.SECONDS));
            assertThat(r).containsExactlyInAnyOrder("OK", "PRICE_REQUEST_STATE_CONFLICT");
        } finally {
            ex.shutdownNow();
        }
        assertThat(approval(c.requestNo())).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("격리 수준 (구현 IM-787 A): 승인이 스타일 잠금을 쥔 채 커밋을 기다리는 동안 시작한 가격 반영 배치가 승인 뒤 결재 상태로 다음 예약가 캐시를 씀")
    void batchSeesApprovalCommittedWhileWaiting() throws Exception {
        create(MD, "파자마 4 추가 금액", new Line("SKU_EXTRA_PRICE", 4L, null, 7L, won(1_000), D8, null, "EXTRA_PRICE_CHANGE"));   // 배치가 이 스타일을 처리하게
        Created pending = create(MD, "파자마 4 41%", sale(4, null, 23_000, D12, null));
        assertThat(pending.approvalStatusCd()).isEqualTo("PENDING");
        clock.set(D8.plusMinutes(1));
        org.springframework.transaction.support.TransactionTemplate tx = new org.springframework.transaction.support.TransactionTemplate(tm);
        CountDownLatch locked = new CountDownLatch(1), commit = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            Future<?> approver = ex.submit(() -> tx.executeWithoutResult(st -> {
                as(APPROVER, () -> prices.approve(APPROVER, pending.requestNo(), "승인"));
                locked.countDown();
                try { commit.await(30, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            }));
            assertThat(locked.await(30, TimeUnit.SECONDS)).isTrue();
            Future<?> run = ex.submit(() -> batch.applyPrices());
            Thread.sleep(1500);                 // 배치가 스타일 잠금을 기다리게 한다
            commit.countDown();
            approver.get(30, TimeUnit.SECONDS);
            run.get(30, TimeUnit.SECONDS);
        } finally {
            ex.shutdownNow();
        }
        assertThat(l(jdbc.queryForObject("SELECT EXTRA_PRICE_AMT FROM PRD_SKU WHERE SKU_ID = 7", Long.class))).isEqualTo(1_000);
        assertThat(style(4).get("NEXT_SALE_PRICE_AMT")).as("승인한 23,000원 예약이 다음 예약가").isNotNull();
        assertThat(l(style(4).get("NEXT_SALE_PRICE_AMT"))).isEqualTo(23_000);
        assertThat(style(4).get("NEXT_PRICE_APPLY_START_AT")).isEqualTo(D12);
    }

    // ---------------------------------------------------------------- HTTP (보안 필터·권한·브랜드 범위)

    @Test
    @DisplayName("HTTP: 권한 없는 관리자 403, 담당 브랜드 밖 403, MD 요청 201 → 결재자 승인 200 → 상세 조회")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : ADMINS)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        String body = """
                {"title": "파자마 4 시즌오프", "lines": [{"priceRowTypeCd": "SALE_PRICE", "styleId": 4, "amount": 23000,
                  "applyStartAt": "2026-12-08T00:00:00", "applyEndAt": "2026-12-10T00:00:00", "priceChangeReasonCd": "MARKDOWN"}]}""";
        Login wh = login("wh.ich", 21);
        mvc.perform(wh.with(post("/api/admin/price-change-requests")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login choi = login("md.choi", 12);
        mvc.perform(choi.with(post("/api/admin/price-change-requests")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        Login kim = login("md.kim", 7);
        MvcResult r = mvc.perform(kim.with(post("/api/admin/price-change-requests")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.approvalStatusCd").value("PENDING")).andReturn();
        String no = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.requestNo");
        mvc.perform(kim.with(post("/api/admin/price-change-requests/" + no + "/approve")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login park = login("qa.park", 9);
        mvc.perform(park.with(post("/api/admin/price-change-requests/" + no + "/approve")).contentType(MediaType.APPLICATION_JSON).content("{\"comment\": \"승인\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.approvalStatusCd").value("APPROVED"));
        mvc.perform(kim.with(get("/api/admin/price-change-requests/" + no)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(2)).andExpect(jsonPath("$.approvalBasis[0]['한도 초과']").value("Y"));
        mvc.perform(kim.with(get("/api/admin/price-change-requests")).param("approvalStatusCd", "APPROVED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].requestNo").value(no)).andExpect(jsonPath("$.page").value(1));
        // 담당 브랜드 밖 요청은 목록에 없음, 스타일 가격 행은 403 (IM-627 A, IM-628 A)
        mvc.perform(choi.with(get("/api/admin/price-change-requests")).param("styleNo", "MS26"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(0));
        mvc.perform(kim.with(get("/api/admin/styles/4/prices"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].priceHistId").exists());
        mvc.perform(choi.with(get("/api/admin/styles/4/prices"))).andExpect(status().isForbidden());
        mvc.perform(kim.with(get("/api/admin/price-change-requests/" + no)))
                .andExpect(jsonPath("$.rows[0].styleNo").exists()).andExpect(jsonPath("$.requestedByAdminNm").exists());
        // 된 작업만 1행씩, 거절된 요청은 남지 않음 (STB-85)
        assertThat(actionLogs()).containsExactly("CREATE PRD_PRICE_CHANGE_REQUEST 가격 변경 요청", "APPROVE PRD_PRICE_CHANGE_REQUEST 가격 변경 승인");
    }

    /** 이 시험이 남긴 관리자 작업 로그: 유형, 대상 테이블, 작업 (STB-85) */
    private List<String> actionLogs() {
        return jdbc.queryForList("SELECT CONCAT(ACTION_TYPE_CD, ' ', TARGET_TABLE_NM, ' ', REFERENCE_JSON->>'$.\"작업\"') FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID",
                String.class, maxAction);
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

    private List<Object> both(Callable<BatchRunRow> a, Callable<?> b, boolean strict) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<BatchRunRow> fa = ex.submit(() -> { go.await(); return a.call(); });
            Future<?> fb = ex.submit(() -> { go.await(); return b.call(); });
            go.countDown();
            List<Object> out = new ArrayList<>();
            out.add(fa.get(60, TimeUnit.SECONDS));
            try {
                out.add(fb.get(60, TimeUnit.SECONDS));
            } catch (ExecutionException e) {
                if (strict || !(e.getCause() instanceof BusinessException be) || be.code() != ErrorCode.PRICE_REQUEST_STATE_CONFLICT) throw e;
            }
            return out;
        } finally {
            ex.shutdownNow();
        }
    }
}
