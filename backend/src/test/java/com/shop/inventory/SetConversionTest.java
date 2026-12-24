package com.shop.inventory;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.service.SetConversionService;
import com.shop.inventory.service.SetConversionService.Kind;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.product.service.SetComponentService;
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

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 세트 풀기·되묶기와 정정 (구현 IM-277 A~IM-282 A). 테스트 데이터: 파자마 세트 SKU 6 = 상의 SKU 7 + 하의 SKU 8 (각 1개, 확인함, 풀기 누적 3·되묶기 누적 1),
 * 이천(창고 1) 현재고 11·12·13 정상 18·2·2, 부산(창고 2) 14·15·16 정상 0. 11-20 풀기 3벌 요청 키 3c9e1f20-…. 관리자 21 wh.ich(이천), 22 wh.bsn(부산), 7 md.kim(재고 권한 없음).
 * 모두 커밋되므로 끝나면 현재고·구성 행을 되돌리고 원장을 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class SetConversionTest {

    static final long SET = 6, TOP = 7, BOTTOM = 8, ICH = 1, BSN = 2, ADMIN = 21;
    static final String PW = "Shop!Pass2026", OLD_KEY = "3c9e1f20-7a4b-4d18-b6e2-5f0a8c1d2e47";
    static final String STOCK_COLS = "STOCK_ID, NORMAL_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT";

    @Autowired JdbcTemplate jdbc;
    @Autowired SetConversionService conversions;
    @Autowired SetComponentService sets;
    @Autowired MockMvc mvc;
    @Autowired com.shop.admin.query.AdminStockMoveQueryService queries;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxLedger, maxSession, maxCode, maxLog, maxAction, maxChange;
    List<Map<String, Object>> savedStocks, savedSet, savedAdmins;

    @BeforeEach
    void save() {
        maxLedger = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxChange = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        savedStocks = jdbc.queryForList("SELECT " + STOCK_COLS + " FROM INV_STOCK");
        savedSet = jdbc.queryForList("SELECT * FROM PRD_SET_COMPONENT");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 21, 22)");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedger);
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
        jdbc.update("DELETE FROM PRD_SET_COMPONENT");
        for (Map<String, Object> r : savedSet) insert("PRD_SET_COMPONENT", r);
        restoreRows("INV_STOCK", "STOCK_ID", savedStocks);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    // ---------------------------------------------------------------- 통합

    @Test
    @DisplayName("풀기 3벌 → 현재고·원장 3행·구성 누적, 같은 키 재요청은 처음 결과, 다른 내용 409, 되묶기 한도 409, 되묶기 2벌")
    void breakdownAndAssemble() {
        String key = UUID.randomUUID().toString();
        LocalDateTime firstUsed = jdbc.queryForObject("SELECT FIRST_USED_AT FROM PRD_SET_COMPONENT WHERE COMPONENT_SKU_ID = 7", LocalDateTime.class);
        SetConversionService.Result r = as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, SET, ICH, 3, key));
        assertThat(r.replayed()).isFalse();
        assertThat(normal(11)).isEqualTo(15);
        assertThat(normal(12)).isEqualTo(5);
        assertThat(normal(13)).isEqualTo(4);   // 파자마 하의 정상 1 + 3 (테스트 데이터 주문 7 반품, 주문 OC-381 A)
        assertThat(jdbc.queryForList("SELECT CONCAT(STOCK_LEDGER_REASON_CD, ' ', NORMAL_DELTA_QTY, ' ', LEDGER_KEY_VAL) FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? ORDER BY 1",
                String.class, maxLedger)).containsExactly("SET_BREAKDOWN_IN 3 SET_BREAKDOWN_IN:" + key + ":12", "SET_BREAKDOWN_IN 3 SET_BREAKDOWN_IN:" + key + ":13",
                "SET_BREAKDOWN_OUT -3 SET_BREAKDOWN_OUT:" + key + ":11");
        assertThat(totals()).containsExactly("7:6:1", "8:6:1");
        assertThat(jdbc.queryForObject("SELECT FIRST_USED_AT FROM PRD_SET_COMPONENT WHERE COMPONENT_SKU_ID = 7", LocalDateTime.class)).isEqualTo(firstUsed);
        assertThat(jdbc.queryForObject("SELECT LAST_USED_AT FROM PRD_SET_COMPONENT WHERE COMPONENT_SKU_ID = 7", LocalDateTime.class)).isAfter(firstUsed);

        SetConversionService.Result again = as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, SET, ICH, 3, key.toUpperCase()));
        assertThat(again.replayed()).isTrue();
        assertThat(again.ledgerIds()).containsExactlyInAnyOrderElementsOf(r.ledgerIds());
        assertThat(normal(11)).isEqualTo(15);
        assertError(() -> as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, SET, ICH, 2, key)), ErrorCode.SET_REQUEST_KEY_REUSED);
        assertError(() -> as(ADMIN, () -> conversions.convert(Kind.ASSEMBLY, SET, ICH, 3, key)), ErrorCode.SET_REQUEST_KEY_REUSED);

        BusinessException e = assertError(() -> as(ADMIN, () -> conversions.convert(Kind.ASSEMBLY, SET, ICH, 6, UUID.randomUUID().toString())), ErrorCode.SET_ASSEMBLY_LIMIT);
        assertThat(e.properties().get("maxSetQty")).isEqualTo(5);
        as(ADMIN, () -> conversions.convert(Kind.ASSEMBLY, SET, ICH, 2, UUID.randomUUID().toString()));
        assertThat(normal(11)).isEqualTo(17);
        assertThat(normal(12)).isEqualTo(3);
        assertThat(totals()).containsExactly("7:6:3", "8:6:3");
    }

    @Test
    @DisplayName("거부: 판매 가능 부족 409(아무것도 안 바뀜), 세트 아님·구성 확인 안 됨 400, 현재고 행 없음 409, 키 없음 400, 관리자 아님 403")
    void rejections() {
        assertError(() -> as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, SET, ICH, 19, UUID.randomUUID().toString())), ErrorCode.STOCK_NOT_ENOUGH);
        jdbc.update("UPDATE INV_STOCK SET ALLOCATED_QTY = 1 WHERE STOCK_ID = 12");   // 판매 가능 = 2 − 1
        try {
            assertError(() -> as(ADMIN, () -> conversions.convert(Kind.ASSEMBLY, SET, ICH, 2, UUID.randomUUID().toString())), ErrorCode.STOCK_NOT_ENOUGH);
        } finally {
            jdbc.update("UPDATE INV_STOCK SET ALLOCATED_QTY = 0 WHERE STOCK_ID = 12");
        }
        assertThat(normal(11)).isEqualTo(18);
        assertThat(normal(13)).isEqualTo(1);   // 테스트 데이터 정상 1 (주문 OC-381 A)
        assertThat(max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER")).isEqualTo(maxLedger);
        assertThat(totals()).containsExactly("7:3:1", "8:3:1");

        assertError(() -> as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, TOP, ICH, 1, UUID.randomUUID().toString())), ErrorCode.SET_CONVERSION_INVALID);
        assertError(() -> as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, SET, 99, 1, UUID.randomUUID().toString())), ErrorCode.SET_STOCK_ROW_MISSING);
        assertError(() -> as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, SET, ICH, 1, "not-a-uuid")), ErrorCode.SET_REQUEST_KEY_REQUIRED);
        assertError(() -> ActorContext.callAs(Actor.member(1), () -> conversions.convert(Kind.BREAKDOWN, SET, ICH, 1, UUID.randomUUID().toString())),
                ErrorCode.ADMIN_ACTOR_REQUIRED);
        jdbc.update("UPDATE PRD_SET_COMPONENT SET FIRST_USED_AT = NULL, LAST_USED_AT = NULL, BREAKDOWN_COMPONENT_TOTAL_QTY = 0, REPACK_COMPONENT_TOTAL_QTY = 0,"
                + " VERIFIED_AT = NULL, VERIFIED_BY_ADMIN_USER_ID = NULL WHERE COMPONENT_SKU_ID = 8");
        assertError(() -> as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, SET, ICH, 1, UUID.randomUUID().toString())), ErrorCode.SET_CONVERSION_INVALID);
    }

    @Test
    @DisplayName("정정: 3벌 → 2벌(정정 행 3·재기록 행 3, 현재고 순차이, 누적 반영), 두 번째 정정 409, 없는 키 404, 되묶은 만큼 아래로 풀기를 줄이면 409, 되묶기 취소")
    void correction() {
        String key = UUID.randomUUID().toString();
        as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, SET, ICH, 3, key));
        assertError(() -> as(ADMIN, () -> conversions.correct(key, 2, " ")), ErrorCode.SET_CONVERSION_INVALID);
        assertError(() -> as(ADMIN, () -> conversions.correct(key, 3, "같은 수량")), ErrorCode.SET_CONVERSION_INVALID);
        SetConversionService.Corrected c = as(ADMIN, () -> conversions.correct(key, 2, "실제 2벌만 해체"));
        assertThat(c.beforeSetQty()).isEqualTo(3);
        assertThat(c.reversalLedgerIds()).hasSize(3);
        assertThat(c.repostLedgerIds()).hasSize(3);
        assertThat(normal(11)).isEqualTo(16);
        assertThat(normal(12)).isEqualTo(4);
        assertThat(totals()).containsExactly("7:5:1", "8:5:1");
        List<Map<String, Object>> rev = jdbc.queryForList("SELECT * FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL LIKE 'REVERSAL:%' AND STOCK_LEDGER_ID > ?", maxLedger);
        assertThat(rev).hasSize(3).allSatisfy(r -> {
            assertThat(r.get("REVERSED_STOCK_LEDGER_ID")).isNotNull();
            assertThat(r.get("REASON_NOTE_CN")).isEqualTo("실제 2벌만 해체");
        });
        assertThat(jdbc.queryForList("SELECT NORMAL_DELTA_QTY FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL LIKE 'REPOST:%' AND STOCK_LEDGER_ID > ? ORDER BY STOCK_ID",
                Integer.class, maxLedger)).containsExactly(-2, 2, 2);
        assertError(() -> as(ADMIN, () -> conversions.correct(key, 1, "다시")), ErrorCode.SET_CONVERSION_CORRECTED);
        assertError(() -> as(ADMIN, () -> conversions.correct(UUID.randomUUID().toString(), 1, "없음")), ErrorCode.SET_CONVERSION_NOT_FOUND);

        // 테스트 데이터 11-20 풀기 3벌을 0으로 정정하면 풀기 누적 5 → 2: 되묶기 누적을 3으로 두면 되묶기 > 풀기가 되어 409 (IC-505 A, 반영 해석)
        jdbc.update("UPDATE PRD_SET_COMPONENT SET REPACK_COMPONENT_TOTAL_QTY = 3");
        assertError(() -> as(ADMIN, () -> conversions.correct(OLD_KEY, 0, "테스트")), ErrorCode.SET_ASSEMBLY_LIMIT);
        jdbc.update("UPDATE PRD_SET_COMPONENT SET REPACK_COMPONENT_TOTAL_QTY = 1");

        String asm = UUID.randomUUID().toString();
        as(ADMIN, () -> conversions.convert(Kind.ASSEMBLY, SET, ICH, 1, asm));
        SetConversionService.Corrected cancel = as(ADMIN, () -> conversions.correct(asm, 0, "포장 불량으로 취소"));
        assertThat(cancel.repostLedgerIds()).isEmpty();
        assertThat(normal(11)).isEqualTo(16);
        assertThat(totals()).containsExactly("7:5:1", "8:5:1");
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("조회(IM-590 A·IM-591 A): 세트 목록, 최대 풀기·되묶기 수량이 서버 한도와 같음, 재고 행 없는 창고는 이유, 처리 목록은 요청마다 1건·정정 수량, 범위 403")
    void queries() {
        assertThat(queries.setSkus()).filteredOn(r -> ((Number) r.get("SKU_ID")).longValue() == SET).hasSize(1).first()
                .satisfies(r -> assertThat(r.get("READY_YN")).isEqualTo("Y"));
        var info = queries.setInfo(SET, ICH);
        assertThat(info.problem()).isNull();
        assertThat(info.components()).hasSize(2).allSatisfy(c -> assertThat(c.get("STYLE_NM")).isNotNull());
        assertThat(info.maxBreakdownQty()).isEqualTo(18);
        int limit = info.maxAssemblyQty();
        assertThat(limit).isEqualTo(1);
        assertError(() -> as(ADMIN, () -> conversions.convert(Kind.ASSEMBLY, SET, ICH, limit + 1, UUID.randomUUID().toString())), ErrorCode.STOCK_NOT_ENOUGH);   // 하의 판매 가능 1이 풀기 누적 한도보다 먼저 걸림
        assertThat(queries.setInfo(SET, 99).problem()).contains("재고 행이 없습니다");
        assertError(() -> queries.setInfo(1, ICH), ErrorCode.SET_CONVERSION_INVALID);

        String key = UUID.randomUUID().toString(), key2 = UUID.randomUUID().toString();
        long before = queries.conversions(ICH, null, null, null, null, 1, 50, List.of(ICH)).totalCnt();
        as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, SET, ICH, 3, key));
        as(ADMIN, () -> conversions.convert(Kind.ASSEMBLY, SET, ICH, 1, key2));
        as(ADMIN, () -> conversions.correct(key, 2, "한 벌 덜 풂"));
        var page = queries.conversions(ICH, null, null, null, null, 1, 50, List.of(ICH));
        assertThat(page.totalCnt()).isEqualTo(before + 2);   // 정정·재기록 행은 따로 세지 않음
        assertThat(page.items().get(0)).containsEntry("REQUEST_KEY", key2).containsEntry("KIND_CD", "ASSEMBLY").doesNotContainKey("CORRECTED_AT");   // NULL 칸은 Map에 없음
        assertThat(page.items().get(1)).containsEntry("REQUEST_KEY", key).containsEntry("CORRECTION_CN", "한 벌 덜 풂");
        assertThat(((Number) page.items().get(1).get("SET_QTY")).intValue()).isEqualTo(3);
        assertThat(((Number) page.items().get(1).get("CORRECTED_SET_QTY")).intValue()).isEqualTo(2);
        assertThat(queries.conversions(null, "BREAKDOWN", null, null, null, 1, 50, List.of(-1L)).items())
                .allSatisfy(r -> assertThat(r.get("KIND_CD")).isEqualTo("BREAKDOWN"));
        assertThat(queries.conversions(null, null, null, null, null, 1, 50, List.of()).totalCnt()).isZero();
        assertError(() -> queries.conversions(ICH, null, null, null, null, 1, 50, List.of(2L)), ErrorCode.ADMIN_SCOPE_DENIED);
        assertError(() -> queries.conversions(null, "X", null, null, null, 1, 50, List.of(-1L)), ErrorCode.STOCK_QUERY_INVALID);
    }

    @Test
    @DisplayName("동시성 ① 같은 세트 10벌 풀기 두 건: 세트 SKU 잠금으로 차례로, 판매 가능 18을 넘지 않아 하나만 성공")
    void concurrentBreakdown() throws Exception {
        List<String> out = run2(() -> outcome(() -> as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, SET, ICH, 10, UUID.randomUUID().toString()))),
                () -> outcome(() -> as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, SET, ICH, 10, UUID.randomUUID().toString()))));
        assertThat(out).containsExactlyInAnyOrder("OK", "STOCK_NOT_ENOUGH");
        assertThat(normal(11)).isEqualTo(8);
        assertThat(normal(12)).isEqualTo(12);
        assertThat(totals()).containsExactly("7:13:1", "8:13:1");
    }

    @Test
    @DisplayName("동시성 ② 풀기와 세트 구성 저장이 동시에: 둘 다 세트 SKU 행을 먼저 잠가 교착 없이 둘 다 성공")
    void concurrentBreakdownAndSave() throws Exception {
        List<Map<String, Object>> cur = sets.list(SET);
        List<SetComponentService.Line> lines = cur.stream().map(r -> new SetComponentService.Line(l(r.get("COMPONENT_SKU_ID")), (int) l(r.get("COMPONENT_QTY")),
                (int) l(r.get("PIECE_SN")), (String) r.get("COMPONENT_ROLE_CD"), (String) r.get("BREAKDOWN_LABEL_ACTION_CD"), (String) r.get("BREAKDOWN_LABEL_POSITION_CN"),
                (String) r.get("REPACK_LABEL_ACTION_CD"), i(r.get("BREAKDOWN_WORK_SORT_SN")), i(r.get("REPACK_WORK_SORT_SN")), (String) r.get("BREAKDOWN_WORK_INSTRUCTION_CN"),
                (String) r.get("REPACK_WORK_INSTRUCTION_CN"), "표시 " + r.get("COMPONENT_SKU_ID"), i(r.get("COMPONENT_DISPLAY_SORT_SN")),
                (String) r.get("COMPONENT_PURCHASE_LINK_YN"), (String) r.get("SET_PURCHASE_LINK_YN"),
                r.get("COMPONENT_PREVIEW_STYLE_MEDIA_ID") == null ? null : l(r.get("COMPONENT_PREVIEW_STYLE_MEDIA_ID")))).toList();
        List<String> out = run2(() -> outcome(() -> as(ADMIN, () -> conversions.convert(Kind.BREAKDOWN, SET, ICH, 2, UUID.randomUUID().toString()))),
                () -> outcome(() -> as(9, () -> sets.save(SET, lines))));
        assertThat(out).containsOnly("OK");
        assertThat(totals()).containsExactly("7:5:1", "8:5:1");
        assertThat(jdbc.queryForList("SELECT COMPONENT_DISPLAY_NM FROM PRD_SET_COMPONENT ORDER BY COMPONENT_SKU_ID", String.class)).containsExactly("표시 7", "표시 8");
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 재고 권한 없는 MD 403, 부산 담당의 이천 풀기 403, 이천 담당 201 → 같은 키 200 → 정정 200, 키 없음 400")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{7, 21, 22})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        String body = "{\"setSkuId\": 6, \"warehouseId\": 1, \"setQty\": 2}";
        String key = UUID.randomUUID().toString();
        Login kim = login("md.kim", 7);
        mvc.perform(kim.with(post("/api/admin/stocks/set-breakdowns")).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login bsn = login("wh.bsn", 22);
        mvc.perform(bsn.with(post("/api/admin/stocks/set-breakdowns")).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        Login ich = login("wh.ich", 21);
        mvc.perform(ich.with(get("/api/admin/stocks/set-skus/" + SET + "?warehouseId=1"))).andExpect(status().isOk()).andExpect(jsonPath("$.components.length()").value(2));
        mvc.perform(bsn.with(get("/api/admin/stocks/set-skus/" + SET + "?warehouseId=1"))).andExpect(status().isForbidden());
        mvc.perform(ich.with(get("/api/admin/stocks/set-conversions"))).andExpect(status().isOk()).andExpect(jsonPath("$.items").isArray());
        mvc.perform(ich.with(post("/api/admin/stocks/set-breakdowns")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SET_REQUEST_KEY_REQUIRED"));
        mvc.perform(ich.with(post("/api/admin/stocks/set-breakdowns")).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.ledgerIds.length()").value(3));
        mvc.perform(ich.with(post("/api/admin/stocks/set-breakdowns")).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        mvc.perform(bsn.with(post("/api/admin/stocks/set-conversions/" + key + "/correction")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"setQty\": 1, \"reasonCn\": \"수량 오입력\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        mvc.perform(ich.with(post("/api/admin/stocks/set-conversions/" + key + "/correction")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"setQty\": 1, \"reasonCn\": \"수량 오입력\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.afterSetQty").value(1));
        assertThat(normal(11)).isEqualTo(17);
        // 끝난 작업만 1행씩: 403·400과 같은 키의 재전송은 남지 않는다
        assertThat(works()).containsExactly("세트 풀기:PRD_SKU", "세트 처리 정정:INV_STOCK_LEDGER");
    }

    // ---------------------------------------------------------------- 도우미

    private int normal(long stockId) {
        return jdbc.queryForObject("SELECT NORMAL_QTY FROM INV_STOCK WHERE STOCK_ID = ?", Integer.class, stockId);
    }

    /** 구성 SKU:풀기 누적:되묶기 누적 */
    private List<String> totals() {
        return jdbc.queryForList("SELECT CONCAT(COMPONENT_SKU_ID, ':', BREAKDOWN_COMPONENT_TOTAL_QTY, ':', REPACK_COMPONENT_TOTAL_QTY) FROM PRD_SET_COMPONENT"
                + " WHERE SET_SKU_ID = 6 ORDER BY COMPONENT_SKU_ID", String.class);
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

    /** 이 시험이 남긴 작업 로그: 작업:대상 테이블 (SY-7 A, STB-85) */
    private List<String> works() {
        return jdbc.queryForList("SELECT CONCAT(REFERENCE_JSON ->> '$.\"작업\"', ':', TARGET_TABLE_NM) FROM SYS_ADMIN_ACTION_LOG"
                + " WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID", String.class, maxAction);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    private static long l(Object o) {
        return ((Number) o).longValue();
    }

    private static Integer i(Object o) {
        return o == null ? null : ((Number) o).intValue();
    }
}
