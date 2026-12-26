package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 실제 매퍼를 CTE 자료로 실행한다. 주문 원장과 출고 원장은 변경하지 않는다. */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class SupplyOverdueCountBoundaryTest {
    @Autowired JdbcTemplate jdbc;

    private long count(int partialShipped) throws Exception {
        var config = new Configuration();
        String resource = "mapper/admin/AdminHomeMapper.xml";
        try (var in = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, config, resource, config.getSqlFragments()).parse();
        }
        LocalDate today = LocalDate.of(2026, 12, 27);
        String sql = config.getMappedStatement("com.shop.admin.home.AdminHomeMapper.countSupplyOverdue")
                .getBoundSql(Map.of("today", today)).getSql();
        String fixtures = "WITH ORD_ORDER AS (SELECT 1 ORDER_ID), ORD_ORDER_DETAIL AS (SELECT 1 ORDER_ID), "
                + "ORD_ORDER_ITEM AS (SELECT 1 ORDER_ITEM_ID, 1 ORDER_ID UNION ALL SELECT 2, 1 UNION ALL SELECT 3, 1"
                + " UNION ALL SELECT 4, 1 UNION ALL SELECT 5, 1 UNION ALL SELECT 6, 1 UNION ALL SELECT 7, 1 UNION ALL SELECT 8, 1), "
                + "ORD_ORDER_ITEM_DETAIL AS ("
                + "SELECT 1 ORDER_ITEM_ID, 'PAID' ORDER_ITEM_STATUS_CD, DATE('2026-12-26') SUPPLY_ACTION_DUE_DT, 3 ORDER_QTY, 0 CANCELED_QTY"
                + " UNION ALL SELECT 2, 'SHIPPED', DATE('2026-12-26'), 5, 1"
                + " UNION ALL SELECT 3, 'PAID', DATE('2026-12-27'), 1, 0"
                + " UNION ALL SELECT 4, 'SHIPMENT_REQUESTED', DATE('2026-12-28'), 1, 0"
                + " UNION ALL SELECT 5, 'CANCELED', DATE('2026-12-26'), 1, 0"
                + " UNION ALL SELECT 6, 'SHIPPED', DATE('2026-12-26'), 2, 0"
                + " UNION ALL SELECT 7, 'PAID', DATE('2026-12-26'), 2, 2"
                + " UNION ALL SELECT 8, 'PAID', NULL, 1, 0), "
                + "DLV_SHIPMENT_REQUEST_ITEM AS (SELECT 2 ORDER_ITEM_ID, 'ORDER' SHIPMENT_REQUEST_REASON_CD, "
                + partialShipped + " SHIPPED_QTY UNION ALL SELECT 2, 'ORDER', 1"
                + " UNION ALL SELECT 2, 'ACCIDENT_RESHIPMENT', 100 UNION ALL SELECT 6, 'ORDER', 2) ";
        return jdbc.queryForObject(fixtures + sql, Long.class, today);
    }

    // 근거: ord_content.py OC-247 A·OC-257 A — 지난 기한의 미출고 상품 수, 주문 원인 출고만 합산하고 재발송 제외.
    @Test
    void countsItemsRatherThanOrdersOrQuantityAndExcludesTodayAndTerminalStates() throws Exception {
        // 같은 주문의 상품 둘: 미출고 3개와 일부 출고 후 남은 2개여도 건수는 2다.
        assertThat(count(1)).isEqualTo(2L);
    }

    // 근거: ord_content.py OC-257 A — 주문 수량−취소 수량−주문 원인 출고 누계가 0이면 미출고에서 제외.
    @Test
    void completingRemainingShipmentRemovesOnlyThatItemOnReread() throws Exception {
        assertThat(count(1)).isEqualTo(2L);
        assertThat(count(3)).isEqualTo(1L);
    }
}
