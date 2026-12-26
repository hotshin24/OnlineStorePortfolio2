package com.shop.admin;

import com.shop.admin.dashboard.AdminDashboardMapper;
import com.shop.admin.dashboard.AdminDashboardService;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.query.AdminQueryService;
import com.shop.order.service.SupplyDeadlineService;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AdminDashboardShipmentScopeTest {
    @Test
    void orderDoneDoesNotExposeShipmentWithoutReadPermission() {
        var authz = mock(AdminAuthorization.class);
        var supply = mock(SupplyDeadlineService.class, RETURNS_DEEP_STUBS);
        when(authz.permissions(7L)).thenReturn(List.of("ORD_ORDER:READ"));
        // 수정 전 메서드에도 같은 무제한 집계 응답을 주어 권한 누락을 검증한다.
        var respondingMapper = mock(AdminDashboardMapper.class, invocation ->
                invocation.getMethod().getName().equals("orderDone")
                        ? Map.of("SHIPPED", 91L, "DELIVERED", 2L, "CONFIRMED", 3L)
                        : org.mockito.Answers.RETURNS_DEFAULTS.answer(invocation));
        var returns = mock(com.shop.claim.service.ReturnListService.class);
        // 근거: C34-041 — 목록의 summary 계약으로 같은 대기 11·지연 3 기대값을 제공한다.
        when(returns.list(any(), eq(1), eq(1))).thenReturn(new com.shop.claim.service.ReturnListService.Page(
                1, 1, 11L, java.time.LocalDate.of(2026, 12, 27), 7,
                new com.shop.claim.service.ReturnListService.Summary(11L, 3L, 0L), List.of()));
        when(supply.list(null, 1, 1).overdueCnt()).thenReturn(2);
        when(supply.list(null, 1, 1).dueTodayCnt()).thenReturn(5);
        var service = new AdminDashboardService(respondingMapper, authz, null, supply,
                null, null, null, null, null, null, null, null, null, returns, Clock.systemUTC());
        var sections = service.dashboard(7L, "orders", null).sections();
        assertThat(sections).containsKey("stageFlow");
        Map<?, ?> flow = (Map<?, ?>) sections.get("stageFlow");
        assertThat(flow.containsKey("dwellHours")).isFalse();
        assertThat(flow.get("returnWaitingItemCnt")).isEqualTo(11L);
        Map<?, ?> delays = (Map<?, ?>) flow.get("delays");
        assertThat(delays.get("supplyOverdueItemCnt")).isEqualTo(2L);
        assertThat(delays.get("returnArrivalLateItemCnt")).isEqualTo(3L);
        assertThat(delays.containsKey("dispatchStalledRequestCnt")).isFalse();
        Map<?, ?> done = (Map<?, ?>) sections.get("done");
        assertThat(done.containsKey("SHIPPED")).isFalse();
        assertThat(done.get("DELIVERED")).isEqualTo(2L);
        verify(authz, never()).warehouseScopes(anyLong());
    }

    @Test
    void orderDonePassesWarehouseScopesAndKeepsAuthorizedShipmentCount() {
        for (List<Long> scopes : List.of(List.of(3L, 8L), List.<Long>of(), List.of(-1L))) {
            var mapper = mock(AdminDashboardMapper.class);
            var authz = mock(AdminAuthorization.class);
            var supply = mock(SupplyDeadlineService.class, RETURNS_DEEP_STUBS);
            var queries = mock(AdminQueryService.class, RETURNS_DEEP_STUBS);
            when(authz.permissions(7L)).thenReturn(List.of("ORD_ORDER:READ", "DLV_SHIPMENT:READ"));
            when(authz.warehouseScopes(7L)).thenReturn(scopes);
            when(mapper.orderDone(any(), any(), eq(true), nullable(List.class)))
                    .thenReturn(Map.of("SHIPPED", scopes.isEmpty() ? 0L : 4L));
            var service = new AdminDashboardService(mapper, authz, queries, supply,
                    null, null, null, null, null, null, null, null, null, mock(com.shop.claim.service.ReturnListService.class, RETURNS_DEEP_STUBS), Clock.systemUTC());
            var sections = service.dashboard(7L, "orders", null).sections();
            assertThat(sections).containsKey("stageFlow");
            Map<?, ?> flow = (Map<?, ?>) sections.get("stageFlow");
            assertThat(flow.containsKey("dwellHours")).isFalse();
            Map<?, ?> done = (Map<?, ?>) sections.get("done");
            assertThat(done.get("SHIPPED")).isEqualTo(scopes.isEmpty() ? 0L : 4L);
            verify(mapper).orderDone(any(), any(), eq(true), eq(scopes.contains(-1L) ? null : scopes));
        }
    }

    @Test
    void orderDoneSqlLimitsShipmentToAssignedWarehouses() throws Exception {
        String restricted = sql(true, List.of(3L, 8L));
        assertThat(restricted).contains("WAREHOUSE_ID IN", "? , ?");
        assertThat(sql(true, List.of())).contains("1 = 0");
        assertThat(sql(true, null)).doesNotContain("WAREHOUSE_ID IN", "1 = 0");
        assertThat(sql(false, null)).doesNotContain("DLV_SHIPMENT");
    }

    private String sql(boolean shipmentRead, List<Long> warehouses) throws Exception {
        var configuration = new Configuration();
        String resource = "mapper/admin/AdminDashboardMapper.xml";
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, configuration, resource, configuration.getSqlFragments()).parse();
        }
        var params = new java.util.HashMap<String, Object>();
        params.put("from", LocalDateTime.of(2026, 12, 26, 0, 0));
        params.put("to", LocalDateTime.of(2026, 12, 27, 0, 0));
        params.put("shipmentRead", shipmentRead);
        params.put("warehouseIds", warehouses);
        return configuration.getMappedStatement(AdminDashboardMapper.class.getName() + ".orderDone")
                .getBoundSql(params).getSql().replaceAll("\\s+", " ").trim();
    }
}
