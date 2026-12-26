package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.dashboard.AdminDashboardService;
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
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * STB-170: 재고·물류 대시보드의 출고 추이와 상품 대시보드의 부족한 상품은 담당 창고의 것만 센다 (관리자 AD-44 B).
 * 시각 2026-11-26 12:00이라 추이는 11-13~11-26이다. 테스트 데이터의 출고는 모두 이천이라 4번(11-21 출발, 11-22 배송 완료)만 부산으로 옮긴다. 끝나면 되돌아간다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, DashboardTrendScopeTest.Clocks.class})
@Transactional
class DashboardTrendScopeTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        Clock fixedClock() { return Clock.fixed(LocalDateTime.of(2026, 11, 26, 12, 0).atZone(KST).toInstant(), KST); }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired AdminDashboardService dashboards;

    @BeforeEach
    void busan() { assertThat(jdbc.update("UPDATE DLV_SHIPMENT SET WAREHOUSE_ID = 2 WHERE SHIPMENT_ID = 4")).isEqualTo(1); }

    /** 0이 아닌 날만: 날짜 → "출고/배송 완료" */
    @SuppressWarnings("unchecked")
    private Map<String, String> trend(long adminUserId) {
        List<Map<String, Object>> rows = (List<Map<String, Object>>) dashboards.dashboard(adminUserId, "inventory", null).sections().get("trend");
        assertThat(rows).hasSize(14);
        Map<String, String> out = new TreeMap<>();
        for (Map<String, Object> r : rows) {
            String v = r.get("shippedCnt") + "/" + r.get("deliveredCnt");
            if (!v.equals("0/0")) out.put(String.valueOf(r.get("dt")), v);
        }
        return out;
    }

    @Test
    @DisplayName("전체 담당은 모든 창고의 출고와 배송 완료를 본다")
    void all() { assertThat(trend(1)).isEqualTo(Map.of("2026-11-13", "1/0", "2026-11-21", "1/0", "2026-11-22", "0/1", "2026-11-25", "1/0")); }

    @Test
    @DisplayName("창고 하나를 맡으면 그 창고의 것만 본다: 이천은 11-13과 11-25 출고, 부산은 11-21 출고와 11-22 배송 완료")
    void one() {
        assertThat(trend(21)).isEqualTo(Map.of("2026-11-13", "1/0", "2026-11-25", "1/0"));
        assertThat(trend(22)).isEqualTo(Map.of("2026-11-21", "1/0", "2026-11-22", "0/1"));
    }

    /** 부족한 상품: "품번 사이즈" → 일반 주문 가능 수량 */
    @SuppressWarnings("unchecked")
    private Map<String, Long> lowStock(long adminUserId) {
        Map<String, Long> out = new TreeMap<>();
        for (Map<String, Object> r : (List<Map<String, Object>>) dashboards.dashboard(adminUserId, "products", null).sections().get("lowStock")) out.put(r.get("styleId") + " " + r.get("sizeCd"), (Long) r.get("orderableQty"));
        return out;
    }

    @Test
    @DisplayName("부족한 상품: 관리자 7(브랜드 1·2)이 맡은 창고의 수량만 더한다. 코트 M은 이천 16 + 부산 1이라 부산 담당에게만 부족하고, 니트 L은 이천에만 3개라 이천 담당에게만 보인다. 맡은 창고가 없으면 0건")
    void lowStock() {
        assertThat(jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 4 WHERE STOCK_ID = 5")).isEqualTo(1);   // 니트 L 이천: 4 − 안전 재고 1 = 3
        String coat = key(1), knit = key(5);
        assertThat(lowStock(1)).as("전체 담당").isEqualTo(Map.of(knit, 3L));
        assertThat(lowStock(7)).as("맡은 창고 없음").isEmpty();
        scope(1);
        assertThat(lowStock(7)).as("이천").isEqualTo(Map.of(knit, 3L));
        jdbc.update("DELETE FROM SYS_ADMIN_USER_SCOPE WHERE CREATED_BY = 'scope-test'");
        scope(2);
        assertThat(lowStock(7)).as("부산").isEqualTo(Map.of(coat, 1L));
    }

    private String key(long skuId) {
        return jdbc.queryForObject("SELECT CONCAT(c.STYLE_ID, ' ', k.SIZE_CD) FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID WHERE k.SKU_ID = ?", String.class, skuId);
    }

    private void scope(long warehouseId) {
        jdbc.update("INSERT INTO SYS_ADMIN_USER_SCOPE (ADMIN_USER_ID, SCOPE_TYPE_CD, ALL_TARGET_YN, WAREHOUSE_ID, VALID_FROM_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (7, 'WAREHOUSE', 'N', ?, '2026-10-01', 'SYSTEM', 'scope-test')", warehouseId);
    }

    @Test
    @DisplayName("맡은 창고가 없으면 오류 없이 14일이 모두 0이다")
    void none() {
        assertThat(jdbc.update("DELETE FROM SYS_ADMIN_USER_SCOPE WHERE ADMIN_USER_ID = 22")).isPositive();
        assertThat(trend(22)).isEmpty();
    }
}
