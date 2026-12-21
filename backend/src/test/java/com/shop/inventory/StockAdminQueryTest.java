package com.shop.inventory;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.query.AdminStockQueryService;
import com.shop.admin.query.AdminStockQueryService.More;
import com.shop.admin.query.AdminStockQueryService.Page;
import com.shop.admin.query.AdminStockQueryService.Search;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 재고 현황 조회와 엑셀 (구현 IM-504 A~IM-509 A). 조회만 하므로 테스트 데이터를 바꾸지 않는다.
 * 기대값은 같은 조건의 SQL로 직접 센 값과 비교한다. 관리자 7 md.kim(MD, 재고 조회만), 21 wh.ich(이천), 22 wh.bsn(부산).
 * HTTP 테스트가 남기는 세션·인증번호·작업 로그와 관리자 행은 끝나면 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class StockAdminQueryTest {

    static final long ICH = 1, BSN = 2;
    static final String PW = "Shop!Pass2026";
    static final List<Long> ALL = List.of(-1L);

    @Autowired JdbcTemplate jdbc;
    @Autowired AdminStockQueryService stocks;
    @Autowired com.shop.inventory.service.StockExceptionService exceptions;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxSession, maxCode, maxLog, maxAction;
    List<Map<String, Object>> savedAdmins;

    @BeforeEach
    void save() {
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 21, 22)");
    }

    @AfterEach
    void restore() {
        restoreRows(savedAdmins);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    @Test
    @DisplayName("조건 없는 목록: 총건수·합계는 조건 전체, 쪽 크기만큼 일반 주문 가능 적은 순, 쪽 크기 501은 400")
    void listAll() {
        Page p = stocks.list(search(null, null, false, null), 1, 2, ALL);
        long cnt = jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK", Long.class);
        assertThat(p.totalCnt()).isEqualTo(cnt);
        assertThat(p.items()).hasSize(2);
        assertThat(n(p.totals().get("NORMAL_QTY"))).isEqualTo(jdbc.queryForObject("SELECT SUM(NORMAL_QTY) FROM INV_STOCK", Long.class));
        assertThat(n(p.totals().get("PHYSICAL_TOTAL_QTY"))).isEqualTo(jdbc.queryForObject("SELECT SUM(PHYSICAL_TOTAL_QTY) FROM INV_STOCK", Long.class));
        long first = jdbc.queryForObject("SELECT STOCK_ID FROM INV_STOCK ORDER BY GENERAL_ORDERABLE_QTY, AVAILABLE_QTY, STOCK_ID LIMIT 1", Long.class);
        assertThat(n(p.items().get(0).get("STOCK_ID"))).isEqualTo(first);
        Page p2 = stocks.list(search(null, null, false, null), 2, 2, ALL);
        assertThat(n(p2.items().get(0).get("STOCK_ID"))).isNotIn(n(p.items().get(0).get("STOCK_ID")), n(p.items().get(1).get("STOCK_ID")));
        assertError(() -> stocks.list(search(null, null, false, null), 1, 501, ALL), ErrorCode.STOCK_QUERY_INVALID);
        assertError(() -> stocks.list(search(null, null, false, "PRICE"), 1, 10, ALL), ErrorCode.STOCK_QUERY_INVALID);
    }

    @Test
    @DisplayName("재고 조건·상품 조건: 일반 주문 품절, 품번, 관리 분류 하위 포함, 등급 미산정이 같은 조건 SQL과 같은 행")
    void listFilters() {
        assertThat(ids(stocks.list(search(null, null, true, null), 1, 500, ALL)))
                .isEqualTo(sqlIds("SELECT STOCK_ID FROM INV_STOCK WHERE SOLD_OUT_AT IS NOT NULL"));
        String styleNo = jdbc.queryForObject("SELECT s.STYLE_NO FROM INV_STOCK st JOIN PRD_SKU k ON k.SKU_ID = st.SKU_ID"
                + " JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE st.STOCK_ID = 1", String.class);
        assertThat(ids(stocks.list(search(null, styleNo, false, null), 1, 500, ALL))).isEqualTo(sqlIds(
                "SELECT st.STOCK_ID FROM INV_STOCK st JOIN PRD_SKU k ON k.SKU_ID = st.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID"
                + " JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE s.STYLE_NO = '" + styleNo + "'"));
        String big = jdbc.queryForObject("SELECT SUBSTRING_INDEX(cat.CATEGORY_PATH_KEY_VAL, '/', 1) FROM INV_STOCK st JOIN PRD_SKU k ON k.SKU_ID = st.SKU_ID"
                + " JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID"
                + " JOIN PRD_CATEGORY cat ON cat.CATEGORY_ID = s.CATEGORY_ID WHERE st.STOCK_ID = 1", String.class);
        Search byCat = new Search(null, null, null, big, null, null, null, null, null, null, false, false, false, false, false, false, false, null);
        Set<Long> catIds = ids(stocks.list(byCat, 1, 500, ALL));
        assertThat(catIds).contains(1L).isEqualTo(sqlIds("SELECT st.STOCK_ID FROM INV_STOCK st JOIN PRD_SKU k ON k.SKU_ID = st.SKU_ID"
                + " JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID"
                + " JOIN PRD_CATEGORY cat ON cat.CATEGORY_ID = s.CATEGORY_ID WHERE cat.CATEGORY_PATH_KEY_VAL LIKE '" + big + "/%' OR cat.CATEGORY_PATH_KEY_VAL = '" + big + "'"));
        Search unrated = new Search(null, null, null, null, null, null, null, null, List.of("UNRATED"), null, false, false, false, false, false, false, false, null);
        assertThat(ids(stocks.list(unrated, 1, 500, ALL))).isEqualTo(sqlIds("SELECT STOCK_ID FROM INV_STOCK WHERE STOCK_GRADE_EVALUATION_YM IS NULL"));
        Search bad = new Search(null, null, null, null, null, null, null, null, List.of("D"), null, false, false, false, false, false, false, false, null);
        assertError(() -> stocks.list(bad, 1, 10, ALL), ErrorCode.STOCK_QUERY_INVALID);
    }

    @Test
    @DisplayName("창고 범위: 부산 담당 목록은 부산 행만, 다른 창고를 고르면 403, 담당 창고가 없으면 빈 목록")
    void listScope() {
        assertThat(ids(stocks.list(search(null, null, false, null), 1, 500, List.of(BSN))))
                .isEqualTo(sqlIds("SELECT STOCK_ID FROM INV_STOCK WHERE WAREHOUSE_ID = " + BSN));
        assertError(() -> stocks.list(search(ICH, null, false, null), 1, 10, List.of(BSN)), ErrorCode.ADMIN_SCOPE_DENIED);
        Page none = stocks.list(search(null, null, false, null), 1, 10, List.of());
        assertThat(none.totalCnt()).isZero();
        assertThat(n(none.totals().get("NORMAL_QTY"))).isZero();
    }

    @Test
    @DisplayName("상세: 원장 최근 50행 이하 최신순, 진행 중 확보만, 다른 창고 행은 범위 밖이면 IN_SCOPE false로 수량만")
    void detail() {
        long stockId = 1;
        Map<String, Object> d = stocks.detail(stocks.stock(stockId), List.of(ICH));
        @SuppressWarnings("unchecked") List<Map<String, Object>> ledger = (List<Map<String, Object>>) d.get("ledger");
        long ledgerCnt = jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE STOCK_ID = ?", Long.class, stockId);
        assertThat(ledger).hasSize((int) Math.min(ledgerCnt, 50));
        for (int i = 1; i < ledger.size(); i++)
            assertThat(n(ledger.get(i - 1).get("STOCK_LEDGER_ID"))).isGreaterThan(n(ledger.get(i).get("STOCK_LEDGER_ID")));
        @SuppressWarnings("unchecked") List<Map<String, Object>> cm = (List<Map<String, Object>>) d.get("commitments");
        assertThat(cm).allSatisfy(r -> assertThat(r.get("STOCK_COMMITMENT_STATUS_CD")).isNotEqualTo("CLOSED"));
        assertThat(cm).hasSize(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT WHERE STOCK_ID = ? AND STOCK_COMMITMENT_STATUS_CD <> 'CLOSED'",
                Integer.class, stockId));
        @SuppressWarnings("unchecked") List<Map<String, Object>> others = (List<Map<String, Object>>) d.get("otherWarehouses");
        long skuId = n(stocks.stock(stockId).get("SKU_ID"));
        assertThat(others).hasSize(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK WHERE SKU_ID = ? AND STOCK_ID <> ?", Integer.class, skuId, stockId));
        assertThat(others).allSatisfy(o -> {
            assertThat(o).doesNotContainKeys("LEDGER", "COMMITMENTS");
            assertThat(o.get("IN_SCOPE")).isEqualTo(n(o.get("WAREHOUSE_ID")) == ICH);
        });
        assertError(() -> stocks.stock(999_999), ErrorCode.STOCK_NOT_FOUND);
    }

    @Test
    @DisplayName("더보기: 원장은 before로 거슬러 올라가고 기간으로 거름, 확보는 상태로 거름, 없는 상태·뒤집힌 기간은 400")
    void more() {
        long stockId = jdbc.queryForObject("SELECT STOCK_ID FROM INV_STOCK_LEDGER GROUP BY STOCK_ID ORDER BY COUNT(*) DESC, STOCK_ID LIMIT 1", Long.class);
        List<Long> all = jdbc.queryForList("SELECT STOCK_LEDGER_ID FROM INV_STOCK_LEDGER WHERE STOCK_ID = ? ORDER BY STOCK_LEDGER_ID DESC", Long.class, stockId);
        More m = stocks.ledger(stockId, null, null, null);
        assertThat(m.items().stream().map(r -> n(r.get("STOCK_LEDGER_ID"))).toList()).isEqualTo(all.subList(0, Math.min(all.size(), 100)));
        if (all.size() >= 2) {
            More older = stocks.ledger(stockId, all.get(0), null, null);
            assertThat(n(older.items().get(0).get("STOCK_LEDGER_ID"))).isEqualTo(all.get(1));
        }
        LocalDate dt = jdbc.queryForObject("SELECT MIN(BUSINESS_DT) FROM INV_STOCK_LEDGER WHERE STOCK_ID = ?", LocalDate.class, stockId);
        assertThat(stocks.ledger(stockId, null, dt, dt).items()).allSatisfy(r -> assertThat(r.get("BUSINESS_DT").toString()).isEqualTo(dt.toString()));
        assertError(() -> stocks.ledger(stockId, null, dt.plusDays(1), dt), ErrorCode.STOCK_QUERY_INVALID);
        long cStock = jdbc.queryForObject("SELECT STOCK_ID FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_STATUS_CD = 'CLOSED' ORDER BY STOCK_ID LIMIT 1", Long.class);
        assertThat(stocks.commitments(cStock, "CLOSED", null).items()).isNotEmpty()
                .allSatisfy(r -> assertThat(r.get("STOCK_COMMITMENT_STATUS_CD")).isEqualTo("CLOSED"));
        assertError(() -> stocks.commitments(cStock, "DONE", null), ErrorCode.STOCK_QUERY_INVALID);
    }

    @Test
    @DisplayName("HTTP: MD는 목록 200·엑셀 403, 부산 담당은 이천 상세 403·부산 상세 200, 이천 담당 엑셀은 xlsx와 작업 로그 DATA_EXPORT 1행")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{7, 21, 22})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        long ichStock = jdbc.queryForObject("SELECT MIN(STOCK_ID) FROM INV_STOCK WHERE WAREHOUSE_ID = ?", Long.class, ICH);
        long bsnStock = jdbc.queryForObject("SELECT MIN(STOCK_ID) FROM INV_STOCK WHERE WAREHOUSE_ID = ?", Long.class, BSN);
        Login kim = login("md.kim", 7);
        mvc.perform(kim.with(get("/api/admin/stocks?soldOut=true"))).andExpect(status().isOk());
        mvc.perform(kim.with(get("/api/admin/stocks/export"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login bsn = login("wh.bsn", 22);
        mvc.perform(bsn.with(get("/api/admin/stocks/options"))).andExpect(status().isOk()).andExpect(jsonPath("$.brands").isArray());   // 물류 역할은 상품 마스터 권한이 없다
        mvc.perform(bsn.with(get("/api/admin/stocks/" + ichStock))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        mvc.perform(bsn.with(get("/api/admin/stocks/" + bsnStock))).andExpect(status().isOk())
                .andExpect(jsonPath("$.stock.WAREHOUSE_ID").value((int) BSN));
        mvc.perform(bsn.with(get("/api/admin/stocks?size=500"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCnt").value(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK WHERE WAREHOUSE_ID = ?", Integer.class, BSN)));
        mvc.perform(bsn.with(get("/api/admin/stocks/" + bsnStock + "/commitments?status=X"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("STOCK_QUERY_INVALID"));
        Login ich = login("wh.ich", 21);
        MvcResult r = mvc.perform(ich.with(get("/api/admin/stocks/export?grade=A&grade=UNRATED"))).andExpect(status().isOk()).andReturn();
        byte[] body = r.getResponse().getContentAsByteArray();
        assertThat(body[0]).isEqualTo((byte) 'P');
        assertThat(body[1]).isEqualTo((byte) 'K');
        List<Map<String, Object>> logs = jdbc.queryForList("SELECT * FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).get("ACTION_TYPE_CD")).isEqualTo("DATA_EXPORT");
        assertThat(logs.get(0).get("SCREEN_FUNCTION_CD")).isEqualTo("INV_STOCK");
        assertThat(n(logs.get(0).get("ADMIN_USER_ID"))).isEqualTo(21);
        long rows = jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK WHERE WAREHOUSE_ID = 1 AND (STOCK_GRADE_CD = 'A' OR STOCK_GRADE_EVALUATION_YM IS NULL)", Long.class);
        assertThat(logs.get(0).get("REFERENCE_JSON").toString()).contains("\"rows\": " + rows);
    }

    @Test
    @DisplayName("선택 목록(IM-583 A): 브랜드·시즌·관리 분류 전부, 하위 분류는 상위 바로 아래, 승인 기준 수량. 확보 행은 주문번호(IM-584 A)")
    void optionsAndOrderNo() {
        AdminStockQueryService.Options o = stocks.options();
        assertThat(o.brands()).hasSize(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_BRAND WHERE DELETED_AT IS NULL", Integer.class));
        assertThat(o.seasons()).hasSize(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_SEASON WHERE DELETED_AT IS NULL", Integer.class));
        assertThat(o.categories()).hasSize(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_CATEGORY WHERE DELETED_AT IS NULL", Integer.class));
        assertThat(o.stocktakeApprovalQty()).isEqualTo(10);
        Set<String> seen = new java.util.HashSet<>();
        String large = null, middle = null;
        for (Map<String, Object> c : o.categories()) {
            String path = (String) c.get("CATEGORY_PATH_KEY_VAL");
            long level = n(c.get("CATEGORY_LEVEL_VAL"));
            if (level == 1) large = path;
            else if (level == 2) middle = path;
            if (level == 2) assertThat(path).startsWith(large + "/");
            if (level == 3) assertThat(path).startsWith(middle + "/");
            assertThat(seen.add(path)).isTrue();
        }
        for (Map<String, Object> r : jdbc.queryForList("SELECT c.STOCK_COMMITMENT_ID, c.STOCK_ID, c.STOCK_COMMITMENT_STATUS_CD, o.ORDER_NO FROM INV_STOCK_COMMITMENT c"
                + " JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = c.ORDER_ITEM_ID JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID"))
            assertThat(stocks.commitments(n(r.get("STOCK_ID")), (String) r.get("STOCK_COMMITMENT_STATUS_CD"), null).items())
                    .anySatisfy(c -> {
                        assertThat(c.get("STOCK_COMMITMENT_ID")).isEqualTo(r.get("STOCK_COMMITMENT_ID"));
                        assertThat(c.get("ORDER_NO")).isEqualTo(r.get("ORDER_NO"));
                    });
    }

    @Test
    @DisplayName("예외 대상 상품(IM-584 A): 현재고 대상은 그 행, 입고 예정 대상은 도착 현재고의 상품·수량. 목록과 상세가 같음")
    void exceptionTarget() {
        var list = exceptions.list(null, null, null, null, null);
        assertThat(list).hasSize(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_EXCEPTION", Integer.class)).isNotEmpty();
        boolean plan = false;
        for (var v : list) {
            if (v.stockId == null && v.inboundPlanId == null) continue;
            long target = v.stockId != null ? v.stockId
                    : jdbc.queryForObject("SELECT STOCK_ID FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", Long.class, v.inboundPlanId);
            plan |= v.stockId == null;
            Map<String, Object> s = stocks.stock(target);
            assertThat(v.targetStockId).isEqualTo(target);
            assertThat(v.skuNo).isEqualTo(s.get("SKU_NO"));
            assertThat(v.styleNm).isEqualTo(s.get("STYLE_NM"));
            assertThat(v.warehouseNm).isEqualTo(s.get("WAREHOUSE_NM"));
            assertThat(v.normalQty).isEqualTo(((Number) s.get("NORMAL_QTY")).intValue());
            assertThat(exceptions.detail(v.stockExceptionId).skuNo).isEqualTo(v.skuNo);
        }
        assertThat(plan).as("입고 예정 대상 예외가 테스트 데이터에 있음").isTrue();
    }

    // ---------------------------------------------------------------- 도우미

    private static Search search(Long warehouseId, String styleNo, boolean soldOut, String sort) {
        return new Search(warehouseId, null, null, null, styleNo, null, null, null, null, null, soldOut, false, false, false, false, false, false, sort);
    }

    private static Set<Long> ids(Page p) {
        assertThat(p.items()).hasSize((int) p.totalCnt());
        return p.items().stream().map(r -> n(r.get("STOCK_ID"))).collect(Collectors.toCollection(TreeSet::new));
    }

    private Set<Long> sqlIds(String sql) {
        return new TreeSet<>(jdbc.queryForList(sql, Long.class));
    }

    private static long n(Object o) {
        return ((Number) o).longValue();
    }

    private void restoreRows(List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            List<String> cols = r.keySet().stream().filter(c -> !c.equals("ADMIN_USER_ID")).toList();
            List<Object> args = new ArrayList<>();
            cols.forEach(c -> args.add(r.get(c)));
            args.add(r.get("ADMIN_USER_ID"));
            jdbc.update("UPDATE SYS_ADMIN_USER SET " + cols.stream().map(c -> c + " = ?").collect(Collectors.joining(", ")) + " WHERE ADMIN_USER_ID = ?",
                    args.toArray());
        }
    }

    private static void assertError(Runnable r, ErrorCode code) {
        try {
            r.run();
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return;
        }
        throw new AssertionError("오류가 나지 않음: " + code);
    }

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login(String loginId, long adminId) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}")).andExpect(status().isNoContent());
        return l;
    }

    private static String phone(long id) {
        return String.format("0109000%04d", id);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }
}
