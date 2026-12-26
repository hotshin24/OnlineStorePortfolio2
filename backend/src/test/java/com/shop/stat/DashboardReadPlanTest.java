package com.shop.stat;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.dashboard.AdminDashboardService;
import com.shop.common.web.BusinessException;
import com.shop.stat.service.SeasonStatService;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 대시보드 둘의 새 조회가 모든 갈래에서 돌고, 큰 자료에서 색인을 쓰는지. 값이 맞는지는 만든 사람이 아닌 쪽(시즌 14번, 재고 13번)의 시험이 본다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@SuppressWarnings("unchecked")
class DashboardReadPlanTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired SeasonStatService seasons;
    @Autowired AdminDashboardService dashboards;
    @Autowired SqlSessionFactory sessions;

    @AfterEach
    void clean() { jdbc.update("DELETE FROM PRD_SKU_SALES_DAILY_STAT WHERE CREATED_BY = 'plan-test'"); }

    @Test
    @DisplayName("시즌: 상품 판매 통계만 볼 수 있으면 목표를 가리고, 실적은 셋을 뺀 값이며 달성률은 없다. 시즌 수는 1~12")
    void season() {
        Map<String, Object> all = seasons.seasons(1, 12);
        assertThat(all).containsEntry("targetVisible", true).containsEntry("targetBasis", "UNDECIDED");
        assertThat((List<Map<String, Object>>) all.get("seasons")).isNotEmpty().allSatisfy(s -> {
            if (s.get("orderAmt") == null) assertThat(s).as("판매 자료가 없는 시즌").containsEntry("canceledAmt", null).containsEntry("returnedAmt", null).containsEntry("actualAmt", null).containsEntry("firstSalesDt", null);
            else assertThat((long) s.get("actualAmt")).isEqualTo((long) s.get("orderAmt") - (long) s.get("canceledAmt") - (long) s.get("returnedAmt"));
            assertThat(s.keySet()).noneMatch(k -> k.toLowerCase().contains("rate") || k.endsWith("Rt"));
        });
        assertThat((List<Map<String, Object>>) seasons.seasons(21, 12).get("seasons")).as("상품 마스터 권한이 없는 관리자").allSatisfy(s -> assertThat(s.get("targetAmt")).isNull());
        for (int bad : new int[]{0, 13}) assertThatThrownBy(() -> seasons.seasons(1, bad)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("재고·물류: 전체 담당과 창고 하나 담당, 기간 7·14·30일이 모두 돌고 다른 기간은 거절한다")
    void inventory() {
        for (long admin : new long[]{1, 21}) for (int days : new int[]{7, 14, 30}) {
            Map<String, Object> s = dashboards.dashboard(admin, "inventory", days).sections();
            assertThat(s).containsEntry("trendDays", days).containsKeys("stockShare", "shortage", "shortageCnt", "stages");
            assertThat((List<?>) s.get("trend")).hasSize(days);
            assertThat((Map<String, Object>) s.get("todo")).containsKey("OVERDUE");
        }
        assertThatThrownBy(() -> dashboards.dashboard(1, "inventory", 9)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("실행계획: 상품 판매 집계 6만 줄에서 시즌 합계는 (상품, 날짜) 색인으로 찾는다. 재고와 출고의 계획도 적어 둔다")
    void plan() {
        jdbc.update("INSERT /*+ SET_VAR(cte_max_recursion_depth = 5000) */ IGNORE INTO PRD_SKU_SALES_DAILY_STAT (SALES_DT, SKU_ID, STYLE_ID, STYLE_COLOR_ID, ORDER_QTY, ORDER_AMT, CANCELED_QTY, CANCELED_AMT, RETURNED_QTY, RETURNED_AMT, AGGREGATED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " WITH RECURSIVE n AS (SELECT 1 AS i UNION ALL SELECT i + 1 FROM n WHERE i < 3000)"
                + " SELECT DATE('2026-10-01') - INTERVAL n.i DAY, k.SKU_ID, c.STYLE_ID, k.STYLE_COLOR_ID, 2, 200000, 0, 0, 0, 0, NOW(6), 'BATCH', 'plan-test' FROM n JOIN PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID");
        jdbc.queryForList("ANALYZE TABLE PRD_SKU_SALES_DAILY_STAT");
        Map<String, Object> args = new HashMap<>();
        args.put("seasonIds", List.of(jdbc.queryForObject("SELECT SEASON_ID FROM PRD_STYLE ORDER BY STYLE_ID LIMIT 1", Long.class)));
        args.put("storedTo", LocalDate.of(2026, 12, 5));
        args.put("returnsSince", null);
        args.put("warehouseIds", List.of(1L));
        args.put("by", "CATEGORY");
        args.put("from", LocalDateTime.of(2026, 11, 7, 0, 0));
        args.put("to", LocalDateTime.of(2026, 12, 7, 0, 0));
        assertThat(explain("com.shop.stat.mapper.SeasonStatMapper.sumStored", args)).contains("IX_PRD_SKU_SALES_DAILY_STAT_STYLE_ID");
        for (String id : List.of("stockShare", "shortage", "countAwaitingDispatch", "logisticsTrend")) explain("com.shop.admin.dashboard.AdminDashboardMapper." + id, args);
        long t = System.nanoTime();
        seasons.seasons(1, 12);
        System.out.println("[시간] 시즌 12개 " + (System.nanoTime() - t) / 1_000_000 + "ms, 집계 " + jdbc.queryForObject("SELECT COUNT(*) FROM PRD_SKU_SALES_DAILY_STAT", Long.class) + "줄");
    }

    @Test
    @DisplayName("BI: 일별 KPI·전월 누적·연간 목표를 조회하고 일별 집계의 실행계획을 남긴다")
    void businessIntelligence() {
        Map<String, Object> sections = dashboards.dashboard(1, "stats", null).sections();
        assertThat((List<?>) sections.get("kpiTrend")).hasSize(14);
        assertThat((List<?>) sections.get("cumulative")).isNotEmpty();
        assertThat(sections).containsKey("annual");
        assertThat((List<?>) ((Map<?, ?>) sections.get("paidHourly4Weeks")).get("rows")).hasSize(168);
        Map<String, Object> paidArgs = new HashMap<>();
        paidArgs.put("from", LocalDate.now().minusDays(27).atStartOfDay());
        paidArgs.put("to", LocalDate.now().plusDays(1).atStartOfDay());
        assertThat(explain("com.shop.admin.dashboard.AdminDashboardMapper.paidHourly", paidArgs))
                .contains("IX_ORD_ORDER_PAYMENT_COMPLETED_AT");
        explain("com.shop.admin.dashboard.AdminDashboardMapper.orderStages", Map.of("since", LocalDate.now().minusDays(91).atStartOfDay()));
        Map<String, Object> args = new HashMap<>();
        args.put("from", LocalDate.now().minusDays(90));
        args.put("to", LocalDate.now());
        String plan = explain("com.shop.stat.mapper.StatMapper.findSales", args);
        assertThat(plan).contains("SYS_STAT_DAILY_SALES").doesNotContain("ORD_ORDER");
        long started = System.nanoTime();
        dashboards.dashboard(1, "stats", null);
        long millis = (System.nanoTime() - started) / 1_000_000;
        long orders = jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER", Long.class);
        System.out.println("[BI 시간] 주문 " + orders + "건, " + millis + "ms");
        if (orders >= 1_900_000) assertThat(millis).isLessThan(5_000L);
        else System.out.println("[BI 미검증] 주문 190만 건에 못 미쳐 대용량 5초 판정은 보류");
    }

    private String explain(String id, Map<String, Object> args) {
        var conf = sessions.getConfiguration();
        var bound = conf.getMappedStatement(id).getBoundSql(args);
        Object[] v = bound.getParameterMappings().stream().map(p -> bound.hasAdditionalParameter(p.getProperty()) ? bound.getAdditionalParameter(p.getProperty()) : args.get(p.getProperty())).toArray();
        String plan = String.join("\n", jdbc.queryForList("EXPLAIN ANALYZE " + bound.getSql(), String.class, v));
        System.out.println("[계획] " + id + "\n" + plan);
        return plan;
    }
}
