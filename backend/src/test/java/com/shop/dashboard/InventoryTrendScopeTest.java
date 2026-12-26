package com.shop.dashboard;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.dashboard.AdminDashboardService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * STB-170: 재고·물류 대시보드의 날짜별 출고·배송 완료도 담당 창고의 것만 센다 (AD-44 B). 고친 코드를 보기 전에 기대값을 썼다(13번).
 * 테스트 데이터의 출고 1~4는 모두 이천(1)의 것이고 11월에 나갔다. 하나를 사흘 전으로 옮겨 앞뒤의 차만 본다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class InventoryTrendScopeTest {

    static final long ICH = 1, BSN = 2, ROOT = 1, ICH_ADMIN = 21, BSN_ADMIN = 22;

    @Autowired AdminDashboardService dashboards;
    @Autowired JdbcTemplate jdbc;

    final LocalDate day = LocalDate.now().minusDays(3);

    @Test
    @DisplayName("출고: 이천에서 나간 출고 하나는 이천 담당과 전체 담당에만 1건, 부산으로 옮기면 부산 담당과 전체 담당에만 1건")
    void shipped() {
        long ich = cnt(ICH_ADMIN, "shippedCnt"), bsn = cnt(BSN_ADMIN, "shippedCnt"), all = cnt(ROOT, "shippedCnt");
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPPED_AT = ? WHERE SHIPMENT_ID = 2", day.atTime(10, 0));
        assertThat(List.of(cnt(ICH_ADMIN, "shippedCnt") - ich, cnt(BSN_ADMIN, "shippedCnt") - bsn, cnt(ROOT, "shippedCnt") - all)).as("이천, 부산, 전체").containsExactly(1L, 0L, 1L);
        jdbc.update("UPDATE DLV_SHIPMENT SET WAREHOUSE_ID = ? WHERE SHIPMENT_ID = 2", BSN);
        assertThat(List.of(cnt(ICH_ADMIN, "shippedCnt") - ich, cnt(BSN_ADMIN, "shippedCnt") - bsn, cnt(ROOT, "shippedCnt") - all)).as("부산으로 옮긴 뒤").containsExactly(0L, 1L, 1L);
    }

    @Test
    @DisplayName("배송 완료: 운송장도 그 출고의 창고를 따른다. 상품이 세 줄 든 박스도 1건이다")
    void delivered() {
        long ich = cnt(ICH_ADMIN, "deliveredCnt"), bsn = cnt(BSN_ADMIN, "deliveredCnt"), all = cnt(ROOT, "deliveredCnt");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = 1", Long.class)).isEqualTo(3);
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL SET DELIVERED_AT = ? WHERE SHIPMENT_WAYBILL_ID = 1", day.atTime(10, 0));
        assertThat(List.of(cnt(ICH_ADMIN, "deliveredCnt") - ich, cnt(BSN_ADMIN, "deliveredCnt") - bsn, cnt(ROOT, "deliveredCnt") - all)).as("이천, 부산, 전체").containsExactly(1L, 0L, 1L);
        jdbc.update("UPDATE DLV_SHIPMENT SET WAREHOUSE_ID = ? WHERE SHIPMENT_ID = 1", BSN);
        assertThat(List.of(cnt(ICH_ADMIN, "deliveredCnt") - ich, cnt(BSN_ADMIN, "deliveredCnt") - bsn, cnt(ROOT, "deliveredCnt") - all)).as("부산으로 옮긴 뒤").containsExactly(0L, 1L, 1L);
    }

    @Test
    @DisplayName("창고가 둘뿐이면 날마다 이천 + 부산 = 전체다")
    void addsUp() {
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPPED_AT = ? WHERE SHIPMENT_ID = 2", day.atTime(10, 0));
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPPED_AT = ?, WAREHOUSE_ID = ? WHERE SHIPMENT_ID = 3", day.plusDays(1).atTime(10, 0), BSN);
        List<Map<String, Object>> i = rows(ICH_ADMIN), b = rows(BSN_ADMIN), all = rows(ROOT);
        assertThat(all).hasSize(14);
        for (int d = 0; d < 14; d++) for (String k : List.of("shippedCnt", "deliveredCnt"))
            assertThat(num(i.get(d), k) + num(b.get(d), k)).as(all.get(d).get("dt") + " " + k).isEqualTo(num(all.get(d), k));
    }

    @Test
    @DisplayName("담당 창고가 없는 관리자는 오류 없이 0건이다. 조건이 빠져 전체가 보이면 안 된다")
    void noWarehouse() {
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPPED_AT = ? WHERE SHIPMENT_ID = 2", day.atTime(10, 0));
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL SET DELIVERED_AT = ? WHERE SHIPMENT_WAYBILL_ID = 1", day.atTime(10, 0));
        assertThat(cnt(ROOT, "shippedCnt")).isPositive();
        jdbc.update("DELETE FROM SYS_ADMIN_USER_SCOPE WHERE ADMIN_USER_ID = ?", ICH_ADMIN);
        assertThat(rows(ICH_ADMIN).stream().mapToLong(r -> num(r, "shippedCnt") + num(r, "deliveredCnt")).sum()).isZero();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> rows(long adminUserId) {
        return (List<Map<String, Object>>) dashboards.dashboard(adminUserId, "inventory", null).sections().get("trend");
    }

    private long cnt(long adminUserId, String key) {
        return rows(adminUserId).stream().filter(r -> day.toString().equals(r.get("dt").toString())).mapToLong(r -> num(r, key)).sum();
    }

    private static long num(Map<String, Object> r, String key) { return ((Number) r.get(key)).longValue(); }
}
