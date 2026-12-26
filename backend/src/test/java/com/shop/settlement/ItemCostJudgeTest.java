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

/**
 * STB-140 독립 판정 (11번). 앞 달 월말과 창고 수량의 대조를 창고 이동, 이동 중 분실, 0개가 된 품목, 뒤늦은 실사로 본다.
 * 창고 수량은 이동 줄을 빼지 않고 원장 전체로 센다. 이동이 끝나면 이동 줄의 합이 0이라 서버의 셈과 같아야 한다. 단가와 금액은 보지 않는다(임시 회계 기준).
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class ItemCostJudgeTest {

    static final YearMonth DEC = YearMonth.of(2026, 12), JAN = YearMonth.of(2027, 1);

    @Autowired ItemCostService service;
    @Autowired JdbcTemplate jdbc;
    final ItemCostServiceTest c = new ItemCostServiceTest();
    long sku;

    @BeforeEach
    void open() {
        c.jdbc = jdbc;
        c.service = service;
        c.open();
        c.opening(0, 0);
        c.month("202701");
        sku = c.other;   // 테스트 데이터의 이동 5(5개 출발, 4개 도착, 1개 분실)의 품목
    }

    void line(long like, String day) { c.ledger(like, "J140:" + like + ":" + day, day); }

    void out(String day) { line(16, day); }

    void in(String day) { line(17, day); }

    void loss(String day) {
        line(18, day);
        line(19, day);
    }

    long all(String before) {
        return c.one("SELECT SUM(g.PHYSICAL_TOTAL_DELTA_QTY) FROM INV_STOCK_LEDGER g JOIN INV_STOCK s ON s.STOCK_ID = g.STOCK_ID WHERE s.SKU_ID = ? AND g.BUSINESS_DT < ?", sku, before);
    }

    /** @param moving 이동 중인 수량. 회사의 것이므로 월말에 든다 */
    void month(String ym, String next, long moving, long otherOut) {
        Map<String, Object> m = c.cost(ym, sku);
        assertThat(ItemCostServiceTest.n(m, "CLOSING_QTY") - ItemCostServiceTest.n(m, "IN_TRANSIT_QTY")).as(ym + " 월말").isEqualTo(all(next) + moving);
        assertThat(ItemCostServiceTest.n(m, "OTHER_OUT_QTY")).as(ym + " 기타").isEqualTo(otherOut);
    }

    @Test
    @DisplayName("12월에 5개 출발, 1월에 4개 도착, 1개 분실 정리: 12월 월말에는 5개가 그대로 있고 1월에만 기타 1개. 대조가 잘못 알리지 않음")
    void lossInNextMonth() {
        out("2026-12-29");
        service.prepare(DEC);
        month("202612", "2027-01-01", 5, 0);
        in("2027-01-03");
        loss("2027-01-05");
        service.prepare(JAN);
        month("202701", "2027-02-01", 0, 1);
        service.prepare(DEC);
        month("202612", "2027-01-01", 5, 0);
    }

    @Test
    @DisplayName("같은 달에 출발, 도착, 분실 정리: 12월에 기타 1개, 1월은 이어받고 기타 0개")
    void lossInSameMonth() {
        out("2026-12-10");
        in("2026-12-12");
        loss("2026-12-15");
        service.prepare(DEC);
        month("202612", "2027-01-01", 0, 1);
        service.prepare(JAN);
        month("202701", "2027-02-01", 0, 0);
    }

    @Test
    @DisplayName("12월 원가를 만든 뒤 분실 정리가 12월 날짜로 늦게 적히면 1월은 그 품목을 알리고 멈춤. 12월을 다시 만들면 풀림")
    void lateLoss() {
        out("2026-12-10");
        in("2026-12-12");
        service.prepare(DEC);
        loss("2026-12-31");
        assertThatThrownBy(() -> service.prepare(JAN)).isInstanceOf(BusinessException.class).hasMessageContaining("SKU " + sku + ":").hasMessageContaining("1건");
        service.prepare(DEC);
        service.prepare(JAN);
        month("202701", "2027-02-01", 0, 0);
    }

    @Test
    @DisplayName("이동 줄만 12월 날짜로 늦게 적히면 회사 전체 수량은 그대로라 알리지 않음")
    void lateMoveOnly() {
        service.prepare(DEC);
        out("2026-12-30");
        service.prepare(JAN);
        month("202701", "2027-02-01", 5, 0);
    }

    /** 12월에 실사로 모두 없어진 품목 */
    void emptied() {
        long q = all("2027-01-01");
        assertThat(q).isPositive();
        for (long k = 0; k < q; k++) c.ledger(19, "J140:EMPTY:" + k, "2026-12-15");
        assertThat(all("2027-01-01")).isZero();
        service.prepare(DEC);
        assertThat(ItemCostServiceTest.n(c.cost("202612", sku), "CLOSING_QTY")).isZero();
    }

    @Test
    @DisplayName("앞 달 월말이 0개인 품목: 창고도 0개면 알리지 않음")
    void emptyItem() {
        emptied();
        service.prepare(JAN);
        month("202701", "2027-02-01", 0, 0);
    }

    @Test
    @DisplayName("앞 달 월말이 0개인 품목에 1개가 12월 날짜로 늦게 적히면 알리고 1월 행을 남기지 않음")
    void emptyItemLate() {
        emptied();
        c.copy("INV_STOCK_LEDGER", "STOCK_LEDGER_ID = 4", Map.of("STOCK_ID", "1", "LEDGER_KEY_VAL", "'J140:LATE'", "BUSINESS_DT", "'2026-12-20'", "CREATED_AT", "'2027-01-05'", "NORMAL_DELTA_QTY", "1"));
        assertThatThrownBy(() -> service.prepare(JAN)).isInstanceOf(BusinessException.class).hasMessageContaining("SKU " + sku + ":");
        assertThat(jdbc.queryForList("SELECT SKU_ID FROM SCM_SETTLEMENT_ITEM_MONTHLY_COST WHERE COST_YM = '202701'", Long.class)).isEqualTo(List.of());
    }

    @Test
    @DisplayName("12월 날짜로 늦게 적힌 분실(−1)도 늘어난 것과 같이 알림")
    void lateDecrease() {
        service.prepare(DEC);
        line(19, "2026-12-20");
        assertThatThrownBy(() -> service.prepare(JAN)).isInstanceOf(BusinessException.class).hasMessageContaining("SKU " + sku + ":");
    }
}
