package com.shop.admin;

import com.shop.admin.dashboard.AdminDashboardMapper;
import com.shop.admin.dashboard.AdminDashboardService;
import com.shop.admin.service.AdminAuthorization;
import com.shop.stat.service.StatService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class DashboardBusinessIntelligenceTest {
    private AdminDashboardService service(LocalDate today, LocalDate missing) {
        AdminAuthorization authz = mock(AdminAuthorization.class);
        when(authz.permissions(1)).thenReturn(List.of("SYS_STAT_SALES:READ"));
        StatService stats = mock(StatService.class);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (LocalDate d = today.withDayOfMonth(1).minusMonths(11); !d.isAfter(today); d = d.plusDays(1)) {
            if (d.equals(missing)) continue;
            rows.add(Map.of("salesDt", d, "netSalesAmt", 80L, "paidAmt", 100L, "refundTotalAmt", 20L, "paidOrderCnt", 2L));
        }
        when(stats.sales(any(), any(), isNull())).thenReturn(rows);
        ZoneId zone = ZoneId.of("Asia/Seoul");
        AdminDashboardMapper mapper = mock(AdminDashboardMapper.class);
        when(mapper.paidHourly(today.minusDays(27).atStartOfDay(), today.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(Map.of("weekday", 1L, "hour", 9L, "paidAmt", 300L, "paidOrderCnt", 2L)));
        return new AdminDashboardService(mapper, authz, null, null, null, null,
                stats, null, null, null, null, null, null, org.mockito.Mockito.mock(com.shop.claim.service.ReturnListService.class, org.mockito.Mockito.RETURNS_DEEP_STUBS), Clock.fixed(today.atTime(12, 0).atZone(zone).toInstant(), zone));
    }

    @Test
    void paidHeatmapHasFourWeeksAndAllHours() {
        Map<String, Object> sections = service(LocalDate.of(2026, 12, 26), null).dashboard(1, "stats", null).sections();
        Map<String, Object> heatmap = (Map<String, Object>) sections.get("paidHourly4Weeks");
        assertThat(heatmap).containsEntry("basis", "결제 금액 기준")
                .containsEntry("from", LocalDate.of(2026, 11, 29)).containsEntry("to", LocalDate.of(2026, 12, 26));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) heatmap.get("rows");
        assertThat(rows.get(9)).containsEntry("paidAmt", 300L).containsEntry("paidOrderCnt", 2L);
        assertThat(rows.getFirst()).containsEntry("paidAmt", 0L);
        assertThat(rows).hasSize(168).allSatisfy(r -> assertThat(r).containsKeys("weekday", "hour", "paidAmt", "paidOrderCnt")
                .doesNotContainKeys("netSalesAmt", "refundAmt"));
    }

    @Test
    void monthEndAndTarget() {
        AdminDashboardService service = service(LocalDate.of(2026, 3, 31), null);
        ReflectionTestUtils.setField(service, "annualTargetAmt", new BigDecimal("8000"));
        Map<String, Object> sections = service.dashboard(1, "stats", null).sections();
        List<Map<String, Object>> cumulative = (List<Map<String, Object>>) sections.get("cumulative");
        assertThat(cumulative).hasSize(31);
        assertThat(cumulative.getLast()).containsEntry("netSalesAmt", 2480L).containsEntry("prevNetSalesAmt", 2240L);
        assertThat((Map<String, Object>) sections.get("annual")).containsEntry("netSalesAmt", 7200L)
                .containsEntry("targetAmt", new BigDecimal("8000")).containsEntry("achievementRt", new BigDecimal("90.00"));
        List<Map<String, Object>> trend = (List<Map<String, Object>>) sections.get("kpiTrend");
        assertThat(trend).hasSize(14);
        assertThat(trend.getLast()).containsEntry("perOrderAmt", 40L).containsEntry("refundAmt", 20L);
    }

    @Test
    void missingDayAndUnsetTargetStayUnknown() {
        Map<String, Object> sections = service(LocalDate.of(2026, 1, 3), LocalDate.of(2026, 1, 2))
                .dashboard(1, "stats", null).sections();
        List<Map<String, Object>> cumulative = (List<Map<String, Object>>) sections.get("cumulative");
        assertThat(cumulative.getFirst()).containsEntry("netSalesAmt", 80L);
        assertThat(cumulative.getLast()).containsEntry("netSalesAmt", null).containsEntry("prevNetSalesAmt", 240L);
        assertThat((Map<String, Object>) sections.get("annual")).containsEntry("netSalesAmt", null)
                .containsEntry("targetAmt", null).containsEntry("achievementRt", null);
        List<Map<String, Object>> trend = (List<Map<String, Object>>) sections.get("kpiTrend");
        assertThat(trend.get(12)).containsEntry("dt", "2026-01-02").containsEntry("paidCnt", null).containsEntry("perOrderAmt", null);
    }
}
