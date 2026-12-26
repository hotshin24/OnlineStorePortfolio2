package com.shop.dashboard;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.stat.api.AdminSeasonStatController;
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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 시즌 목표와 실적(GET /api/admin/stats/seasons)을 주문 상품과 취소에서 손으로 센 값과 대조한다. 조회를 만든 18번이 아니라 14번이 쓴 독립 확인이고,
 * 기대값은 18번이 알려 준 칸의 뜻(실적 = 할인 전 주문 금액 - 취소 - 반품, 시즌 날짜로 자르지 않음, 집계가 한 줄도 없으면 null)과 판매 집계의 결정(PC-335~337 A, PC-363 A, 구현 IM-983 A)에서만 정했다. 시즌 조회의 SQL은 보지 않았다.
 * 고객 반품은 환불이 끝난 날의 반품으로, 못 받은 상품의 환불은 환불이 끝난 날의 취소로 센다(상품 정책명세 판매 집계 조). 금액은 돌려준 돈이 아니라 수량 x 판매가다.
 * 자료의 모양(환불 요청 키, 재고 원장 키)은 V42의 집계 프로시저를 보고 맞췄다.
 * 코트(1번 스타일)는 26FW, 니트(2번 스타일)는 이 시험 동안만 26SS에 둔다. 시계는 다른 주문이 없는 2026-10-28 낮 12시.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, SeasonNumbersTest.Clocks.class})
class SeasonNumbersTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDate DAY = LocalDate.of(2026, 10, 28), FIRST = DAY.minusDays(190);
    static final String BY = "ssn-test";
    static final long SUPER = 1, COAT = 1, KNIT = 2;   // 최고 관리자, 시험 자료의 주문 상품: 코트 359,000원(재고 1), 니트 109,000원(재고 4)

    static class NoonClock extends Clock {
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return DAY.atTime(12, 0).atZone(KST).toInstant(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary NoonClock seasonNumbersClock() { return new NoonClock(); }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired AdminSeasonStatController seasons;

    List<Map<String, Object>> savedStats;
    long maxRun;
    int seq;

    @BeforeEach
    void setUp() {
        seq = 0;
        maxRun = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDERED_AT >= ? AND ORDERED_AT < ?", Integer.class, FIRST, DAY.plusDays(1))).as("이 기간에는 다른 주문이 없어야 한다").isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT_EVENT WHERE CREATED_AT >= ? AND CREATED_AT < ?", Integer.class, FIRST, DAY.plusDays(1))).as("다른 취소도 없어야 한다").isZero();
        savedStats = jdbc.queryForList("SELECT * FROM PRD_SKU_SALES_DAILY_STAT");   // 시험 자료의 11월 집계 두 줄
        jdbc.update("DELETE FROM PRD_SKU_SALES_DAILY_STAT");
        jdbc.update("UPDATE PRD_STYLE SET SEASON_ID = 2 WHERE STYLE_ID = 2");
    }

    @AfterEach
    void clean() {
        jdbc.update("UPDATE PRD_STYLE SET SEASON_ID = 1 WHERE STYLE_ID = 2");
        for (String t : List.of("PAY_REFUND_REQUEST", "INV_STOCK_LEDGER", "DLV_SHIPMENT_REQUEST_ITEM", "DLV_SHIPMENT_REQUEST")) jdbc.update("DELETE FROM " + t + " WHERE CREATED_BY = ?", BY);
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT_EVENT WHERE CREATED_BY = ?", BY);
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE CREATED_BY = ?", BY);
        String mine = " WHERE ORDER_ID IN (SELECT ORDER_ID FROM ORD_ORDER WHERE CREATED_BY = '" + BY + "')";
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM" + mine + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM" + mine);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL" + mine);
        jdbc.update("DELETE FROM ORD_ORDER WHERE CREATED_BY = ?", BY);
        jdbc.update("DELETE FROM PRD_SKU_SALES_DAILY_STAT");
        for (Map<String, Object> r : savedStats)
            jdbc.update("INSERT INTO PRD_SKU_SALES_DAILY_STAT (" + String.join(", ", r.keySet()) + ") VALUES (" + String.join(", ", java.util.Collections.nCopies(r.size(), "?")) + ")", r.values().toArray());
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
    }

    // ---------------------------------------------------------------- 도우미

    /** 주문 금액. 기본은 할인도 배송비도 없는 상품 값 그대로 */
    private record Money(long product, long coupon, long promotion, long grade, long employee, long point, long deposit, long delivery, long remote, long deliveryDiscount) {
        static Money of(long product) { return new Money(product, 0, 0, 0, 0, 0, 0, 0, 0, 0); }
        long pg() { return product - coupon - promotion - grade - employee - point - deposit + delivery + remote - deliveryDiscount; }
    }

    private long order(String status, LocalDateTime orderedAt, LocalDateTime paidAt, String channel, Money m, boolean testAccount) {
        int i = ++seq;
        String no = "20261028-SSN" + (char) ('A' + i / 8) + "A" + (char) ('2' + i % 8);
        jdbc.update("INSERT INTO ORD_ORDER (ORDER_NO, ORDER_REQUEST_KEY_VAL, ORDER_REQUEST_CONTENT_HASH, ORDER_STATUS_CD, ORDERED_AT, PAYMENT_DUE_AT, PAYMENT_COMPLETED_AT, PAYMENT_EXPIRED_AT, MEMBER_ID,"
                        + " SALES_CHANNEL_CD, ORDER_ENTRY_PATH_CD, PAYMENT_AMT, PRODUCT_TOTAL_AMT, COUPON_DISCOUNT_AMT, PROMOTION_DISCOUNT_AMT, GRADE_DISCOUNT_AMT, EMPLOYEE_DISCOUNT_AMT, POINT_USED_AMT, DEPOSIT_USED_AMT,"
                        + " BASE_DELIVERY_FEE_AMT, REMOTE_AREA_DELIVERY_FEE_AMT, DELIVERY_FEE_DISCOUNT_AMT, DELIVERY_FEE_DISCOUNT_REASON_CD, PG_TAXABLE_AMT, PG_VAT_AMT, REPRESENTATIVE_PRODUCT_NM, ORDER_ITEM_CNT, CREATED_BY_TYPE_CD, CREATED_BY)"
                        + " VALUES (?, ?, UNHEX(SHA2(?, 256)), ?, ?, ?, ?, ?, 1, ?, 'CART', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, '시즌 시험', 1, 'SYSTEM', ?)",
                no, BY + "-" + i, no, status, orderedAt, orderedAt.plusMinutes(30), paidAt, "PAYMENT_EXPIRED".equals(status) ? orderedAt.plusMinutes(31) : null,
                channel, m.pg(), m.product, m.coupon, m.promotion, m.grade, m.employee, m.point, m.deposit, m.delivery, m.remote, m.deliveryDiscount, m.deliveryDiscount > 0 ? "PROMOTION" : null, m.pg(), m.pg() / 11, BY);
        long id = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, no);
        jdbc.update("INSERT INTO ORD_MEMBER_ORDER_DETAIL (ORDER_ID, ORDER_GRADE_ID, ORDER_GRADE_CD, ORDER_MEMBER_TYPE_CD, ORDER_GRADE_DISCOUNT_RT, ORDER_GRADE_POINT_EARN_RT, GRADE_DISCOUNT_RESULT_CD, GRADE_DISCOUNT_BASE_AMT,"
                + " GRADE_POINT_EARN_RESULT_CD, GRADE_POINT_EARN_BASE_AMT, ORDER_TEST_ACCOUNT_YN, CREATED_BY_TYPE_CD, CREATED_BY) SELECT ?, GRADE_ID, GRADE_CD, 'GENERAL', 0, 0, 'NO_GRADE_BENEFIT', 0, 'NO_GRADE_BENEFIT', 0, ?, 'SYSTEM', ?"
                + " FROM MBR_GRADE WHERE GRADE_CD = 'WELCOME' ORDER BY GRADE_ID LIMIT 1", id, testAccount ? "Y" : "N", BY);
        return id;
    }

    /** 주문 상품 한 줄. 상품과 값은 시험 자료의 주문 상품에서 가져온다 */
    private void item(long orderId, int sn, long sourceItemId, int qty) {
        jdbc.update("INSERT INTO ORD_ORDER_ITEM (ORDER_ID, ORDER_ITEM_SN, ORDER_ITEM_NO, SKU_ID, STYLE_ID, ORDER_QTY, PRODUCT_AMT, ITEM_PAYMENT_AMT, LIST_PRICE_AMT, SALE_PRICE_AMT, SKU_EXTRA_PRICE_AMT, PRICE_HIST_ID, UNIT_PRICE_AMT,"
                + " STYLE_NO, STYLE_NM, BRAND_NM, COLOR_CD, COLOR_DISPLAY_NM, SIZE_CD, SIZE_NM, SKU_NO, TAXATION_TYPE_CD, STYLE_DISPLAY_CONTENT_HIST_ID, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT o.ORDER_ID, ?, CONCAT(o.ORDER_NO, '-0', ?), i.SKU_ID, i.STYLE_ID, ?, i.UNIT_PRICE_AMT * ?, i.UNIT_PRICE_AMT * ?, i.LIST_PRICE_AMT, i.SALE_PRICE_AMT, i.SKU_EXTRA_PRICE_AMT, i.PRICE_HIST_ID, i.UNIT_PRICE_AMT,"
                + " i.STYLE_NO, i.STYLE_NM, i.BRAND_NM, i.COLOR_CD, i.COLOR_DISPLAY_NM, i.SIZE_CD, i.SIZE_NM, i.SKU_NO, i.TAXATION_TYPE_CD, i.STYLE_DISPLAY_CONTENT_HIST_ID, 'SYSTEM', ?"
                + " FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = ? WHERE o.ORDER_ID = ?", sn, sn, qty, qty, qty, BY, sourceItemId, orderId);
        jdbc.update("INSERT INTO ORD_ORDER_ITEM_DETAIL (ORDER_ITEM_ID, ORDER_ITEM_STATUS_CD, ORDER_QTY, CREATED_BY_TYPE_CD, CREATED_BY) SELECT ORDER_ITEM_ID, 'PAID', ORDER_QTY, 'SYSTEM', ? FROM ORD_ORDER_ITEM WHERE ORDER_ID = ? AND ORDER_ITEM_SN = ?", BY, orderId, sn);
    }

    /** 상품 한 가지를 산 결제 끝난 주문. 쿠폰은 실적에서 빼지 않는다 */
    private long sold(LocalDateTime paidAt, long source, int qty, long coupon, boolean test) {
        long unit = source == COAT ? 359_000 : 109_000;
        long id = order("PAID", paidAt.minusMinutes(5), paidAt, "PC", new Money(unit * qty, coupon, 0, 0, 0, 0, 0, 0, 0, 0), test);
        item(id, 1, source, qty);
        return id;
    }

    private long sold(LocalDateTime paidAt, long source, int qty) { return sold(paidAt, source, qty, 0, false); }

    /** 주문 취소: 잡아 둔 재고를 qty개 푼다. 산 수량보다 적으면 일부 취소 */
    private void cancel(long orderId, long source, int bought, int qty, LocalDateTime at) {
        long stock = source == COAT ? 1 : 4, item = jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, orderId);
        boolean all = bought == qty;
        jdbc.update("INSERT INTO INV_STOCK_COMMITMENT (STOCK_ID, ORDER_ITEM_ID, STOCK_COMMITMENT_STATUS_CD, COMMITTED_QTY, SAFETY_STOCK_USED_QTY, SHIPPED_QTY, RELEASED_QTY, RELEASE_REASON_CD, COMMITTED_AT, FIRST_ALLOCATED_AT, LAST_ALLOCATED_AT,"
                + " LAST_RELEASED_AT, CLOSED_AT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, ?, ?, ?, 0, 0, ?, 'ORDER_CANCELED', ?, ?, ?, ?, ?, 'SYSTEM', ?, ?)",
                stock, item, all ? "CLOSED" : "ALLOCATED", bought, qty, at.minusHours(2), at.minusHours(1), at.minusHours(1), at, all ? at : null, BY, at.minusHours(2));
        long c = jdbc.queryForObject("SELECT STOCK_COMMITMENT_ID FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = ? AND CREATED_BY = ?", Long.class, item, BY);
        jdbc.update("INSERT INTO INV_STOCK_COMMITMENT_EVENT (STOCK_COMMITMENT_ID, STOCK_COMMITMENT_EVENT_TYPE_CD, EVENT_KEY_VAL, BEFORE_STATUS_CD, AFTER_STATUS_CD, EVENT_QTY, BEFORE_REMAINING_COMMITTED_QTY, AFTER_REMAINING_COMMITTED_QTY,"
                + " RELEASE_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, 'RELEASE', ?, 'ALLOCATED', ?, ?, ?, ?, 'ORDER_CANCELED', 'SYSTEM', ?, ?)",
                c, "DLV_REQ:" + BY + ":" + (++seq), all ? "CLOSED" : "ALLOCATED", qty, bought, bought - qty, BY, at);
    }

    private long itemOf(long orderId) { return jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, orderId); }

    /** 환불 요청. done이 null이면 아직 처리 중. 결제 행을 만들지 않으려고 예치금으로 돌려준 모양으로 넣는다(집계는 수단을 가리지 않는다) */
    private void refund(long orderId, String key, String reason, Long requestItem, long amt, LocalDateTime requested, LocalDateTime done) {
        jdbc.update("INSERT INTO PAY_REFUND_REQUEST (ORDER_ID, REFUND_REQUEST_KEY_VAL, PAYMENT_REFUND_REASON_CD, SOURCE_SHIPMENT_REQUEST_ITEM_ID, OUT_OF_STOCK_PROCESS_KEY_VAL, REFUND_TOTAL_AMT, DEPOSIT_RESTORE_AMT,"
                        + " DEPOSIT_RESTORE_COMPLETED_AMT, REFUND_REQUEST_STATUS_CD, REFUND_REQUEST_STATUS_CHANGED_AT, REQUESTED_AT, COMPLETED_AT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SYSTEM', ?, ?)",
                orderId, key, reason, requestItem, requestItem == null ? null : key, amt, amt, done == null ? 0 : amt, done == null ? "PROCESSING" : "COMPLETED", done == null ? requested : done, requested, done, BY, requested);
    }

    /** 고객 반품: 창고가 받은 수량(정상 + 불량)과 그 환불. 돌려준 돈 amt는 할인이나 배송비 때문에 판매가 합계와 다를 수 있다 */
    private void giveBack(long orderId, long source, int sn, int normal, int defective, long amt, LocalDateTime received, LocalDateTime refunded) {
        long stock = source == COAT ? 1 : 4, item = itemOf(orderId);
        jdbc.update("INSERT INTO INV_STOCK_LEDGER (STOCK_ID, STOCK_LEDGER_REASON_CD, LEDGER_KEY_VAL, BUSINESS_DT, NORMAL_DELTA_QTY, DEFECTIVE_DELTA_QTY, SHIPMENT_ID, REASON_NOTE_CN, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                        + " VALUES (?, 'CONSUMER_WITHDRAWAL_RETURN', ?, ?, ?, ?, 4, '시즌 시험의 반품', 'ADMIN', ?, ?)",
                stock, "WITHDRAW_RETURN:" + item + ":" + sn + ":" + stock, received.toLocalDate(), normal, defective, BY, received);
        refund(orderId, "WITHDRAW:" + item + ":" + sn, "CUSTOMER_WITHDRAWAL_REFUND", null, amt, received, refunded);
    }

    /** 모두 출고된 출고 요청 한 줄. 못 받은 상품의 환불이 이 줄을 가리킨다 */
    private long shipped(long orderId, int qty, LocalDateTime at) {
        jdbc.update("INSERT INTO DLV_SHIPMENT_REQUEST (SHIPMENT_REQUEST_REASON_CD, SHIPMENT_REQUEST_KEY_VAL, ORDER_ID, SHIPMENT_REQUEST_STATUS_CD, REQUESTED_AT, STATUS_CHANGED_AT, WAREHOUSE_RELEASED_AT, REQUEST_COMPLETED_AT,"
                + " LEGAL_SHIP_DUE_BASE_DT, LEGAL_SHIP_DUE_DT, DELIVERY_SERVICE_TYPE_CD, WAREHOUSE_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES ('ORDER', ?, ?, 'SHIPPED', ?, ?, ?, ?, ?, ?, 'STANDARD', 1, 'SYSTEM', ?, ?)",
                BY + ":" + orderId, orderId, at, at, at, at, at.toLocalDate(), at.toLocalDate().plusDays(3), BY, at);
        jdbc.update("INSERT INTO DLV_SHIPMENT_REQUEST_ITEM (SHIPMENT_REQUEST_ID, SHIPMENT_REQUEST_REASON_CD, ORDER_ITEM_ID, SKU_ID, REQUEST_QTY, PACKED_TOTAL_QTY, SHIPPED_QTY, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " SELECT r.SHIPMENT_REQUEST_ID, 'ORDER', i.ORDER_ITEM_ID, i.SKU_ID, ?, ?, ?, 'SYSTEM', ?, ? FROM DLV_SHIPMENT_REQUEST r JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = r.ORDER_ID WHERE r.ORDER_ID = ?", qty, qty, qty, BY, at, orderId);
        return jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE ORDER_ITEM_ID = ?", Long.class, itemOf(orderId));
    }

    /** 못 받은 상품의 환불. 키의 끝은 그 줄에서 지금까지 환불한 수량이다 */
    private void missing(long orderId, long requestItem, int total, long amt, LocalDateTime done) {
        refund(orderId, "MISSING_REFUND:900001:" + requestItem + ":" + total, "OUT_OF_STOCK_REFUND", requestItem, amt, done.minusMinutes(5), done);
    }

    /** 매일 밤의 상품 판매 집계를 그 날짜를 기준으로 돌린다. 앞 7일까지 다시 센다 */
    private void night(LocalDate... bases) {
        for (LocalDate base : bases) {
            jdbc.update("CALL PRD_SALES_AGGREGATE_RUN('SCHEDULED', NULL, ?, NULL)", base);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'PRD_SALES_AGGREGATE' AND r.BASE_DT = ? AND r.BATCH_RUN_STATUS_CD = 'SUCCEEDED'",
                    Integer.class, base)).as("판매 집계 " + base).isEqualTo(1);
        }
    }

    private Map<String, Object> read(long admin, int limit) { return seasons.seasons(new AdminPrincipal(admin, 1, "ssn", AdminPrincipal.Stage.ACTIVE), limit); }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Map<String, Object> r) { return (List<Map<String, Object>>) r.get("seasons"); }

    private static Map<String, Object> season(Map<String, Object> r, String cd) { return rows(r).stream().filter(s -> cd.equals(s.get("seasonCd"))).findFirst().orElseThrow(() -> new AssertionError(cd + " 시즌이 없음")); }

    /** 네 금액을 한 번에. 뺄셈이 맞는지도 함께 본다 */
    private static void amounts(Map<String, Object> s, long order, long canceled) { amounts(s, order, canceled, 0); }

    private static void amounts(Map<String, Object> s, long order, long canceled, long returned) {
        assertThat(List.of(won(s, "orderAmt"), won(s, "canceledAmt"), won(s, "returnedAmt"), won(s, "actualAmt"))).as("주문, 취소, 반품, 실적: " + s.get("seasonCd")).containsExactly(order, canceled, returned, order - canceled - returned);
    }

    private static void nothing(Map<String, Object> s) {
        for (String k : List.of("orderAmt", "canceledAmt", "returnedAmt", "actualAmt", "firstSalesDt", "lastSalesDt", "returnsMissingToDt")) assertThat(s.get(k)).as(s.get("seasonCd") + " " + k).isNull();
    }

    private static long won(Map<String, Object> s, String k) { assertThat(s.get(k)).as(k + "의 값이 있어야 한다").isNotNull(); return new BigDecimal(s.get(k).toString()).longValueExact(); }

    private static String day(Map<String, Object> s, String k) { return String.valueOf(s.get(k)); }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("시즌마다 그 시즌 상품만 더한다. 할인 전 금액이고, 끝난 시즌의 상품이 뒤늦게 팔린 것도 그 시즌의 실적이다")
    void eachSeasonBeforeDiscount() {
        sold(DAY.minusDays(6).atTime(10, 0), COAT, 2, 100_000, false);   // 359,000 x 2 = 718,000. 쿠폰 100,000은 빼지 않는다
        sold(DAY.minusDays(5).atTime(10, 0), KNIT, 3);                    // 109,000 x 3 = 327,000. 26SS는 7월 31일에 끝났다
        night(DAY.minusDays(1));
        Map<String, Object> r = read(SUPER, 12);
        amounts(season(r, "26FW"), 718_000, 0);
        amounts(season(r, "26SS"), 327_000, 0);
        assertThat(day(season(r, "26FW"), "firstSalesDt")).isEqualTo("2026-10-22");
        assertThat(day(season(r, "26SS"), "lastSalesDt")).isEqualTo("2026-10-23");
    }

    @Test
    @DisplayName("한 주문에 두 시즌의 상품이 있으면 줄마다 자기 시즌으로 나눈다")
    void oneOrderTwoSeasons() {
        LocalDateTime t = DAY.minusDays(3).atTime(9, 0);
        long id = order("PAID", t.minusMinutes(5), t, "APP", Money.of(359_000 + 218_000), false);
        item(id, 1, COAT, 1);
        item(id, 2, KNIT, 2);
        night(DAY.minusDays(1));
        Map<String, Object> r = read(SUPER, 12);
        amounts(season(r, "26FW"), 359_000, 0);
        amounts(season(r, "26SS"), 218_000, 0);
    }

    @Test
    @DisplayName("취소는 취소한 수량만큼 빠진다. 모두 취소하면 실적은 0원이고, 자료가 없는 것(null)과 다르다")
    void canceled() {
        cancel(sold(DAY.minusDays(6).atTime(10, 0), COAT, 3), COAT, 3, 1, DAY.minusDays(2).atTime(15, 0));   // 1,077,000 - 359,000
        cancel(sold(DAY.minusDays(6).atTime(11, 0), KNIT, 2), KNIT, 2, 2, DAY.minusDays(4).atTime(15, 0));   // 218,000 - 218,000 = 0
        night(DAY.minusDays(1));
        Map<String, Object> r = read(SUPER, 12);
        amounts(season(r, "26FW"), 1_077_000, 359_000);
        amounts(season(r, "26SS"), 218_000, 218_000);
        assertThat(won(season(r, "26SS"), "actualAmt")).isZero();
    }

    @Test
    @DisplayName("오늘 판 것과, 밤 집계가 아직 안 된 어제 판 것을 바로 센다. 집계가 돌고 난 뒤에도 두 번 더하지 않는다")
    void todayAndYesterdayOnce() {
        sold(DAY.minusDays(2).atTime(10, 0), COAT, 1);
        night(DAY.minusDays(2));
        sold(DAY.minusDays(1).atTime(23, 59), COAT, 1);
        sold(DAY.atTime(0, 0), COAT, 1);
        cancel(sold(DAY.atTime(9, 0), COAT, 2), COAT, 2, 1, DAY.atTime(11, 0));
        amounts(season(read(SUPER, 12), "26FW"), 5 * 359_000, 359_000);   // 1 + 1 + 1 + 2벌, 하나 취소
        night(DAY.minusDays(1));
        Map<String, Object> s = season(read(SUPER, 12), "26FW");
        amounts(s, 5 * 359_000, 359_000);
        assertThat(day(s, "lastSalesDt")).isEqualTo("2026-10-28");
    }

    @Test
    @DisplayName("지금(낮 12시)보다 뒤의 주문과 취소는 세지 않는다")
    void notTheFuture() {
        long id = sold(DAY.atTime(10, 0), COAT, 2);
        cancel(id, COAT, 2, 1, DAY.atTime(13, 0));
        sold(DAY.atTime(12, 1), COAT, 1);
        night(DAY.minusDays(1));
        amounts(season(read(SUPER, 12), "26FW"), 718_000, 0);
    }

    @Test
    @DisplayName("오래전에 판 것도 지금까지의 합에 들고, 결제하지 않은 주문과 테스트 계정의 주문은 들지 않는다")
    void allTimeWithoutUnpaidOrTest() {
        sold(DAY.minusDays(120).atTime(10, 0), COAT, 1);
        night(DAY.minusDays(120), DAY.minusDays(1));
        sold(DAY.minusDays(1).atTime(10, 0), COAT, 4, 0, true);                                                     // 테스트 계정
        item(order("PAYMENT_EXPIRED", DAY.minusDays(1).atTime(10, 0), null, "PC", Money.of(359_000), false), 1, COAT, 1);   // 결제 만료
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        night(DAY.minusDays(1));
        Map<String, Object> r = read(SUPER, 12), s = season(r, "26FW");
        amounts(s, 359_000, 0);
        assertThat(day(s, "firstSalesDt")).isEqualTo("2026-06-30");
    }

    @Test
    @DisplayName("판매 자료가 한 줄도 없는 시즌은 0원이 아니라 값이 없음(null)이다")
    void nothingSold() {
        sold(DAY.minusDays(3).atTime(10, 0), COAT, 1);
        night(DAY.minusDays(1));
        Map<String, Object> r = read(SUPER, 12);
        nothing(season(r, "27SS"));
        nothing(season(r, "26SS"));
        amounts(season(r, "26FW"), 359_000, 0);
    }

    @Test
    @DisplayName("고객 반품은 환불이 끝난 것만 반품으로 뺀다. 불량으로 받은 것도 세고, 금액은 돌려준 돈이 아니라 판매가다")
    void returned() {
        long coat = sold(DAY.minusDays(7).atTime(10, 0), COAT, 3, 100_000, false), knit = sold(DAY.minusDays(7).atTime(11, 0), KNIT, 2);
        giveBack(coat, COAT, 1, 1, 1, 600_000, DAY.minusDays(3).atTime(14, 0), DAY.minusDays(2).atTime(9, 0));   // 2벌: 359,000 x 2 = 718,000
        giveBack(knit, KNIT, 1, 1, 0, 109_000, DAY.minusDays(2).atTime(14, 0), null);                             // 환불이 끝나지 않음
        night(DAY.minusDays(1));
        Map<String, Object> r = read(SUPER, 12);
        amounts(season(r, "26FW"), 1_077_000, 0, 718_000);
        amounts(season(r, "26SS"), 218_000, 0, 0);
        assertThat(season(r, "26FW").get("returnsMissingToDt")).as("반품이 빠진 날이 없다").isNull();
    }

    @Test
    @DisplayName("못 받은 상품의 환불은 반품이 아니라 취소다. 나눠 환불하면 그때마다 늘어난 수량만 센다")
    void missingItemRefundIsCancel() {
        long knit = sold(DAY.minusDays(7).atTime(10, 0), KNIT, 4), line = shipped(knit, 4, DAY.minusDays(6).atTime(15, 0));
        missing(knit, line, 1, 109_000, DAY.minusDays(4).atTime(10, 0));
        missing(knit, line, 3, 218_000, DAY.minusDays(2).atTime(10, 0));   // 지금까지 3장, 이번은 2장
        night(DAY.minusDays(1));
        amounts(season(read(SUPER, 12), "26SS"), 436_000, 327_000, 0);
    }

    @Test
    @DisplayName("오늘 끝난 반품과 못 받은 상품의 환불도 바로 빠지고, 지금(낮 12시)보다 뒤에 끝난 것은 세지 않는다")
    void returnedToday() {
        long a = sold(DAY.minusDays(5).atTime(10, 0), COAT, 4), line = shipped(a, 4, DAY.minusDays(4).atTime(15, 0));
        night(DAY.minusDays(1));
        giveBack(a, COAT, 1, 1, 0, 359_000, DAY.atTime(9, 0), DAY.atTime(10, 0));
        giveBack(a, COAT, 2, 1, 0, 359_000, DAY.atTime(9, 30), DAY.atTime(13, 0));
        missing(a, line, 1, 359_000, DAY.atTime(11, 0));
        amounts(season(read(SUPER, 12), "26FW"), 4 * 359_000, 359_000, 359_000);
    }

    @Test
    @DisplayName("반품을 세기 전(V42 앞)에 집계한 날이 남아 있으면, 그 마지막 날을 알려 준다")
    void returnsMissingToOldDay() {
        sold(DAY.minusDays(120).atTime(10, 0), COAT, 1);
        sold(DAY.minusDays(100).atTime(10, 0), COAT, 1);
        sold(DAY.minusDays(3).atTime(10, 0), COAT, 1);
        night(DAY.minusDays(120), DAY.minusDays(100), DAY.minusDays(1));
        assertThat(jdbc.update("UPDATE PRD_SKU_SALES_DAILY_STAT SET AGGREGATED_AT = '2020-01-01 01:20:00', CREATED_AT = '2020-01-01 01:20:00' WHERE SALES_DT <= ?", DAY.minusDays(100))).isEqualTo(2);
        Map<String, Object> s = season(read(SUPER, 12), "26FW");
        amounts(s, 3 * 359_000, 0);
        assertThat(day(s, "returnsMissingToDt")).isEqualTo("2026-07-20");
    }

    @Test
    @DisplayName("목표는 저장된 값 그대로이고, 정하지 않은 시즌은 값이 없다. 상품 마스터를 볼 수 없는 관리자에게는 목표만 가린다")
    void target() {
        sold(DAY.minusDays(3).atTime(10, 0), COAT, 1);
        night(DAY.minusDays(1));
        Map<String, Object> r = read(SUPER, 12);
        assertThat(r.get("targetVisible")).isEqualTo(true);
        assertThat(r.get("targetBasis")).isEqualTo("UNDECIDED");
        assertThat(won(season(r, "26FW"), "targetAmt")).isEqualTo(230_000_000_000L);
        assertThat(won(season(r, "26SS"), "targetAmt")).isEqualTo(210_000_000_000L);
        assertThat(season(r, "27SS").get("targetAmt")).isNull();
        assertThat(rows(r).getFirst().keySet()).as("목표의 기준이 정해지지 않아 달성률이나 차이는 주지 않는다").noneMatch(k -> k.toLowerCase().matches(".*(rate|ratio|rt|gap|diff|achiev).*"));

        Map<String, Object> hidden = read(21, 12);   // 물류: 상품 마스터 조회 권한이 없다 (통계 권한은 컨트롤러 앞의 검사가 따로 막는다)
        assertThat(hidden.get("targetVisible")).isEqualTo(false);
        assertThat(rows(hidden)).allSatisfy(s -> assertThat(s.get("targetAmt")).isNull());
        amounts(season(hidden, "26FW"), 359_000, 0);
    }

    @Test
    @DisplayName("시즌은 새것부터 정한 수만큼. 1보다 작거나 12보다 크면 거절한다")
    void limit() {
        assertThat(rows(read(SUPER, 12)).stream().map(s -> s.get("seasonCd")).toList()).isEqualTo(List.of("27SS", "26FW", "26SS", "25FW"));
        assertThat(rows(read(SUPER, 2)).stream().map(s -> s.get("seasonCd")).toList()).isEqualTo(List.of("27SS", "26FW"));
        for (int bad : new int[]{0, -1, 13}) assertThatThrownBy(() -> read(SUPER, bad)).as("limit " + bad).isInstanceOf(BusinessException.class);
    }
}
