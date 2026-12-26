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
 * 재고·물류 대시보드의 숫자를 손으로 센 값과 대조한다. 화면의 응답을 만드는 서비스를 바로 부른다.
 * 테스트 데이터의 행 하나를 정한 값으로 바꾸고 앞뒤의 차만 본다. 시험마다 되돌린다(@Transactional).
 * 기대값의 근거: INV_STOCK의 칸 설명(V8, 3-3 A, 5-1 B, IC-1 A, IC-17 A), 출고 기한 임박 CM-47 A·IM-964 B, 담당 창고 AD-44 B
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class InventoryNumbersTest {

    static final long ICH = 1, BSN = 2;
    /** 최고 관리자, 이천 담당, 부산 담당 */
    static final long ROOT = 1, ICH_ADMIN = 21, BSN_ADMIN = 22;
    /** 작업 지시 전인 출고 요청 (이천) */
    static final long READY_REQUEST = 4;

    @Autowired AdminDashboardService dashboards;
    @Autowired JdbcTemplate jdbc;

    // ------------------------------------------------------------------ 재고

    @Test
    @DisplayName("판매 가능 = 정상 − 예약 − 할당. 불량과 안전 재고는 판매 가능에서 빼지 않고 불량은 제 칸에만 든다")
    void available() {
        long s = stock(ICH);
        set(s, 100, 0, 0, 0, 0);
        Map<String, Object> was = row(ROOT, ICH);
        set(s, 10, 2, 3, 1, 4);   // 정상 10, 예약 2, 할당 3, 안전 1, 불량 4 → 판매 가능 5, 일반 주문 가능 4
        Map<String, Object> now = row(ROOT, ICH);
        assertThat(diff(was, now, "normal")).isEqualTo(10 - 100);
        assertThat(diff(was, now, "reserved")).isEqualTo(2);
        assertThat(diff(was, now, "allocated")).isEqualTo(3);
        assertThat(diff(was, now, "defective")).isEqualTo(4);
        assertThat(diff(was, now, "available")).as("10 − 2 − 3 = 5, 앞은 100").isEqualTo(5 - 100);
    }

    @Test
    @DisplayName("품절과 판매 가능 0은 다르다: 안전 재고만 남으면 품절이지만 판매 가능은 0이 아니다")
    void soldOut() {
        long s = stock(ICH);
        set(s, 100, 0, 0, 0, 0);
        Map<String, Object> was = row(ROOT, ICH);
        set(s, 2, 0, 0, 2, 0);   // 판매 가능 2, 안전 2 → 일반 주문 가능 0
        Map<String, Object> safetyOnly = row(ROOT, ICH);
        assertThat(diff(was, safetyOnly, "soldOut")).isEqualTo(1);
        assertThat(diff(was, safetyOnly, "availableZero")).isZero();
        set(s, 5, 2, 3, 0, 0);   // 정상 5가 모두 잡힘 → 판매 가능 0
        Map<String, Object> none = row(ROOT, ICH);
        assertThat(diff(was, none, "soldOut")).isEqualTo(1);
        assertThat(diff(was, none, "availableZero")).isEqualTo(1);
    }

    @Test
    @DisplayName("품절 임박 1~5의 경계: 0은 품절이라 빠지고 1과 5는 들고 6은 빠진다. 세는 수는 안전 재고를 뺀 수다")
    void lowBoundary() {
        long s = stock(ICH);
        set(s, 100, 0, 0, 0, 0);
        Map<String, Object> was = row(ROOT, ICH);
        int[][] cases = {{0, 0, 0}, {1, 0, 1}, {5, 0, 1}, {6, 0, 0}, {7, 2, 1}, {8, 2, 0}};   // 정상, 안전, 드는가 (7 − 2 = 5는 들고 8 − 2 = 6은 빠짐)
        for (int[] c : cases) {
            set(s, c[0], 0, 0, c[1], 0);
            assertThat(diff(was, row(ROOT, ICH), "low")).as("정상 %d, 안전 %d", c[0], c[1]).isEqualTo(c[2]);
        }
    }

    @Test
    @DisplayName("한 번도 팔 수 없었던 SKU(첫 입고 전)는 재고가 0이어도 품절로 세지 않는다")
    void neverOnSale() {
        long s = stock(ICH);
        set(s, 100, 0, 0, 0, 0);
        Map<String, Object> was = row(ROOT, ICH);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 0, FIRST_GENERAL_ORDERABLE_AT = NULL, SOLD_OUT_AT = NULL WHERE STOCK_ID = ?", s);
        assertThat(diff(was, row(ROOT, ICH), "soldOut")).isZero();
    }

    @Test
    @DisplayName("한 SKU가 두 창고에 있으면 창고마다 따로 센다: 부산만 품절이면 이천의 숫자는 그대로다")
    void twoWarehouses() {
        long sku = jdbc.queryForObject("SELECT SKU_ID FROM INV_STOCK GROUP BY SKU_ID HAVING COUNT(DISTINCT WAREHOUSE_ID) = 2 ORDER BY SKU_ID LIMIT 1", Long.class);
        long i = jdbc.queryForObject("SELECT STOCK_ID FROM INV_STOCK WHERE SKU_ID = ? AND WAREHOUSE_ID = ?", Long.class, sku, ICH);
        long b = jdbc.queryForObject("SELECT STOCK_ID FROM INV_STOCK WHERE SKU_ID = ? AND WAREHOUSE_ID = ?", Long.class, sku, BSN);
        set(i, 30, 0, 0, 0, 0);
        set(b, 20, 0, 0, 0, 0);
        Map<String, Object> wasI = row(ROOT, ICH), wasB = row(ROOT, BSN);
        set(b, 0, 0, 0, 0, 0);
        assertThat(diff(wasB, row(ROOT, BSN), "soldOut")).isEqualTo(1);
        assertThat(diff(wasB, row(ROOT, BSN), "normal")).isEqualTo(-20);
        assertThat(row(ROOT, ICH)).isEqualTo(wasI);
    }

    // ------------------------------------------------------------------ 담당 창고

    @Test
    @DisplayName("담당 창고 밖은 재고도 출고 건수도 세지 않는다: 요청이 이천에서 부산으로 가면 두 담당의 수가 하나씩 바뀌고 전체는 그대로다")
    void scope() {
        assertThat(stocks(BSN_ADMIN)).extracting(r -> num(r.get("warehouseId"))).containsExactly(BSN);
        assertThat(stocks(ICH_ADMIN)).extracting(r -> num(r.get("warehouseId"))).containsExactly(ICH);
        long all = todo(ROOT, "SHIPMENT_READY"), ich = todo(ICH_ADMIN, "SHIPMENT_READY"), bsn = todo(BSN_ADMIN, "SHIPMENT_READY");
        assertThat(all).as("준비한 요청이 들어 있음").isPositive();
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET WAREHOUSE_ID = ? WHERE SHIPMENT_REQUEST_ID = ?", BSN, READY_REQUEST);
        assertThat(todo(ICH_ADMIN, "SHIPMENT_READY")).isEqualTo(ich - 1);
        assertThat(todo(BSN_ADMIN, "SHIPMENT_READY")).isEqualTo(bsn + 1);
        assertThat(todo(ROOT, "SHIPMENT_READY")).isEqualTo(all);
    }

    // ------------------------------------------------------------------ 출고

    @Test
    @DisplayName("출고 단계는 겹쳐 세지 않는다: 작업을 지시하면 앞 칸에서 빠지고 뒤 칸에 들며, 취소하면 두 칸 모두에서 빠진다")
    void stages() {
        long ready = todo(ROOT, "SHIPMENT_READY"), working = todo(ROOT, "SHIPMENT_WAREHOUSE_WORKING");
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = 'WAREHOUSE_WORKING', WAREHOUSE_RELEASED_AT = NOW(6) WHERE SHIPMENT_REQUEST_ID = ?", READY_REQUEST);
        assertThat(todo(ROOT, "SHIPMENT_READY")).isEqualTo(ready - 1);
        assertThat(todo(ROOT, "SHIPMENT_WAREHOUSE_WORKING")).isEqualTo(working + 1);
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = 'CANCELED', CANCELED_AT = NOW(6), SHIPMENT_REQUEST_CANCEL_REASON_CD = 'ORDER_CANCELED' WHERE SHIPMENT_REQUEST_ID = ?", READY_REQUEST);
        assertThat(todo(ROOT, "SHIPMENT_READY")).isEqualTo(ready - 1);
        assertThat(todo(ROOT, "SHIPMENT_WAREHOUSE_WORKING")).isEqualTo(working);
    }

    @Test
    @DisplayName("출고 기한 임박(24시간): 기한이 오늘이면 들고 모레면 빠진다. 기한일은 그날이 끝날 때까지로 센다")
    void dueSoon() {
        LocalDate today = LocalDate.now();
        due(today.plusDays(30));
        long far = todo(ROOT, "DUE_SOON");
        due(today);                 // 오늘 24시까지 남은 시간은 언제나 24시간 이하
        assertThat(todo(ROOT, "DUE_SOON")).isEqualTo(far + 1);
        due(today.plusDays(2));     // 모레 24시까지는 언제나 48시간을 넘음
        assertThat(todo(ROOT, "DUE_SOON")).isEqualTo(far);
        due(today.plusDays(1));     // 내일 24시까지는 24시간을 넘음 (자정 정각만 24시간)
        assertThat(todo(ROOT, "DUE_SOON")).isEqualTo(far);
    }

    @Test
    @DisplayName("최근 14일의 출고: 날이 빠지지 않고, 자정 앞뒤의 출고는 저마다의 날에 하나씩 든다")
    void trend() {
        LocalDate today = LocalDate.now();
        List<Map<String, Object>> was = trendRows();
        assertThat(was).extracting(r -> r.get("dt").toString()).containsExactlyElementsOf(today.minusDays(13).datesUntil(today.plusDays(1)).map(LocalDate::toString).toList());
        List<Long> ids = jdbc.queryForList("SELECT SHIPMENT_ID FROM DLV_SHIPMENT WHERE SHIPPED_AT < ? AND SHIPMENT_STATUS_CD IN ('IN_TRANSIT', 'SHIPPED') ORDER BY SHIPMENT_ID LIMIT 1", Long.class, today.minusDays(13).atStartOfDay());
        assertThat(ids).as("14일보다 앞에 나간 출고").hasSize(1);
        for (java.time.LocalDateTime at : List.of(today.minusDays(3).atTime(23, 59, 59), today.minusDays(2).atStartOfDay())) {
            jdbc.update("UPDATE DLV_SHIPMENT SET SHIPPED_AT = ? WHERE SHIPMENT_ID = ?", at, ids.getFirst());
            List<Map<String, Object>> now = trendRows();
            for (int i = 0; i < 14; i++)
                assertThat(diff(was.get(i), now.get(i), "shippedCnt")).as("%s에 나감, %s 칸", at, now.get(i).get("dt"))
                        .isEqualTo(now.get(i).get("dt").toString().equals(at.toLocalDate().toString()) ? 1 : 0);
        }
    }

    // ------------------------------------------------------------------ 도우미

    private long stock(long warehouseId) {
        return jdbc.queryForObject("SELECT MIN(STOCK_ID) FROM INV_STOCK WHERE WAREHOUSE_ID = ?", Long.class, warehouseId);
    }

    /** 한 행을 정한 수로. 보류와 검수 대기는 0. 품절 시작 일시는 표의 규칙(일반 주문 가능 0이면 채움)대로 */
    private void set(long stockId, int normal, int reserved, int allocated, int safety, int defective) {
        boolean out = normal - reserved - allocated - safety <= 0;
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, SAFETY_STOCK_QTY = ?, DEFECTIVE_QTY = ?, HOLD_QTY = 0, INSPECTION_PENDING_QTY = 0,"
                + " FIRST_GENERAL_ORDERABLE_AT = '2026-11-01 00:00:00', SOLD_OUT_AT = " + (out ? "'2026-12-01 00:00:00'" : "NULL") + " WHERE STOCK_ID = ?", normal, reserved, allocated, safety, defective, stockId);
    }

    private void due(LocalDate day) {
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET LEGAL_SHIP_DUE_DT = ? WHERE SHIPMENT_REQUEST_ID = ?", day, READY_REQUEST);
    }

    private Map<String, Object> sections(long adminUserId) {
        return dashboards.dashboard(adminUserId, "inventory", null).sections();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> stocks(long adminUserId) {
        return (List<Map<String, Object>>) sections(adminUserId).get("stocks");
    }

    private Map<String, Object> row(long adminUserId, long warehouseId) {
        return stocks(adminUserId).stream().filter(r -> num(r.get("warehouseId")) == warehouseId).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private long todo(long adminUserId, String key) {
        return num(((Map<String, Object>) sections(adminUserId).get("todo")).get(key));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> trendRows() {
        return (List<Map<String, Object>>) sections(ROOT).get("trend");
    }

    private static long num(Object v) {
        return ((Number) v).longValue();
    }

    private static long diff(Map<String, Object> was, Map<String, Object> now, String key) {
        return num(now.get(key)) - num(was.get(key));
    }
}
