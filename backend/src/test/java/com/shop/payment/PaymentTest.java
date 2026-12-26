package com.shop.payment;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.common.security.JwtProperties;
import com.shop.common.security.JwtService;
import com.shop.common.security.TokenAudience;
import com.shop.common.web.BusinessException;
import com.shop.common.web.SalesChannel;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.payment.domain.PaymentView;
import com.shop.payment.pg.FakePgClient;
import com.shop.payment.pg.PgDeclinedException;
import com.shop.payment.pg.PgUnknownResultException;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 회원 주문 결제 (IM-53 B~IM-61 A)와 반복 실패 제한 (IM-873 A~IM-876 A). 주문은 회원 1(PLATINUM)이 코트 블랙 M(SKU 1) 1벌, 결제 금액 351,820원.
 * PG는 가짜(FakePgClient): 정하지 않은 결제 키는 신한카드(토스 발급사 코드 4V → 코드 대응 SHINHAN) 일시불 승인.
 * 시각은 2026-12-06(일) 12:00 KST 고정. 주문·결제는 커밋되므로 테스트가 끝나면 이번에 만든 행을 지우고 현재고를 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PaymentTest.FixedClock.class})
class PaymentTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long MEMBER = 1;
    static final long AMOUNT = 351_820;

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(ZonedDateTime.of(NOW, kst).toInstant(), kst);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired com.shop.common.code.CodeCache codes;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired FakePgClient pg;
    @Autowired JwtProperties jwtProps;

    long maxOrderId;
    List<Map<String, Object>> savedStock;

    @BeforeEach
    void save() {
        maxOrderId = jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class);
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT FROM INV_STOCK");
    }

    @AfterEach
    void restore() {
        // 근거: V322 FK·V340 정리 순서 — 정정 자식부터 지워 환불·반품·출고 부모를 보호한다.
        jdbc.update("DELETE FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?) ORDER BY CORRECTION_SN DESC", maxOrderId);
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE d FROM PAY_PAYMENT_REFUND_DETAIL d JOIN PAY_PAYMENT_REFUND c ON c.PAYMENT_REFUND_ID = d.PAYMENT_REFUND_ID WHERE c.PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrderId);
        for (Map<String, Object> r : savedStock)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?, STOCK_QUANTITY_CHANGED_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"), r.get("SOLD_OUT_AT"),
                    r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("STOCK_ID"));
    }

    // ---------------------------------------------------------------- 도우미

    private String token() {
        return "Bearer " + new JwtService(jwtProps, Clock.systemUTC()).issue(TokenAudience.MEMBER, MEMBER).value();
    }

    /** 회원 1이 코트 블랙 M 1벌을 주문한다 */
    private String newOrder() {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        OrderCreateRequest req = new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(1L, 1)), AMOUNT, ad, "TERMS-2026-11");
        return orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", req).orderNo();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private MvcResult start(String orderNo, String requestKey, String method, String provider) throws Exception {
        String body = provider == null ? "{\"paymentMethodCd\":\"" + method + "\"}"
                : "{\"paymentMethodCd\":\"" + method + "\",\"easyPayProviderCd\":\"" + provider + "\"}";
        return mvc.perform(post("/api/members/orders/" + orderNo + "/payments").header("Authorization", token())
                .header(SalesChannel.HEADER, "APP").header("Idempotency-Key", requestKey)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private String startCard(String orderNo) throws Exception {
        MvcResult r = start(orderNo, key(), "CARD", null);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return read(r, "$.paymentNo");
    }

    private MvcResult confirm(String paymentNo, String paymentKey, long amount) throws Exception {
        return mvc.perform(post("/api/members/payments/" + paymentNo + "/confirm").header("Authorization", token())
                .contentType(MediaType.APPLICATION_JSON).content("{\"paymentKey\":\"" + paymentKey + "\",\"amount\":" + amount + "}")).andReturn();
    }

    private static <T> T read(MvcResult r, String path) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), path);
    }

    private Map<String, Object> payment(String paymentNo) {
        return jdbc.queryForMap("SELECT p.*, pr.PG_RESULT_CODE_RAW_VAL, pr.MANUAL_CHECK_REQUIRED_YN, pr.AUTHENTICATED_AT, pr.CASH_RECEIPT_TARGET_AMT,"
                + " pr.EASY_PAY_INNER_METHOD_CD, pr.EASY_PAY_INNER_CARD_AMT, pr.EASY_PAY_INNER_CASH_AMT, pr.PG_APPROVAL_TRANSACTION_NO, pr.PG_PAYMENT_STATUS_RAW_VAL"
                + " FROM PAY_PAYMENT p JOIN PAY_PAYMENT_PROCESSING pr USING (PAYMENT_ID) WHERE p.PAYMENT_NO = ?", paymentNo);
    }

    private String orderStatus(String orderNo) {
        return jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_NO = ?", String.class, orderNo);
    }

    private Map<String, Object> item(String orderNo) {
        return jdbc.queryForMap("SELECT d.*, c.STOCK_COMMITMENT_STATUS_CD FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID"
                + " JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID"
                + " JOIN INV_STOCK_COMMITMENT c ON c.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE o.ORDER_NO = ?", orderNo);
    }

    /** 이 주문 상품의 마지막 상태 이력 행: 사유:새 상태:행 버전:결제 ID 있음:만료 계기 */
    private String lastHist(String orderNo) {
        return jdbc.queryForObject("SELECT CONCAT(h.STATUS_CHANGE_REASON_CD, ':', h.AFTER_STATUS_CD, ':', h.AFTER_ORDER_ITEM_ROW_VER, ':', h.SOURCE_PAYMENT_ID IS NOT NULL, ':',"
                + " COALESCE(h.PAYMENT_EXPIRY_TRIGGER_CD, '-')) FROM ORD_ORDER_ITEM_STATUS_HIST h JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = h.ORDER_ITEM_ID"
                + " JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ? ORDER BY h.ORDER_ITEM_STATUS_HIST_ID DESC LIMIT 1", String.class, orderNo);
    }

    private static long n(Object v) {
        return ((Number) v).longValue();
    }

    // ---------------------------------------------------------------- 승인

    @Test
    @DisplayName("카드 승인: 결제·처리 정보·수단 상세, 주문·주문 상품 결제 완료와 이력, 재고 할당이 한 번에, 같은 요청 키 재요청은 같은 결제")
    void approveCard() throws Exception {
        String orderNo = newOrder();
        String reqKey = key();
        MvcResult s = start(orderNo, reqKey, "CARD", null);
        assertThat(s.getResponse().getStatus()).isEqualTo(201);
        String no = read(s, "$.paymentNo");
        assertThat(no).isEqualTo(orderNo + "001");
        assertThat((Integer) read(s, "$.requestAmt")).isEqualTo((int) AMOUNT);
        assertThat((String) read(s, "$.pgCd")).isEqualTo("TOSS_PAYMENTS");   // 카드 라우팅 1순위
        assertThat((String) read(s, "$.paymentStatusCd")).isEqualTo("READY");
        MvcResult again = start(orderNo, reqKey, "CARD", null);
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) read(again, "$.paymentNo")).isEqualTo(no);

        String pk = "pk-" + key();
        MvcResult c = confirm(no, pk, AMOUNT);
        assertThat(c.getResponse().getStatus()).as(c.getResponse().getContentAsString()).isEqualTo(200);
        assertThat((String) read(c, "$.paymentStatusCd")).isEqualTo("APPROVED");
        assertThat((String) read(c, "$.paymentDisplayStatusCd")).isEqualTo("PAID");
        assertThat((String) read(c, "$.orderStatusCd")).isEqualTo("SHIPMENT_REQUESTED");   // 같은 트랜잭션에서 출고 요청 (IM-63 A)
        assertThat(pg.calls(pk)).isEqualTo(1);

        Map<String, Object> p = payment(no);
        assertThat(n(p.get("APPROVED_AMT"))).isEqualTo(AMOUNT);
        assertThat(n(p.get("TAXABLE_SUPPLY_AMT")) + n(p.get("VAT_AMT")) + n(p.get("TAX_EXEMPT_AMT"))).isEqualTo(AMOUNT);
        assertThat(p.get("PG_TRANSACTION_NO")).isEqualTo(pk);
        assertThat(p.get("RESULT_CONFIRM_ROUTE_CD")).isEqualTo("SYNC_RESPONSE");
        assertThat(p.get("PG_APPROVAL_TRANSACTION_NO")).isEqualTo("txrd_" + pk);
        assertThat(p.get("PG_PAYMENT_STATUS_RAW_VAL")).isEqualTo("DONE");
        assertThat(p.get("MANUAL_CHECK_REQUIRED_YN")).isEqualTo("N");
        assertThat(n(p.get("CASH_RECEIPT_TARGET_AMT"))).isZero();
        Map<String, Object> d = jdbc.queryForMap("SELECT * FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID = ?", p.get("PAYMENT_ID"));
        assertThat(d.get("CARD_COMPANY_CD")).isEqualTo("SHINHAN");
        assertThat(d.get("CARD_TYPE_CD")).isEqualTo("CREDIT");
        assertThat(d.get("PAYMENT_AUTHENTICATION_METHOD_CD")).isEqualTo("APP_CARD");

        Map<String, Object> it = item(orderNo);
        assertThat(it.get("ORDER_ITEM_STATUS_CD")).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(it.get("SUPPLY_ACTION_DUE_DT")).isEqualTo(java.sql.Date.valueOf(LocalDate.of(2026, 12, 9)));   // 일요일 + 3영업일
        assertThat(it.get("STOCK_COMMITMENT_STATUS_CD")).isEqualTo("ALLOCATED");
        assertThat(jdbc.queryForList("SELECT CONCAT(h.STATUS_CHANGE_REASON_CD, ':', h.AFTER_STATUS_CD, ':', h.AFTER_ORDER_ITEM_ROW_VER, ':', h.SOURCE_PAYMENT_ID IS NOT NULL)"
                + " FROM ORD_ORDER_ITEM_STATUS_HIST h JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = h.ORDER_ITEM_ID JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID"
                + " WHERE o.ORDER_NO = ? ORDER BY h.ORDER_ITEM_STATUS_HIST_ID", String.class, orderNo))
                .containsExactly("ORDER_CREATED:PAYMENT_PENDING:0:0", "PAYMENT_APPROVED:PAID:1:1", "SHIPMENT_REQUESTED:SHIPMENT_REQUESTED:2:0");
        assertThat(jdbc.queryForObject("SELECT PAYMENT_COMPLETED_AT FROM ORD_ORDER WHERE ORDER_NO = ?", LocalDateTime.class, orderNo)).isEqualTo(NOW);

        // 승인된 결제에 승인 요청을 다시 보내면 PG를 다시 부르지 않고 지금 상태
        assertThat((String) read(confirm(no, pk, AMOUNT), "$.paymentStatusCd")).isEqualTo("APPROVED");
        assertThat(pg.calls(pk)).isEqualTo(1);
        // 결제 완료 주문은 새 결제를 받지 않음
        assertThat(start(orderNo, key(), "CARD", null).getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    @DisplayName("간편결제 카카오페이: 머니 10만 원 + 카드 나머지 = MIXED, 현금영수증 대상은 머니 금액")
    void approveEasyPay() throws Exception {
        String orderNo = newOrder();
        MvcResult s = start(orderNo, key(), "EASY_PAY", "KAKAO_PAY");
        assertThat(s.getResponse().getStatus()).isEqualTo(201);
        String no = read(s, "$.paymentNo");
        String pk = "pk-" + key();
        pg.prepare(pk, r -> FakePgClient.easyPayApproval(r, OffsetDateTime.now(Clock.systemDefaultZone()), 100_000));
        assertThat((String) read(confirm(no, pk, AMOUNT), "$.paymentStatusCd")).isEqualTo("APPROVED");
        Map<String, Object> p = payment(no);
        assertThat(p.get("EASY_PAY_INNER_METHOD_CD")).isEqualTo("MIXED");
        assertThat(n(p.get("EASY_PAY_INNER_CASH_AMT"))).isEqualTo(100_000);
        assertThat(n(p.get("EASY_PAY_INNER_CARD_AMT"))).isEqualTo(AMOUNT - 100_000);
        assertThat(n(p.get("CASH_RECEIPT_TARGET_AMT"))).isEqualTo(100_000);
        Map<String, Object> d = jdbc.queryForMap("SELECT * FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID = ?", p.get("PAYMENT_ID"));
        assertThat(d.get("PAYMENT_AUTHENTICATION_PROVIDER_CD")).isEqualTo("EASY_PAY_PROVIDER");
        assertThat(d.get("CARD_COMPANY_CD")).isEqualTo("HYUNDAI");   // 토스 61 → 코드 대응
        assertThat(orderStatus(orderNo)).isEqualTo("SHIPMENT_REQUESTED");
    }

    @Test
    void approvedMethodIsStoredFromProvider() throws Exception {
        String orderNo = newOrder();
        String no = read(start(orderNo, key(), "CARD", null), "$.paymentNo");
        String pk = "pk-" + key();
        pg.prepare(pk, r -> FakePgClient.easyPayApproval(r, OffsetDateTime.now(Clock.systemDefaultZone()), 100_000));
        assertThat((String) read(confirm(no, pk, AMOUNT), "$.paymentStatusCd")).isEqualTo("APPROVED");
        assertThat(payment(no).get("PAYMENT_METHOD_CD")).isEqualTo("EASY_PAY");
        assertThat(jdbc.queryForObject("SELECT EASY_PAY_PROVIDER_CD FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID = ?", String.class, payment(no).get("PAYMENT_ID"))).isEqualTo("KAKAO_PAY");
    }

    @Test
    void approvedCardClearsRequestedEasyPayProvider() throws Exception {
        String orderNo = newOrder();
        String no = read(start(orderNo, key(), "EASY_PAY", "KAKAO_PAY"), "$.paymentNo");
        String pk = "pk-" + key();
        pg.prepare(pk, r -> FakePgClient.cardApproval(r, OffsetDateTime.now(Clock.systemDefaultZone())));
        assertThat((String) read(confirm(no, pk, AMOUNT), "$.paymentStatusCd")).isEqualTo("APPROVED");
        assertThat(payment(no).get("PAYMENT_METHOD_CD")).isEqualTo("CARD");
        assertThat(jdbc.queryForObject("SELECT EASY_PAY_PROVIDER_CD FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID = ?", String.class, payment(no).get("PAYMENT_ID"))).isNull();
    }

    // ---------------------------------------------------------------- 실패

    @Test
    @DisplayName("결제창 이탈: 실패(USER_ABORTED, BROWSER_RETURN), 주문은 결제 대기·재고 예약 유지, 다음 시도는 차수 2")
    void browserAbort() throws Exception {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        MvcResult f = mvc.perform(post("/api/members/payments/" + no + "/fail").header("Authorization", token())
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"PAY_PROCESS_CANCELED\",\"message\":\"사용자가 결제를 취소했습니다\"}")).andReturn();
        assertThat((String) read(f, "$.paymentStatusCd")).isEqualTo("FAILED");
        Map<String, Object> p = payment(no);
        assertThat(p.get("PAYMENT_FAILURE_REASON_CD")).isEqualTo("USER_ABORTED");
        assertThat(p.get("RESULT_CONFIRM_ROUTE_CD")).isEqualTo("BROWSER_RETURN");
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_PENDING");
        assertThat(item(orderNo).get("STOCK_COMMITMENT_STATUS_CD")).isEqualTo("RESERVED");
        assertThat(startCard(orderNo)).isEqualTo(orderNo + "002");
    }

    @Test
    @DisplayName("PG 거절: 실패(코드 대응 REJECT_CARD_COMPANY → PG_DECLINED, SYNC_RESPONSE), PG 결과 코드 저장, 주문은 결제 대기")
    void pgDeclined() throws Exception {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String pk = "pk-" + key();
        pg.prepare(pk, r -> { throw new PgDeclinedException("REJECT_CARD_COMPANY", "카드사 거절: 한도 초과"); });
        assertThat((String) read(confirm(no, pk, AMOUNT), "$.paymentFailureReasonCd")).isEqualTo("PG_DECLINED");
        Map<String, Object> p = payment(no);
        assertThat(p.get("RESULT_CONFIRM_ROUTE_CD")).isEqualTo("SYNC_RESPONSE");
        assertThat(p.get("PG_RESULT_CODE_RAW_VAL")).isEqualTo("REJECT_CARD_COMPANY");
        assertThat(p.get("APPROVAL_REQUESTED_AT")).isNotNull();
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_PENDING");
    }

    @Test
    @DisplayName("인증 금액이 요청 금액과 다름: PG를 부르지 않고 실패(AMOUNT_MISMATCH, 우리 판정)")
    void amountMismatch() throws Exception {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String pk = "pk-" + key();
        assertThat((String) read(confirm(no, pk, AMOUNT - 1000), "$.paymentFailureReasonCd")).isEqualTo("AMOUNT_MISMATCH");
        Map<String, Object> p = payment(no);
        assertThat(p.get("RESULT_CONFIRM_ROUTE_CD")).isEqualTo("INTERNAL_DECISION");
        assertThat(n(p.get("AUTHENTICATED_AMT"))).isEqualTo(AMOUNT - 1000);
        assertThat(pg.calls(pk)).isZero();
    }

    @Test
    @DisplayName("인증 뒤 승인 제한 시간(10분) 경과: PG를 부르지 않고 만료(APPROVAL_TIME_LIMIT_PASSED)")
    void approvalTimeLimit() throws Exception {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String pk = "pk-" + key();
        // 인증만 기록되고 승인 요청 전에 멈춘 행 (11분 전 인증)
        jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_STATUS_CD = 'AUTHENTICATED', AUTHENTICATED_AMT = REQUEST_AMT, PG_TRANSACTION_NO = ? WHERE PAYMENT_NO = ?", pk, no);
        jdbc.update("UPDATE PAY_PAYMENT_PROCESSING pr JOIN PAY_PAYMENT p USING (PAYMENT_ID) SET pr.AUTHENTICATED_AT = ? WHERE p.PAYMENT_NO = ?", NOW.minusMinutes(11), no);
        assertThat(confirm(no, pk, AMOUNT + 1).getResponse().getStatus()).isEqualTo(400);   // 처음 인증과 금액이 다르면 거부
        assertThat((String) read(confirm(no, pk, AMOUNT), "$.paymentFailureReasonCd")).isEqualTo("APPROVAL_TIME_LIMIT_PASSED");
        assertThat(payment(no).get("PAYMENT_STATUS_CD")).isEqualTo("EXPIRED");
        assertThat(pg.calls(pk)).isZero();
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_PENDING");
    }

    @Test
    @DisplayName("승인 직전 주문 결제 기한 경과(OC-258 A): PG를 부르지 않고 결제·주문 만료, 이력 PAYMENT_TIMEOUT(APPROVAL_GATE), 재고 예약 해제")
    void approvalGateExpired() throws Exception {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        jdbc.update("UPDATE ORD_ORDER SET ORDERED_AT = ?, PAYMENT_DUE_AT = ? WHERE ORDER_NO = ?", NOW.minusMinutes(40), NOW.minusMinutes(10), orderNo);
        String pk = "pk-" + key();
        MvcResult c = confirm(no, pk, AMOUNT);
        assertThat((String) read(c, "$.paymentStatusCd")).isEqualTo("EXPIRED");
        assertThat((String) read(c, "$.paymentFailureReasonCd")).isEqualTo("ORDER_EXPIRED");
        assertThat((String) read(c, "$.orderStatusCd")).isEqualTo("PAYMENT_EXPIRED");
        assertThat(pg.calls(pk)).isZero();
        assertThat(lastHist(orderNo)).isEqualTo("PAYMENT_TIMEOUT:PAYMENT_EXPIRED:1:0:APPROVAL_GATE");
        assertThat(item(orderNo).get("STOCK_COMMITMENT_STATUS_CD")).isEqualTo("CLOSED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c USING (STOCK_COMMITMENT_ID)"
                + " JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = c.ORDER_ITEM_ID JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID"
                + " WHERE o.ORDER_NO = ? AND e.EVENT_KEY_VAL LIKE 'ORD_HIST:%'", Integer.class, orderNo)).isEqualTo(1);
    }

    private void due(String method, int minutes) {
        assertThat(jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = ? WHERE CODE_GROUP_CD = 'ORDER_POLICY' AND CODE_CD = ?", String.valueOf(minutes), "PAYMENT_DUE_" + method)).isEqualTo(1);
        codes.reload();
    }

    private Map<String, Object> order(String orderNo) {
        return jdbc.queryForMap("SELECT ORDERED_AT, PAYMENT_DUE_AT, ROW_VER, UPDATED_BY_TYPE_CD FROM ORD_ORDER WHERE ORDER_NO = ?", orderNo);
    }

    @Test
    @DisplayName("결제 수단별 기한 (IM-963 A): 시작할 때 주문 일시 + 고른 수단 기한으로 바꾸고, 지났으면 409와 기한 그대로, 기한이 더 긴 수단은 시작됨. 값이 같으면 주문 행을 쓰지 않음")
    void paymentDueByMethod() throws Exception {
        try {
            String orderNo = newOrder();
            Map<String, Object> before = order(orderNo);
            startCard(orderNo);
            assertThat(order(orderNo)).as("모두 30분이면 그대로").isEqualTo(before);

            due("CARD", 20);
            due("EASY_PAY", 60);
            startCard(orderNo);
            assertThat(order(orderNo)).containsEntry("PAYMENT_DUE_AT", NOW.plusMinutes(20)).containsEntry("UPDATED_BY_TYPE_CD", "MEMBER");
            assertThat(n(order(orderNo).get("ROW_VER"))).isEqualTo(n(before.get("ROW_VER")) + 1);
            assertThat(start(orderNo, key(), "EASY_PAY", "KAKAO_PAY").getResponse().getStatus()).isEqualTo(201);
            assertThat(order(orderNo)).containsEntry("PAYMENT_DUE_AT", NOW.plusMinutes(60));

            // 주문한 지 25분: 카드(20분)는 지났고 간편결제(60분)는 남음
            String late = newOrder();
            jdbc.update("UPDATE ORD_ORDER SET ORDERED_AT = ?, PAYMENT_DUE_AT = ? WHERE ORDER_NO = ?", NOW.minusMinutes(25), NOW.plusMinutes(5), late);
            MvcResult r = start(late, key(), "CARD", null);
            assertThat(r.getResponse().getStatus()).isEqualTo(409);
            assertThat((String) read(r, "$.code")).isEqualTo("ORDER_NOT_PAYABLE");
            assertThat(order(late)).containsEntry("PAYMENT_DUE_AT", NOW.plusMinutes(5));
            assertThat(start(late, key(), "EASY_PAY", "KAKAO_PAY").getResponse().getStatus()).isEqualTo(201);
            assertThat(order(late)).containsEntry("PAYMENT_DUE_AT", NOW.plusMinutes(35));

            // 정확히 기한이 된 순간은 지난 것 (만료 배치와 같은 경계)
            jdbc.update("UPDATE ORD_ORDER SET ORDERED_AT = ? WHERE ORDER_NO = ?", NOW.minusMinutes(60), late);
            assertThat(start(late, key(), "EASY_PAY", "KAKAO_PAY").getResponse().getStatus()).isEqualTo(409);
        } finally {
            due("CARD", 30);
            due("EASY_PAY", 30);
        }
    }

    @Test
    @DisplayName("PG 응답 없음: 결과 불명, 결과 불명 결제가 있는 주문은 새 결제를 받지 않음")
    void unknownResult() throws Exception {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String pk = "pk-" + key();
        pg.prepare(pk, r -> { throw new PgUnknownResultException("read timeout"); });
        MvcResult c = confirm(no, pk, AMOUNT);
        assertThat((String) read(c, "$.paymentStatusCd")).isEqualTo("UNKNOWN");
        assertThat((String) read(c, "$.paymentDisplayStatusCd")).isEqualTo("CHECKING");
        Map<String, Object> p = payment(no);
        assertThat(p.get("UNKNOWN_OCCURRED_AT")).isNotNull();
        assertThat(p.get("NEXT_INQUIRY_AT")).isNotNull();
        MvcResult s = start(orderNo, key(), "CARD", null);
        assertThat(s.getResponse().getStatus()).isEqualTo(409);
        assertThat((String) read(s, "$.code")).isEqualTo("PAYMENT_IN_PROGRESS");
    }

    @Test
    @DisplayName("시도 상한 10: 차수 10이 실패하면 같은 트랜잭션에서 주문 만료(이력 PAYMENT_FAILED, 결제 ID), 차수 11 시작은 거부")
    void attemptLimit() throws Exception {
        // 차수 10이 실패로 끝나면 주문 만료 (OC-246 A)
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String no10 = orderNo + "010";
        jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_SN = 10, PAYMENT_NO = ? WHERE PAYMENT_NO = ?", no10, no);
        mvc.perform(post("/api/members/payments/" + no10 + "/fail").header("Authorization", token())
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"PAY_PROCESS_CANCELED\"}")).andReturn();
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_EXPIRED");
        assertThat(lastHist(orderNo)).isEqualTo("PAYMENT_FAILED:PAYMENT_EXPIRED:1:1:-");
        assertThat(item(orderNo).get("STOCK_COMMITMENT_STATUS_CD")).isEqualTo("CLOSED");
        assertThat((String) read(start(orderNo, key(), "CARD", null), "$.code")).isEqualTo("ORDER_NOT_PAYABLE");

        // 차수 10이 아직 준비 상태면 11번째 시작은 거부
        String orderNo2 = newOrder();
        String b = startCard(orderNo2);
        jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_SN = 10, PAYMENT_NO = ? WHERE PAYMENT_NO = ?", orderNo2 + "010", b);
        assertThat((String) read(start(orderNo2, key(), "CARD", null), "$.code")).isEqualTo("PAYMENT_ATTEMPT_LIMIT_EXCEEDED");
    }

    @Test
    @DisplayName("같은 결제 요청 키를 다른 주문에 쓰면 409")
    void requestKeyReused() throws Exception {
        String k = key();
        assertThat(start(newOrder(), k, "CARD", null).getResponse().getStatus()).isEqualTo(201);
        MvcResult r = start(newOrder(), k, "CARD", null);
        assertThat((String) read(r, "$.code")).isEqualTo("PAYMENT_REQUEST_KEY_REUSED");
    }

    // ---------------------------------------------------------------- 반복 실패 제한 (9-2 A, IM-873 A~IM-876 A)

    /** 카드사 거절로 실패한 결제 n건 (한 주문의 시도 n번) */
    private void declined(int n, String card) throws Exception {
        String orderNo = newOrder();
        for (int i = 0; i < n; i++) {
            String no = startCard(orderNo), pk = "pk-" + key();
            pg.prepareCard(pk, () -> card);
            pg.prepare(pk, r -> { throw new PgDeclinedException("REJECT_CARD_COMPANY", "카드사 거절"); });
            assertThat((String) read(confirm(no, pk, AMOUNT), "$.paymentFailureReasonCd")).isEqualTo("PG_DECLINED");
        }
    }

    private int newPayments(String set, Object... args) {
        return jdbc.update("UPDATE PAY_PAYMENT SET " + set + " WHERE PAYMENT_STATUS_CD = 'FAILED' AND ORDER_ID > " + maxOrderId, args);
    }

    @Test
    @DisplayName("회원별 제한: 거절 5번이면 새 결제 시작과 열어 둔 결제의 승인이 429(결제는 그대로), 한 시간이 지나면 풀림. 고객 중단은 세지 않음")
    void memberFailLimit() throws Exception {
        String aborted = newOrder();
        for (int i = 0; i < 5; i++) {
            String no = startCard(aborted);
            mvc.perform(post("/api/members/payments/" + no + "/fail").header("Authorization", token())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"PAY_PROCESS_CANCELED\",\"message\":\"취소\"}"));
        }
        String openOrder = newOrder();
        String open = startCard(openOrder);   // 5번 중단했어도 시작된다
        declined(5, "card-" + key());

        MvcResult r = start(newOrder(), key(), "CARD", null);
        assertThat(r.getResponse().getStatus()).isEqualTo(429);
        assertThat((String) read(r, "$.code")).isEqualTo("PAYMENT_FAIL_LIMIT_EXCEEDED");
        String pk = "pk-" + key();
        assertThat(confirm(open, pk, AMOUNT).getResponse().getStatus()).isEqualTo(429);
        assertThat(pg.calls(pk)).isZero();
        assertThat(payment(open).get("PAYMENT_STATUS_CD")).isEqualTo("READY");

        assertThat(newPayments("CREATED_AT = ?", NOW.minusMinutes(60))).isEqualTo(10);
        assertThat((String) read(confirm(open, pk, AMOUNT), "$.paymentStatusCd")).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("IP별 제한: 다른 회원들의 실패라도 같은 IP에서 20번이면 429, 19번이면 통과")
    void ipFailLimit() throws Exception {
        declined(1, "card-" + key());
        newPayments("MEMBER_ID = 3");
        Map<String, Object> p = new java.util.LinkedHashMap<>(jdbc.queryForMap("SELECT * FROM PAY_PAYMENT WHERE ORDER_ID > ? AND PAYMENT_STATUS_CD = 'FAILED'", maxOrderId));
        p.keySet().removeAll(jdbc.queryForList("SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'PAY_PAYMENT'"
                + " AND (GENERATION_EXPRESSION <> '' OR COLUMN_NAME = 'PAYMENT_ID')", String.class));
        for (int i = 2; i <= 20; i++) {
            if (i == 20) startCard(newOrder());   // 19번까지는 통과
            p.put("PAYMENT_NO", ((String) p.get("PAYMENT_NO")).substring(0, 15) + String.format("%03d", 500 + i));
            p.put("PAYMENT_SN", 500 + i);
            p.put("PAYMENT_REQUEST_KEY_VAL", key());
            p.put("PG_TRANSACTION_NO", "pk-" + key());
            jdbc.update("INSERT INTO PAY_PAYMENT (" + String.join(", ", p.keySet()) + ") VALUES (" + String.join(", ", p.keySet().stream().map(x -> "?").toList()) + ")", p.values().toArray());
        }
        assertThat(start(newOrder(), key(), "CARD", null).getResponse().getStatus()).isEqualTo(429);
    }

    @Test
    @DisplayName("카드별 제한: 다른 회원이 쓰다 5번 거절된 카드면 PG에 승인을 보내지 않고 실패(ATTEMPT_LIMIT_EXCEEDED), 다른 카드와 조회 실패는 통과")
    void cardFailLimit() throws Exception {
        String bad = "card-" + key(), good = "card-" + key();
        declined(5, bad);
        newPayments("MEMBER_ID = 3");
        String orderNo = newOrder(), no = startCard(orderNo), pk = "pk-" + key();
        pg.prepareCard(pk, () -> bad);
        assertThat((String) read(confirm(no, pk, AMOUNT), "$.paymentFailureReasonCd")).isEqualTo("ATTEMPT_LIMIT_EXCEEDED");
        assertThat(pg.calls(pk)).isZero();
        assertThat(payment(no).get("RESULT_CONFIRM_ROUTE_CD")).isEqualTo("INTERNAL_DECISION");
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_PENDING");

        String no2 = startCard(orderNo), pk2 = "pk-" + key();
        pg.prepareCard(pk2, () -> good);
        assertThat((String) read(confirm(no2, pk2, AMOUNT), "$.paymentStatusCd")).isEqualTo("APPROVED");
        Map<String, Object> d = jdbc.queryForMap("SELECT d.* FROM PAY_PAYMENT_METHOD_DETAIL d JOIN PAY_PAYMENT p USING (PAYMENT_ID) WHERE p.PAYMENT_NO = ?", no2);
        assertThat(d.get("PG_CARD_IDENTIFIER_VAL")).isEqualTo(good);   // 승인 전에 만든 행을 승인 응답이 채운다
        assertThat(d.get("CARD_COMPANY_CD")).isEqualTo("SHINHAN");

        String no3 = startCard(newOrder()), pk3 = "pk-" + key();
        pg.prepareCard(pk3, () -> { throw new IllegalStateException("조회 실패"); });
        assertThat((String) read(confirm(no3, pk3, AMOUNT), "$.paymentStatusCd")).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("동시성: 실패 4번인 회원이 결제 두 건의 승인을 동시에 요청하면 PG로는 하나만 나가고, 앞 결제가 거절되면 뒤 결제는 막힌 채 남음")
    void concurrentConfirmNearLimit() throws Exception {
        declined(4, "card-" + key());
        String a = startCard(newOrder()), b = startCard(newOrder());
        String pkA = "pkA-" + key(), pkB = "pkB-" + key();
        for (String pk : List.of(pkA, pkB))
            pg.prepare(pk, r -> { sleep(700); throw new PgDeclinedException("REJECT_CARD_COMPANY", "카드사 거절"); });
        ExecutorService ex = Executors.newFixedThreadPool(2);
        List<String> out = new java.util.ArrayList<>();
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<String>> fs = new java.util.ArrayList<>();
            for (String[] x : List.of(new String[]{a, pkA}, new String[]{b, pkB}))
                fs.add(ex.submit(() -> {
                    go.await();
                    try {
                        return payments.confirm(MEMBER, x[0], new PaymentConfirmRequest(x[1], AMOUNT)).paymentStatusCd;
                    } catch (BusinessException e) {
                        return e.code().name();
                    }
                }));
            go.countDown();
            for (Future<String> f : fs) out.add(f.get());
        } finally {
            ex.shutdown();
        }
        assertThat(out).containsExactlyInAnyOrder("FAILED", "PAYMENT_FAIL_LIMIT_EXCEEDED");
        assertThat(pg.calls(pkA) + pg.calls(pkB)).isEqualTo(1);
        assertThat(List.of(payment(a).get("PAYMENT_STATUS_CD"), payment(b).get("PAYMENT_STATUS_CD"))).containsExactlyInAnyOrder("FAILED", "READY");
    }

    // ---------------------------------------------------------------- 동시성 (IM-61 A)

    @Test
    @DisplayName("동시성: 같은 결제에 승인 요청 두 번이 동시에 오면 PG는 한 번만 불리고 결과는 승인 하나")
    void concurrentSameConfirm() throws Exception {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String pk = "pk-" + key();
        CountDownLatch inPg = new CountDownLatch(1);
        pg.prepare(pk, r -> {
            inPg.countDown();
            sleep(500);
            return FakePgClient.cardApproval(r, OffsetDateTime.now());
        });
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<PaymentView>> fs = List.of(
                    ex.submit(() -> { go.await(); return payments.confirm(MEMBER, no, new PaymentConfirmRequest(pk, AMOUNT)); }),
                    ex.submit(() -> { go.await(); return payments.confirm(MEMBER, no, new PaymentConfirmRequest(pk, AMOUNT)); }));
            go.countDown();
            List<String> st = List.of(fs.get(0).get().paymentStatusCd, fs.get(1).get().paymentStatusCd);
            assertThat(st).contains("APPROVED");
            assertThat(st).allMatch(x -> x.equals("APPROVED") || x.equals("AUTHENTICATED"));   // 늦은 쪽은 승인 요청 중(결과 확인 중)이거나 승인
        } finally {
            ex.shutdown();
        }
        assertThat(pg.calls(pk)).isEqualTo(1);
        assertThat(payment(no).get("PAYMENT_STATUS_CD")).isEqualTo("APPROVED");
        assertThat(orderStatus(orderNo)).isEqualTo("SHIPMENT_REQUESTED");
    }

    @Test
    @DisplayName("동시성: 한 주문의 두 시도가 동시에 승인을 요청하면 하나만 PG를 부르고 다른 하나는 실패(DUPLICATE_PAYMENT)")
    void concurrentTwoAttempts() throws Exception {
        String orderNo = newOrder();
        String a = startCard(orderNo);
        String b = startCard(orderNo);   // 보통은 a가 "새 시도로 대체"로 만료된다
        // 두 탭에서 결제창이 함께 열린 경우를 만들려고 a를 준비 상태로 되돌린다
        jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_STATUS_CD = 'READY', PAYMENT_FAILURE_REASON_CD = NULL, RESULT_CONFIRM_ROUTE_CD = NULL,"
                + " EXPIRED_AT = NULL, RESULT_CONFIRMED_AT = NULL WHERE PAYMENT_NO = ?", a);
        String pkA = "pkA-" + key(), pkB = "pkB-" + key();
        for (String pk : List.of(pkA, pkB))
            pg.prepare(pk, r -> { sleep(300); return FakePgClient.cardApproval(r, OffsetDateTime.now()); });
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<PaymentView> fa = ex.submit(() -> { go.await(); return payments.confirm(MEMBER, a, new PaymentConfirmRequest(pkA, AMOUNT)); });
            Future<PaymentView> fb = ex.submit(() -> { go.await(); return payments.confirm(MEMBER, b, new PaymentConfirmRequest(pkB, AMOUNT)); });
            go.countDown();
            List<String> st = List.of(fa.get().paymentStatusCd, fb.get().paymentStatusCd);
            assertThat(st).containsExactlyInAnyOrder("APPROVED", "FAILED");
        } finally {
            ex.shutdown();
        }
        assertThat(pg.calls(pkA) + pg.calls(pkB)).isEqualTo(1);
        String failed = "FAILED".equals(payment(a).get("PAYMENT_STATUS_CD")) ? a : b;
        assertThat(payment(failed).get("PAYMENT_FAILURE_REASON_CD")).isEqualTo("DUPLICATE_PAYMENT");
        assertThat(orderStatus(orderNo)).isEqualTo("SHIPMENT_REQUESTED");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @SuppressWarnings("unused")
    private static String code(Throwable e) {
        return e instanceof BusinessException bx ? bx.code().name() : e.getClass().getSimpleName();
    }

    @Test
    @DisplayName("도서산간 (IM-993): 막기 전에 제주로 만든 결제 대기 주문은 결제를 시작할 수 없고 결제 행이 생기지 않는다. 이미 시작한 결제를 같은 키로 다시 물으면 그대로 돌려준다")
    void remoteArea() throws Exception {
        String started = newOrder(), jeju = newOrder(), k = key();
        assertThat(start(started, k, "CARD", null).getResponse().getStatus()).isEqualTo(201);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET POSTAL_CODE_VAL = '63309' WHERE ORDER_ID IN (SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO IN (?, ?))", started, jeju);
        MvcResult r = start(jeju, key(), "CARD", null);
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat((String) read(r, "$.code")).isEqualTo("DELIVERY_AREA_NOT_SUPPORTED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_PAYMENT p JOIN ORD_ORDER o ON o.ORDER_ID = p.ORDER_ID WHERE o.ORDER_NO = ?", Integer.class, jeju)).isZero();
        assertThat(start(started, k, "CARD", null).getResponse().getStatus()).isEqualTo(200);
    }
}
