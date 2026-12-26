package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.service.DiscountLimitService;
import com.shop.product.service.DiscountLimitService.ChangeInput;
import com.shop.product.service.PriceBatchService;
import com.shop.product.service.PriceChangeService;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.Location;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 자료가 든 DB에 할인 한도 표를 얹는다 (STB-123). V41까지만 올린 DB에 테스트 데이터와 옛 규칙으로 만든 가격 요청을 넣고,
 * 나머지 V 파일을 올린 뒤 새 코드로 이어 간다. 새로 만든 DB의 시험만으로는 이미 있던 한도, 예약, 결재 대기가 어떻게 되는지 알 수 없다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@DirtiesContext
@Import({TestcontainersConfiguration.class, DiscountLimitUpgradeTest.Old.class})
class DiscountLimitUpgradeTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0), D8 = LocalDateTime.of(2026, 12, 8, 0, 0), D10 = LocalDateTime.of(2026, 12, 10, 0, 0), D11 = D10.plusDays(1);
    static final long A = 1, B = 3, C = 7, D = 9;
    /** 표마다 옛 칸으로 셈한 행 수와 검사 값. 얹기 전과 바로 뒤 */
    static final Map<String, String> BEFORE = new LinkedHashMap<>(), AFTER = new LinkedHashMap<>(), LATEST = new LinkedHashMap<>();   // LATEST: 모든 파일을 올린 바로 뒤. 가격 처리가 주문과 결제를 바꾸지 않는지 견준다
    static long pending, approved, approvedBack, running, normal, colorSale;

    @TestConfiguration(proxyBeanMethods = false)
    static class Old {
        @Bean
        @Primary
        DiscountLimitTest.MovableClock movableClock() {
            DiscountLimitTest.MovableClock c = new DiscountLimitTest.MovableClock();
            c.set(NOW);
            return c;
        }

        @Bean
        FlywayMigrationStrategy oldThenNew() {
            return f -> {
                Flyway.configure().configuration(f.getConfiguration())
                        .locations(Arrays.stream(f.getConfiguration().getLocations())
                                .map(l -> l.toString().contains("testdata") ? new Location("classpath:db/testdata_v41") : l)
                                .toArray(Location[]::new))
                        .target("41").load().migrate();   // V41에 맞는 당시 자료를 넣는다
                JdbcTemplate jdbc = new JdbcTemplate(f.getConfiguration().getDataSource());
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'PRD_DISCOUNT_LIMIT_CHANGE_REQUEST'", Integer.class)).isZero();
                oldRequests(jdbc);
                Location[] only = Arrays.stream(f.getConfiguration().getLocations()).filter(l -> !l.toString().contains("testdata")).toArray(Location[]::new);
                java.util.function.Consumer<String> upTo = v -> Flyway.configure().configuration(f.getConfiguration()).locations(only).target(v).load().migrate();
                upTo.accept("45?");   // V46이 한 일만 견주게, 그 앞과 뒤의 파일은 따로 올린다. "?"는 V45가 아직 없어도 그 앞까지 올린다는 뜻이다
                Map<String, List<String>> cols = new LinkedHashMap<>();
                jdbc.query("SELECT c.TABLE_NAME, c.COLUMN_NAME FROM information_schema.COLUMNS c JOIN information_schema.TABLES t ON t.TABLE_SCHEMA = c.TABLE_SCHEMA AND t.TABLE_NAME = c.TABLE_NAME AND t.TABLE_TYPE = 'BASE TABLE'"
                        + " WHERE c.TABLE_SCHEMA = DATABASE() AND LEFT(c.TABLE_NAME, 4) IN ('PRD_', 'ORD_', 'PAY_', 'INV_') ORDER BY c.TABLE_NAME, c.ORDINAL_POSITION",
                        rs -> { cols.computeIfAbsent(rs.getString(1), k -> new java.util.ArrayList<>()).add(rs.getString(2)); });
                cols.forEach((t, c) -> BEFORE.put(t, digest(jdbc, t, c)));
                upTo.accept("46");
                cols.forEach((t, c) -> AFTER.put(t, digest(jdbc, t, c)));
                upTo.accept("latest");
                for (String t : ORDERS) LATEST.put(t, digest(jdbc, t));
            };
        }
    }

    private static final List<String> ORDERS = List.of("ORD_ORDER", "ORD_ORDER_ITEM", "ORD_ORDER_ITEM_DETAIL", "PAY_PAYMENT");

    /** 지금 있는 모든 칸으로 셈한 값 */
    private static String digest(JdbcTemplate jdbc, String table) {
        return digest(jdbc, table, jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION", String.class, table));
    }

    private static String digest(JdbcTemplate jdbc, String table, List<String> cols) {
        String row = String.join(", ", cols.stream().map(c -> "IFNULL(HEX(CAST(`" + c + "` AS BINARY)), '-')").toList());
        return jdbc.queryForObject("SELECT CONCAT(COUNT(*), ':', COALESCE(SUM(CAST(CONV(LEFT(MD5(CONCAT_WS('#', " + row + ")), 12), 16, 10) AS UNSIGNED)), 0)) FROM " + table, String.class);
    }

    /** 옛 규칙이 만든 다섯 가지: 한도 30%를 넘는 결재 대기, 승인받은 예약, 진행 중, 한도 안의 예약, 한도 40%를 넘는 컬러 특가의 연장 대기 */
    private static void oldRequests(JdbcTemplate jdbc) {
        long p = request(jdbc, "PCR-OLD-1", "PENDING", 45);
        pending = sale(jdbc, p, 3, 37_950, D8, D10, null);
        sale(jdbc, p, 3, 69_000, D10, null, 14L);
        basis(jdbc, p, 3, "45.00", pending, 13);
        long a = request(jdbc, "PCR-OLD-2", "APPROVED", 40);
        approved = sale(jdbc, a, 4, 23_400, D8, D10, null);
        approvedBack = sale(jdbc, a, 4, 39_000, D10, null, 16L);
        basis(jdbc, a, 4, "40.00", approved, 15);
        long r = request(jdbc, "PCR-OLD-3", "APPROVED", 50);
        LocalDateTime d1 = LocalDateTime.of(2026, 12, 1, 0, 0);
        running = sale(jdbc, r, 5, 14_500, d1, D10, null);
        sale(jdbc, r, 5, 29_000, D10, null, 18L);
        basis(jdbc, r, 5, "50.00", running, 17);
        jdbc.update("UPDATE PRD_PRICE_HIST SET APPLIED_AT = ? WHERE PRICE_HIST_ID = ?", d1, running);
        jdbc.update("UPDATE PRD_PRICE_HIST SET ENDED_AT = ? WHERE PRICE_HIST_ID = 18", d1);
        jdbc.update("UPDATE PRD_STYLE SET CURRENT_SALE_PRICE_AMT = 14500, CURRENT_PRICE_HIST_ID = ? WHERE STYLE_ID = 5", running);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET CURRENT_SALE_PRICE_AMT = 14500, CURRENT_PRICE_HIST_ID = ? WHERE STYLE_ID = 5", running);
        long n = request(jdbc, "PCR-OLD-4", "NOT_REQUIRED", 25);
        normal = sale(jdbc, n, 1, 269_300, D8, D10, null);
        sale(jdbc, n, 1, 359_000, D10, null, 1L);
        // 네이비 특가 46.5%가 12-09에 끝나고, 12-11까지 늘려 달라는 요청이 결재를 기다린다. 가격 행이 아니라 종료 변경 표에 있다
        LocalDateTime d3 = LocalDateTime.of(2026, 12, 3, 0, 0), d9 = D8.plusDays(1);
        long c = request(jdbc, "PCR-OLD-5", "APPROVED", 47);
        colorSale = sale(jdbc, c, 2, 69_000, d3, d9, null);
        jdbc.update("UPDATE PRD_PRICE_HIST SET STYLE_COLOR_ID = 3, APPLIED_AT = ? WHERE PRICE_HIST_ID = ?", d3, colorSale);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET CURRENT_SALE_PRICE_AMT = 69000, CURRENT_PRICE_HIST_ID = ? WHERE STYLE_COLOR_ID = 3", colorSale);
        long e = request(jdbc, "PCR-OLD-6", "PENDING", 47);
        jdbc.update("INSERT INTO PRD_PRICE_APPLY_END_CHANGE (PRICE_CHANGE_REQUEST_ID, PRICE_HIST_ID, BEFORE_APPLY_END_AT, AFTER_APPLY_END_AT, APPLY_END_CHANGE_REASON_CD, DISCOUNT_BASIS_LIST_PRICE_HIST_ID, DISCOUNT_BASIS_AT,"
                + " EXTENDED_MAX_DISCOUNT_RT, APPLIED_DISCOUNT_LIMIT_RT, DISCOUNT_LIMIT_SOURCE_CD, OVER_LIMIT_YN, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, ?, ?, ?, 'STOCK_CLEARANCE', 6, ?, 47, 40, 'STYLE_OVERRIDE', 'Y', 'ADMIN', '7', ?)", e, colorSale, d9, D11, d9, NOW.minusDays(2));
    }

    private static long request(JdbcTemplate jdbc, String no, String approval, int rt) {
        boolean over = !"NOT_REQUIRED".equals(approval), done = "APPROVED".equals(approval);
        jdbc.update("INSERT INTO PRD_PRICE_CHANGE_REQUEST (PRICE_CHANGE_REQUEST_NO, PRICE_CHANGE_TITLE_NM, TARGET_STYLE_CNT, TARGET_PRICE_ROW_CNT, REQUESTED_BY_ADMIN_USER_ID, PRICE_CHANGE_REQUEST_STATUS_CD, REQUESTED_AT,"
                        + " MAX_REQUESTED_DISCOUNT_RT, OVER_LIMIT_STYLE_CNT, REQUEST_DEFAULT_DISCOUNT_LIMIT_RT, APPROVAL_REQUIRED_YN, PRICE_CHANGE_APPROVAL_STATUS_CD, APPROVAL_DECIDED_BY_ADMIN_USER_ID, APPROVAL_DECIDED_AT,"
                        + " CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, '옛 규칙의 요청', 1, 2, 7, 'REQUESTED', ?, ?, ?, 40, ?, ?, ?, ?, 'ADMIN', '7', ?)",
                no, NOW.minusDays(8), rt, over ? 1 : 0, over ? "Y" : "N", approval, done ? D : null, done ? NOW.minusDays(7) : null, NOW.minusDays(8));
        return jdbc.queryForObject("SELECT MAX(PRICE_CHANGE_REQUEST_ID) FROM PRD_PRICE_CHANGE_REQUEST", Long.class);
    }

    private static long sale(JdbcTemplate jdbc, long req, long style, long amt, LocalDateTime start, LocalDateTime end, Long restoreOf) {
        jdbc.update("INSERT INTO PRD_PRICE_HIST (PRICE_CHANGE_REQUEST_ID, STYLE_ID, PRICE_ROW_TYPE_CD, SALE_PRICE_AMT, APPLY_START_AT, APPLY_END_AT, PRICE_CHANGE_REASON_CD, MARKDOWN_ROUND_SN, PREVIOUS_PRICE_HIST_ID,"
                        + " CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, ?, 'SALE_PRICE', ?, ?, ?, ?, ?, ?, 'ADMIN', '7', ?)",
                req, style, amt, start, end, restoreOf == null ? "MARKDOWN" : "RESTORE", restoreOf == null ? 1 : 0, restoreOf, NOW.minusDays(8));
        return jdbc.queryForObject("SELECT MAX(PRICE_HIST_ID) FROM PRD_PRICE_HIST", Long.class);
    }

    /** 옛 결재 근거에는 "기준 한도"가 없다 */
    private static void basis(JdbcTemplate jdbc, long req, long style, String rt, long sale, long list) {
        jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET APPROVAL_BASIS_JSON = ? WHERE PRICE_CHANGE_REQUEST_ID = ?", "[{\"스타일 ID\": " + style + ", \"최대 할인율\": " + rt + ", \"판매가 행 ID\": " + sale
                + ", \"근거 정가 행 ID\": " + list + ", \"적용 한도\": 30, \"한도 출처\": \"STYLE_OVERRIDE\", \"한도 초과\": \"Y\"}]", req);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired DiscountLimitTest.MovableClock clock;
    @Autowired PriceChangeService prices;
    @Autowired PriceBatchService batch;
    @Autowired DiscountLimitService limits;

    @Test
    @DisplayName("얹기만 해서는 상품, 가격, 주문, 결제, 재고의 어느 행도 바뀌지 않고, 이미 정한 한도는 그대로 한도이자 기준이 된다. 그 뒤 옛 결재 대기는 한도를 먼저 올려야 하고, 승인받은 예약은 적용하는 때에 막히고, 진행 중은 끝까지 가고, 한도 안의 예약은 그대로 나간다")
    void upgrade() {
        assertThat(BEFORE).hasSizeGreaterThan(30);
        assertThat(BEFORE.get("ORD_ORDER_ITEM")).doesNotStartWith("0:");
        assertThat(AFTER).isEqualTo(BEFORE);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE WHERE DISCOUNT_LIMIT_APPLY_END_AT IS NOT NULL", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_DISCOUNT_LIMIT_CHANGE_REQUEST", Integer.class)).isZero();
        assertThat(jdbc.queryForMap("SELECT ATTR1_VAL, ADMIN_VALUE_EDIT_YN FROM SYS_CODE WHERE CODE_GROUP_CD = 'PRODUCT_POLICY' AND CODE_CD = 'MAX_DISCOUNT_RATE_DEFAULT'"))
                .containsEntry("ATTR1_VAL", "40").containsEntry("ADMIN_VALUE_EDIT_YN", "N");
        for (long s : new long[]{1, 3, 4, 5}) assertThat(limits.state(s).effectiveRt() + "/" + limits.state(s).basisRt() + "/" + limits.state(s).ended()).isEqualTo("30/30/false");
        assertThat(limits.state(2).effectiveRt() + "/" + limits.state(2).basisRt()).isEqualTo("40/40");

        // 결재 대기: 한도를 넘어 승인할 수 없다. 한도를 올린 두 사람도 승인할 수 없다
        refused(() -> prices.approve(D, "PCR-OLD-1", null), D, ErrorCode.PRICE_DISCOUNT_LIMIT_EXCEEDED);
        var c = as(A, () -> limits.change(A, true, 3, new ChangeInput(50, null, "SEASON_OFF", "옛 요청을 살리려고", 30, null)));
        as(B, () -> limits.approve(B, c.id(), null));
        for (long by : new long[]{A, B}) refused(() -> prices.approve(by, "PCR-OLD-1", null), by, ErrorCode.PRICE_LIMIT_PARTY_APPROVAL);
        as(D, () -> prices.approve(D, "PCR-OLD-1", null));
        // 연장 대기도 같다: 한도를 올리기 전에는 끝나는 때가 그대로다
        refused(() -> prices.approve(D, "PCR-OLD-6", null), D, ErrorCode.PRICE_DISCOUNT_LIMIT_EXCEEDED);
        assertThat(jdbc.queryForObject("SELECT APPLY_END_AT FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID = ?", LocalDateTime.class, colorSale)).isEqualTo(D8.plusDays(1));
        var c2 = as(A, () -> limits.change(A, true, 2, new ChangeInput(50, null, "SEASON_OFF", "옛 연장 요청을 살리려고", 40, null)));
        as(B, () -> limits.approve(B, c2.id(), null));
        for (long by : new long[]{A, B}) refused(() -> prices.approve(by, "PCR-OLD-6", null), by, ErrorCode.PRICE_LIMIT_PARTY_APPROVAL);
        assertThat(as(D, () -> prices.approve(D, "PCR-OLD-6", null)).endChanges()).extracting(x -> x.statusCd()).containsExactly("APPLIED");
        assertThat(jdbc.queryForObject("SELECT APPLY_END_AT FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID = ?", LocalDateTime.class, colorSale)).isEqualTo(D11);
        // 줄여서 보면 옛 예약과 진행 중이 영향에 나온다
        assertThat(limits.preview(4, new ChangeInput(20, null, "OTHER", "x", 30, null)).items()).extracting(i -> i.priceHistId()).containsExactly(approved);
        assertThat(limits.preview(5, new ChangeInput(20, null, "OTHER", "x", 30, null)).items()).extracting(i -> i.priceHistId()).containsExactly(running);

        clock.set(D8.plusMinutes(1));
        batch.applyPrices();
        assertThat(price(3)).isEqualTo(37_950);
        assertThat(price(4)).as("승인받았어도 한도 30%를 넘는 40%").isEqualTo(39_000);
        assertThat(hist(approved)).containsEntry("APPLIED_AT", null).containsEntry("PRICE_REVOCATION_REASON_CD", "DISCOUNT_BASIS_AUTO_REVOKED");
        assertThat((String) hist(approved).get("PRICE_REVOCATION_REASON_CN")).contains("30%").contains("다시 요청");
        assertThat(hist(approvedBack).get("REVOKED_AT")).as("짝이 되는 복귀 예약도 함께").isNotNull();
        assertThat(price(5)).as("진행 중 50%").isEqualTo(14_500);
        assertThat(price(1)).isEqualTo(269_300);
        assertThat(hist(normal).get("APPLIED_AT")).isNotNull();

        clock.set(D10.plusMinutes(1));
        batch.applyPrices();
        assertThat(List.of(price(1), price(2), price(3), price(4), price(5))).as("모두 원래 가격").containsExactly(359_000L, 129_000L, 69_000L, 39_000L, 29_000L);
        assertThat(color3()).as("늘린 네이비 특가는 아직").isEqualTo(69_000);
        clock.set(D11.plusMinutes(1));
        batch.applyPrices();
        assertThat(color3()).isEqualTo(129_000);
        for (String t : ORDERS) assertThat(digest(jdbc, t)).as(t).isEqualTo(LATEST.get(t));
    }

    private long price(long style) { return jdbc.queryForObject("SELECT CURRENT_SALE_PRICE_AMT FROM PRD_STYLE WHERE STYLE_ID = ?", BigDecimal.class, style).longValue(); }

    private long color3() { return jdbc.queryForObject("SELECT CURRENT_SALE_PRICE_AMT FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = 3", BigDecimal.class).longValue(); }

    private Map<String, Object> hist(long id) { return jdbc.queryForMap("SELECT * FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID = ?", id); }

    private static <T> T as(long admin, Supplier<T> work) { return ActorContext.callAs(Actor.admin(admin), work); }

    private static void refused(Supplier<?> work, long by, ErrorCode code) {
        try {
            as(by, work);
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return;
        }
        throw new AssertionError("거절되지 않음: " + code);
    }
}
