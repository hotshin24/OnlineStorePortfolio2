package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.PriceBatchService;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 상품 가격 배치 (IM-139 A~IM-146 A). 시각은 2026-12-06(일) 12:00 KST, 정기 실행은 꺼 두고 작업을 직접 부른다.
 * 첫 사례는 테스트 데이터의 반영 전 니트 복귀 행(가격 이력 4, 12-01 129,000원, IM-145 A). 나머지는 테스트가 파자마 스타일 3~5에 요청·가격 행을 넣는다.
 * 모두 커밋되므로 끝나면 넣은 행을 지우고 가격 행·캐시·작업 행을 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PriceBatchTest.Clocks.class})
class PriceBatchTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDateTime FROM = NOW.minusDays(20);

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();

        void set(LocalDateTime t) {
            at.set(t.atZone(KST).toInstant());
        }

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
    @Autowired PriceBatchService batch;
    @Autowired ProductQueryService products;
    @Autowired OrderCreateService orders;

    static final Map<String, String> RESTORE = new LinkedHashMap<>();

    static {
        RESTORE.put("PRD_PRICE_HIST:PRICE_HIST_ID", "APPLIED_AT, ENDED_AT, REVOKED_AT, REVOKED_BY_ADMIN_USER_ID, PRICE_REVOCATION_REASON_CD");
        RESTORE.put("PRD_PRICE_CHANGE_REQUEST:PRICE_CHANGE_REQUEST_ID", "PRICE_CHANGE_APPROVAL_STATUS_CD, APPROVAL_DECIDED_BY_ADMIN_USER_ID, APPROVAL_DECIDED_AT");
        RESTORE.put("PRD_STYLE:STYLE_ID", "LIST_PRICE_AMT, CURRENT_SALE_PRICE_AMT, CURRENT_DISCOUNT_RT, CURRENT_PRICE_HIST_ID, CURRENT_PRICE_APPLY_END_AT,"
                + " LOWEST_SALE_PRICE_AMT, MAX_DISPLAY_DISCOUNT_RT, NEXT_SALE_PRICE_AMT, NEXT_PRICE_APPLY_START_AT, PRICE_CACHE_UPDATED_AT");
        RESTORE.put("PRD_STYLE_COLOR:STYLE_COLOR_ID", "CURRENT_SALE_PRICE_AMT, CURRENT_PRICE_HIST_ID, NEXT_SALE_PRICE_AMT, NEXT_PRICE_APPLY_START_AT,"
                + " COMPARISON_BASE_PRICE_AMT, COMPARISON_PERIOD_START_AT, PRICE_CACHE_UPDATED_AT");
        RESTORE.put("PRD_SKU:SKU_ID", "EXTRA_PRICE_AMT, CURRENT_EXTRA_PRICE_HIST_ID, NEXT_EXTRA_PRICE_AMT, NEXT_EXTRA_PRICE_APPLY_START_AT, EXTRA_PRICE_CACHE_UPDATED_AT");
        RESTORE.put("PRD_STYLE_SALE_DETAIL:STYLE_ID", "DAILY_LIMIT_QTY");
        RESTORE.put("INV_STOCK:STOCK_ID", "NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT");
        RESTORE.put("SYS_BATCH_JOB:BATCH_JOB_ID", "LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, CURRENT_BATCH_RUN_ID, LAST_ALERTED_AT");
    }

    final Map<String, List<Map<String, Object>>> saved = new HashMap<>();
    final String updCols = ", UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT";
    long maxHist, maxReq, maxEnd, maxRun, maxOrder;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxHist = max("PRICE_HIST_ID", "PRD_PRICE_HIST");
        maxReq = max("PRICE_CHANGE_REQUEST_ID", "PRD_PRICE_CHANGE_REQUEST");
        maxEnd = max("PRICE_APPLY_END_CHANGE_ID", "PRD_PRICE_APPLY_END_CHANGE");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxOrder = max("ORDER_ID", "ORD_ORDER");
        RESTORE.forEach((k, cols) -> {
            String[] t = k.split(":");
            boolean upd = !t[0].equals("INV_STOCK") && !t[0].equals("PRD_STYLE_SALE_DETAIL");
            saved.put(k, jdbc.queryForList("SELECT " + t[1] + ", " + cols + (upd ? updCols : "") + " FROM " + t[0]));
        });
    }

    @AfterEach
    void restore() {
        LimitSeed.restore(jdbc);
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrder;
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrder);
        // 캐시가 새 가격 행을 가리키므로 캐시를 먼저 되돌린 뒤 지운다
        saved.forEach((k, rows) -> {
            String[] t = k.split(":");
            String cols = RESTORE.get(k) + (t[0].equals("INV_STOCK") || t[0].equals("PRD_STYLE_SALE_DETAIL") ? "" : updCols);
            List<String> names = Arrays.stream(cols.split(",")).map(String::trim).toList();
            String set = String.join(", ", names.stream().map(n -> n + " = ?").toList());
            for (Map<String, Object> r : rows) {
                List<Object> args = new ArrayList<>(names.stream().map(r::get).toList());
                args.add(r.get(t[1]));
                jdbc.update("UPDATE " + t[0] + " SET " + set + " WHERE " + t[1] + " = ?", args.toArray());
            }
        });
        jdbc.update("DELETE FROM PRD_PRICE_APPLY_END_CHANGE WHERE PRICE_APPLY_END_CHANGE_ID > ?", maxEnd);
        jdbc.update("UPDATE PRD_PRICE_HIST SET EXTENDED_SALE_PRICE_HIST_ID = NULL, REPLACED_RESTORE_PRICE_HIST_ID = NULL WHERE PRICE_HIST_ID > ?", maxHist);
        jdbc.update("DELETE FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID > ?", maxHist);
        jdbc.update("DELETE FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_ID > ?", maxReq);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
    }

    // ---------------------------------------------------------------- 도우미

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    /** 요청 완료 요청 하나. approval = NOT_REQUIRED 또는 PENDING */
    private long request(String no, String approval) {
        boolean pending = "PENDING".equals(approval);
        jdbc.update("INSERT INTO PRD_PRICE_CHANGE_REQUEST (PRICE_CHANGE_REQUEST_NO, PRICE_CHANGE_TITLE_NM, TARGET_STYLE_CNT, TARGET_PRICE_ROW_CNT,"
                        + " REQUESTED_BY_ADMIN_USER_ID, PRICE_CHANGE_REQUEST_STATUS_CD, REQUESTED_AT, MAX_REQUESTED_DISCOUNT_RT, OVER_LIMIT_STYLE_CNT,"
                        + " REQUEST_DEFAULT_DISCOUNT_LIMIT_RT, APPROVAL_REQUIRED_YN, PRICE_CHANGE_APPROVAL_STATUS_CD, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                        + " VALUES (?, '테스트 가격 요청', 1, 4, 7, 'REQUESTED', ?, ?, ?, 40, ?, ?, 'ADMIN', '7', ?)",
                no, NOW.minusDays(1), pending ? 40 : 10, pending ? 1 : 0, pending ? "Y" : "N", approval, NOW.minusDays(1));
        return max("PRICE_CHANGE_REQUEST_ID", "PRD_PRICE_CHANGE_REQUEST");
    }

    /** 스타일 전체 판매가 행. restoreOf가 있으면 복귀 행(previous = 복귀할 가격 행) */
    private long sale(long req, long style, Long color, long amt, LocalDateTime start, LocalDateTime end, String reason, Long previous) {
        jdbc.update("INSERT INTO PRD_PRICE_HIST (PRICE_CHANGE_REQUEST_ID, STYLE_ID, STYLE_COLOR_ID, PRICE_ROW_TYPE_CD, SALE_PRICE_AMT, APPLY_START_AT, APPLY_END_AT,"
                        + " PRICE_CHANGE_REASON_CD, MARKDOWN_ROUND_SN, PREVIOUS_PRICE_HIST_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                        + " VALUES (?, ?, ?, 'SALE_PRICE', ?, ?, ?, ?, ?, ?, 'ADMIN', '7', ?)",
                req, style, color, amt, start, end, reason, "MARKDOWN".equals(reason) ? 1 : 0, previous, NOW.minusDays(1));
        return max("PRICE_HIST_ID", "PRD_PRICE_HIST");
    }

    private long markdown(long req, long style, long amt, LocalDateTime start, LocalDateTime end) {
        return sale(req, style, null, amt, start, end, "MARKDOWN", null);
    }

    private long restoreRow(long req, long style, long amt, LocalDateTime start, long previous) {
        return sale(req, style, null, amt, start, null, "RESTORE", previous);
    }

    private Map<String, Object> hist(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID = ?", id);
    }

    private Map<String, Object> style(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_STYLE WHERE STYLE_ID = ?", id);
    }

    private Map<String, Object> color(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = ?", id);
    }

    private static BigDecimal won(long v) {
        return BigDecimal.valueOf(v);
    }

    private static long l(Object o) {
        return ((Number) o).longValue();
    }

    private String summary(BatchRunRow r) {
        return jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, r.batchRunId).replace(": ", ":");
    }

    private String status(BatchRunRow r) {
        return jdbc.queryForObject("SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, r.batchRunId);
    }

    // ---------------------------------------------------------------- 가격 반영

    @Test
    @DisplayName("니트 복귀 행 반영 (IM-145 A): 가격 이력 4 반영·3 종료, 스타일·컬러·SKU 캐시와 비교 기준가, 상품 상세 할인 표시, 다시 돌리면 대상 없음")
    void appliesKnitRestore() {
        BatchRunRow r = batch.applyPrices();
        assertThat(status(r)).isEqualTo("SUCCEEDED");
        assertThat(r.targetCnt).isEqualTo(1);
        assertThat(hist(4)).containsEntry("APPLIED_AT", NOW).containsEntry("UPDATED_BY_TYPE_CD", "BATCH").containsEntry("UPDATED_BY", "PRD_PRICE_APPLY");
        assertThat(hist(3)).containsEntry("ENDED_AT", NOW);
        assertThat(style(2)).containsEntry("CURRENT_SALE_PRICE_AMT", won(129000)).containsEntry("CURRENT_DISCOUNT_RT", 0)
                .containsEntry("CURRENT_PRICE_APPLY_END_AT", null).containsEntry("NEXT_SALE_PRICE_AMT", null).containsEntry("NEXT_PRICE_APPLY_START_AT", null)
                .containsEntry("LOWEST_SALE_PRICE_AMT", won(129000)).containsEntry("MAX_DISPLAY_DISCOUNT_RT", 0).containsEntry("PRICE_CACHE_UPDATED_AT", NOW);
        assertThat(l(style(2).get("CURRENT_PRICE_HIST_ID"))).isEqualTo(4);
        // 네이비: 지금 표시가 시작 12-06 12:00 전 20일 안에 11-21까지 컬러 특가 69,000원 (PC-320 A)
        assertThat(color(3)).containsEntry("CURRENT_SALE_PRICE_AMT", won(129000)).containsEntry("COMPARISON_BASE_PRICE_AMT", won(69000))
                .containsEntry("COMPARISON_PERIOD_START_AT", FROM).containsEntry("NEXT_SALE_PRICE_AMT", null);
        assertThat(l(color(3).get("CURRENT_PRICE_HIST_ID"))).isEqualTo(4);
        assertThat(color(7)).containsEntry("CURRENT_SALE_PRICE_AMT", won(129000)).containsEntry("COMPARISON_BASE_PRICE_AMT", won(109000));
        assertThat(jdbc.queryForMap("SELECT EXTRA_PRICE_AMT, CURRENT_EXTRA_PRICE_HIST_ID FROM PRD_SKU WHERE SKU_ID = 9"))
                .containsEntry("EXTRA_PRICE_AMT", won(0)).containsEntry("CURRENT_EXTRA_PRICE_HIST_ID", 8L);
        // 코트는 대상이 아니라 그대로
        assertThat(style(1)).containsEntry("PRICE_CACHE_UPDATED_AT", saved.get("PRD_STYLE:STYLE_ID").getFirst().get("PRICE_CACHE_UPDATED_AT"));

        ProductDetail d = products.detail(SalesChannel.APP, "MW26FWKN002");
        assertThat(d.currentSalePriceAmt).isEqualByComparingTo("129000");
        ProductDetail.Color navy = d.colors.stream().filter(c -> c.styleColorId == 3).findFirst().orElseThrow();
        assertThat(navy.comparisonBasePriceAmt).isEqualByComparingTo("69000");
        assertThat(navy.discountRt).isZero();   // 표시가가 비교 기준가보다 높으면 할인 표시 없음

        BatchRunRow again = batch.applyPrices();
        assertThat(again.targetCnt).isZero();
    }

    @Test
    @DisplayName("자동 철회: 적용 기간 경과 특가와 복귀 행(APPLY_PERIOD_EXPIRED), 한도 초과 특가와 복귀 행(DISCOUNT_BASIS_AUTO_REVOKED), 정상 특가는 반영·다음 예약, MD 알림은 결과 요약")
    void autoWithdrawsAndApplies() {
        long req = request("PCR-TEST-0001", "NOT_REQUIRED");
        // 파자마 세트(스타일 3, 정가 69,000원, 스타일 한도 30%)
        long late = markdown(req, 3, 59000, LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 5, 0, 0));
        long lateBack = restoreRow(req, 3, 69000, LocalDateTime.of(2026, 12, 5, 0, 0), 14);
        long over = markdown(req, 3, 39000, LocalDateTime.of(2026, 12, 6, 10, 0), LocalDateTime.of(2026, 12, 20, 0, 0));   // 43%
        long overBack = restoreRow(req, 3, 69000, LocalDateTime.of(2026, 12, 20, 0, 0), 14);
        long ok = markdown(req, 3, 62100, LocalDateTime.of(2026, 12, 6, 11, 0), LocalDateTime.of(2026, 12, 27, 0, 0));    // 10%
        long okBack = restoreRow(req, 3, 69000, LocalDateTime.of(2026, 12, 27, 0, 0), 14);

        BatchRunRow r = batch.applyPrices();
        assertThat(status(r)).isEqualTo("SUCCEEDED");
        assertThat(hist(late)).containsEntry("PRICE_REVOCATION_REASON_CD", "APPLY_PERIOD_EXPIRED").containsEntry("REVOKED_AT", NOW)
                .containsEntry("REVOKED_BY_ADMIN_USER_ID", null).containsEntry("APPLIED_AT", null);
        assertThat(hist(lateBack)).containsEntry("PRICE_REVOCATION_REASON_CD", "APPLY_PERIOD_EXPIRED");
        assertThat(hist(over)).containsEntry("PRICE_REVOCATION_REASON_CD", "DISCOUNT_BASIS_AUTO_REVOKED");
        assertThat(hist(overBack)).containsEntry("PRICE_REVOCATION_REASON_CD", "DISCOUNT_BASIS_AUTO_REVOKED");
        assertThat(hist(ok)).containsEntry("APPLIED_AT", NOW).containsEntry("REVOKED_AT", null);
        assertThat(hist(okBack)).containsEntry("APPLIED_AT", null).containsEntry("REVOKED_AT", null);
        assertThat(hist(14)).containsEntry("ENDED_AT", NOW);
        assertThat(style(3)).containsEntry("CURRENT_SALE_PRICE_AMT", won(62100)).containsEntry("CURRENT_DISCOUNT_RT", 10)
                .containsEntry("CURRENT_PRICE_APPLY_END_AT", LocalDateTime.of(2026, 12, 27, 0, 0))
                .containsEntry("NEXT_SALE_PRICE_AMT", won(69000)).containsEntry("NEXT_PRICE_APPLY_START_AT", LocalDateTime.of(2026, 12, 27, 0, 0))
                .containsEntry("LOWEST_SALE_PRICE_AMT", won(62100)).containsEntry("MAX_DISPLAY_DISCOUNT_RT", 10);
        assertThat(color(4)).containsEntry("CURRENT_SALE_PRICE_AMT", won(62100)).containsEntry("COMPARISON_BASE_PRICE_AMT", won(69000))
                .containsEntry("COMPARISON_PERIOD_START_AT", FROM).containsEntry("NEXT_SALE_PRICE_AMT", won(69000));
        assertThat(summary(r)).contains("\"md_alerts\"").contains("APPLY_PERIOD_EXPIRED").contains("DISCOUNT_BASIS_AUTO_REVOKED:DISCOUNT_LIMIT")
                .contains("\"priceHistId\":" + over).contains("\"mdAdminId\":7").contains("\"applied_rows\":2");   // 니트 복귀 행 + 이 특가
    }

    @Test
    @DisplayName("판매가가 정가보다 높은 행은 철회, 컬러 특가는 종료 시각에 끝나 컬러 캐시가 스타일 판매가로 (PC-288 B, PC-119 A)")
    void saleAboveListAndColorSpecialEnd() {
        long req = request("PCR-TEST-0002", "NOT_REQUIRED");
        long above = markdown(req, 5, 30000, LocalDateTime.of(2026, 12, 6, 9, 0), LocalDateTime.of(2026, 12, 20, 0, 0));   // 정가 29,000원보다 높음
        // 파자마 상의(스타일 4, 컬러 5) 컬러 특가 35,100원: 12-01 반영, 12-05 종료 예정인데 아직 끝나지 않음
        long special = sale(req, 4, 5L, 35100, LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 5, 0, 0), "MARKDOWN", null);
        jdbc.update("UPDATE PRD_PRICE_HIST SET APPLIED_AT = ? WHERE PRICE_HIST_ID = ?", LocalDateTime.of(2026, 12, 1, 0, 0), special);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET CURRENT_SALE_PRICE_AMT = 35100, CURRENT_PRICE_HIST_ID = ? WHERE STYLE_COLOR_ID = 5", special);

        BatchRunRow r = batch.applyPrices();
        assertThat(status(r)).isEqualTo("SUCCEEDED");
        assertThat(hist(above)).containsEntry("PRICE_REVOCATION_REASON_CD", "DISCOUNT_BASIS_AUTO_REVOKED");
        assertThat(summary(r)).contains("DISCOUNT_BASIS_AUTO_REVOKED:SALE_ABOVE_LIST").contains("\"ended_color_specials\":1");
        assertThat(style(5)).containsEntry("CURRENT_SALE_PRICE_AMT", won(29000));
        assertThat(hist(special)).containsEntry("ENDED_AT", NOW);
        // 컬러 5는 스타일 판매가 39,000원, 비교 기준가는 그 전 20일 안 최저 35,100원 → 표시가가 더 높아 할인 표시 없음
        assertThat(color(5)).containsEntry("CURRENT_SALE_PRICE_AMT", won(39000)).containsEntry("COMPARISON_BASE_PRICE_AMT", won(35100));
        assertThat(l(color(5).get("CURRENT_PRICE_HIST_ID"))).isEqualTo(16);
        assertThat(style(4)).containsEntry("MAX_DISPLAY_DISCOUNT_RT", 0);
    }

    @Test
    @DisplayName("결재 근거보다 커진 할인 철회와 같은 시각 정가 반영(PC-280 A), 할인을 줄이는 행은 한도를 넘어도 반영(PC-285 A), SKU 추가 금액, 종료 지연 감시(PC-286 A)")
    void basisLimitExtraAndDelay() {
        LimitSeed.raise(jdbc, 4);   // 한도 안이지만 기준 30%를 넘어 결재받은 특별 할인 (STB-123)
        // 파자마 상의(스타일 4, 정가 39,000원): 결재받은 요청이 같은 12-06 09:00에 정가 45,000원과 특가 23,400원(결재 때 정가 39,000원 기준 40%)
        jdbc.update("INSERT INTO PRD_PRICE_CHANGE_REQUEST (PRICE_CHANGE_REQUEST_NO, PRICE_CHANGE_TITLE_NM, TARGET_STYLE_CNT, TARGET_PRICE_ROW_CNT,"
                + " REQUESTED_BY_ADMIN_USER_ID, PRICE_CHANGE_REQUEST_STATUS_CD, REQUESTED_AT, MAX_REQUESTED_DISCOUNT_RT, OVER_LIMIT_STYLE_CNT,"
                + " REQUEST_DEFAULT_DISCOUNT_LIMIT_RT, APPROVAL_REQUIRED_YN, PRICE_CHANGE_APPROVAL_STATUS_CD, APPROVAL_DECIDED_BY_ADMIN_USER_ID, APPROVAL_DECIDED_AT,"
                + " CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES ('PCR-TEST-0008', '테스트 결재 요청', 1, 3, 7, 'REQUESTED', ?, 40, 1, 40, 'Y', 'APPROVED', 9, ?,"
                + " 'ADMIN', '7', ?)", NOW.minusDays(2), NOW.minusDays(1), NOW.minusDays(2));
        long approved = max("PRICE_CHANGE_REQUEST_ID", "PRD_PRICE_CHANGE_REQUEST");
        jdbc.update("INSERT INTO PRD_PRICE_HIST (PRICE_CHANGE_REQUEST_ID, STYLE_ID, PRICE_ROW_TYPE_CD, LIST_PRICE_AMT, APPLY_START_AT, PRICE_CHANGE_REASON_CD,"
                + " CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, 4, 'LIST_PRICE', 45000, ?, 'PRICE_INCREASE', 'ADMIN', '7', ?)",
                approved, LocalDateTime.of(2026, 12, 6, 9, 0), NOW.minusDays(2));
        long newList = max("PRICE_HIST_ID", "PRD_PRICE_HIST");
        long grown = markdown(approved, 4, 23400, LocalDateTime.of(2026, 12, 6, 9, 0), LocalDateTime.of(2026, 12, 20, 0, 0));
        long grownBack = restoreRow(approved, 4, 39000, LocalDateTime.of(2026, 12, 20, 0, 0), 16);
        jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET APPROVAL_BASIS_JSON = ? WHERE PRICE_CHANGE_REQUEST_ID = ?",
                "[{\"스타일 ID\": 4, \"최대 할인율\": 40.00, \"판매가 행 ID\": " + grown + ", \"근거 정가 행 ID\": 15, \"적용 한도\": 30,"
                        + " \"한도 출처\": \"STYLE_OVERRIDE\", \"한도 초과\": \"Y\"}]", approved);

        long req = request("PCR-TEST-0009", "NOT_REQUIRED");
        // 파자마 하의(스타일 5, 정가 29,000원, 한도 30%): 12-01부터 50% 특가 14,500원이 반영돼 있고, 12-06 10:00 40% 17,400원으로 줄이는 행
        long deep = markdown(req, 5, 14500, LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 10, 0, 0));
        jdbc.update("UPDATE PRD_PRICE_HIST SET APPLIED_AT = ? WHERE PRICE_HIST_ID = ?", LocalDateTime.of(2026, 12, 1, 0, 0), deep);
        jdbc.update("UPDATE PRD_PRICE_HIST SET ENDED_AT = ? WHERE PRICE_HIST_ID = 18", LocalDateTime.of(2026, 12, 1, 0, 0));
        jdbc.update("UPDATE PRD_STYLE SET CURRENT_SALE_PRICE_AMT = 14500, CURRENT_PRICE_HIST_ID = ? WHERE STYLE_ID = 5", deep);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET CURRENT_SALE_PRICE_AMT = 14500, CURRENT_PRICE_HIST_ID = ? WHERE STYLE_COLOR_ID = 6", deep);
        long smaller = sale(req, 5, null, 17400, LocalDateTime.of(2026, 12, 6, 10, 0), LocalDateTime.of(2026, 12, 10, 0, 0), "MARKDOWN", null);
        // SKU 8(파자마 하의 M) 추가 금액 2,000원
        jdbc.update("INSERT INTO PRD_PRICE_HIST (PRICE_CHANGE_REQUEST_ID, STYLE_ID, SKU_ID, PRICE_ROW_TYPE_CD, EXTRA_PRICE_AMT, APPLY_START_AT, PRICE_CHANGE_REASON_CD,"
                + " CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, 5, 8, 'SKU_EXTRA_PRICE', 2000, ?, 'EXTRA_PRICE_CHANGE', 'ADMIN', '7', ?)",
                req, LocalDateTime.of(2026, 12, 6, 10, 0), NOW.minusDays(1));
        long extra = max("PRICE_HIST_ID", "PRD_PRICE_HIST");
        // 파자마 세트(스타일 3): 12-05에 끝나야 할 반영된 특가가 복귀 행 없이 남음 → 종료 지연
        long stuck = markdown(req, 3, 62100, LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 5, 0, 0));
        jdbc.update("UPDATE PRD_PRICE_HIST SET APPLIED_AT = ? WHERE PRICE_HIST_ID = ?", LocalDateTime.of(2026, 12, 1, 0, 0), stuck);

        BatchRunRow r = batch.applyPrices();
        assertThat(status(r)).isEqualTo("SUCCEEDED");
        assertThat(hist(newList)).containsEntry("APPLIED_AT", NOW);
        assertThat(hist(15)).containsEntry("ENDED_AT", NOW);
        assertThat(hist(grown)).containsEntry("PRICE_REVOCATION_REASON_CD", "DISCOUNT_BASIS_AUTO_REVOKED");
        assertThat(hist(grownBack)).containsEntry("PRICE_REVOCATION_REASON_CD", "DISCOUNT_BASIS_AUTO_REVOKED");
        assertThat(style(4)).containsEntry("LIST_PRICE_AMT", won(45000)).containsEntry("CURRENT_SALE_PRICE_AMT", won(39000)).containsEntry("CURRENT_DISCOUNT_RT", 13);

        assertThat(hist(smaller)).containsEntry("APPLIED_AT", NOW);
        assertThat(hist(deep)).containsEntry("ENDED_AT", NOW);
        assertThat(style(5)).containsEntry("CURRENT_SALE_PRICE_AMT", won(17400)).containsEntry("CURRENT_DISCOUNT_RT", 40);
        assertThat(jdbc.queryForMap("SELECT EXTRA_PRICE_AMT, CURRENT_EXTRA_PRICE_HIST_ID FROM PRD_SKU WHERE SKU_ID = 8"))
                .containsEntry("EXTRA_PRICE_AMT", won(2000)).containsEntry("CURRENT_EXTRA_PRICE_HIST_ID", extra);

        assertThat(hist(stuck)).containsEntry("ENDED_AT", null);   // 가격은 자동으로 바꾸지 않음
        assertThat(summary(r)).contains("\"reason\":\"END_DELAYED\"").contains("\"priceHistId\":" + stuck)
                .contains("DISCOUNT_BASIS_AUTO_REVOKED:DISCOUNT_LIMIT");
    }

    // ---------------------------------------------------------------- 결재 기한 경과

    @Test
    @DisplayName("결재 기한 경과: 요청 EXPIRED·결재자 NULL, 반영 전 행·종료 변경 행 철회, 그 특가를 연장한 다른 요청의 복귀 행도 철회, 반영 배치는 대기 요청 행을 반영하지 않음")
    void expiresApproval() {
        long q1 = request("PCR-TEST-0003", "PENDING");
        long special = markdown(q1, 5, 17400, LocalDateTime.of(2026, 12, 6, 11, 0), LocalDateTime.of(2026, 12, 20, 0, 0));   // 40%, 기한 12-06 11:00
        long back = restoreRow(q1, 5, 29000, LocalDateTime.of(2026, 12, 20, 0, 0), 18);
        jdbc.update("INSERT INTO PRD_PRICE_APPLY_END_CHANGE (PRICE_CHANGE_REQUEST_ID, PRICE_HIST_ID, AFTER_APPLY_END_AT, APPLY_END_CHANGE_REASON_CD, OVER_LIMIT_YN,"
                + " CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, 18, ?, 'CAMPAIGN_PLAN', 'N', 'ADMIN', '7', ?)", q1, LocalDateTime.of(2026, 12, 31, 0, 0), NOW.minusDays(1));
        long q2 = request("PCR-TEST-0004", "PENDING");   // q1 특가를 12-25까지 연장하는 다른 요청, 기한 12-20
        long ext = restoreRow(q2, 5, 29000, LocalDateTime.of(2026, 12, 25, 0, 0), 18);
        jdbc.update("UPDATE PRD_PRICE_HIST SET EXTENDED_SALE_PRICE_HIST_ID = ?, REPLACED_RESTORE_PRICE_HIST_ID = ? WHERE PRICE_HIST_ID = ?", special, back, ext);

        batch.applyPrices();
        assertThat(hist(special)).containsEntry("APPLIED_AT", null);   // 결재 대기 행은 반영하지 않는다
        BatchRunRow r = batch.expireApprovals();
        assertThat(status(r)).isEqualTo("SUCCEEDED");
        assertThat(r.targetCnt).isEqualTo(1);
        Map<String, Object> q = jdbc.queryForMap("SELECT * FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_ID = ?", q1);
        assertThat(q).containsEntry("PRICE_CHANGE_APPROVAL_STATUS_CD", "EXPIRED").containsEntry("APPROVAL_DECIDED_AT", NOW).containsEntry("APPROVAL_DECIDED_BY_ADMIN_USER_ID", null);
        for (long id : List.of(special, back, ext))
            assertThat(hist(id)).containsEntry("PRICE_REVOCATION_REASON_CD", "APPROVAL_EXPIRED").containsEntry("REVOKED_BY_ADMIN_USER_ID", null);
        assertThat(jdbc.queryForMap("SELECT APPLY_END_CHANGE_STATUS_CD, PRICE_REVOCATION_REASON_CD FROM PRD_PRICE_APPLY_END_CHANGE WHERE PRICE_CHANGE_REQUEST_ID = ?", q1))
                .containsEntry("APPLY_END_CHANGE_STATUS_CD", "REVOKED").containsEntry("PRICE_REVOCATION_REASON_CD", "APPROVAL_EXPIRED");
        assertThat(jdbc.queryForObject("SELECT PRICE_CHANGE_APPROVAL_STATUS_CD FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_ID = ?", String.class, q2))
                .isEqualTo("PENDING");
        assertThat(summary(r)).contains("\"expired_requests\":1").contains("\"withdrawn_extension_restores\":1").contains("\"withdrawn_end_changes\":1")
                .contains("\"requestedByAdminUserId\":7").contains("\"priceChangeRequestId\":" + q1);
        assertThat(batch.expireApprovals().targetCnt).isZero();
    }

    // ---------------------------------------------------------------- 동시성 (IM-146 A)

    @Test
    @DisplayName("동시성 ①: 반영 배치와 결재 기한 경과 정리가 같은 스타일을 함께 처리해도 둘 다 끝나고 결과가 섞이지 않는다")
    void concurrentApplyAndExpiry() throws Exception {
        long q1 = request("PCR-TEST-0005", "PENDING");
        long pendingSpecial = markdown(q1, 5, 17400, LocalDateTime.of(2026, 12, 6, 11, 0), LocalDateTime.of(2026, 12, 20, 0, 0));
        long pendingBack = restoreRow(q1, 5, 29000, LocalDateTime.of(2026, 12, 20, 0, 0), 18);
        long req = request("PCR-TEST-0006", "NOT_REQUIRED");
        long special = markdown(req, 5, 26100, LocalDateTime.of(2026, 12, 6, 10, 0), LocalDateTime.of(2026, 12, 27, 0, 0));
        long back = restoreRow(req, 5, 29000, LocalDateTime.of(2026, 12, 27, 0, 0), 18);

        List<BatchRunRow> runs = both(batch::applyPrices, batch::expireApprovals);
        assertThat(runs).extracting(this::status).containsOnly("SUCCEEDED");
        assertThat(hist(special)).containsEntry("APPLIED_AT", NOW);
        assertThat(hist(back)).containsEntry("APPLIED_AT", null).containsEntry("REVOKED_AT", null);
        assertThat(hist(pendingSpecial)).containsEntry("PRICE_REVOCATION_REASON_CD", "APPROVAL_EXPIRED").containsEntry("APPLIED_AT", null);
        assertThat(hist(pendingBack)).containsEntry("PRICE_REVOCATION_REASON_CD", "APPROVAL_EXPIRED");
        assertThat(style(5)).containsEntry("CURRENT_SALE_PRICE_AMT", won(26100)).containsEntry("NEXT_SALE_PRICE_AMT", won(29000));
    }

    @Test
    @DisplayName("동시성 ②: 반영과 주문 생성이 같은 SKU에 함께 오면 주문은 옛 캐시(69,000원·가격 이력 14) 또는 새 캐시(62,100원·새 행) 하나로만 계산한다")
    void concurrentApplyAndOrder() throws Exception {
        long req = request("PCR-TEST-0007", "NOT_REQUIRED");
        long special = markdown(req, 3, 62100, LocalDateTime.of(2026, 12, 6, 11, 0), LocalDateTime.of(2026, 12, 27, 0, 0));
        restoreRow(req, 3, 69000, LocalDateTime.of(2026, 12, 27, 0, 0), 14);

        AtomicReference<String> orderNo = new AtomicReference<>();
        List<BatchRunRow> runs = both(batch::applyPrices, () -> { orderNo.set(order(6)); return null; });
        assertThat(runs).extracting(this::status).containsOnly("SUCCEEDED");
        Map<String, Object> it = jdbc.queryForMap("SELECT i.SALE_PRICE_AMT, i.PRICE_HIST_ID, i.UNIT_PRICE_AMT FROM ORD_ORDER_ITEM i JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID"
                + " WHERE o.ORDER_NO = ?", orderNo.get());
        long hid = l(it.get("PRICE_HIST_ID"));
        assertThat(hid).isIn(14L, special);
        assertThat((BigDecimal) it.get("SALE_PRICE_AMT")).isEqualByComparingTo(hid == 14 ? "69000" : "62100");
        assertThat((BigDecimal) it.get("UNIT_PRICE_AMT")).isEqualByComparingTo(hid == 14 ? "69000" : "62100");
        assertThat(hist(special)).containsEntry("APPLIED_AT", NOW);
    }

    /** 회원 1이 SKU를 1벌 주문. 금액이 그사이 바뀌면(409) 새 금액으로 다시 */
    private String order(long skuId) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        long amount = 1;
        for (int i = 0; i < 4; i++) {
            try {
                return orders.create(1, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1",
                        new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(skuId, 1)), amount, ad, "TERMS-2026-11")).orderNo();
            } catch (BusinessException e) {
                assertThat(e.code()).isEqualTo(ErrorCode.ORDER_AMOUNT_CHANGED);
                amount = ((Number) e.properties().get("paymentAmt")).longValue();
            }
        }
        throw new IllegalStateException("주문 금액이 계속 바뀜");
    }

    private List<BatchRunRow> both(Callable<BatchRunRow> a, Callable<?> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<BatchRunRow> fa = ex.submit(() -> { go.await(); return a.call(); });
            Future<?> fb = ex.submit(() -> { go.await(); return b.call(); });
            go.countDown();
            List<BatchRunRow> out = new ArrayList<>();
            out.add(fa.get(60, TimeUnit.SECONDS));
            Object rb = fb.get(60, TimeUnit.SECONDS);
            if (rb instanceof BatchRunRow br) out.add(br);
            return out;
        } finally {
            ex.shutdownNow();
        }
    }
}
