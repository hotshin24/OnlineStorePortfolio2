package com.shop.delivery;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.query.AdminQueryService;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.domain.NonOrderRecipient;
import com.shop.delivery.service.DeclaredValues;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.DispatchVoidService;
import com.shop.delivery.service.NonOrderShipmentService;
import com.shop.delivery.service.NonOrderShipmentService.Created;
import com.shop.delivery.service.NonOrderShipmentService.Input;
import com.shop.delivery.service.NonOrderShipmentService.Line;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.delivery.service.WaybillShortageService;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 비주문 출고(협찬·임직원 샘플·기타)와 신고 가액 (구현 IM-835 A, IM-836 A, IM-866 A~IM-869 A, IM-872 A).
 * 이천(창고 1)의 코트 블랙 M(SKU 1, 359,000원) 현재고 1을 정상 20·예약 0·할당 0·안전 재고 5로 맞추고, 커밋되므로 끝나면 지우고 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class NonOrderShipmentTest {

    static final long STOCK = 1, SKU = 1, PRICE = 359_000, ADMIN = 21;
    static final String PW = "Shop!Pass2026";
    static final NonOrderRecipient TO = new NonOrderRecipient(" 김하린 ", "010-7777-1234", "04001", "서울특별시 마포구 월드컵북로 1", "", "302호", "DOOR", " 경비실에 맡겨 주세요 ");

    @Autowired JdbcTemplate jdbc;
    @Autowired NonOrderShipmentService nonOrders;
    @Autowired WarehouseWorkService work;
    @Autowired DispatchVoidService voids;
    @Autowired DeliveryCompletionService completion;
    @Autowired WaybillShortageService shortages;
    @Autowired DeclaredValues declared;
    @Autowired AdminQueryService adminQuery;
    @Autowired BusinessCalendar calendar;
    @Autowired PlatformTransactionManager tm;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxReq, maxShip, maxLedger, maxCommit, maxSession, maxCode, maxLog, maxAction;
    Map<String, Object> stock;
    List<Map<String, Object>> admins;

    @BeforeEach
    void save() {
        maxReq = max("SHIPMENT_REQUEST_ID", "DLV_SHIPMENT_REQUEST");
        maxShip = max("SHIPMENT_ID", "DLV_SHIPMENT");
        maxLedger = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxCommit = max("STOCK_COMMITMENT_ID", "INV_STOCK_COMMITMENT");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        stock = jdbc.queryForMap("SELECT NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, SAFETY_STOCK_QTY, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT, LAST_OUTBOUND_AT FROM INV_STOCK WHERE STOCK_ID = ?", STOCK);
        admins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 21, 22)");
        normal(20);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT_EVENT WHERE STOCK_COMMITMENT_ID > ?", maxCommit);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? AND (REVERSED_STOCK_LEDGER_ID IS NOT NULL OR REPOSTED_FROM_STOCK_LEDGER_ID IS NOT NULL)", maxLedger);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedger);
        jdbc.update("DELETE wi FROM DLV_SHIPMENT_WAYBILL_ITEM wi JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_WAYBILL_ID = wi.SHIPMENT_WAYBILL_ID WHERE w.SHIPMENT_ID > ?", maxShip);
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_ID > ?", maxCommit);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE CORRECTED_SHIPMENT_STATUS_HIST_ID IS NOT NULL AND SHIPMENT_ID > ?", maxShip);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID > ?", maxReq);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ?", maxShip);
        jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID > ?", maxShip);
        jdbc.update("DELETE FROM DLV_SHIPMENT WHERE SHIPMENT_ID > ?", maxShip);
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID > ?", maxReq);
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID > ?", maxReq);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, SAFETY_STOCK_QTY = ?, SOLD_OUT_AT = ?, STOCK_QUANTITY_CHANGED_AT = ?, LAST_OUTBOUND_AT = ? WHERE STOCK_ID = ?",
                stock.get("NORMAL_QTY"), stock.get("RESERVED_QTY"), stock.get("ALLOCATED_QTY"), stock.get("SAFETY_STOCK_QTY"), stock.get("SOLD_OUT_AT"),
                stock.get("STOCK_QUANTITY_CHANGED_AT"), stock.get("LAST_OUTBOUND_AT"), STOCK);
        for (Map<String, Object> a : admins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ? WHERE ADMIN_USER_ID = ?",
                    a.get("PASSWORD_HASH"), a.get("MOBILE_PHONE_NUMBER_ENC"), a.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), a.get("ADMIN_USER_ID"));
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    // ---------------------------------------------------------------- 통합

    @Test
    @DisplayName("등록 → 받는 사람은 암호문, 재고 할당 → 첫 송장에서 출고 행으로 옮기고 비움 → 나눠 보내기·출고 확정 무효 뒤에도 마지막 출고에서 읽음 → 배송 완료 + 1년")
    void fullFlow() {
        UUID key = UUID.randomUUID();
        Created c = as(() -> nonOrders.create(key, input(10, null)));
        long req = c.shipmentRequestId();
        assertThat(c.created()).isTrue();
        assertThat(c.internalShipTargetDt()).isEqualTo(calendar.plus(LocalDate.now(), 3, BusinessCalendar.Kind.SHIPPING));
        assertThat(qty()).isEqualTo("20/0/10");
        Created again = as(() -> nonOrders.create(key, input(10, null)));
        assertThat(again.created()).isFalse();
        assertThat(again.shipmentRequestId()).isEqualTo(req);
        assertThat(qty()).isEqualTo("20/0/10");

        // 첫 송장 전: 요청에 암호문, 상세는 가린 이름, 가림 해제는 원문
        byte[] enc = recipient(req);
        assertThat(new String(enc, java.nio.charset.StandardCharsets.UTF_8)).doesNotContain("김하린").doesNotContain("7777");
        var d = request(adminQuery.shipment(req).body());
        assertThat(d.get("RECIPIENT_NM")).isEqualTo("김*린");
        assertThat(d).doesNotContainKey("NON_ORDER_RECIPIENT_JSON_ENC");
        assertThat(unmasked(req)).singleElement().satisfies(x -> {
            assertThat(x.get("shipmentNo")).isNull();
            assertThat(x.get("recipientContact")).isEqualTo(Map.of("recipientNm", "김하린", "recipientMobilePhone", "01077771234"));
            assertThat(x.get("deliveryAddress").toString()).contains("04001", "월드컵북로 1", "302호", "경비실에 맡겨 주세요");
        });

        assertThat(as(() -> work.release(req)).done()).isTrue();
        long item = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        long ship1 = as(() -> work.createShipment(List.of(req))).shipmentId;
        // 9장 = 3,231,000원이라 막고, 8장 = 2,872,000원은 신고 가액으로 적음 (IM-872 A)
        assertError(() -> as(() -> work.issueWaybill(ship1, List.of(new PackLine(item, 9)), "LARGE")), ErrorCode.DECLARED_VALUE_EXCEEDED);
        assertThat(recipient(req)).isNotNull();
        long wb1 = as(() -> work.issueWaybill(ship1, List.of(new PackLine(item, 8)), "LARGE")).waybillId();
        assertThat(recipient(req)).isNull();
        assertThat(declaredOf(wb1)).isEqualTo(8 * PRICE);
        Map<String, Object> s = jdbc.queryForMap("SELECT RECIPIENT_NM, PII_RETENTION_REASON_CD, DETAIL_ADDRESS_ENC FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", ship1);
        assertThat(s.get("RECIPIENT_NM")).isEqualTo("김하린");
        assertThat(s.get("PII_RETENTION_REASON_CD")).isEqualTo("NON_ORDER_DELIVERY");
        assertThat(cipher.decryptToString((byte[]) s.get("DETAIL_ADDRESS_ENC"))).isEqualTo("302호");
        dispatch(ship1, wb1);
        assertThat(requestStatus(req)).isEqualTo("PARTIALLY_SHIPPED");
        assertThat(qty()).isEqualTo("12/0/2");
        assertThat(jdbc.queryForList("SELECT CONCAT(STOCK_LEDGER_REASON_CD, ' ', NORMAL_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", String.class, maxLedger))
                .containsExactly("NON_ORDER_SHIPMENT -8");

        // 나머지 2장: 요청의 암호문은 비었으므로 마지막 출고에서 받는 사람을 읽음. 출고 확정 무효 뒤에도 같음
        long ship2 = as(() -> work.createShipment(List.of(req))).shipmentId;
        long wb2 = as(() -> work.issueWaybill(ship2, List.of(new PackLine(item, 2)), "MEDIUM")).waybillId();
        dispatch(ship2, wb2);
        assertThat(requestStatus(req)).isEqualTo("SHIPPED");
        as(() -> voids.voidDispatch(ship2, null, "OTHER", "택배사가 가져가지 않음", true, false));
        assertThat(requestStatus(req)).isEqualTo("PARTIALLY_SHIPPED");
        assertThat(qty()).isEqualTo("12/0/2");
        long ship3 = as(() -> work.createShipment(List.of(req))).shipmentId;
        assertThat(jdbc.queryForObject("SELECT RECIPIENT_NM FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", String.class, ship3)).isEqualTo("김하린");
        long wb3 = as(() -> work.issueWaybill(ship3, List.of(new PackLine(item, 2)), "MEDIUM")).waybillId();
        dispatch(ship3, wb3);
        assertThat(requestStatus(req)).isEqualTo("SHIPPED");
        assertThat(qty()).isEqualTo("10/0/0");

        // 배송 완료: 주문이 없어도 되고, 개인정보 보유는 배송 완료일 + 1년. 되돌리면 비움
        as(() -> completion.markDelivered(wb1, LocalDateTime.now(), "택배사 조회 화면"));
        assertThat(retention(ship1)).isEqualTo(LocalDate.now() + "~" + LocalDate.now().plusYears(1));
        assertError(() -> as(() -> shortages.requestMissingReship(wb1, List.of(new WaybillShortageService.ReshipInput(item, 1)))), ErrorCode.INVALID_REQUEST);
        as(() -> completion.revertDelivered(wb1, "다른 송장을 입력함"));
        assertThat(retention(ship1)).isNull();
        assertError(() -> as(() -> { nonOrders.cancel(req, "취소"); return null; }), ErrorCode.SHIPMENT_STATE_CONFLICT);
    }

    @Test
    @DisplayName("거절: 안전 재고, 보상품, 지난 목표일, 없는 회원·상품, 전화번호. 두 요청 합치기 409. 작업 지시 전 취소는 재고를 풀고 받는 사람을 지움")
    void rejectAndCancel() {
        normal(6);   // 안전 재고 5라 1장만
        assertError(() -> create(2, null), ErrorCode.OUT_OF_STOCK);
        assertThat(max("SHIPMENT_REQUEST_ID", "DLV_SHIPMENT_REQUEST")).isEqualTo(maxReq);
        normal(20);
        for (Input bad : List.of(in("COMPENSATION", null, null, TO, SKU), in("SPONSORSHIP", null, LocalDate.now().minusDays(1), TO, SKU),
                in("SPONSORSHIP", "M0000000000", null, TO, SKU), in("SPONSORSHIP", null, null, TO, 99_999_999L),
                in("SPONSORSHIP", null, null, new NonOrderRecipient("김하린", "12", "04001", "서울", null, "1호", null, null), SKU)))
            assertError(() -> as(() -> nonOrders.create(UUID.randomUUID(), bad)), ErrorCode.INVALID_REQUEST);
        assertError(() -> ActorContext.callAs(Actor.member(1), () -> nonOrders.create(UUID.randomUUID(), input(1, null))), ErrorCode.ADMIN_ACTOR_REQUIRED);
        assertThat(qty()).isEqualTo("20/0/0");

        LocalDate pick = LocalDate.now().plusDays(30);
        Created a = create(1, pick), b = create(2, null);
        assertThat(a.internalShipTargetDt()).isEqualTo(pick);
        for (Created x : List.of(a, b)) as(() -> work.release(x.shipmentRequestId()));
        assertError(() -> as(() -> work.createShipment(List.of(a.shipmentRequestId(), b.shipmentRequestId()))), ErrorCode.SHIPMENT_MERGE_NOT_ALLOWED);
        assertError(() -> cancel(a), ErrorCode.SHIPMENT_STATE_CONFLICT);

        Created c = create(3, null);
        assertThat(qty()).isEqualTo("20/0/6");
        cancel(c);
        assertThat(requestStatus(c.shipmentRequestId())).isEqualTo("CANCELED");
        assertThat(recipient(c.shipmentRequestId())).isNull();
        assertThat(qty()).isEqualTo("20/0/3");
        assertThat(jdbc.queryForObject("SELECT CONCAT(e.RELEASE_REASON_CD, ' ', e.EVENT_QTY) FROM INV_STOCK_COMMITMENT_EVENT e WHERE e.STOCK_COMMITMENT_ID > ?", String.class, maxCommit))
                .isEqualTo("SHIPMENT_REQUEST_CANCELED 3");
        assertThat(unmasked(c.shipmentRequestId())).isEmpty();
        assertError(() -> cancel(c), ErrorCode.SHIPMENT_STATE_CONFLICT);
    }

    @Test
    @DisplayName("신고 가액: 주문 줄은 주문 당시 1개 값, 기준 50만 원 이하면 NULL, 300만 원을 넘어도 재발번은 막지 않음")
    void declaredValue() {
        Map<String, Object> oi = jdbc.queryForMap("SELECT ORDER_ITEM_ID, SKU_ID, UNIT_PRICE_AMT FROM ORD_ORDER_ITEM WHERE SKU_ID = 1 ORDER BY ORDER_ITEM_ID LIMIT 1");
        long id = num(oi.get("ORDER_ITEM_ID")), unit = num(oi.get("UNIT_PRICE_AMT"));
        TransactionTemplate tx = new TransactionTemplate(tm);
        tx.executeWithoutResult(s -> {
            assertThat(declared.forNewBox(List.of(new DeclaredValues.Line(id, SKU, 1)))).isNull();
            assertThat(declared.forNewBox(List.of(new DeclaredValues.Line(id, SKU, 2)))).isEqualTo(2 * unit);
            assertThat(declared.forNewBox(List.of(new DeclaredValues.Line(id, SKU, 1), new DeclaredValues.Line(null, SKU, 1)))).isEqualTo(unit + PRICE);
            assertThat(declared.forReissue(List.of(new DeclaredValues.Line(id, SKU, 10)))).isEqualTo(10 * unit);
        });
    }

    @Test
    @DisplayName("출고 상세의 정보주체: 회원 주문이면 그 회원, 회원을 적은 비주문 출고면 받는 회원, 아니면 없음")
    void subject() {
        Map<String, Object> m = jdbc.queryForMap("SELECT r.SHIPMENT_REQUEST_ID, o.MEMBER_ID FROM DLV_SHIPMENT_REQUEST r JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID WHERE o.MEMBER_ID IS NOT NULL LIMIT 1");
        var s = adminQuery.shipment(num(m.get("SHIPMENT_REQUEST_ID"))).subject();
        assertThat(s.typeCd() + ":" + s.refVal()).isEqualTo("MEMBER:" + m.get("MEMBER_ID"));
        String no = jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = 1", String.class);
        Created c = as(() -> nonOrders.create(UUID.randomUUID(), in("EMPLOYEE_SAMPLE", no, null, TO, SKU)));
        assertThat(adminQuery.shipment(c.shipmentRequestId()).subject().refVal()).isEqualTo("1");
        assertThat(adminQuery.shipment(create(1, null).shipmentRequestId()).subject().typeCd()).isEqualTo("NONE");
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성 ① 남은 2장을 두고 2장씩 두 요청: 하나만 성공")
    void concurrentCreate() throws Exception {
        normal(7);
        List<String> out = run2(() -> outcome(() -> create(2, null)), () -> outcome(() -> create(2, null)));
        assertThat(out).containsExactlyInAnyOrder("OK", "OUT_OF_STOCK");
        assertThat(qty()).isEqualTo("7/0/2");
    }

    @Test
    @DisplayName("동시성 ② 작업 지시와 취소가 동시에: 먼저 잠근 쪽만 반영되고 재고가 맞음")
    void releaseVersusCancel() throws Exception {
        Created c = create(2, null);
        List<String> out = run2(() -> outcome(() -> as(() -> work.release(c.shipmentRequestId()))), () -> outcome(() -> cancel(c)));
        assertThat(out).containsExactlyInAnyOrder("OK", "SHIPMENT_STATE_CONFLICT");
        assertThat(requestStatus(c.shipmentRequestId()) + " " + qty()).isIn("CANCELED 20/0/0", "WAREHOUSE_WORKING 20/0/2");
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: MD 403, 부산 담당 403, 이천 담당 상품 찾기 → 등록 201 → 같은 키 200 → 취소 204, 지연 안내는 비주문이면 409. 작업 로그에 받는 사람 값 없음")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{7, 21, 22})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt(phone(id)), id);
        String url = "/api/admin/shipment-requests/non-order", key = UUID.randomUUID().toString();
        String body = "{\"typeCd\": \"SPONSORSHIP\", \"reasonDesc\": \"겨울 코트 협찬\", \"recipient\": {\"recipientNm\": \"김하린\", \"mobilePhone\": \"01077771234\", \"postalCode\": \"04001\","
                + " \"roadAddr\": \"서울특별시 마포구 월드컵북로 1\", \"detailAddress\": \"302호\"}, \"lines\": [{\"skuId\": 1, \"qty\": 1}]}";
        Login kim = login("md.kim", 7), bsn = login("wh.bsn", 22), ich = login("wh.ich", 21);
        mvc.perform(kim.with(post(url)).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(bsn.with(post(url)).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        String style = jdbc.queryForObject("SELECT s.STYLE_NO FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE k.SKU_ID = 1", String.class);
        mvc.perform(ich.with(get(url + "/skus")).param("no", style)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.SKU_ID == 1)].AVAILABLE_QTY").value(15));
        mvc.perform(ich.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        mvc.perform(ich.with(post(url)).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.shipmentRequestStatusCd").value("READY"));
        mvc.perform(ich.with(post(url)).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        long id = max("SHIPMENT_REQUEST_ID", "DLV_SHIPMENT_REQUEST");
        mvc.perform(ich.with(post("/api/admin/shipment-requests/" + id + "/delay-notice"))).andExpect(status().isBadRequest());   // 화면에서 본 안내 수는 필수 (STB-94)
        mvc.perform(ich.with(post("/api/admin/shipment-requests/" + id + "/delay-notice?seenCnt=0"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DELAY_NOTICE_NOT_ALLOWED"));
        String cancel = "/api/admin/shipment-requests/" + id + "/non-order-cancel", why = "{\"reasonDesc\": \"촬영 취소\"}";
        mvc.perform(bsn.with(post(cancel)).contentType(MediaType.APPLICATION_JSON).content(why)).andExpect(status().isForbidden());
        mvc.perform(ich.with(post(cancel)).contentType(MediaType.APPLICATION_JSON).content(why)).andExpect(status().isNoContent());
        List<String> logs = jdbc.queryForList("SELECT CONCAT(ACTION_TYPE_CD, ' ', TARGET_TABLE_NM, ' ', REFERENCE_JSON) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID",
                String.class, maxAction);
        assertThat(logs).hasSize(2).noneMatch(x -> x.contains("김하린") || x.contains("7777"));
        assertThat(logs.get(0)).startsWith("CREATE DLV_SHIPMENT_REQUEST");
        assertThat(logs.get(1)).startsWith("STATUS_CHANGE DLV_SHIPMENT_REQUEST").contains("촬영 취소");
    }

    // ---------------------------------------------------------------- 도우미

    private static Input in(String type, String memberNo, LocalDate target, NonOrderRecipient to, long sku) {
        return new Input(type, "12월 겨울 코트 협찬, 마케팅팀 요청", memberNo, target, to, List.of(new Line(sku, 1)));
    }

    private static Input input(int qty, LocalDate target) {
        return new Input("SPONSORSHIP", "12월 겨울 코트 협찬, 마케팅팀 요청", null, target, TO, List.of(new Line(SKU, qty)));
    }

    private Created create(int qty, LocalDate target) {
        return as(() -> nonOrders.create(UUID.randomUUID(), input(qty, target)));
    }

    private Object cancel(Created c) {
        return as(() -> { nonOrders.cancel(c.shipmentRequestId(), "촬영 취소"); return null; });
    }

    private void dispatch(long shipmentId, long waybillId) {
        as(() -> { work.verifyPack(waybillId, "BARCODE_SCAN"); return null; });
        var r = as(() -> work.dispatch(shipmentId));
        assertThat(r.done()).as(String.valueOf(r)).isTrue();
    }

    private void normal(int n) {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = 0, ALLOCATED_QTY = 0, SAFETY_STOCK_QTY = 5, SOLD_OUT_AT = NULL WHERE STOCK_ID = ?", n, STOCK);
    }

    /** 정상/예약/할당 */
    private String qty() {
        return jdbc.queryForObject("SELECT CONCAT_WS('/', NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY) FROM INV_STOCK WHERE STOCK_ID = ?", String.class, STOCK);
    }

    private byte[] recipient(long req) {
        return jdbc.queryForObject("SELECT NON_ORDER_RECIPIENT_JSON_ENC FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", byte[].class, req);
    }

    private String requestStatus(long req) {
        return jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, req);
    }

    private Long declaredOf(long waybill) {
        return jdbc.queryForObject("SELECT DECLARED_VALUE_AMT FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", Long.class, waybill);
    }

    private String retention(long shipment) {
        return jdbc.queryForObject("SELECT CONCAT(PII_RETENTION_BASE_DT, '~', PII_RETENTION_END_DT) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", String.class, shipment);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> request(Object body) {
        return (Map<String, Object>) ((Map<String, Object>) body).get("request");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> unmasked(long req) {
        return (List<Map<String, Object>>) adminQuery.unmaskShipment(req, Set.of("RECIPIENT_CONTACT", "DELIVERY_ADDRESS"), ADMIN).body().get("recipients");
    }

    private static <T> T as(Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(ADMIN), work::get);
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

    private static long num(Object o) {
        return ((Number) o).longValue();
    }

    @Test
    @DisplayName("도서산간 (IM-993): 비주문 출고도 제주로는 등록되지 않고 재고도 잡지 않는다")
    void remoteArea() {
        var to = new NonOrderRecipient("김하린", "010-7777-1234", "63309", "제주특별자치도 제주시 첨단로 242", "", "302호", "DOOR", null);
        Long before = jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST", Long.class);
        assertThatThrownBy(() -> as(() -> nonOrders.create(UUID.randomUUID(), in("SPONSORSHIP", null, null, to, SKU))))
                .isInstanceOfSatisfying(com.shop.common.web.BusinessException.class, e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.DELIVERY_AREA_NOT_SUPPORTED));
        var shortNm = new NonOrderRecipient("김하린", "010-7777-1234", "06236", "경북 울릉군 울릉읍 도동1길 1", "", "302호", "DOOR", null);   // 우편번호를 육지 번호로 적음
        assertThatThrownBy(() -> as(() -> nonOrders.create(UUID.randomUUID(), in("SPONSORSHIP", null, null, shortNm, SKU))))
                .isInstanceOfSatisfying(com.shop.common.web.BusinessException.class, e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.DELIVERY_AREA_NOT_SUPPORTED));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST", Long.class)).isEqualTo(before);
    }
}
