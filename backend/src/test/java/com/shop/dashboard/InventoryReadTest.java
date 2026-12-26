package com.shop.dashboard;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.dashboard.AdminDashboardService;
import com.shop.common.web.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 재고·물류 대시보드에 더한 칸(stockShare, shortage, stages, OVERDUE, trendDays)의 독립 확인. 코드를 보기 전에 18번이 글로 알려 준 뜻으로 썼다(13번).
 * 테스트 데이터: SKU 1~10은 판매 중이고 11은 단종, 창고마다 한 행(재고 1~22), 출고 요청 4만 작업 지시 전이다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class InventoryReadTest {

    static final long ICH = 1, BSN = 2, ROOT = 1, ICH_ADMIN = 21, BSN_ADMIN = 22, READY_REQUEST = 4;
    static final long DISCONTINUED_SKU = 11;

    @Autowired AdminDashboardService dashboards;
    @Autowired JdbcTemplate jdbc;

    // ---------------------------------------------------------------- 분류·브랜드별 판매 가능

    @Test
    @DisplayName("대분류별 합과 브랜드별 합은 저마다 창고별 판매 가능의 합과 같다: 전체, 이천, 부산 담당 모두")
    void shareAddsUp() {
        set(stock(1, BSN), 9, 0, 0, 0);
        for (long admin : List.of(ROOT, ICH_ADMIN, BSN_ADMIN)) {
            long total = list(s(admin), "stocks").stream().mapToLong(r -> num(r, "available")).sum();
            assertThat(total).as("담당 %d", admin).isPositive();
            for (String by : List.of("byCategory", "byBrand")) {
                List<Map<String, Object>> rows = share(admin, by);
                assertThat(rows.stream().mapToLong(r -> num(r, "available")).sum()).as("%s, 담당 %d", by, admin).isEqualTo(total);
                assertThat(new HashSet<>(rows.stream().map(r -> r.get("key").toString()).toList())).as("묶음마다 한 줄").hasSameSizeAs(rows);
                assertThat(rows).allSatisfy(r -> assertThat(r.get("name").toString()).isNotBlank());
            }
            assertThat(share(admin, "byCategory")).as("대분류만").allSatisfy(r -> assertThat(r.get("key").toString()).doesNotContain("/"));
        }
    }

    @Test
    @DisplayName("한 상품의 판매 가능이 7장 늘면 그 상품의 대분류와 브랜드만 7이 는다. 두 창고에 있어도 SKU는 하나다")
    void shareMoves() {
        long st = stock(4, ICH);
        String brand = jdbc.queryForObject("SELECT CAST(s.BRAND_ID AS CHAR) FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE k.SKU_ID = 4", String.class);
        String category = jdbc.queryForObject("SELECT SUBSTRING_INDEX(g.CATEGORY_PATH_KEY_VAL, '/', 1) FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID JOIN PRD_CATEGORY g ON g.CATEGORY_ID = s.CATEGORY_ID WHERE k.SKU_ID = 4", String.class);
        for (String by : List.of("byCategory", "byBrand")) {
            String mine = by.equals("byBrand") ? brand : category;
            set(st, 20, 2, 3, 4);            // 판매 가능 15 (안전 재고 4는 빼지 않는다)
            List<Map<String, Object>> was = share(ROOT, by);
            set(st, 27, 2, 3, 4);            // 판매 가능 22
            List<Map<String, Object>> now = share(ROOT, by);
            assertThat(now).hasSameSizeAs(was);
            for (Map<String, Object> r : now) {
                Map<String, Object> w = was.stream().filter(x -> x.get("key").toString().equals(r.get("key").toString())).findFirst().orElseThrow();
                assertThat(num(r, "available") - num(w, "available")).as(by + " " + r.get("key")).isEqualTo(r.get("key").toString().equals(mine) ? 7 : 0);
            }
            // SKU 1~11이 모두 두 창고에 있다. 행으로 세면 22가 된다
            assertThat(now.stream().mapToLong(r -> num(r, "skuCnt")).sum()).as(by + "의 SKU 수").isEqualTo(11);
        }
    }

    // ---------------------------------------------------------------- 품절 임박 목록

    @Test
    @DisplayName("일반 주문 가능 1~5만 든다: 0과 6은 빠지고, 세는 수는 안전 재고를 뺀 수다")
    void shortageBoundary() {
        long st = stock(4, ICH);
        set(st, 100, 0, 0, 0);
        long was = shortage(ROOT);
        int[][] cases = {{0, 0, 0}, {1, 0, 1}, {5, 0, 1}, {6, 0, 0}, {7, 2, 1}, {8, 2, 0}};   // 정상, 안전, 드는가
        for (int[] c : cases) {
            set(st, c[0], 0, 0, c[1]);
            assertThat(shortage(ROOT) - was).as("정상 %d, 안전 %d", c[0], c[1]).isEqualTo(c[2]);
        }
    }

    @Test
    @DisplayName("팔지 않는 SKU는 적게 남아도 들지 않는다")
    void shortageOnSaleOnly() {
        long gone = stock(DISCONTINUED_SKU, ICH);
        long was = shortage(ROOT);
        set(gone, 3, 0, 0, 0);
        assertThat(shortage(ROOT)).isEqualTo(was);
    }

    @Test
    @DisplayName("창고와 SKU마다 한 줄이고 담당 창고만 센다. 목록은 10줄까지, 건수는 모두")
    void shortageScopeAndLimit() {
        jdbc.queryForList("SELECT STOCK_ID FROM INV_STOCK", Long.class).forEach(id -> set(id, 100, 0, 0, 0));
        assertThat(List.of(shortage(ROOT), (long) list(s(ROOT), "shortage").size())).containsExactly(0L, 0L);
        set(stock(4, ICH), 3, 0, 0, 0);
        set(stock(4, BSN), 2, 0, 0, 0);
        assertThat(List.of(shortage(ROOT), shortage(ICH_ADMIN), shortage(BSN_ADMIN))).as("같은 SKU라도 창고마다 한 줄").containsExactly(2L, 1L, 1L);
        jdbc.queryForList("SELECT STOCK_ID FROM INV_STOCK", Long.class).forEach(id -> set(id, 2, 0, 0, 0));
        // 판매 중 SKU 10개 × 창고 2 = 20 (단종 1개의 2행은 빠짐)
        assertThat(shortage(ROOT)).isEqualTo(20);
        assertThat(list(s(ROOT), "shortage")).hasSize(10).doesNotHaveDuplicates();
        assertThat(shortage(ICH_ADMIN)).isEqualTo(10);
    }

    // ---------------------------------------------------------------- 출고 단계

    @Test
    @DisplayName("출고 단계: 작업 중 + 출발 대기 = 창고 작업 중 건수이고, 한 요청은 한 칸에만 든다. 상품이 세 줄이어도 1건이다")
    void stages() {
        same(ROOT);
        Map<String, Object> was = stage(ROOT);
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = 'WAREHOUSE_WORKING', WAREHOUSE_RELEASED_AT = NOW(6) WHERE SHIPMENT_REQUEST_ID = ?", READY_REQUEST);
        assertThat(moved(was, stage(ROOT))).as("작업 지시: 준비 -1, 작업 중 +1").containsExactly(-1L, 1L, 0L);
        same(ROOT);
        // 요청 1(상품 세 줄, 박스 하나)을 아직 출발하지 않은 때로 되돌린다
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = 'WAREHOUSE_WORKING', REQUEST_COMPLETED_AT = NULL WHERE SHIPMENT_REQUEST_ID = 1");
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPMENT_STATUS_CD = 'AWAITING_DISPATCH', SHIPPED_AT = NULL, DELIVERED_AT = NULL, CLOSED_AT = NULL, DELIVERED_WAYBILL_CNT = 0 WHERE SHIPMENT_ID = 1");
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL SET SHIPMENT_WAYBILL_STATUS_CD = 'WAYBILL_ISSUED' WHERE SHIPMENT_WAYBILL_ID = 1");
        assertThat(moved(was, stage(ROOT))).as("송장까지 만든 요청은 출발 대기에만").containsExactly(-1L, 1L, 1L);
        same(ROOT);
        // 출발 전 취소를 확정하면 요청은 다시 작업 중이다
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL SET SHIPMENT_WAYBILL_STATUS_CD = 'WAYBILL_CANCELED' WHERE SHIPMENT_WAYBILL_ID = 1");
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPMENT_STATUS_CD = 'CANCELED_BEFORE_DISPATCH', CANCEL_REQUESTED_AT = NOW(6), CANCELED_AT = NOW(6), CLOSED_AT = NOW(6), SHIPMENT_CANCEL_REASON_CD = 'SHIPMENT_REBUILT', VALID_WAYBILL_CNT = 0 WHERE SHIPMENT_ID = 1");
        assertThat(moved(was, stage(ROOT))).as("취소한 출고는 출발 대기가 아니다").containsExactly(-1L, 2L, 0L);
        same(ROOT);
    }

    @Test
    @DisplayName("출고 단계도 담당 창고만 센다")
    void stagesScope() {
        Map<String, Object> ich = stage(ICH_ADMIN), bsn = stage(BSN_ADMIN), all = stage(ROOT);
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET WAREHOUSE_ID = ? WHERE SHIPMENT_REQUEST_ID = ?", BSN, READY_REQUEST);
        assertThat(moved(ich, stage(ICH_ADMIN))).containsExactly(-1L, 0L, 0L);
        assertThat(moved(bsn, stage(BSN_ADMIN))).containsExactly(1L, 0L, 0L);
        assertThat(moved(all, stage(ROOT))).containsExactly(0L, 0L, 0L);
        same(ICH_ADMIN);
        same(BSN_ADMIN);
    }

    // ---------------------------------------------------------------- 기한 지남, 기간

    @Test
    @DisplayName("기한 지남: 어제까지면 들고 오늘이면 빠진다. 취소한 요청은 기한이 지나도 들지 않는다")
    void overdue() {
        LocalDate today = LocalDate.now();
        due(today.plusDays(30));
        long was = todo(ROOT, "OVERDUE"), ich = todo(ICH_ADMIN, "OVERDUE"), bsn = todo(BSN_ADMIN, "OVERDUE");
        due(today);
        assertThat(todo(ROOT, "OVERDUE")).as("오늘이 기한이면 아직 지나지 않았다").isEqualTo(was);
        due(today.minusDays(1));
        assertThat(List.of(todo(ROOT, "OVERDUE") - was, todo(ICH_ADMIN, "OVERDUE") - ich, todo(BSN_ADMIN, "OVERDUE") - bsn)).containsExactly(1L, 1L, 0L);
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = 'CANCELED', CANCELED_AT = NOW(6), SHIPMENT_REQUEST_CANCEL_REASON_CD = 'ORDER_CANCELED' WHERE SHIPMENT_REQUEST_ID = ?", READY_REQUEST);
        assertThat(todo(ROOT, "OVERDUE")).isEqualTo(was);
    }

    @Test
    @DisplayName("기간은 7, 14, 30일만 받고 처음은 14일이다. 그날 수만큼 오늘까지 빠짐없이 준다")
    void days() {
        LocalDate today = LocalDate.now();
        for (Integer d : new Integer[]{null, 7, 14, 30}) {
            int n = d == null ? 14 : d;
            Map<String, Object> x = dashboards.dashboard(ROOT, "inventory", d).sections();
            assertThat(num(x, "trendDays")).isEqualTo(n);
            assertThat(list(x, "trend")).extracting(r -> r.get("dt").toString()).containsExactlyElementsOf(today.minusDays(n - 1).datesUntil(today.plusDays(1)).map(LocalDate::toString).toList());
        }
        for (int d : new int[]{0, -7, 1, 13, 15, 31, 365}) assertThatThrownBy(() -> dashboards.dashboard(ROOT, "inventory", d)).as("%d일", d).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("담당 창고가 없는 관리자는 오류 없이 모두 0이거나 비어 있다")
    void noWarehouse() {
        jdbc.update("DELETE FROM SYS_ADMIN_USER_SCOPE WHERE ADMIN_USER_ID = ?", ICH_ADMIN);
        assertThat(share(ICH_ADMIN, "byCategory")).isEmpty();
        assertThat(share(ICH_ADMIN, "byBrand")).isEmpty();
        assertThat(shortage(ICH_ADMIN)).isZero();
        assertThat(list(s(ICH_ADMIN), "shortage")).isEmpty();
        assertThat(stage(ICH_ADMIN).values()).allSatisfy(v -> assertThat(((Number) v).longValue()).isZero());
        assertThat(todo(ICH_ADMIN, "OVERDUE")).isZero();
    }

    // ---------------------------------------------------------------- 도우미

    private long stock(long sku, long warehouse) { return jdbc.queryForObject("SELECT STOCK_ID FROM INV_STOCK WHERE SKU_ID = ? AND WAREHOUSE_ID = ?", Long.class, sku, warehouse); }

    private void set(long stockId, int normal, int reserved, int allocated, int safety) {
        boolean out = normal - reserved - allocated - safety <= 0;
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, SAFETY_STOCK_QTY = ?, DEFECTIVE_QTY = 0, HOLD_QTY = 0, INSPECTION_PENDING_QTY = 0,"
                + " FIRST_GENERAL_ORDERABLE_AT = '2026-11-01 00:00:00', SOLD_OUT_AT = " + (out ? "'2026-12-01 00:00:00'" : "NULL") + " WHERE STOCK_ID = ?", normal, reserved, allocated, safety, stockId);
    }

    private void due(LocalDate d) {
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET LEGAL_SHIP_DUE_DT = ? WHERE SHIPMENT_REQUEST_ID = ?", d, READY_REQUEST);
    }

    private Map<String, Object> s(long admin) { return dashboards.dashboard(admin, "inventory", null).sections(); }
    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) { return (Map<String, Object>) o; }
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> m, String k) { return (List<Map<String, Object>>) m.get(k); }
    private List<Map<String, Object>> share(long admin, String by) { return list(map(s(admin).get("stockShare")), by); }
    private long shortage(long admin) { return num(s(admin), "shortageCnt"); }
    private Map<String, Object> stage(long admin) { return map(s(admin).get("stages")); }
    private long todo(long admin, String k) { return num(map(s(admin).get("todo")), k); }

    private void same(long admin) {
        Map<String, Object> g = stage(admin);
        assertThat(num(g, "working") + num(g, "awaitingDispatch")).as("작업 중 + 출발 대기").isEqualTo(todo(admin, "SHIPMENT_WAREHOUSE_WORKING"));
        assertThat(num(g, "ready")).as("준비").isEqualTo(todo(admin, "SHIPMENT_READY"));
    }

    private static List<Long> moved(Map<String, Object> a, Map<String, Object> b) { return List.of("ready", "working", "awaitingDispatch").stream().map(k -> num(b, k) - num(a, k)).toList(); }
    private static long num(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }
}
