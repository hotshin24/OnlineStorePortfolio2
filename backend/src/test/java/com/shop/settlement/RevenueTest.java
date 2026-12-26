package com.shop.settlement;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 매출 인식 (WC-18 B~WC-22 A, WC-62 A). 시험 자료의 주문 1(할인, 적립금)과 주문 7(두 상품, 한쪽 반품, 면제 배송비 차감)을 쓴다. 넣은 행은 시험마다 되돌린다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class RevenueTest {

    static final YearMonth NOV = YearMonth.of(2026, 11);

    @Autowired RevenueService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired RevenueMapper mapper;
    @Autowired SettlementMapper settlement;

    @Test
    @DisplayName("시험 DB에서도 가짜 허용 설정을 쓰지 않으면 승인된 가짜 결제를 제외하고 실적은 남기지 않는다")
    void excludeFakeByDefault() {
        RevenueService actual = new RevenueService(mapper, new SettlementRules(), java.time.Clock.systemUTC());
        List<String> notices = new java.util.ArrayList<>();
        assertThat(actual.recognize(1, NOV, notices::add)).isZero();
        assertThat(notices).singleElement().asString().contains("FAKE", "1건");
        assertThat(rows()).isZero();
    }

    @Test
    @DisplayName("첫 실행에도 배송 뒤 반품한 수량의 상세가 빠지면 매출을 적기 전에 멈춘다")
    void missingDetail() {
        assertThatThrownBy(() -> service.recognize(7, NOV, w -> { }))
                .isInstanceOf(RevenueService.UnclearException.class).hasMessageContaining("금액 상세가 없는 반품");
        assertThat(rows()).isZero();
    }

    @BeforeEach
    void month() {
        // 시연용 원장과 가마감 자료를 이 시험 트랜잭션에서만 비운다.
        jdbc.update("DELETE FROM SCM_SETTLEMENT_FREIGHT_COST_ALLOCATION");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_REVENUE_LEDGER ORDER BY REVENUE_LEDGER_ID DESC");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_REVENUE");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_CLOSING_REOPENING");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_VAT");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_JOURNAL_SUMMARY");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_BALANCE ORDER BY BALANCE_YM DESC");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_CLOSING");
        open("202611");
        // 상품 2의 전액 반품은 시연 자료에 있는 실제 상세 한 줄을 그대로 읽는다.
        assertThat(one("SELECT COUNT(*) FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID = 2 AND REFUND_REQUEST_ID = 1")).isOne();
    }

    long detail(long item, long claimItem, long request, long gross, long waived, String at) {
        jdbc.update("""
                INSERT INTO CLM_POST_SALE_REFUND_DETAIL
                (REFUND_PROCESS_KEY_VAL, REFUND_PROCESS_TYPE_CD, ORDER_ITEM_ID, CLAIM_ITEM_ID, RETURN_SN, REFUNDED_QTY,
                 GROSS_SALES_AMT, ITEM_REFUND_AMT, WAIVED_DELIVERY_FEE_DEDUCTION_AMT, PAYMENT_REFUND_AMT, REFUND_REQUEST_ID,
                 ARRIVED_DT, REFUND_CONFIRMED_AT, CONFIRMED_BY_ADMIN_USER_ID, CONFIRMED_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
                VALUES (?, 'ARRIVAL', ?, ?, 1, 1, ?, ?, ?, ?, ?, DATE(?), ?, 1, 'SIMPLE_CHANGE_OF_MIND', 'SYSTEM', 'TEST', ?)
                """, "WITHDRAW:" + item + ":1", item, claimItem, gross, gross, waived, gross - waived, request, at, at, at);
        return one("SELECT LAST_INSERT_ID()");
    }

    void open(String ym) { jdbc.update("INSERT INTO SCM_SETTLEMENT_MONTHLY_CLOSING (CLOSING_YM, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'TEST')", ym); }

    void preClose(String ym) { jdbc.update("UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET SETTLEMENT_CLOSING_STATUS_CD = 'PRE_CLOSED', ACCOUNTING_POLICY_VER = 'TEMP-1', CLOSING_VERSION_NO = 1, PRE_CLOSED_AT = NOW(6) WHERE CLOSING_YM = ?", ym); }

    long one(String sql, Object... a) { return jdbc.queryForObject(sql, Long.class, a); }

    Map<String, Object> line(String key) { return jdbc.queryForMap("SELECT * FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE LEDGER_KEY_VAL LIKE ?", key); }

    static long n(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    long rows() { return one("SELECT COUNT(*) FROM SCM_SETTLEMENT_REVENUE_LEDGER"); }

    /** 주문 7의 도착 한 건. 상품 8은 기존 환불 요청 5에 잇는다. @return 판매 후 환불 상세 번호 */
    long claim(long orderId, long itemId, int qty, String at) {
        String no = "C20261127-" + String.format("%06d", itemId * 10 + qty);
        jdbc.update("INSERT INTO CLM_CLAIM (CLAIM_NO, ORDER_ID, CLAIM_TYPE_CD, REQUEST_GROUP_NO, APPLICANT_TYPE_CD, REQUESTED_AT, CLAIM_STATUS_CD, STATUS_CHANGED_AT, AUTO_APPROVAL_YN, APPROVED_AT, COMPLETED_AT,"
                + " ROW_VER, PICKUP_METHOD_CD, FAULT_PARTY_CD, FAULT_CONFIRMED_AT, PROXY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, 'RETURN', ?, 'ADMIN_PROXY', ?, 'COMPLETED', ?, 'Y', ?, ?, 1, 'CUSTOMER_SEND', 'CUSTOMER', ?, 1, 'SYSTEM', 'TEST')", no, orderId, no, at, at, at, at, at);
        long claim = one("SELECT LAST_INSERT_ID()");
        jdbc.update("INSERT INTO CLM_CLAIM_ITEM (CLAIM_ID, CLAIM_ITEM_KIND_CD, ORDER_ITEM_ID, SKU_ID, REQUESTED_QTY, APPROVED_QTY, ITEM_RESULT_CD, CUSTOMER_REASON_CD, CONFIRMED_REASON_CD, WITHDRAWAL_BASE_AT,"
                + " REQUEST_DEADLINE_AT, WITHDRAWAL_BASIS_CD, DEADLINE_JUDGMENT_CD, RESTRICTION_JUDGMENT_CD, TAXATION_TYPE_CD, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT ?, 'ORDER_ITEM', ORDER_ITEM_ID, SKU_ID, ?, ?, 'APPROVED', 'SIMPLE_CHANGE_OF_MIND', 'SIMPLE_CHANGE_OF_MIND', ?, ?, 'SIMPLE_CHANGE_7D', 'WITHIN_DEADLINE', 'NOT_APPLICABLE', TAXATION_TYPE_CD, 'SYSTEM', 'TEST'"
                + " FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", claim, qty, qty, at, at, itemId);
        long claimItem = one("SELECT LAST_INSERT_ID()");
        if (itemId == 8) return detail(8, claimItem, 5, 39000, 3000, at);
        jdbc.update("""
                INSERT INTO PAY_REFUND_REQUEST
                (ORDER_ID, REFUND_REQUEST_KEY_VAL, TARGET_PAYMENT_ID, SOURCE_CLAIM_ID, REFUND_TOTAL_AMT, PAYMENT_REFUND_AMT,
                 REFUND_REQUEST_STATUS_CD, PAYMENT_REFUND_COMPLETED_AMT, REFUND_REQUEST_STATUS_CHANGED_AT, REQUESTED_AT,
                 COMPLETED_AT, FIRST_PROCESS_STARTED_AT, REFUND_BASE_DT, REFUND_DUE_DT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
                VALUES (7, 'WITHDRAW:9:1', 8, ?, 29000, 29000, 'COMPLETED', 29000, ?, ?, ?, ?, DATE(?), DATE(?), 'SYSTEM', 'TEST', ?)
                """, claim, at, at, at, at, at, at, at);
        return detail(9, claimItem, one("SELECT LAST_INSERT_ID()"), 29000, 0, at);
    }

    /** 있는 배송 완료 이력 한 줄을 본떠 새 이력을 넣는다 */
    long hist(long like, Map<String, Object> change) {
        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ORD_ORDER_ITEM_STATUS_HIST' AND EXTRA = ''"
                + " AND COLUMN_NAME <> 'ORDER_ITEM_STATUS_HIST_ID'", String.class).stream().toList();
        List<String> from = cols.stream().map(c -> change.containsKey(c) ? "?" : c).toList();
        jdbc.update("INSERT INTO ORD_ORDER_ITEM_STATUS_HIST (" + String.join(", ", cols) + ") SELECT " + String.join(", ", from) + " FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_STATUS_HIST_ID = " + like,
                cols.stream().filter(change::containsKey).map(change::get).toArray());
        return one("SELECT LAST_INSERT_ID()");
    }

    @Test
    @DisplayName("배송 완료 한 줄: 할인과 적립금을 빼고 부가세를 나눔. 두 번 돌려도 줄이 늘지 않음. 무료배송이면 배송비 줄이 없음")
    void recognizeOnce() {
        assertThat(service.recognize(1, NOV, w -> { })).isEqualTo(3);   // 상품 1, 2의 배송 완료와 테스트 데이터에 이미 있는 상품 2의 반품
        Map<String, Object> l = line("RECOGNIZE:5");
        assertThat(List.of(n(l, "GROSS_SALES_AMT"), n(l, "DISCOUNT_AMT"), n(l, "POINT_USED_AMT"), n(l, "NET_REVENUE_AMT"), n(l, "VAT_AMT"), n(l, "SUPPLY_REVENUE_AMT")))
                .containsExactly(359000L, 20000L, 5000L, 334000L, 30363L, 303637L);
        assertThat(l).containsEntry("RECOGNITION_YM", "202611").containsEntry("ORDER_NO", jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = 1", String.class));
        assertThat(l.get("COST_AMT")).isNull();   // 원가는 모른다. 0원이 아니다
        long before = rows();
        assertThat(service.recognize(1, NOV, w -> { })).isZero();
        assertThat(rows()).isEqualTo(before);
        assertThat(service.pendingOrders(LocalDateTime.of(2026, 11, 1, 0, 0), NOV, 0, 100)).doesNotContain(1L).contains(7L);
    }

    @Test
    @DisplayName("반품을 끝낸 상품의 매출 합은 0원이고, 무료배송이 깨져 환불에서 뺀 3,000원은 배송비 매출로 한 번")
    void returnAndWaivedFee() {
        long detailId = claim(7, 8, 1, "2026-11-27 14:00:00");
        assertThat(service.recognize(7, NOV, w -> { })).isEqualTo(4);   // 배송 완료 2, 반품 1, 면제 배송비 1
        assertThat(one("SELECT SUM(NET_REVENUE_AMT) + SUM(VAT_AMT) + SUM(RECOGNIZED_QTY) FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_ITEM_ID = 8")).isZero();
        Map<String, Object> r = line("RETURN:" + detailId);
        assertThat(n(r, "NET_REVENUE_AMT")).isEqualTo(-39000);
        assertThat(n(r, "ORIGINAL_REVENUE_LEDGER_ID")).isEqualTo(n(line("RECOGNIZE:32"), "REVENUE_LEDGER_ID"));
        Map<String, Object> fee = line("DELIVERY_FEE:WAIVED:7");
        assertThat(List.of(n(fee, "NET_REVENUE_AMT"), n(fee, "VAT_AMT"))).containsExactly(3000L, 272L);
        assertThat(fee.get("ORDER_ITEM_ID")).isNull();
        assertThat(service.recognize(7, NOV, w -> { })).isZero();
        // 고객이 실제로 낸 돈: 68,000 − 36,000
        assertThat(one("SELECT SUM(NET_REVENUE_AMT) FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_ID = 7")).isEqualTo(32000);
    }

    @Test
    @DisplayName("고객이 낸 배송비는 첫 배송 완료 때 한 번. 모두 되돌리면 함께 되돌리고, 다시 배송 완료되면 새로 넣음")
    // 근거: ord_content.py OC-396 A·OC-398 A, V47 — 배송 완료 준비 자료에도 예정일과 근거를 함께 둔다(고정 자료 정책 7일).
    void deliveryFeeAndReversal() {
        // 배송 완료를 되돌리는 시나리오에는 반품이 없다.
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET AUTO_PURCHASE_CONFIRM_DUE_DT = DATE(DELIVERED_AT) + INTERVAL 8 DAY, AUTO_PURCHASE_CONFIRM_BASIS_CD = 'POLICY_AT_DELIVERY', ORDER_ITEM_STATUS_CD = 'DELIVERED', RETURNED_QTY = 0, FINAL_STATUS_REACHED_AT = NULL,"
                + " UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = 'TEST', UPDATED_AT = NOW(6), ROW_VER = ROW_VER + 1 WHERE ORDER_ITEM_ID = 8");
        paidFee(7);
        service.recognize(7, NOV, w -> { });
        assertThat(n(line("DELIVERY_FEE:BASE:7:%"), "NET_REVENUE_AMT")).isEqualTo(3000);
        assertThat(one("SELECT SUM(NET_REVENUE_AMT) FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_ID = 7")).isEqualTo(68000 + 3000);
        long back1 = revert(32, 90), back2 = revert(38, 91);
        service.recognize(7, NOV, w -> { });
        assertThat(one("SELECT SUM(NET_REVENUE_AMT) FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_ID = 7")).isZero();
        assertThat(one("SELECT COUNT(*) FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE LEDGER_KEY_VAL IN (?, ?)", "REVERSE:" + back1, "REVERSE:" + back2)).isEqualTo(2);
        assertThat(one("SELECT COUNT(*) FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE LEDGER_KEY_VAL LIKE 'REVERSE_FEE:%'")).isEqualTo(1);
        hist(32, new LinkedHashMap<>(Map.of("AFTER_ORDER_ITEM_ROW_VER", 92, "STATUS_CHANGED_AT", "2026-11-29 10:00:00", "CREATED_AT", "2026-11-29 10:00:00")));
        service.recognize(7, NOV, w -> { });
        assertThat(one("SELECT SUM(NET_REVENUE_AMT) FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_ID = 7")).isEqualTo(39000 + 3000);
        assertThat(service.recognize(7, NOV, w -> { })).isZero();
    }

    @Test
    @DisplayName("한 상품은 배송된 뒤 반품됐고 다른 상품의 배송 완료만 되돌렸으면 배송비는 되돌리지 않음")
    void feeStaysWhenDelivered() {
        paidFee(1);
        service.recognize(1, NOV, w -> { });
        revert(5, 90);
        service.recognize(1, NOV, w -> { });
        assertThat(one("SELECT SUM(NET_REVENUE_AMT) FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_ID = 1")).isEqualTo(3000);
    }

    void paidFee(long orderId) {
        jdbc.update("UPDATE ORD_ORDER SET DELIVERY_FEE_DISCOUNT_AMT = 0, DELIVERY_FEE_DISCOUNT_REASON_CD = NULL, PAYMENT_AMT = PAYMENT_AMT + 3000, PG_TAXABLE_AMT = PG_TAXABLE_AMT + 3000,"
                + " PG_VAT_AMT = TRUNCATE(PG_TAXABLE_AMT / 11, 0) WHERE ORDER_ID = ?", orderId);
    }

    long revert(long delivered, int ver) {
        Map<String, Object> c = new LinkedHashMap<>();
        for (String k : List.of("SOURCE_SHIPMENT_ID", "DELIVERY_JUDGMENT_TRIGGER_CD", "DELIVERY_BASIS_SHIPMENT_WAYBILL_ID", "JUDGMENT_DELIVERED_QTY", "JUDGMENT_REQUIRED_QTY", "JUDGMENT_CONTRIBUTING_WAYBILL_CNT",
                "JUDGMENT_CONFIRMED_SHORTAGE_QTY", "JUDGMENT_RESHIP_DELIVERED_QTY", "JUDGMENT_DAMAGE_RESHIP_EXCLUDED_QTY")) c.put(k, null);
        c.putAll(Map.of("BEFORE_STATUS_CD", "DELIVERED", "AFTER_STATUS_CD", "SHIPPED", "STATUS_CHANGE_REASON_CD", "CORRECTION", "STATUS_CORRECTION_TYPE_CD", "ADMIN_ENTRY_ERROR", "STATUS_CHANGE_REASON_CN", "잘못 넣음",
                "AFTER_ORDER_ITEM_ROW_VER", ver, "STATUS_CHANGED_AT", "2026-11-28 10:00:00", "CREATED_AT", "2026-11-28 10:00:0" + ver % 10));
        return hist(delivered, c);
    }

    @Test
    @DisplayName("가마감한 달의 배송 완료는 다음 열린 달에 원래 달을 적어 넣음. 열린 달이 없으면 넣지 않음")
    void closedMonth() {
        preClose("202611");
        assertThatThrownBy(() -> service.recognize(1, NOV, w -> { })).isInstanceOf(RevenueService.UnclearException.class).hasMessageContaining("열린 달");
        assertThat(rows()).isZero();
        open("202612");
        service.recognize(1, NOV, w -> { });
        assertThat(line("RECOGNIZE:5")).containsEntry("RECOGNITION_YM", "202612").containsEntry("ORIGINAL_RECOGNITION_YM", "202611");
    }

    @Test
    @DisplayName("장부를 열기 전 판매의 반품은 매출을 만들지 않고 이행 조정 한 줄만 적음 (WC-461 A)")
    void beforeTheBooks() {
        jdbc.update("UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET CLOSING_YM = '202612' WHERE CLOSING_YM = '202611'");
        assertThat(service.recognize(1, YearMonth.of(2026, 12), w -> { })).isZero();
        assertThat(service.recognize(7, YearMonth.of(2026, 12), w -> { })).isZero();
        long id = claim(7, 9, 1, "2026-12-02 09:00:00");
        assertThat(service.pendingOrders(LocalDateTime.of(2026, 9, 1, 0, 0), YearMonth.of(2026, 12), 0, 100)).contains(7L).doesNotContain(1L);
        assertThat(service.recognize(7, YearMonth.of(2026, 12), w -> { })).isOne();
        Map<String, Object> adjustment = line("PRE_OPENING_RETURN:" + id);
        assertThat(adjustment).containsEntry("REVENUE_EVENT_CD", "PRE_OPENING_RETURN")
                .containsEntry("ORIGINAL_RECOGNITION_YM", "202611").containsEntry("RECOGNITION_YM", "202612");
        assertThat(adjustment.get("ORIGINAL_REVENUE_LEDGER_ID")).isNull();
        assertThat(adjustment.get("COST_AMT")).isNull();
        assertThat(n(adjustment, "ORDER_ITEM_STATUS_HIST_ID")).isEqualTo(38);
        assertThat(n(adjustment, "NET_REVENUE_AMT")).isEqualTo(-29000);
        assertThat(service.recognize(7, YearMonth.of(2026, 12), w -> { })).isZero();
        assertThat(rows()).isOne();
        service.aggregateOpenMonths();
        List<SettlementViews.Revenue> monthly = settlement.findRevenues("202612");
        assertThat(monthly).hasSize(1);
        assertThat(monthly.getFirst().preOpeningReturnAmt).isEqualTo(-29000);
        assertThat(monthly.getFirst().returnAmt).isEqualTo(-29000);
        assertThat(monthly.getFirst().netSalesAmt).isEqualTo(-29000);
    }

    @Test
    @DisplayName("장부를 열기 전에 배송 완료와 반품이 모두 끝난 상품은 다시 빼지 않음. 연 뒤에 처음 적은 지난달 배송 완료는 열린 달에 넣음")
    void aroundTheStart() {
        jdbc.update("UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET CLOSING_YM = '202612' WHERE CLOSING_YM = '202611'");
        claim(7, 8, 1, "2026-11-27 14:00:00");
        assertThat(service.recognize(7, YearMonth.of(2026, 12), w -> { })).isZero();
        jdbc.update("UPDATE ORD_ORDER_ITEM_STATUS_HIST SET CREATED_AT = '2026-12-01 09:00:00' WHERE ORDER_ITEM_STATUS_HIST_ID = 38");
        assertThat(service.recognize(7, YearMonth.of(2026, 12), w -> { })).isEqualTo(1);
        assertThat(line("RECOGNIZE:38")).containsEntry("RECOGNITION_YM", "202612").containsEntry("ORIGINAL_RECOGNITION_YM", "202611");
    }

    @Test
    @DisplayName("월 매출은 원장의 합계이고, 원가를 모르는 줄이 있으면 원가 합계를 비움. 가마감한 달은 다시 만들지 않음")
    void monthlyRevenue() {
        claim(7, 8, 1, "2026-11-27 14:00:00");
        service.recognize(1, NOV, w -> { });
        service.recognize(7, NOV, w -> { });
        assertThat(service.aggregateOpenMonths()).isEqualTo(1);
        assertThat(service.aggregateOpenMonths()).isEqualTo(1);
        assertThat(one("SELECT SUM(NET_REVENUE_AMT) FROM SCM_SETTLEMENT_MONTHLY_REVENUE WHERE RECOGNITION_YM = '202611'"))
                .isEqualTo(one("SELECT SUM(NET_REVENUE_AMT) FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE RECOGNITION_YM = '202611'"));
        assertThat(one("SELECT SUM(RETURN_REVENUE_AMT) FROM SCM_SETTLEMENT_MONTHLY_REVENUE WHERE RECOGNITION_YM = '202611'")).isEqualTo(one("SELECT SUM(NET_REVENUE_AMT) FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE RECOGNITION_YM = '202611' AND REVENUE_EVENT_CD = 'RETURN'")).isNegative();
        assertThat(one("SELECT COUNT(*) FROM SCM_SETTLEMENT_MONTHLY_REVENUE WHERE RECOGNITION_YM = '202611' AND BRAND_ID IS NOT NULL AND COST_AMT IS NOT NULL")).isZero();
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_REVENUE WHERE RECOGNITION_YM = '202611'");
        preClose("202611");
        assertThat(service.aggregateOpenMonths()).isZero();
        assertThat(one("SELECT COUNT(*) FROM SCM_SETTLEMENT_MONTHLY_REVENUE WHERE RECOGNITION_YM = '202611'")).isZero();
    }
}
