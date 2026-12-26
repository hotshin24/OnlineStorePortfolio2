package com.shop.dashboard;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.dashboard.AdminDashboardService;
import com.shop.stat.service.StatService;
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

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 경영 통계의 숫자를 손으로 센 값과 대조한다. 기대값의 근거는 SYS_STAT_DAILY_SALES의 칸 설명(V4)과 통계 결정 ST-6·14·15·17·20·25 A/B,
 * docs/관리자대시보드_고도화_2026-12-25.md 3장(같은 이름은 어느 화면에서나 같은 식). 제품의 조회 SQL은 기대값에 쓰지 않는다.
 * 다른 주문이 없는 날(2026-10-28 낮 12시)로 시계를 옮기고 자기 주문만 만든다. 지난 날은 집계 작업을 돌려 저장된 행으로, 오늘은 바로 센 값으로 읽는다.
 * 새 경영 통계 화면의 기간(1·4·13주)은 같은 문서 11장. 자르는 날짜와 기대한 금액은 PERIODS 표에 있고 화면을 만드는 쪽이 그대로 쓴다.
 * 환불은 결제 행 없이 만들 수 있게 적립금 복원으로 만든다(환불 금액은 수단과 관계없이 합계로 센다, ST-20 B).
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ManagementNumbersTest.Clocks.class})
class ManagementNumbersTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDate DAY = LocalDate.of(2026, 10, 28), FIRST = DAY.minusDays(190);
    static final String BY = "mgn-test";
    static final long ADMIN = 1;   // 시험 자료의 최고 관리자. 역할은 2026-10-01부터

    /**
     * 기준 시각이 2026-10-28 12:00(한국 시각)일 때 기간을 자르는 표. 끝난 날만 세므로 오늘(28일)은 어느 기간에도 들지 않는다. 시작일과 끝날을 모두 포함한다.
     * <pre>
     * 고르는 것 | 일수 | 이번 기간                | 바로 앞 기간
     * 1주       |   7  | 2026-10-21 ~ 2026-10-27 | 2026-10-14 ~ 2026-10-20
     * 4주       |  28  | 2026-09-30 ~ 2026-10-27 | 2026-09-02 ~ 2026-09-29
     * 13주      |  91  | 2026-07-29 ~ 2026-10-27 | 2026-04-29 ~ 2026-07-28
     * </pre>
     * 증감률 = (이번 − 앞) ÷ 앞. 앞이 0원이면 계산하지 않고 "비교할 매출 없음" (0%, 100%, 무한대로 적지 않음).
     * 끝난 날의 값도 확정 매출이 아니다. 환불은 그것이 끝난 날에서 빠지고, 최근 며칠은 밤마다 다시 센다.
     */
    record Period(int days, String from, String to, String prevFrom, String prevTo, long expected, long prevExpected) {}

    /** 금액은 periodsCutAtYesterday의 주문을 손으로 더한 값 (원) */
    static final List<Period> PERIODS = List.of(
            new Period(7, "2026-10-21", "2026-10-27", "2026-10-14", "2026-10-20", 3_000, 12_000),            // 1 + 2, 4 + 8
            new Period(28, "2026-09-30", "2026-10-27", "2026-09-02", "2026-09-29", 31_000, 96_000),          // 3 + 12 + 16, 32 + 64
            new Period(91, "2026-07-29", "2026-10-27", "2026-04-29", "2026-07-28", 511_000, 1_536_000));     // 31 + 96 + 128 + 256, 512 + 1,024

    static class NoonClock extends Clock {
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return DAY.atTime(12, 0).atZone(KST).toInstant(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary NoonClock managementNumbersClock() { return new NoonClock(); }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired StatService stats;
    @Autowired AdminDashboardService dashboards;

    long maxRun;
    int seq;

    @BeforeEach
    void setUp() {
        seq = 0;
        maxRun = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        for (String q : List.of("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDERED_AT >= ? AND ORDERED_AT < ?", "SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE COMPLETED_AT >= ? AND COMPLETED_AT < ?",
                "SELECT COUNT(*) FROM SYS_STAT_DAILY_SALES WHERE SALES_DT >= ? AND SALES_DT < ?", "SELECT COUNT(*) FROM SYS_STAT_DAILY_MEMBER WHERE STAT_DT >= ? AND STAT_DT < ?"))
            assertThat(jdbc.queryForObject(q, Integer.class, FIRST, DAY.plusDays(1))).as("이 기간에는 다른 자료가 없어야 한다: " + q).isZero();
    }

    @AfterEach
    void clean() {
        String mine = " WHERE ORDER_ID IN (SELECT ORDER_ID FROM ORD_ORDER WHERE CREATED_BY = '" + BY + "')";
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST" + mine);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM" + mine + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM" + mine);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL" + mine);
        jdbc.update("DELETE FROM ORD_ORDER WHERE CREATED_BY = ?", BY);
        jdbc.update("DELETE FROM SYS_STAT_DAILY_SALES WHERE SALES_DT BETWEEN ? AND ?", FIRST, DAY);
        jdbc.update("DELETE FROM SYS_STAT_DAILY_MEMBER WHERE STAT_DT BETWEEN ? AND ?", FIRST, DAY);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
    }

    // ---------------------------------------------------------------- 도우미

    /** 주문 금액. 기본은 할인도 배송비도 없는 상품 값 그대로 */
    private record Money(long product, long coupon, long promotion, long grade, long employee, long point, long deposit, long delivery, long remote, long deliveryDiscount) {
        static Money of(long product) { return new Money(product, 0, 0, 0, 0, 0, 0, 0, 0, 0); }
        long pg() { return product - coupon - promotion - grade - employee - point - deposit + delivery + remote - deliveryDiscount; }
    }

    /** 상품 한 줄이 든 주문. 실제 주문에는 상품이 꼭 있고 집계도 상품이 있는 주문만 센다 */
    private long order(String status, LocalDateTime orderedAt, LocalDateTime paidAt, String channel, Money m, boolean testAccount) {
        long id = emptyOrder(status, orderedAt, paidAt, channel, m, testAccount);
        // 1개짜리 한 줄. 단가 = 주문의 상품 금액, 결제 분담액 = 상품 금액 − 할인 넷 − 적립금 − 예치금
        line(id, 1, 1, 1, m.product, m.product - m.coupon - m.promotion - m.grade - m.employee - m.point - m.deposit, status);
        return id;
    }

    /** 상품 줄이 아직 없는 주문. 줄을 직접 넣는 시험만 쓴다 */
    private long emptyOrder(String status, LocalDateTime orderedAt, LocalDateTime paidAt, String channel, Money m, boolean testAccount) {
        int i = ++seq;
        String no = "20261028-MGT" + (char) ('A' + i / 8) + "A" + (char) ('2' + i % 8);
        jdbc.update("INSERT INTO ORD_ORDER (ORDER_NO, ORDER_REQUEST_KEY_VAL, ORDER_REQUEST_CONTENT_HASH, ORDER_STATUS_CD, ORDERED_AT, PAYMENT_DUE_AT, PAYMENT_COMPLETED_AT, PAYMENT_EXPIRED_AT, MEMBER_ID,"
                        + " SALES_CHANNEL_CD, ORDER_ENTRY_PATH_CD, PAYMENT_AMT, PRODUCT_TOTAL_AMT, COUPON_DISCOUNT_AMT, PROMOTION_DISCOUNT_AMT, GRADE_DISCOUNT_AMT, EMPLOYEE_DISCOUNT_AMT, POINT_USED_AMT, DEPOSIT_USED_AMT,"
                        + " BASE_DELIVERY_FEE_AMT, REMOTE_AREA_DELIVERY_FEE_AMT, DELIVERY_FEE_DISCOUNT_AMT, DELIVERY_FEE_DISCOUNT_REASON_CD, PG_TAXABLE_AMT, PG_VAT_AMT, REPRESENTATIVE_PRODUCT_NM, ORDER_ITEM_CNT, CREATED_BY_TYPE_CD, CREATED_BY)"
                        + " VALUES (?, ?, UNHEX(SHA2(?, 256)), ?, ?, ?, ?, ?, 1, ?, 'CART', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, '숫자 시험', 1, 'SYSTEM', ?)",
                no, BY + "-" + i, no, status, orderedAt, orderedAt.plusMinutes(30), paidAt, "PAYMENT_EXPIRED".equals(status) ? orderedAt.plusMinutes(31) : null,
                channel, m.pg(), m.product, m.coupon, m.promotion, m.grade, m.employee, m.point, m.deposit, m.delivery, m.remote, m.deliveryDiscount, m.deliveryDiscount > 0 ? "PROMOTION" : null, m.pg(), m.pg() / 11, BY);
        long id = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, no);
        jdbc.update("INSERT INTO ORD_MEMBER_ORDER_DETAIL (ORDER_ID, ORDER_GRADE_ID, ORDER_GRADE_CD, ORDER_MEMBER_TYPE_CD, ORDER_GRADE_DISCOUNT_RT, ORDER_GRADE_POINT_EARN_RT, GRADE_DISCOUNT_RESULT_CD, GRADE_DISCOUNT_BASE_AMT,"
                + " GRADE_POINT_EARN_RESULT_CD, GRADE_POINT_EARN_BASE_AMT, ORDER_TEST_ACCOUNT_YN, CREATED_BY_TYPE_CD, CREATED_BY) SELECT ?, GRADE_ID, GRADE_CD, 'GENERAL', 0, 0, 'NO_GRADE_BENEFIT', 0, 'NO_GRADE_BENEFIT', 0, ?, 'SYSTEM', ?"
                + " FROM MBR_GRADE WHERE GRADE_CD = 'WELCOME' ORDER BY GRADE_ID LIMIT 1", id, testAccount ? "Y" : "N", BY);
        return id;
    }

    private long paid(LocalDateTime paidAt, long amt) { return order("PAID", paidAt.minusMinutes(5), paidAt, "PC", Money.of(amt), false); }

    private void refund(long orderId, LocalDateTime completedAt, long amt) {
        jdbc.update("INSERT INTO PAY_REFUND_REQUEST (ORDER_ID, REFUND_REQUEST_KEY_VAL, PAYMENT_REFUND_REASON_CD, REFUND_TOTAL_AMT, POINT_RESTORE_AMT, REFUND_REQUEST_STATUS_CD, POINT_RESTORE_COMPLETED_AMT, REQUESTED_AT, COMPLETED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, 'CUSTOMER_WITHDRAWAL_REFUND', ?, ?, 'COMPLETED', ?, ?, ?, 'SYSTEM', ?)", orderId, BY + "-r" + (++seq), amt, amt, amt, completedAt.minusMinutes(1), completedAt, BY);
    }

    /** 주문 상품 한 줄. 상품과 값은 시험 자료의 주문 상품에서 가져온다 */
    private void item(long orderId, int sn, long sourceItemId, int qty) {
        long unit = jdbc.queryForObject("SELECT UNIT_PRICE_AMT FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", Long.class, sourceItemId);
        line(orderId, sn, sourceItemId, qty, unit, unit * qty, "PAID");
    }

    /** 상품의 이름과 번호는 시험 자료의 주문 상품에서, 금액은 받은 값으로 */
    private void line(long orderId, int sn, long sourceItemId, int qty, long unit, long paymentShare, String status) {
        jdbc.update("INSERT INTO ORD_ORDER_ITEM (ORDER_ID, ORDER_ITEM_SN, ORDER_ITEM_NO, SKU_ID, STYLE_ID, ORDER_QTY, PRODUCT_AMT, ITEM_PAYMENT_AMT, LIST_PRICE_AMT, SALE_PRICE_AMT, SKU_EXTRA_PRICE_AMT, PRICE_HIST_ID, UNIT_PRICE_AMT,"
                + " STYLE_NO, STYLE_NM, BRAND_NM, COLOR_CD, COLOR_DISPLAY_NM, SIZE_CD, SIZE_NM, SKU_NO, TAXATION_TYPE_CD, STYLE_DISPLAY_CONTENT_HIST_ID, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT o.ORDER_ID, ?, CONCAT(o.ORDER_NO, '-0', ?), i.SKU_ID, i.STYLE_ID, ?, ?, ?, ?, ?, 0, i.PRICE_HIST_ID, ?,"
                + " i.STYLE_NO, i.STYLE_NM, i.BRAND_NM, i.COLOR_CD, i.COLOR_DISPLAY_NM, i.SIZE_CD, i.SIZE_NM, i.SKU_NO, i.TAXATION_TYPE_CD, i.STYLE_DISPLAY_CONTENT_HIST_ID, 'SYSTEM', ?"
                + " FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = ? WHERE o.ORDER_ID = ?", sn, sn, qty, unit * qty, paymentShare, unit, unit, unit, BY, sourceItemId, orderId);
        jdbc.update("INSERT INTO ORD_ORDER_ITEM_DETAIL (ORDER_ITEM_ID, ORDER_ITEM_STATUS_CD, ORDER_QTY, CREATED_BY_TYPE_CD, CREATED_BY) SELECT ORDER_ITEM_ID, ?, ORDER_QTY, 'SYSTEM', ? FROM ORD_ORDER_ITEM WHERE ORDER_ID = ? AND ORDER_ITEM_SN = ?", status, BY, orderId, sn);
    }

    /** 매일 밤의 집계를 그날 밤처럼 돌린다. 한 번에 기준 일자와 앞 7일을 다시 센다 (ST-8 A) */
    private void aggregate() { aggregate(9, 1); }

    /** 오늘에서 며칠 앞을 기준 일자로 할지. 오래된 것부터 */
    private void aggregate(int... daysAgo) {
        for (LocalDate base : java.util.Arrays.stream(daysAgo).mapToObj(DAY::minusDays).toList()) {
            jdbc.update("CALL SYS_STAT_DAILY_AGGREGATE_RUN('SCHEDULED', NULL, ?, NULL)", base);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'SYS_STAT_DAILY_AGGREGATE' AND r.BASE_DT = ? AND r.BATCH_RUN_STATUS_CD = 'SUCCEEDED'",
                    Integer.class, base)).as("집계 " + base).isEqualTo(1);
        }
    }

    /** 통계 화면의 한 칸을 그날 모든 판매 채널에서 더한 값 */
    private long sum(LocalDate day, String col) { return stats.sales(day, day, null).stream().mapToLong(r -> n(r.get(col))).sum(); }

    private long net(LocalDate from, LocalDate to) { return stats.sales(from, to, null).stream().mapToLong(r -> n(r.get("netSalesAmt"))).sum(); }

    @SuppressWarnings("unchecked")
    private Map<String, Object> section(String dashboard, String name) { return (Map<String, Object>) dashboards.dashboard(ADMIN, dashboard, 7).sections().get(name); }

    private static long n(Object v) { return ((Number) v).longValue(); }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("환불은 환불이 끝난 날에서 빠진다. 결제한 날의 순매출은 바뀌지 않고, 결제가 없는 날은 음수가 된다")
    void refundOnItsOwnDay() {
        refund(paid(DAY.minusDays(5).atTime(10, 0), 100_000), DAY.minusDays(2).atTime(15, 0), 30_000);
        aggregate();
        // 23일: 100,000 − 0 = 100,000. 26일: 0 − 30,000 = −30,000
        assertThat(sum(DAY.minusDays(5), "netSalesAmt")).isEqualTo(100_000);
        assertThat(sum(DAY.minusDays(2), "netSalesAmt")).isEqualTo(-30_000);
        assertThat(sum(DAY.minusDays(2), "paidOrderCnt")).as("환불은 주문이 아니다").isZero();
    }

    @Test
    @DisplayName("판매가에서 할인 다섯과 환불을 빼고 배송비를 더하면 순매출과 1원까지 같다")
    void waterfallToTheWon() {
        LocalDate d = DAY.minusDays(3);
        // 200,000 − 쿠폰 5,000 − 프로모션 7,777 − 등급 3,331 − 임직원 1,113 = 182,779. 배송비 3,000 + 3,000 − 2,000 = 4,000. 결제 186,779 (그중 적립금 2,000, 예치금 1,000)
        long id = order("PAID", d.atTime(9, 0), d.atTime(9, 3), "APP", new Money(200_000, 5_000, 7_777, 3_331, 1_113, 2_000, 1_000, 3_000, 3_000, 2_000), false);
        refund(id, d.atTime(18, 0), 6_779);
        aggregate();
        assertThat(sum(d, "paidAmt")).as("적립금과 예치금도 결제로 본다").isEqualTo(186_779);
        assertThat(sum(d, "deliveryFeeAmt")).isEqualTo(4_000);
        // 186,779 − 6,779 = 180,000
        assertThat(sum(d, "netSalesAmt")).isEqualTo(180_000);
        long steps = sum(d, "productSalesAmt") - sum(d, "gradeDiscountAmt") - sum(d, "couponDiscountAmt") - sum(d, "promotionDiscountAmt") - sum(d, "employeeDiscountAmt") - sum(d, "paymentMethodDiscountAmt")
                + sum(d, "deliveryFeeAmt") - sum(d, "refundTotalAmt");
        assertThat(steps).as("그림의 단계를 차례로 더한 값").isEqualTo(180_000);
    }

    @Test
    @DisplayName("테스트 계정, 결제를 기다리는 주문, 만료된 주문은 매출도 건수도 아니다. 만료된 주문에 돌려준 돈도 빼지 않는다")
    void excluded() {
        LocalDate d = DAY.minusDays(1);
        paid(d.atTime(10, 0), 50_000);
        refund(order("PAID", d.atTime(10, 0), d.atTime(10, 3), "PC", Money.of(700_000), true), d.atTime(11, 0), 100_000);
        order("PAYMENT_PENDING", d.atTime(23, 50), null, "PC", Money.of(800_000), false);
        refund(order("PAYMENT_EXPIRED", d.atTime(10, 0), null, "PC", Money.of(900_000), false), d.atTime(12, 0), 900_000);
        aggregate();
        // 보통 주문 하나만: 1건, 50,000 − 0
        assertThat(List.of(sum(d, "paidOrderCnt"), sum(d, "netSalesAmt"), sum(d, "refundTotalAmt"))).containsExactly(1L, 50_000L, 0L);
    }

    @Test
    @DisplayName("상품이 두 줄이고 환불이 두 번이어도 주문은 1건이고 금액은 한 번만 센다. 끝나지 않은 환불은 빼지 않는다")
    void noFanOut() {
        LocalDate d = DAY.minusDays(1);
        // 시험 자료의 값: 359,000 × 1 + 109,000 × 2 = 577,000
        long id = emptyOrder("PAID", d.atTime(9, 55), d.atTime(10, 0), "PC", Money.of(577_000), false);
        item(id, 1, 1, 1);
        item(id, 2, 2, 2);
        refund(id, d.atTime(14, 0), 109_000);
        refund(id, d.atTime(15, 0), 109_000);
        jdbc.update("INSERT INTO PAY_REFUND_REQUEST (ORDER_ID, REFUND_REQUEST_KEY_VAL, PAYMENT_REFUND_REASON_CD, REFUND_TOTAL_AMT, POINT_RESTORE_AMT, REFUND_REQUEST_STATUS_CD, REQUESTED_AT, NEXT_PROCESS_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, 'CUSTOMER_WITHDRAWAL_REFUND', 359000, 359000, 'REQUESTED', ?, ?, 'SYSTEM', ?)", id, BY + "-waiting", d.atTime(16, 0), d.atTime(16, 0), BY);
        aggregate();
        // 주문 1, 수량 1 + 2 = 3, 끝난 환불 2건 218,000, 순매출 577,000 − 218,000 = 359,000
        assertThat(List.of(sum(d, "paidOrderCnt"), sum(d, "paidItemQty"), sum(d, "refundRequestCompletedCnt"), sum(d, "paidAmt"), sum(d, "netSalesAmt"))).containsExactly(1L, 3L, 2L, 577_000L, 359_000L);
    }

    @Test
    @DisplayName("전부 취소한 주문도 결제한 주문 1건으로 남고 순매출만 0이 된다")
    void fullCancelKeepsTheOrder() {
        LocalDate d = DAY.minusDays(1);
        long all = paid(d.atTime(10, 0), 80_000);
        refund(all, d.atTime(11, 0), 80_000);
        jdbc.update("UPDATE ORD_ORDER SET ORDER_STATUS_CD = 'ALL_CANCELED' WHERE ORDER_ID = ?", all);
        aggregate();
        // 결제한 주문 수는 그날 결제를 마친 주문 수다 → 1. 80,000 − 80,000 = 0
        assertThat(List.of(sum(d, "paidOrderCnt"), sum(d, "paidAmt"), sum(d, "refundTotalAmt"), sum(d, "netSalesAmt"))).containsExactly(1L, 80_000L, 80_000L, 0L);
    }

    @Test
    @DisplayName("결제를 마친 때로 날을 나눈다. 밤에 주문하고 자정 뒤에 결제하면 다음 날이다")
    void midnight() {
        order("PAID", DAY.minusDays(3).atTime(23, 40), DAY.minusDays(2).atStartOfDay().minusNanos(1_000), "PC", Money.of(10_000), false);
        order("PAID", DAY.minusDays(3).atTime(23, 50), DAY.minusDays(2).atStartOfDay(), "PC", Money.of(20_000), false);
        aggregate();
        // 자정 100만분의 1초 앞은 25일 10,000, 자정 정각은 26일 20,000
        assertThat(sum(DAY.minusDays(3), "netSalesAmt")).isEqualTo(10_000);
        assertThat(sum(DAY.minusDays(2), "netSalesAmt")).isEqualTo(20_000);
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("주문이 없는 날도 빠지지 않고 0이다. 통계는 채널마다 한 줄, 대시보드는 날마다 한 점")
    void emptyDays() {
        aggregate();
        List<Map<String, Object>> rows = stats.sales(DAY.minusDays(6), DAY, null);
        // 7일 × 채널 3 = 21줄
        assertThat(rows).hasSize(21).allSatisfy(r -> assertThat(List.of(n(r.get("netSalesAmt")), n(r.get("paidOrderCnt")))).containsExactly(0L, 0L));
        List<Map<String, Object>> trend = (List<Map<String, Object>>) section("analytics", "sales").get("trend");
        assertThat(trend).extracting(r -> r.get("dt")).containsExactly("2026-10-22", "2026-10-23", "2026-10-24", "2026-10-25", "2026-10-26", "2026-10-27", "2026-10-28");
        assertThat(trend).allSatisfy(r -> assertThat(n(r.get("netSalesAmt"))).isZero());
    }

    @Test
    @DisplayName("끝나지 않은 오늘은 어제의 같은 시각까지와 견준다. 어제 오후의 결제와 환불은 비교에 들지 않는다")
    void todayAgainstSameTimeYesterday() {
        long morning = paid(DAY.minusDays(1).atTime(11, 0), 40_000);
        paid(DAY.minusDays(1).atTime(13, 0), 500_000);
        refund(morning, DAY.minusDays(1).atTime(14, 0), 15_000);
        paid(DAY.atTime(9, 0), 70_000);
        aggregate();
        Map<String, Object> t = section("stats", "today");
        // 지금 12시. 어제 12시까지 40,000, 오늘 70,000 → +30,000. 어제 하루(525,000)와 견주면 −455,000으로 보인다
        assertThat(List.of(n(t.get("netSalesAmt")), n(t.get("yesterdaySameTimeAmt")), n(t.get("deltaAmt")))).containsExactly(70_000L, 40_000L, 30_000L);
    }

    @Test
    @DisplayName("1주, 4주, 13주는 어제까지 끝난 7, 28, 91일이다. 앞 기간은 바로 앞의 같은 일수이고 오늘은 들지 않는다")
    void periodsCutAtYesterday() {
        // 기간의 첫날과 끝날, 그 바로 바깥 날에 하나씩. 금액이 배로 커져 하루라도 어긋나면 합이 달라진다 (천 원: 1, 2, 4 … 2,048)
        int[] daysAgo = {1, 7, 8, 14, 28, 29, 56, 57, 91, 92, 182, 183};
        for (int i = 0; i < daysAgo.length; i++) paid(DAY.minusDays(daysAgo[i]).atTime(9, 0), 1_000L << i);
        paid(DAY.atTime(9, 0), 9_000_000);   // 오늘. 어느 기간에도 없어야 한다
        aggregate(182, 91, 56, 28, 9, 1);
        for (Period p : PERIODS) {
            LocalDate from = LocalDate.parse(p.from), to = LocalDate.parse(p.to), prevFrom = LocalDate.parse(p.prevFrom), prevTo = LocalDate.parse(p.prevTo);
            assertThat(List.of(from.plusDays(p.days - 1), to.plusDays(1), prevFrom.plusDays(p.days - 1), prevTo.plusDays(1))).as(p.days + "일의 날짜").containsExactly(to, DAY, prevTo, from);
            assertThat(net(from, to)).as(p.days + "일").isEqualTo(p.expected);
            assertThat(net(prevFrom, prevTo)).as("앞 " + p.days + "일").isEqualTo(p.prevExpected);
        }
    }

    @Test
    @DisplayName("앞 기간에 매출이 없으면 0원 그대로 준다. 증감률을 셀 수 없는 경우를 화면이 알아볼 수 있다")
    void previousPeriodWithoutSales() {
        paid(DAY.minusDays(7).atTime(9, 0), 50_000);
        aggregate();
        Period week = PERIODS.get(0);
        // 이번 50,000, 앞 0 → 증감률 없음 ("비교할 매출 없음")
        assertThat(net(LocalDate.parse(week.from), LocalDate.parse(week.to))).isEqualTo(50_000);
        assertThat(net(LocalDate.parse(week.prevFrom), LocalDate.parse(week.prevTo))).isZero();
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("오늘과 어제의 순매출은 매출 통계, 첫 화면, 통계 대시보드, 애널리틱스에서 같다")
    void sameNameSameNumber() {
        long y = paid(DAY.minusDays(1).atTime(20, 0), 90_000);
        order("PAID", DAY.atTime(8, 0), DAY.atTime(8, 5), "APP", Money.of(60_000), false);
        paid(DAY.atTime(9, 0), 25_000);
        refund(y, DAY.atTime(10, 0), 5_000);   // 어제 산 것을 오늘 환불
        aggregate();
        // 오늘 60,000 + 25,000 − 5,000 = 80,000, 어제 90,000
        Map<String, Map<String, Object>> cards = (Map<String, Map<String, Object>>) stats.summary(ADMIN).get("sales");
        List<Map<String, Object>> trend = (List<Map<String, Object>>) section("analytics", "sales").get("trend");
        assertThat(List.of(sum(DAY, "netSalesAmt"), n(cards.get("today").get("netSalesAmt")), n(section("stats", "today").get("netSalesAmt")), n(trend.get(6).get("netSalesAmt")))).as("오늘").containsOnly(80_000L);
        assertThat(List.of(sum(DAY.minusDays(1), "netSalesAmt"), n(cards.get("yesterday").get("netSalesAmt")), n(trend.get(5).get("netSalesAmt")))).as("어제").containsOnly(90_000L);
    }
}
