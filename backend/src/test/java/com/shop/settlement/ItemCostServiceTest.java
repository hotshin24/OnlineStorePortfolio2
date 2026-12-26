package com.shop.settlement;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 재고 원장과 매출 원장에서 품목 월 원가를 만든다. 시험 자료의 재고 원장은 모두 11월이라 12월을 처음 여는 달로 삼는다. 넣은 행은 시험마다 되돌린다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class ItemCostServiceTest {

    static final YearMonth DEC = YearMonth.of(2026, 12), JAN = YearMonth.of(2027, 1);
    static final String PHYSICAL = "(SELECT COALESCE(SUM(g.PHYSICAL_TOTAL_DELTA_QTY), 0) FROM INV_STOCK_LEDGER g JOIN INV_STOCK s ON s.STOCK_ID = g.STOCK_ID WHERE s.SKU_ID = c.SKU_ID AND g.BUSINESS_DT < ? AND g.STOCK_LEDGER_REASON_CD NOT IN ('TRANSFER_OUT', 'TRANSFER_IN'))";

    @Autowired ItemCostService service;
    @Autowired JdbcTemplate jdbc;

    long sku, other;

    @BeforeEach
    void open() {
        sku = one("SELECT SKU_ID FROM INV_STOCK WHERE STOCK_ID = 4");
        other = one("SELECT SKU_ID FROM INV_STOCK WHERE STOCK_ID = 1");
        // 이 시험의 첫 달은 12월이다. 모두 시험 트랜잭션 안에서만 비우고 되돌린다.
        jdbc.update("DELETE FROM SCM_SETTLEMENT_ITEM_MONTHLY_COST");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_OPENING_BALANCE WHERE OPENING_BALANCE_TYPE_CD = 'ITEM_COST'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_CLOSING_REOPENING");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_VAT");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_JOURNAL_SUMMARY");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_BALANCE ORDER BY BALANCE_YM DESC");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_CLOSING");
        month("202612");
    }

    void month(String ym) { jdbc.update("INSERT INTO SCM_SETTLEMENT_MONTHLY_CLOSING (CLOSING_YM, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'TEST')", ym); }

    long one(String sql, Object... a) { return jdbc.queryForObject(sql, Long.class, a); }

    /** 창고에 있던 수량으로 처음 값을 넣는다. 한 품목만 배송 중을 더한다 */
    void opening(long transitSku, int transit) {
        jdbc.update("INSERT INTO SCM_SETTLEMENT_OPENING_BALANCE (OPENING_BALANCE_TYPE_CD, BASE_DT, OPENING_BALANCE_STATUS_CD, SKU_ID, OPENING_QTY, UNIT_COST_AMT, OPENING_AMT, OPENING_BALANCE_BASIS_CD, BASIS_CN,"
                + " REGISTERED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT 'ITEM_COST', '2026-12-01', 'APPROVED', x.SKU_ID, x.Q, 20000, x.Q * 20000, 'PURCHASE_EVIDENCE', 'TEST', 1, 3, '2026-12-01', 'SYSTEM', 'TEST'"
                + " FROM (SELECT s.SKU_ID, SUM(g.PHYSICAL_TOTAL_DELTA_QTY) + IF(s.SKU_ID = ?, ?, 0) Q FROM INV_STOCK_LEDGER g JOIN INV_STOCK s ON s.STOCK_ID = g.STOCK_ID WHERE g.BUSINESS_DT < '2026-12-01' AND g.STOCK_LEDGER_REASON_CD NOT IN ('TRANSFER_OUT', 'TRANSFER_IN') GROUP BY s.SKU_ID) x", transitSku, transit);
        // 시험 자료에서 12-01에 정말 배송 중인 상품
        add("SELECT r.SKU_ID, SUM(i.NET_SHIPPED_QTY) Q FROM DLV_SHIPMENT h JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_ID = h.SHIPMENT_ID JOIN DLV_SHIPMENT_WAYBILL_ITEM i ON i.SHIPMENT_WAYBILL_ID = w.SHIPMENT_WAYBILL_ID"
                + " JOIN DLV_SHIPMENT_REQUEST_ITEM r ON r.SHIPMENT_REQUEST_ITEM_ID = i.SHIPMENT_REQUEST_ITEM_ID JOIN DLV_SHIPMENT_REQUEST q ON q.SHIPMENT_REQUEST_ID = r.SHIPMENT_REQUEST_ID WHERE h.SHIPPED_AT < '2026-12-01'"
                + " AND q.SHIPMENT_REQUEST_REASON_CD = 'ORDER' AND r.SKU_ID IS NOT NULL AND i.NET_SHIPPED_QTY > 0 AND NOT EXISTS (SELECT 1 FROM ORD_ORDER_ITEM_STATUS_HIST t WHERE t.ORDER_ITEM_ID = r.ORDER_ITEM_ID"
                + " AND t.AFTER_STATUS_CD = 'DELIVERED' AND t.CREATED_AT < '2026-12-01') GROUP BY r.SKU_ID");
    }

    void add(String skuQty, Object... a) {
        jdbc.update("UPDATE SCM_SETTLEMENT_OPENING_BALANCE b JOIN (" + skuQty + ") x ON x.SKU_ID = b.SKU_ID SET b.OPENING_AMT = (b.OPENING_QTY + x.Q) * 20000, b.OPENING_QTY = b.OPENING_QTY + x.Q", a);
    }

    /** 있는 줄을 본떠 몇 칸만 바꾼 줄을 넣는다 */
    void copy(String table, String where, Map<String, String> change) {
        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND EXTRA NOT LIKE '% GENERATED' AND EXTRA NOT LIKE '%auto_increment%'", String.class, table)
                .stream().toList();
        jdbc.update("INSERT INTO " + table + " (" + String.join(", ", cols) + ") SELECT " + String.join(", ", cols.stream().map(c -> change.getOrDefault(c, c)).toList()) + " FROM " + table + " WHERE " + where);
    }

    /** 있는 원장 줄을 본떠 다른 날의 줄을 넣는다 */
    void ledger(long like, String key, String day) {
        copy("INV_STOCK_LEDGER", "STOCK_LEDGER_ID = " + like, Map.of("LEDGER_KEY_VAL", "'" + key + "'", "BUSINESS_DT", "'" + day + "'", "CREATED_AT", "'" + day + "'"));
    }

    /** 한 상품만 든 상자 하나. 11월에 배송 완료된 것 */
    Map<String, Object> box() {
        return jdbc.queryForMap("SELECT w.SHIPMENT_WAYBILL_ID W, r.SKU_ID S, i.NET_SHIPPED_QTY Q, r.ORDER_ITEM_ID I FROM DLV_SHIPMENT_WAYBILL w JOIN DLV_SHIPMENT_WAYBILL_ITEM i ON i.SHIPMENT_WAYBILL_ID = w.SHIPMENT_WAYBILL_ID"
                + " JOIN DLV_SHIPMENT_REQUEST_ITEM r ON r.SHIPMENT_REQUEST_ITEM_ID = i.SHIPMENT_REQUEST_ITEM_ID JOIN DLV_SHIPMENT_REQUEST q ON q.SHIPMENT_REQUEST_ID = r.SHIPMENT_REQUEST_ID"
                + " WHERE q.SHIPMENT_REQUEST_REASON_CD = 'ORDER' AND r.SKU_ID IS NOT NULL AND i.NET_SHIPPED_QTY > 0 AND EXISTS (SELECT 1 FROM ORD_ORDER_ITEM_STATUS_HIST t WHERE t.ORDER_ITEM_ID = r.ORDER_ITEM_ID"
                + " AND t.AFTER_STATUS_CD = 'DELIVERED' AND t.CREATED_AT < '2026-12-01')"
                + " AND EXISTS (SELECT 1 FROM ORD_ORDER_ITEM_DETAIL d WHERE d.ORDER_ITEM_ID = r.ORDER_ITEM_ID AND d.CANCELED_QTY + d.RETURNED_QTY < d.ORDER_QTY) ORDER BY w.SHIPMENT_WAYBILL_ID, r.ORDER_ITEM_ID LIMIT 1");
    }

    void lose(Object waybillId) {
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL SET SHIPMENT_WAYBILL_STATUS_CD = 'LOST', STATUS_EVENT_OCCURRED_AT = '2026-12-05', DELIVERED_AT = NULL, MANUAL_DELIVERY_INPUT_AT = NULL,"
                + " MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID = NULL, MANUAL_DELIVERY_BASIS_CN = NULL, DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL = NULL, DELIVERY_EVIDENCE_LOCATION_NM = NULL,"
                + " DELIVERY_HANDOVER_METHOD_CD = NULL, DELIVERY_EVIDENCE_PROOF_REF_VAL = NULL WHERE SHIPMENT_WAYBILL_ID = ?", waybillId);
    }

    long sale(String key, String ym, long skuId, int qty, Long original) {
        jdbc.update("INSERT INTO SCM_SETTLEMENT_REVENUE_LEDGER (LEDGER_KEY_VAL, REVENUE_EVENT_CD, RECOGNITION_YM, ORIGINAL_RECOGNITION_YM, OCCURRED_AT, ORIGINAL_REVENUE_LEDGER_ID, RECOGNIZED_QTY, SALES_CHANNEL_CD, TAXATION_TYPE_CD,"
                + " BRAND_ID, SKU_ID, ORDER_ID, ORDER_NO, ORDER_ITEM_ID, CREATED_BY_TYPE_CD, CREATED_BY) SELECT ?, ?, ?, '202612', '2026-12-10', ?, ?, 'PC', 'TAXABLE', (SELECT MIN(BRAND_ID) FROM PRD_BRAND), ?, i.ORDER_ID, o.ORDER_NO, i.ORDER_ITEM_ID,"
                + " 'SYSTEM', 'TEST' FROM ORD_ORDER_ITEM i JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE i.ORDER_ITEM_ID = 2", key, original == null ? "RECOGNITION" : "RECOGNITION_REVERSAL", ym, original, qty, skuId);
        return one("SELECT LAST_INSERT_ID()");
    }

    Map<String, Object> cost(String ym, long skuId) { return jdbc.queryForMap("SELECT * FROM SCM_SETTLEMENT_ITEM_MONTHLY_COST WHERE COST_YM = ? AND SKU_ID = ?", ym, skuId); }

    static long n(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    /** 창고 수량 = 월말 − 배송 중 */
    void physicalMatches(String ym, String next) {
        assertThat(jdbc.queryForList("SELECT c.SKU_ID FROM SCM_SETTLEMENT_ITEM_MONTHLY_COST c WHERE c.COST_YM = ? AND c.CLOSING_QTY - c.IN_TRANSIT_QTY <> " + PHYSICAL, Long.class, ym, next)).isEmpty();
    }

    @Test
    @DisplayName("첫 달: 처음 값의 배송 중 1개와 이 달에 떠난 1개가 모두 매출이 되면 배송 중 0. 비주문 출고는 기타. 원장의 원가를 채우고, 두 번 돌려도 같음. 다음 달은 앞 달을 이어받고 반품은 처음 단가로")
    void months() {
        opening(sku, 1);
        ledger(11, "S20:SHIP", "2026-12-03");
        ledger(26, "S20:NON_ORDER", "2026-12-04");
        long sold = sale("S20:SOLD", "202612", sku, 2, null);
        long before = one("SELECT SUM(OPENING_QTY) FROM SCM_SETTLEMENT_OPENING_BALANCE WHERE SKU_ID = ?", sku), nonOrder = -one("SELECT PHYSICAL_TOTAL_DELTA_QTY FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID = 26");
        int rows = service.prepare(DEC);
        Map<String, Object> c = cost("202612", sku);
        long moving = n(c, "IN_TRANSIT_QTY");   // 시험 자료에서 계속 배송 중인 것
        assertThat(List.of(n(c, "OPENING_QTY"), n(c, "SOLD_QTY"), n(c, "OTHER_OUT_QTY"), n(c, "CLOSING_QTY"))).containsExactly(before, 2L, 0L, before - 2);
        assertThat(List.of(n(c, "COST_OF_GOODS_SOLD_AMT"), n(c, "CLOSING_AMT"))).containsExactly(40_000L, (before - 2) * 20_000);
        assertThat(c).containsEntry("OPENING_BASIS_CD", "OPENING_BALANCE").containsEntry("COST_BASIS_STATUS_CD", "CONFIRMED");
        assertThat(n(cost("202612", other), "OTHER_OUT_AMT")).isEqualTo(nonOrder * 20_000);
        assertThat(one("SELECT COST_AMT FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE REVENUE_LEDGER_ID = ?", sold)).isEqualTo(40_000);
        physicalMatches("202612", "2027-01-01");
        assertThat(service.prepare(DEC)).isEqualTo(rows);
        assertThat(n(cost("202612", sku), "CLOSING_AMT")).isEqualTo((before - 2) * 20_000);

        month("202701");
        ledger(8, "S20:INBOUND", "2027-01-05");   // 입고 원가 행이 있으면 그 단가, 없으면 모르는 원가
        long returned = sale("S20:BACK", "202701", sku, -1, sold);
        ledger(35, "S20:RETURN", "2027-01-06");
        jdbc.update("UPDATE INV_STOCK_LEDGER SET STOCK_ID = 4 WHERE LEDGER_KEY_VAL = 'S20:RETURN'");
        service.prepare(JAN);
        Map<String, Object> j = cost("202701", sku);
        assertThat(n(j, "OPENING_QTY")).isEqualTo(before - 2);
        assertThat(List.of(n(j, "SOLD_QTY"), n(j, "OTHER_OUT_QTY"), n(j, "IN_TRANSIT_QTY"))).containsExactly(-1L, 0L, moving);
        physicalMatches("202701", "2027-02-01");
        if ("UNKNOWN".equals(j.get("COST_BASIS_STATUS_CD"))) assertThat(j.get("CLOSING_AMT")).isNull();
        else assertThat(one("SELECT COST_AMT FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE REVENUE_LEDGER_ID = ?", returned)).isEqualTo(-20_000);
    }

    @Test
    @DisplayName("그 달에 넣은 기초 재고는 모르는 원가라 금액을 비움. 0원이 아님")
    void openingStock() {
        opening(0, 0);
        ledger(4, "S20:OPENING", "2026-12-02");
        service.prepare(DEC);
        Map<String, Object> c = cost("202612", sku);
        assertThat(c).containsEntry("COST_BASIS_STATUS_CD", "UNKNOWN");
        assertThat(java.util.Arrays.asList(c.get("CLOSING_AMT"), c.get("AVERAGE_UNIT_COST_AMT"), c.get("OPENING_AMT"))).containsOnlyNulls();
        assertThat(n(c, "INBOUND_QTY")).isPositive();
        physicalMatches("202612", "2027-01-01");
    }

    @Test
    @DisplayName("처음 값이 없거나, 떠난 것보다 많이 팔렸으면 품목을 알리고 아무것도 남기지 않음. 가마감한 달은 거절")
    void refused() {
        assertThatThrownBy(() -> service.prepare(DEC)).isInstanceOf(BusinessException.class).hasMessageContaining("승인된 처음 값이 없습니다");
        opening(0, 0);
        long l = sale("S20:SOLD", "202612", sku, 1, null);
        assertThatThrownBy(() -> service.prepare(DEC)).hasMessageContaining("SKU " + sku + ": 떠난 수, 판 수, 배송 중이 맞지 않습니다");
        assertThat(one("SELECT COUNT(*) FROM SCM_SETTLEMENT_ITEM_MONTHLY_COST")).isZero();
        jdbc.update("DELETE FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE REVENUE_LEDGER_ID = ?", l);
        jdbc.update("UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET SETTLEMENT_CLOSING_STATUS_CD = 'PRE_CLOSED', ACCOUNTING_POLICY_VER = 'TEMP-1', CLOSING_VERSION_NO = 1, PRE_CLOSED_AT = NOW(6) WHERE CLOSING_YM = '202612'");
        assertThatThrownBy(() -> service.prepare(DEC)).hasMessageContaining("미마감인 달만");
    }

    @Test
    @DisplayName("배송 완료 전에 잃어버린 상자는 배송 중에서 빠져 기타가 되고 창고 수량과 맞음")
    void lost() {
        Map<String, Object> w = box();
        opening(0, 0);
        // 한 상자에 여러 상품이 있을 수 있어 그 상자의 상품마다 배송 중을 더한다
        add("SELECT r.SKU_ID, SUM(i.NET_SHIPPED_QTY) Q FROM DLV_SHIPMENT_WAYBILL_ITEM i JOIN DLV_SHIPMENT_REQUEST_ITEM r ON r.SHIPMENT_REQUEST_ITEM_ID = i.SHIPMENT_REQUEST_ITEM_ID WHERE i.SHIPMENT_WAYBILL_ID = ? GROUP BY r.SKU_ID", w.get("W"));
        lose(w.get("W"));
        service.prepare(DEC);
        Map<String, Object> c = cost("202612", n(w, "S"));
        assertThat(n(c, "OTHER_OUT_QTY")).isEqualTo(n(w, "Q"));
        physicalMatches("202612", "2027-01-01");
    }

    /** 11월에 떠났고 배송 완료는 정산을 연 뒤에 적힌 상자. 매출 줄이 아직 없으니 배송 중이다 */
    Map<String, Object> moving() {
        Map<String, Object> w = box();
        // 이 상품의 시연용 배송 매출이 있으면 배송 중인 상황을 만들 수 없다. 해당 줄만 시험 안에서 비운다.
        jdbc.update("DELETE FROM SCM_SETTLEMENT_FREIGHT_COST_ALLOCATION WHERE REVENUE_LEDGER_ID IN"
                + " (SELECT REVENUE_LEDGER_ID FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_ITEM_ID = ?)", w.get("I"));
        jdbc.update("DELETE FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_ITEM_ID = ? ORDER BY REVENUE_LEDGER_ID DESC", w.get("I"));
        jdbc.update("UPDATE ORD_ORDER_ITEM_STATUS_HIST SET CREATED_AT = '2026-12-20' WHERE ORDER_ITEM_ID = ? AND AFTER_STATUS_CD = 'DELIVERED'", w.get("I"));
        opening(0, 0);
        service.prepare(DEC);
        assertThat(n(cost("202612", n(w, "S")), "IN_TRANSIT_QTY")).isGreaterThanOrEqualTo(n(w, "Q"));
        month("202701");
        return w;
    }

    /** 1월의 일이 12월의 숫자를 바꾸지 않고, 1월에는 배송 중이 move만큼 줄고 기타가 other만큼 늘어남 */
    void onlyJanuary(Map<String, Object> w, long move, long other) {
        long before = n(cost("202612", n(w, "S")), "IN_TRANSIT_QTY");
        service.prepare(DEC);
        Map<String, Object> d = cost("202612", n(w, "S"));
        assertThat(List.of(n(d, "IN_TRANSIT_QTY"), n(d, "OTHER_OUT_QTY"))).as("12월은 언제 계산해도 같음").containsExactly(before, 0L);
        service.prepare(JAN);
        Map<String, Object> j = cost("202701", n(w, "S"));
        assertThat(List.of(n(j, "IN_TRANSIT_QTY"), n(j, "OTHER_OUT_QTY"))).containsExactly(before - move, other);
        physicalMatches("202612", "2027-01-01");
        physicalMatches("202701", "2027-02-01");
    }

    @Test
    @DisplayName("두 달에 걸친 미수령 환불: 12월에 떠난 상품을 1월에 재발송하지 않고 환불하면 1월에만 기타가 됨")
    void refundedNextMonth() {
        Map<String, Object> w = moving();
        long line = one("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE ORDER_ITEM_ID = ? ORDER BY 1 LIMIT 1", w.get("I"));
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET CANCELED_QTY = CANCELED_QTY + 1, ORDER_ITEM_STATUS_CD = IF(CANCELED_QTY = ORDER_QTY, 'CANCELED', ORDER_ITEM_STATUS_CD) WHERE ORDER_ITEM_ID = ?", w.get("I"));
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL_ITEM SET CANCELED_INSTEAD_OF_RESHIPMENT_QTY = 1 WHERE SHIPMENT_WAYBILL_ID = ? AND SHIPMENT_REQUEST_ITEM_ID = ?", w.get("W"), line);
        copy("PAY_REFUND_REQUEST", "REFUND_REQUEST_ID = 4", Map.of("REFUND_REQUEST_KEY_VAL", "'MISSING_REFUND:" + w.get("W") + ":" + line + ":1'", "CREATED_AT", "'2027-01-03'"));
        onlyJanuary(w, 1, 1);
    }

    @Test
    @DisplayName("두 달에 걸친 출고 확정 무효: 1월에 창고로 되돌아온 것이라 기타는 두 달 모두 0")
    void voidedNextMonth() {
        Map<String, Object> w = moving();
        long shipped = one("SELECT g.STOCK_LEDGER_ID FROM INV_STOCK_LEDGER g JOIN INV_STOCK s ON s.STOCK_ID = g.STOCK_ID JOIN DLV_SHIPMENT_REQUEST_ITEM r ON r.SHIPMENT_REQUEST_ID = g.SHIPMENT_REQUEST_ID AND r.SKU_ID = s.SKU_ID"
                + " WHERE r.ORDER_ITEM_ID = ? AND g.STOCK_LEDGER_REASON_CD = 'SALES_SHIPMENT'", w.get("I"));
        copy("INV_STOCK_LEDGER", "STOCK_LEDGER_ID = " + shipped, Map.of("LEDGER_KEY_VAL", "'REVERSAL:S20'", "BUSINESS_DT", "'2027-01-02'", "CREATED_AT", "'2027-01-02'", "NORMAL_DELTA_QTY", "-NORMAL_DELTA_QTY",
                "REVERSED_STOCK_LEDGER_ID", String.valueOf(shipped), "REASON_NOTE_CN", "'TEST'"));
        onlyJanuary(w, n(w, "Q"), 0);
    }
}
