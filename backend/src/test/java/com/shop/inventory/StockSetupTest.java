package com.shop.inventory;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.excel.ExcelForm;
import com.shop.inventory.service.OpeningStockService;
import com.shop.inventory.service.StockLocationService;
import com.shop.inventory.service.StockRowService;
import com.shop.inventory.service.StockTransferService;
import com.shop.warehouse.service.WarehouseSetupService;
import com.shop.warehouse.service.WarehouseSetupService.LocationInput;
import com.shop.warehouse.service.WarehouseSetupService.WarehouseInput;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 현재고 행 만들기, 기초 재고, 대표 로케이션, 창고·로케이션 (구현 IM-619 A~IM-625 A). 테스트 데이터: SKU 9~11은 두 창고에 수량 0 행(현재고 17~22)만 있고 원장이 없다.
 * "등급 없음" 기준은 안전 재고 2·리오더 3(보관 센터도 같음). 관리자 21 wh.ich(이천), 22 wh.bsn(부산), 7 md.kim(창고 권한 없음).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class StockSetupTest {

    static final long SKU = 9, ICH = 1, BSN = 2, ADMIN = 21;
    static final String PW = "Shop!Pass2026", XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    static final String STOCK_COLS = "STOCK_ID, WAREHOUSE_ID, WAREHOUSE_LOCATION_ID, SKU_ID, STYLE_COMPOSITION_TYPE_CD, SOLD_OUT_AT, FIRST_GENERAL_ORDERABLE_AT, NORMAL_QTY, DEFECTIVE_QTY,"
            + " STOCK_QUANTITY_CHANGED_AT, SAFETY_STOCK_QTY, REORDER_POINT_QTY, LAST_PRODUCTION_INBOUND_AT, LAST_OUTBOUND_AT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT";
    static final String WH_COLS = "WAREHOUSE_ID, WAREHOUSE_NM, WAYBILL_DISPLAY_NM, POSTAL_CODE_VAL, ROAD_ADDR, DETAIL_ADDR, REPRESENTATIVE_PHONE_NO,"
            + " COURIER_CUSTOMER_CD, COURIER_PICKUP_BRANCH_CD, RESPONSIBLE_ADMIN_USER_ID, USE_YN, USE_STATUS_CHANGED_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT";

    @Autowired JdbcTemplate jdbc;
    @Autowired OpeningStockService openings;
    @Autowired StockLocationService locations;
    @Autowired StockRowService rows;
    @Autowired StockTransferService transfers;
    @Autowired WarehouseSetupService setup;
    @Autowired TransactionTemplate tx;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxLedger, maxSession, maxCode, maxLog, maxChange, maxLoc, maxPlan;
    List<Map<String, Object>> savedStocks, savedWh, savedLoc, savedAdmins;

    @BeforeEach
    void save() {
        maxLedger = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxChange = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        maxLoc = max("WAREHOUSE_LOCATION_ID", "SCM_WAREHOUSE_LOCATION");
        maxPlan = max("INBOUND_PLAN_ID", "INV_INBOUND_PLAN");
        savedStocks = jdbc.queryForList("SELECT " + STOCK_COLS + " FROM INV_STOCK WHERE SKU_ID >= 9");
        savedWh = jdbc.queryForList("SELECT " + WH_COLS + " FROM SCM_WAREHOUSE");
        savedLoc = jdbc.queryForList("SELECT WAREHOUSE_LOCATION_ID, LOCATION_USAGE_CD, USE_YN, USE_STATUS_CHANGED_AT, LOCATION_STOP_REASON_CD, LOCATION_STOP_REASON_CN,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SCM_WAREHOUSE_LOCATION");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 21, 22)");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID > ?", maxPlan);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? ORDER BY STOCK_LEDGER_ID DESC", maxLedger);
        jdbc.update("DELETE FROM INV_STOCK WHERE SKU_ID >= 9");
        restoreRows("SCM_WAREHOUSE_LOCATION", "WAREHOUSE_LOCATION_ID", savedLoc);
        jdbc.update("DELETE FROM SCM_WAREHOUSE_LOCATION WHERE WAREHOUSE_LOCATION_ID > ?", maxLoc);
        for (Map<String, Object> r : savedStocks) insert("INV_STOCK", r);
        jdbc.update("DELETE FROM SCM_WAREHOUSE WHERE WAREHOUSE_ID > 2");
        restoreRows("SCM_WAREHOUSE", "WAREHOUSE_ID", savedWh);
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    // ---------------------------------------------------------------- 현재고 행

    @Test
    @DisplayName("SKU 등록: 창고마다 수량 0 행과 기준 기본값, 다시 불러도 그대로, 기준이 없으면 막음, 창고 이동 등록은 도착 행을 만듦")
    void stockRows() {
        jdbc.update("DELETE FROM INV_STOCK WHERE SKU_ID >= 9");
        for (int n = 0; n < 2; n++) as(ADMIN, () -> tx.execute(s -> { rows.createForSku(SKU); return null; }));
        assertThat(jdbc.queryForList("SELECT CONCAT(WAREHOUSE_ID, ':', STYLE_COMPOSITION_TYPE_CD, ':', NORMAL_QTY, ':', SAFETY_STOCK_QTY, ':', REORDER_POINT_QTY, ':', CREATED_BY)"
                + " FROM INV_STOCK WHERE SKU_ID = 9 ORDER BY WAREHOUSE_ID", String.class)).containsExactly("1:SINGLE:0:2:3:21", "2:SINGLE:0:2:3:21");

        jdbc.update("UPDATE INV_STOCK_GRADE_STANDARD SET USE_YN = 'N' WHERE STANDARD_GRADE_CD = 'NONE'");
        try {
            assertError(() -> as(ADMIN, () -> tx.execute(s -> { rows.createForSku(10); return null; })), ErrorCode.STOCK_GRADE_STANDARD_MISSING);
        } finally {
            jdbc.update("UPDATE INV_STOCK_GRADE_STANDARD SET USE_YN = 'Y' WHERE STANDARD_GRADE_CD = 'NONE'");
        }
        jdbc.update("DELETE FROM INV_STOCK WHERE SKU_ID = 9 AND WAREHOUSE_ID = 2");
        as(ADMIN, () -> transfers.register(SKU, ICH, BSN, 3, LocalDate.now().plusDays(2)));
        assertThat(stock(BSN)).isNotNull();
    }

    // ---------------------------------------------------------------- 기초 재고

    @Test
    @DisplayName("입력: 원장 1행·판매 가능 일시, 두 번째 409, 정정은 되돌림 + 재기록 한 번만, 예약·할당보다 줄이면 409")
    void openingAndCorrection() {
        jdbc.update("DELETE FROM INV_STOCK WHERE SKU_ID = 9 AND WAREHOUSE_ID = 1");   // 빠진 행도 입력할 때 만든다 (IM-620 A)
        OpeningStockService.Saved s = as(ADMIN, () -> openings.register(ICH, List.of(new OpeningStockService.Item(SKU, 40, 1), new OpeningStockService.Item(10, 0, 0)),
                LocalDate.now(), "첫 입고분"));
        assertThat(s.savedCnt()).isEqualTo(1);
        assertThat(s.zeroCnt()).isEqualTo(1);
        long stockId = stock(ICH), ledger = s.stockLedgerIds().get(0);
        Map<String, Object> st = jdbc.queryForMap("SELECT * FROM INV_STOCK WHERE STOCK_ID = ?", stockId);
        assertThat(List.of(st.get("NORMAL_QTY"), st.get("DEFECTIVE_QTY"), st.get("GENERAL_ORDERABLE_QTY"))).containsExactly(40, 1, 38);
        assertThat(st.get("FIRST_GENERAL_ORDERABLE_AT")).isNotNull();
        assertThat(st.get("SOLD_OUT_AT")).isNull();
        assertThat(jdbc.queryForObject("SELECT CONCAT(STOCK_LEDGER_REASON_CD, ' ', LEDGER_KEY_VAL, ' ', NORMAL_DELTA_QTY, ' ', DEFECTIVE_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID = ?",
                String.class, ledger)).isEqualTo("OPENING_STOCK OPENING:" + stockId + " 40 1");

        assertError(() -> as(ADMIN, () -> openings.register(ICH, List.of(new OpeningStockService.Item(SKU, 5, 0)), LocalDate.now(), null)), ErrorCode.OPENING_STOCK_INVALID);
        assertError(() -> as(ADMIN, () -> openings.register(ICH, List.of(new OpeningStockService.Item(10, 5, 0)), LocalDate.now().plusDays(1), null)), ErrorCode.OPENING_STOCK_INVALID);

        jdbc.update("UPDATE INV_STOCK SET ALLOCATED_QTY = 10 WHERE STOCK_ID = ?", stockId);
        assertError(() -> as(ADMIN, () -> openings.correct(ledger, 9, 1, "오입력")), ErrorCode.STOCK_NOT_ENOUGH);
        jdbc.update("UPDATE INV_STOCK SET ALLOCATED_QTY = 0 WHERE STOCK_ID = ?", stockId);
        OpeningStockService.Corrected c = as(ADMIN, () -> openings.correct(ledger, 38, 0, "수량 오입력"));
        assertThat(jdbc.queryForList("SELECT CONCAT(LEDGER_KEY_VAL, ' ', NORMAL_DELTA_QTY, ' ', DEFECTIVE_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? ORDER BY STOCK_LEDGER_ID",
                String.class, ledger)).containsExactly("REVERSAL:" + ledger + " -40 -1", "REPOST:" + ledger + " 38 0");
        assertThat(jdbc.queryForObject("SELECT CONCAT(NORMAL_QTY, ':', DEFECTIVE_QTY) FROM INV_STOCK WHERE STOCK_ID = ?", String.class, stockId)).isEqualTo("38:0");
        assertError(() -> as(ADMIN, () -> openings.correct(ledger, 37, 0, "또")), ErrorCode.OPENING_STOCK_CORRECTED);
        assertError(() -> as(ADMIN, () -> openings.correct(c.repostLedgerId(), 37, 0, "또")), ErrorCode.OPENING_STOCK_CORRECTED);
        assertError(() -> as(ADMIN, () -> openings.correct(999_999, 1, 0, "없음")), ErrorCode.OPENING_STOCK_NOT_FOUND);
    }

    @Test
    @DisplayName("엑셀: 검사는 틀린 줄을 모두 알려 주고 저장하지 않음, 저장은 전체 거부, 맞으면 이전 시스템 일시까지, 머리줄이 다르면 400")
    void openingExcel() {
        String sku9 = skuNo(9), sku10 = skuNo(10), sku11 = skuNo(11), today = LocalDate.now().toString();
        byte[] bad = xlsx(OpeningStockService.HEADERS, List.of(
                List.of("ICH01", sku9, "10", "0", today, "", "", "", "", ""),
                List.of("ICH01", "NO-SUCH", "10", "0", today, "", "", "", "", ""),
                List.of("ICH01", skuNo(1), "10", "0", today, "", "", "", "", ""),   // 이미 원장 있음
                List.of("ICH01", sku9, "3", "0", today, "", "", "", "", ""),        // 같은 파일 안 중복
                List.of("BSN01", sku10, "3", "0", today, "", "", "", "", ""),       // 담당 창고 아님
                List.of("ICH01", sku11, "열 개", "0", today, "", "", "", "", "")));
        OpeningStockService.Check c = as(ADMIN, () -> openings.checkExcel(bad, List.of(ICH)));
        assertThat(c.totalCnt()).isEqualTo(6);
        assertThat(c.errors()).extracting(ExcelForm.RowError::rowNo).containsExactly(3, 4, 5, 6, 7);
        assertThat(c.rows()).extracting(OpeningStockService.Row::rowNo).containsExactly(2);
        BusinessException e = assertError(() -> as(ADMIN, () -> openings.saveExcel(bad, List.of(ICH))), ErrorCode.EXCEL_ROWS_INVALID);
        assertThat((List<?>) e.properties().get("errors")).hasSize(5);
        assertThat(max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER")).isEqualTo(maxLedger);

        byte[] good = xlsx(OpeningStockService.HEADERS, List.of(
                List.of("ICH01", sku9, "1,200", "2", today, "오픈 재고", "2026-11-20", "2026-12-01 10:00", "2026-09-01 10:00", ""),
                List.of("ICH01", sku10, "0", "", today, "", "", "", "2026-09-01 10:00", "2026-11-30 12:00"),
                List.of("BSN01", sku11, "7", "0", today, "", "", "", "", "")));
        OpeningStockService.Saved s = as(ADMIN, () -> openings.saveExcel(good, List.of(-1L)));
        assertThat(s.savedCnt()).isEqualTo(2);
        Map<String, Object> st = jdbc.queryForMap("SELECT NORMAL_QTY, FIRST_GENERAL_ORDERABLE_AT, LAST_PRODUCTION_INBOUND_AT, LAST_OUTBOUND_AT FROM INV_STOCK WHERE SKU_ID = 9 AND WAREHOUSE_ID = 1");
        assertThat(st.get("NORMAL_QTY")).isEqualTo(1200);
        assertThat(st.get("FIRST_GENERAL_ORDERABLE_AT").toString()).startsWith("2026-09-01T10:00");
        assertThat(st.get("LAST_PRODUCTION_INBOUND_AT").toString()).startsWith("2026-11-20T00:00");
        assertThat(jdbc.queryForObject("SELECT DATE_FORMAT(SOLD_OUT_AT, '%m-%d %H:%i') FROM INV_STOCK WHERE SKU_ID = 10 AND WAREHOUSE_ID = 1", String.class)).isEqualTo("11-30 12:00");

        assertError(() -> as(ADMIN, () -> openings.checkExcel(xlsx(List.of("창고", "SKU"), List.of(List.of("ICH01", sku9))), List.of(-1L))), ErrorCode.EXCEL_FILE_INVALID);
        assertError(() -> as(ADMIN, () -> openings.checkExcel("글자".getBytes(), List.of(-1L))), ErrorCode.EXCEL_FILE_INVALID);
    }

    // ---------------------------------------------------------------- 로케이션·창고

    @Test
    @DisplayName("로케이션: 등록·중복 409·형식 400, 대표 지정은 같은 창고·보관·피킹·사용 중만, 쓰는 중이면 중지·용도 변경 409, 변경 로그")
    void locations() {
        long a = as(ADMIN, () -> setup.addLocation(ICH, new LocationInput("Z", "01", "05", null, "STORAGE_PICKING")));
        assertThat(setup.location(a).get("locationCd")).isEqualTo("Z-01-05");
        assertError(() -> as(ADMIN, () -> setup.addLocation(ICH, new LocationInput("Z", "01", "05", "", "DEFECTIVE"))), ErrorCode.LOCATION_DUPLICATE);
        assertError(() -> as(ADMIN, () -> setup.addLocation(ICH, new LocationInput("z", "01", "05", null, "DEFECTIVE"))), ErrorCode.LOCATION_INPUT_INVALID);
        assertError(() -> as(ADMIN, () -> setup.addLocation(ICH, new LocationInput("Z", "01", "06", null, "HOLD"))), ErrorCode.LOCATION_INPUT_INVALID);
        long stockId = stock(ICH);
        assertError(() -> as(ADMIN, () -> locations.assign(stockId, 10L, null)), ErrorCode.LOCATION_INPUT_INVALID);   // 부산
        assertError(() -> as(ADMIN, () -> locations.assign(stockId, 7L, null)), ErrorCode.LOCATION_INPUT_INVALID);    // 불량 용도
        assertError(() -> as(ADMIN, () -> locations.assign(stockId, 9L, null)), ErrorCode.LOCATION_INPUT_INVALID);    // 사용 중지
        as(ADMIN, () -> locations.assign(stockId, a, null));
        assertError(() -> as(ADMIN, () -> locations.assign(stockId, 1L, null)), ErrorCode.MASTER_CHANGED);
        assertThat(jdbc.queryForObject("SELECT CONCAT(TARGET_TABLE_NM, ' ', JSON_EXTRACT(AFTER_VALUE_JSON, '$.WAREHOUSE_LOCATION_ID')) FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?",
                String.class, maxChange)).isEqualTo("INV_STOCK " + a);

        assertError(() -> as(ADMIN, () -> { setup.stopLocation(a, "RACK_REMOVED", null, null); return null; }), ErrorCode.LOCATION_IN_USE);
        assertError(() -> as(ADMIN, () -> setup.changeUsage(a, "DEFECTIVE", null)), ErrorCode.LOCATION_IN_USE);
        as(ADMIN, () -> locations.assign(stockId, null, a));
        assertError(() -> as(ADMIN, () -> { setup.stopLocation(a, "OTHER", " ", null); return null; }), ErrorCode.LOCATION_INPUT_INVALID);
        as(ADMIN, () -> { setup.stopLocation(a, "OTHER", "통로 공사", null); return null; });
        LocalDateTime seen = (LocalDateTime) setup.location(a).get("updatedAt");
        assertError(() -> as(ADMIN, () -> { setup.resumeLocation(a, null); return null; }), ErrorCode.MASTER_CHANGED);
        as(ADMIN, () -> { setup.resumeLocation(a, seen); return null; });
        assertThat(setup.location(a).get("locationStopReasonCn")).isNull();
        assertThat(setup.locations(ICH, null, "Y", "z-01", 1, 10).totalCnt()).isEqualTo(1);

        byte[] bad = xlsx(WarehouseSetupService.HEADERS, List.of(List.of("ICH01", "Y", "01", "01", "", "보관·피킹"), List.of("ICH01", "A", "01", "01", "", "보관·피킹"),
                List.of("ICH01", "Y", "01", "01", "", "불량")));
        assertThat(as(ADMIN, () -> setup.checkExcel(bad, List.of(ICH))).errors()).extracting(ExcelForm.RowError::rowNo).containsExactly(3, 4);
        assertError(() -> as(ADMIN, () -> setup.saveExcel(bad, List.of(ICH))), ErrorCode.EXCEL_ROWS_INVALID);
        assertThat(as(ADMIN, () -> setup.saveExcel(xlsx(WarehouseSetupService.HEADERS, List.of(List.of("ICH01", "Y", "01", "01", "", "보관·피킹"),
                List.of("BSN01", "Y", "01", "01", "2", "DEFECTIVE"))), List.of(-1L)))).isEqualTo(2);
    }

    @Test
    @DisplayName("창고: 바뀐 칸만 변경 로그, 고객 코드 필수, 재고가 있으면 중지 409와 이유, 빈 창고는 중지·재개")
    void warehouses() {
        WarehouseInput in = input(ICH, "예시몰 이천센터", "031-000-0099", "30012345", 21L);
        assertThat(as(ADMIN, () -> setup.update(ICH, in))).containsExactly("REPRESENTATIVE_PHONE_NO", "RESPONSIBLE_ADMIN_USER_ID");
        assertThat(jdbc.queryForObject("SELECT JSON_LENGTH(CHANGED_COLUMN_JSON) FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", Integer.class, maxChange)).isEqualTo(2);
        assertError(() -> as(ADMIN, () -> setup.update(ICH, in)), ErrorCode.MASTER_CHANGED);   // 먼저 바뀜
        assertError(() -> as(ADMIN, () -> setup.update(ICH, input(ICH, "예시몰 이천센터", "031-000-0099", null, 21L))), ErrorCode.WAREHOUSE_INPUT_INVALID);
        assertError(() -> as(ADMIN, () -> setup.update(ICH, input(ICH, "예시몰 이천센터", "031-000-0099", "30012345", 14L))), ErrorCode.WAREHOUSE_INPUT_INVALID);   // 퇴사
        BusinessException e = assertError(() -> as(ADMIN, () -> { setup.stop(BSN, (LocalDateTime) setup.warehouse(BSN).get("updatedAt")); return null; }), ErrorCode.WAREHOUSE_IN_USE);
        assertThat(((Map<?, ?>) e.properties().get("blockers")).containsKey("stockCnt")).isTrue();

        jdbc.update("INSERT INTO SCM_WAREHOUSE (WAREHOUSE_ID, WAREHOUSE_CD, WAREHOUSE_NM, WAREHOUSE_ROLE_CD, CUSTOMER_SHIPMENT_YN, USE_YN, USE_STATUS_CHANGED_AT, WAYBILL_DISPLAY_NM,"
                + " POSTAL_CODE_VAL, ROAD_ADDR, REPRESENTATIVE_PHONE_NO, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (3, 'TST01', '시험 창고', 'STORAGE', 'N', 'Y', NOW(6), '시험',"
                + " '12345', '시험로 1', '02-000-0000', 'SYSTEM', 'test')");
        as(ADMIN, () -> { setup.stop(3, null); return null; });
        assertThat(setup.warehouse(3).get("useYn")).isEqualTo("N");
        assertError(() -> as(ADMIN, () -> openings.register(3, List.of(new OpeningStockService.Item(SKU, 5, 0)), LocalDate.now(), null)), ErrorCode.OPENING_STOCK_INVALID);
        as(ADMIN, () -> { setup.resume(3, (LocalDateTime) setup.warehouse(3).get("updatedAt")); return null; });
        assertThat(setup.warehouses(List.of(3L))).hasSize(1);
    }

    // ---------------------------------------------------------------- 동시성 (IM-625 A)

    @Test
    @DisplayName("동시성 ①: 같은 SKU의 기초 재고를 두 사람이 동시에 → 한 번만 들어감 (행이 없던 SKU)")
    void concurrentOpening() throws Exception {
        for (int n = 0; n < 5; n++) {
            jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedger);
            jdbc.update("DELETE FROM INV_STOCK WHERE SKU_ID = 9");
            Callable<String> one = () -> outcome(() -> as(ADMIN, () -> openings.register(ICH, List.of(new OpeningStockService.Item(SKU, 40, 0)), LocalDate.now(), null)));
            List<String> r = run2(one, one);
            assertThat(r).contains("OK");
            assertThat(r).containsAnyOf("OPENING_STOCK_EXISTS", "OPENING_STOCK_INVALID");
            assertThat(jdbc.queryForObject("SELECT NORMAL_QTY FROM INV_STOCK WHERE SKU_ID = 9 AND WAREHOUSE_ID = 1", Integer.class)).isEqualTo(40);
        }
    }

    @Test
    @DisplayName("동시성 ②: 로케이션 중지와 대표 지정이 동시에 → 하나만 되고, 중지된 선반을 가리키는 현재고가 없음")
    void concurrentStopAndAssign() throws Exception {
        long stockId = stock(ICH);
        for (int n = 1; n <= 5; n++) {
            String level = "0" + n;
            long a = as(ADMIN, () -> setup.addLocation(ICH, new LocationInput("Z", "09", level, null, "STORAGE_PICKING")));
            jdbc.update("UPDATE INV_STOCK SET WAREHOUSE_LOCATION_ID = NULL WHERE STOCK_ID = ?", stockId);
            List<String> r = run2(() -> outcome(() -> as(ADMIN, () -> { setup.stopLocation(a, "RACK_REMOVED", null, null); return null; })),
                    () -> outcome(() -> as(ADMIN, () -> locations.assign(stockId, a, null))));
            assertThat(r.stream().filter("OK"::equals).count()).as(r.toString()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK s JOIN SCM_WAREHOUSE_LOCATION l ON l.WAREHOUSE_LOCATION_ID = s.WAREHOUSE_LOCATION_ID WHERE l.USE_YN = 'N'", Integer.class)).isZero();
        }
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 권한 없으면 403, 담당 아닌 창고 403, 목록은 담당 창고만, 양식 받기 → 검사 → 저장, 정정, 대표 로케이션")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{7, 21, 22})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt(phone(id)), id);
        Login kim = login("md.kim", 7), bsn = login("wh.bsn", 22), ich = login("wh.ich", 21);
        mvc.perform(kim.with(get("/api/admin/warehouses"))).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(ich.with(get("/api/admin/warehouses/options"))).andExpect(status().isOk())   // 관리자 11 고를 값 (IM-661 A)
                .andExpect(jsonPath("$.usages.length()").value(3)).andExpect(jsonPath("$.stopReasons.length()").value(4)).andExpect(jsonPath("$.admins").isArray());
        mvc.perform(ich.with(get("/api/admin/warehouses"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].warehouseCd").value("ICH01"));
        mvc.perform(bsn.with(get("/api/admin/warehouses/1"))).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        String open = "{\"warehouseId\": 1, \"businessDt\": \"" + LocalDate.now() + "\", \"items\": [{\"skuId\": 9, \"normalQty\": 40, \"defectiveQty\": 0}]}";
        mvc.perform(bsn.with(post("/api/admin/opening-stocks")).contentType(MediaType.APPLICATION_JSON).content(open)).andExpect(status().isForbidden());
        mvc.perform(kim.with(post("/api/admin/opening-stocks")).contentType(MediaType.APPLICATION_JSON).content(open)).andExpect(status().isForbidden());
        mvc.perform(ich.with(get("/api/admin/opening-stocks/targets?warehouseId=1&keyword=" + skuNo(9)))).andExpect(status().isOk()).andExpect(jsonPath("$[0].enterableYn").value("Y"));
        mvc.perform(ich.with(post("/api/admin/opening-stocks")).contentType(MediaType.APPLICATION_JSON).content(open)).andExpect(status().isCreated()).andExpect(jsonPath("$.savedCnt").value(1));
        long ledger = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        mvc.perform(ich.with(get("/api/admin/opening-stocks?keyword=" + skuNo(9)))).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].correctableYn").value("Y"));
        mvc.perform(bsn.with(post("/api/admin/opening-stocks/" + ledger + "/correction")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"normalQty\": 38, \"defectiveQty\": 0, \"reasonNoteCn\": \"오입력\"}")).andExpect(status().isForbidden());
        mvc.perform(ich.with(post("/api/admin/opening-stocks/" + ledger + "/correction")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"normalQty\": 38, \"defectiveQty\": 0, \"reasonNoteCn\": \"오입력\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.normalQty").value(38));

        MvcResult t = mvc.perform(ich.with(get("/api/admin/locations/excel-template"))).andExpect(status().isOk()).andReturn();
        assertError(() -> ExcelForm.read(t.getResponse().getContentAsByteArray(), WarehouseSetupService.HEADERS, 10), ErrorCode.EXCEL_FILE_INVALID);   // 머리줄은 맞고 줄이 없음
        MockMultipartFile f = new MockMultipartFile("file", "loc.xlsx", XLSX, xlsx(WarehouseSetupService.HEADERS, List.of(List.of("ICH01", "X", "01", "01", "", "보관·피킹"))));
        mvc.perform(ich.file("/api/admin/locations/excel/check", f)).andExpect(status().isOk()).andExpect(jsonPath("$.errors.length()").value(0));
        mvc.perform(bsn.file("/api/admin/locations/excel", f)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].rowNo").value(2));
        mvc.perform(ich.file("/api/admin/locations/excel", f)).andExpect(status().isCreated()).andExpect(jsonPath("$.savedCnt").value(1));
        mvc.perform(ich.with(put("/api/admin/stocks/" + stock(ICH) + "/location")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"warehouseLocationId\": " + max("WAREHOUSE_LOCATION_ID", "SCM_WAREHOUSE_LOCATION") + "}")).andExpect(status().isOk()).andExpect(jsonPath("$.locationCd").value("X-01-01"));
    }

    // ---------------------------------------------------------------- 도우미

    private Long stock(long warehouseId) {
        return jdbc.queryForObject("SELECT STOCK_ID FROM INV_STOCK WHERE SKU_ID = 9 AND WAREHOUSE_ID = ?", Long.class, warehouseId);
    }

    private String skuNo(long id) {
        return jdbc.queryForObject("SELECT SKU_NO FROM PRD_SKU WHERE SKU_ID = ?", String.class, id);
    }

    private WarehouseInput input(long id, String sender, String phone, String carrier, Long admin) {
        Map<String, Object> w = setup.warehouse(id);
        return new WarehouseInput((String) w.get("warehouseNm"), sender, (String) w.get("postalCodeVal"), (String) w.get("roadAddr"), (String) w.get("detailAddr"), phone, carrier,
                (String) w.get("courierPickupBranchCd"), admin, (LocalDateTime) w.get("updatedAt"));
    }

    private static byte[] xlsx(List<String> headers, List<List<String>> lines) {
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook(); java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            org.apache.poi.ss.usermodel.Sheet sh = wb.createSheet();
            List<List<String>> all = new ArrayList<>(List.of(headers));
            all.addAll(lines);
            for (int r = 0; r < all.size(); r++) {
                org.apache.poi.ss.usermodel.Row row = sh.createRow(r);
                for (int c = 0; c < all.get(r).size(); c++) row.createCell(c).setCellValue(all.get(r).get(c));
            }
            wb.write(out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private void restoreRows(String table, String pk, List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            List<String> cols = r.keySet().stream().filter(c -> !c.equals(pk)).toList();
            List<Object> args = new ArrayList<>();
            cols.forEach(c -> args.add(r.get(c)));
            args.add(r.get(pk));
            jdbc.update("UPDATE " + table + " SET " + cols.stream().map(c -> c + " = ?").collect(Collectors.joining(", ")) + " WHERE " + pk + " = ?", args.toArray());
        }
    }

    private void insert(String table, Map<String, Object> r) {
        jdbc.update("INSERT INTO " + table + " (" + String.join(", ", r.keySet()) + ") VALUES (" + r.keySet().stream().map(c -> "?").collect(Collectors.joining(", "))
                + ")", r.values().toArray());
    }

    private static <T> T as(long admin, Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(admin), work);
    }

    private static String outcome(Runnable r) {
        try {
            r.run();
            return "OK";
        } catch (BusinessException e) {
            return e.code().name();
        }
    }

    private static <T> List<T> run2(Callable<T> a, Callable<T> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<T> fa = ex.submit(() -> { go.await(); return a.call(); });
            Future<T> fb = ex.submit(() -> { go.await(); return b.call(); });
            go.countDown();
            return List.of(fa.get(60, TimeUnit.SECONDS), fb.get(60, TimeUnit.SECONDS));
        } finally {
            ex.shutdownNow();
        }
    }

    private static BusinessException assertError(Runnable r, ErrorCode code) {
        try {
            r.run();
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return e;
        }
        throw new AssertionError("오류가 나지 않음: " + code);
    }

    record Login(Cookie session, Cookie csrf) {
        org.springframework.test.web.servlet.RequestBuilder file(String url, MockMultipartFile f) {
            return multipart(url).file(f).cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }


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
