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
 * STB-170: 재고·물류 대시보드의 날짜별 출고·배송 완료와 상품 대시보드의 품절 임박도 담당 창고의 것만 센다 (AD-44 B). 고친 코드를 보기 전에 기대값을 썼다(13번).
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

    // ---------------------------------------------------------------- 상품 대시보드의 품절 임박 (lowStock)
    // SKU마다 맡은 창고의 일반 주문 가능 수량을 더해 1~5인 것. 테스트 데이터의 상품은 모두 브랜드 1이다

    @Test
    @DisplayName("상품 대시보드: 이천 4 + 부산 4인 상품은 두 담당에게는 4장으로 들고, 전체 담당에게는 8장이라 빠진다")
    void lowStockSum() {
        plenty();
        brand(ICH_ADMIN, null);
        brand(BSN_ADMIN, null);
        assertThat(List.of(low(ROOT).size(), low(ICH_ADMIN).size(), low(BSN_ADMIN).size())).containsExactly(0, 0, 0);
        stock(4, ICH, 4, 0);
        stock(4, BSN, 4, 0);
        assertThat(low(ROOT)).as("4 + 4 = 8").isEmpty();
        assertThat(low(ICH_ADMIN)).containsExactly(4L);
        assertThat(low(BSN_ADMIN)).containsExactly(4L);
        stock(4, ICH, 7, 5);   // 안전 재고 5를 빼면 2
        stock(4, BSN, 1, 0);
        assertThat(low(ROOT)).as("2 + 1 = 3, 두 창고라도 한 줄").containsExactly(3L);
        assertThat(low(ICH_ADMIN)).containsExactly(2L);
        assertThat(low(BSN_ADMIN)).containsExactly(1L);
        stock(4, BSN, 0, 0);
        assertThat(low(BSN_ADMIN)).as("부산은 0장: 임박이 아니라 품절").isEmpty();
        assertThat(low(ROOT)).containsExactly(2L);
    }

    @Test
    @DisplayName("상품 대시보드: 적은 순서로 10줄까지, 단종한 SKU는 빠진다. 담당 브랜드 밖은 보이지 않는다")
    void lowStockOrder() {
        plenty();
        brand(ICH_ADMIN, null);
        brand(BSN_ADMIN, 2L);
        for (int sku = 1; sku <= 11; sku++) { stock(sku, ICH, 5 - sku % 5, 0); stock(sku, BSN, 3, 0); }
        // SKU 1~10의 이천: 4 3 2 1 5 4 3 2 1 5 → 1 1 2 2 3 3 4 4 5 5 (11은 단종이라 빠짐, 넣으면 4가 셋)
        assertThat(low(ICH_ADMIN)).containsExactly(1L, 1L, 2L, 2L, 3L, 3L, 4L, 4L, 5L, 5L);
        assertThat(low(BSN_ADMIN)).as("브랜드 2 담당에게 브랜드 1의 상품").isEmpty();
    }

    @Test
    @DisplayName("상품 대시보드: 맡은 창고가 없으면 칸은 있고 비어 있다. 재고 조회 권한이 없으면 칸이 없다")
    void lowStockNone() {
        plenty();
        brand(ICH_ADMIN, null);
        stock(4, ICH, 4, 0);
        assertThat(low(ICH_ADMIN)).containsExactly(4L);
        jdbc.update("DELETE FROM SYS_ADMIN_USER_SCOPE WHERE ADMIN_USER_ID = ? AND SCOPE_TYPE_CD = 'WAREHOUSE'", ICH_ADMIN);
        assertThat(low(ICH_ADMIN)).isEmpty();
        jdbc.update("DELETE rp FROM SYS_ADMIN_ROLE_PERMISSION rp JOIN SYS_ADMIN_PERMISSION p USING (ADMIN_PERMISSION_ID) JOIN SYS_ADMIN_ROLE r USING (ADMIN_ROLE_ID) WHERE r.ROLE_CD = 'LOGISTICS' AND p.MENU_CD = 'INV_STOCK'");
        assertThat(products(ICH_ADMIN)).doesNotContainKey("lowStock");
    }

    private void plenty() {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 100, RESERVED_QTY = 0, ALLOCATED_QTY = 0, SAFETY_STOCK_QTY = 0, DEFECTIVE_QTY = 0, HOLD_QTY = 0, INSPECTION_PENDING_QTY = 0, FIRST_GENERAL_ORDERABLE_AT = '2026-11-01 00:00:00', SOLD_OUT_AT = NULL");
    }

    private void stock(long sku, long warehouse, int normal, int safety) {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, SAFETY_STOCK_QTY = ?, SOLD_OUT_AT = " + (normal - safety <= 0 ? "'2026-12-01 00:00:00'" : "NULL") + " WHERE SKU_ID = ? AND WAREHOUSE_ID = ?", normal, safety, sku, warehouse);
    }

    /** 담당 브랜드. null이면 전체 */
    private void brand(long admin, Long brandId) {
        jdbc.update("INSERT INTO SYS_ADMIN_USER_SCOPE (ADMIN_USER_ID, SCOPE_TYPE_CD, ALL_TARGET_YN, BRAND_ID, VALID_FROM_AT, GRANTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'BRAND', ?, ?, '2026-10-01 10:00:00', 1, 'ADMIN', '1')",
                admin, brandId == null ? "Y" : "N", brandId);
    }

    private Map<String, Object> products(long admin) { return dashboards.dashboard(admin, "products", null).sections(); }

    @SuppressWarnings("unchecked")
    private List<Long> low(long admin) {
        return ((List<Map<String, Object>>) products(admin).get("lowStock")).stream().map(r -> num(r, "orderableQty")).toList();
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
