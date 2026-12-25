package com.shop.scenario;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.crypto.FieldCipher;
import com.shop.delivery.service.DeliveryDailyCheckService;
import com.shop.inventory.service.InventoryReconService;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.notification.service.NotificationBatchService;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.order.service.OrderDailyCheckService;
import com.shop.order.service.PurchaseConfirmService;
import com.shop.payment.service.PaymentBatchService;
import com.shop.payment.service.PaymentDailyCheckService;
import com.shop.product.service.PriceBatchService;
import com.shop.product.service.ProductDisplayBatchService;
import com.shop.system.service.CodeDailyCheckService;
import com.shop.system.service.SystemDailyCheckService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 1차 전체 흐름 통합 점검 (구현 IM-709 A~IM-714 A). 단계 번호는 docs/pdf/시나리오/1차_통합시나리오.pdf와 같다.
 * <ul>
 *   <li>고객·관리자 동작은 실제 서버(임의 포트)에 HTTP로 부른다: 쿠키, CSRF, 권한, 담당 범위, JSON 모양까지 거친다 (IM-710 A).</li>
 *   <li>브랜드·시즌·컬러·관리자는 테스트 데이터, 상품·기초 재고·회원은 API로 새로 만든다 (IM-711 A).</li>
 *   <li>시계를 앞으로만 옮기고 배치는 정해진 순서로 직접 부른다 (IM-712 A).</li>
 *   <li>흐름마다 돈·재고를 계산해 비교하고, 마지막에 매일 검증과 재고 대사로 위반 0건을 본다 (IM-713 A).</li>
 * </ul>
 * 흐름은 차례로 이어진다(같은 상품의 재고를 나눠 씀). 이 클래스만 쓰는 DB 컨테이너라 행을 되돌리지 않고, 끝나면 컨텍스트와 함께 버린다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, Phase1ScenarioTest.Clocks.class})
@TestPropertySource(properties = "shop.admin.cookie-secure=false")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DirtiesContext
class Phase1ScenarioTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final String ADMIN_PW = "Shop!Pass2026", MEMBER_PW = "Shop!2026pw";
    static final String MD = "md.kim", APPROVER = "qa.park", WAREHOUSE = "wh.ich";
    static final Map<String, Long> ADMIN_IDS = Map.of(MD, 7L, APPROVER, 9L, WAREHOUSE, 21L);
    static final long PRICE = 39_000, DELIVERY_FEE = 3_000;
    static final int OPENING = 20;
    static final JsonMapper JSON = JsonMapper.builder().build();

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(day(7, 10, 0));
            return c;
        }
    }

    /** 2026-12 d일 */
    static LocalDateTime day(int d, int h, int m) {
        return LocalDateTime.of(2026, 12, d, h, m);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired FakeNotificationVendorClient messages;
    @Autowired PriceBatchService priceBatch;
    @Autowired ProductDisplayBatchService displayBatch;
    @Autowired NotificationBatchService notices;
    @Autowired PaymentBatchService paymentBatch;
    @Autowired PurchaseConfirmService confirmBatch;
    @Autowired OrderDailyCheckService orderCheck;
    @Autowired PaymentDailyCheckService paymentCheck;
    @Autowired DeliveryDailyCheckService deliveryCheck;
    @Autowired InventoryReconService stockRecon;
    @Autowired SystemDailyCheckService systemCheck;
    @Autowired CodeDailyCheckService codeCheck;

    final HttpClient http = HttpClient.newHttpClient();
    final Map<String, AdminSession> sessions = new HashMap<>();
    String styleNo;
    long skuId;
    /** 지금 맞아야 하는 정상 재고 */
    int expectedNormal;

    // ================================================================ 1. 운영 준비 (1-1 ~ 1-5)

    @BeforeAll
    void prepareShop() {
        clock.set(day(7, 10, 0));
        String hash = passwords.encode(ADMIN_PW);
        ADMIN_IDS.forEach((loginId, id) -> assertThat(jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0"
                + " WHERE ADMIN_USER_ID = ? AND LOGIN_ID = ?", hash, cipher.encrypt(adminPhone(id)), id, loginId)).isEqualTo(1));

        // 1-2 등록: 품번 발번, 컬러, SKU, 상세 콘텐츠, 검수 요청
        JsonNode style = admin(MD, "POST", "/styles", Map.of("brandId", 1, "seasonId", 4, "basic", basic(null, null)), 201);
        long styleId = style.get("styleId").asLong();
        styleNo = style.get("styleNo").asString();
        long colorId = admin(MD, "POST", "/styles/" + styleId + "/colors", Map.of("colorId", 3, "colorDisplayNm", "네이비"), 201).get("id").asLong();
        skuId = admin(MD, "POST", "/style-colors/" + colorId + "/skus", Map.of("sizeCd", "M"), 201).get("id").asLong();
        long v = admin(MD, "POST", "/styles/" + styleId + "/stage", Map.of("rowVer", 0, "styleStageCd", "SALES_REGISTRATION"), 200).get("rowVer").asLong();
        v = admin(MD, "PUT", "/styles/" + styleId + "/basic", basic(v, day(7, 12, 0)), 200).get("rowVer").asLong();
        admin(MD, "PUT", "/styles/" + styleId + "/content", Map.of("rowVer", 0, "manufacturerNm", "(주)모노웨이브", "manufacturingCountry", List.of("KR"),
                "itemNotice", Map.of("소재", "울 100%"), "sizeMeasurement", Map.of("M", Map.of("총장", 64)), "detailAttribute", Map.of("CLOSURE_TYPE", "BUTTON")), 200);
        admin(MD, "POST", "/styles/" + styleId + "/inspection-request", Map.of("rowVer", v), 200);

        // 1-4 최초 가격: 요청 → 반영 배치
        List<Map<String, Object>> lines = new ArrayList<>();
        for (String type : List.of("LIST_PRICE", "SALE_PRICE"))
            lines.add(Map.of("priceRowTypeCd", type, "styleId", styleId, "amount", PRICE, "applyStartAt", day(7, 10, 5).toString(), "priceChangeReasonCd", "INITIAL"));
        admin(MD, "POST", "/price-change-requests", Map.of("title", "최초 가격", "lines", lines), 201);
        clock.set(day(7, 10, 6));
        ok(priceBatch.applyPrices());

        // 작성한 사람은 승인 권한이 없고, 다른 관리자가 승인한다. 공개 전에는 고객에게 보이지 않는다
        admin(MD, "POST", "/styles/" + styleId + "/approve", Map.of(), 403);
        assertThat(admin(APPROVER, "POST", "/styles/" + styleId + "/approve", Map.of("comment", "승인"), 200).get("published").asBoolean()).isFalse();
        guest("GET", "/api/products/" + styleNo, 404);

        // 1-5 기초 재고 (이천 출고 센터, 담당 창고)
        JsonNode opening = admin(WAREHOUSE, "POST", "/opening-stocks", Map.of("warehouseId", 1, "businessDt", "2026-12-07", "reasonNoteCn", "오픈 재고",
                "items", List.of(Map.of("skuId", skuId, "normalQty", OPENING, "defectiveQty", 0))), 201);
        assertThat(opening.get("savedCnt").asInt()).isEqualTo(1);
        expectedNormal = OPENING;

        // 1-3 공개 시작(11:00) → 판매 시작(12:00): 공개되면 보이지만 판매 시작 전에는 살 수 없다 (IM-715 A)
        clock.set(day(7, 11, 1));
        ok(displayBatch.startDisplay());
        assertThat(guest("GET", "/api/products/" + styleNo, 200).get("saleState").asString()).isEqualTo("COMING_SOON");
        clock.set(day(7, 12, 1));
        ok(displayBatch.startDisplay());
        JsonNode open = guest("GET", "/api/products/" + styleNo, 200);
        assertThat(open.toString()).contains("\"purchasable\":true");
        stockIs(0, 0);
    }

    private Map<String, Object> basic(Long rowVersion, LocalDateTime saleStart) {
        Map<String, Object> b = new HashMap<>(Map.of("styleNm", "울 카디건", "categoryId", 27, "targetGenderCd", "UNISEX", "responsibleMdAdminUserId", 7));
        if (rowVersion != null) b.put("rowVer", rowVersion);
        if (saleStart != null) {
            b.put("saleStartAt", saleStart.toString());
            b.put("displayStartAt", saleStart.minusHours(1).toString());
        }
        return b;
    }

    // ================================================================ 2. 정상 주문 (2-1 ~ 2-11)

    @Test
    @Order(1)
    @DisplayName("정상 주문: 가입 → 상품 조회 → 주문 → 결제 → 법정 통지 → 출고 → 배송 완료 → 자동 구매 확정")
    void normalOrder() {
        clock.set(day(7, 13, 0));
        Member m = join();
        assertThat(m.call("GET", "/api/members/me", null, 200).get("gradeCd").asString()).isEqualTo("WELCOME");
        assertThat(guest("GET", "/api/products?category=TOP&size=100", 200).toString()).contains(styleNo);
        assertThat(guest("GET", "/api/products/skus?ids=" + skuId, 200).toString()).contains("\"purchasable\":true");

        Placed o = order(m, 1);
        assertThat(o.amount()).isEqualTo(PRICE + DELIVERY_FEE);
        stockIs(1, 0);
        pay(m, o);
        stockIs(0, 1);
        statusIs(m, o, "PAID_OR_LATER", "SHIPMENT_REQUESTED");

        // 2-7 계약 서면을 교부하기 전에는 작업 지시를 막는다
        Request r = request(o);
        assertThat(admin(WAREHOUSE, "POST", "/shipment-requests/" + r.id() + "/release", null, 409).get("code").asString()).isEqualTo("CONTRACT_DOCUMENT_NOT_ISSUED");
        sendNotices();
        noticed("ORD_ORDER_RECEIPT", o.id());
        noticed("ORD_CONTRACT_DOCUMENT", o.id());

        clock.set(day(8, 10, 0));
        long waybill = ship(r, 1);
        expectedNormal -= 1;
        stockIs(0, 0);
        JsonNode view = statusIs(m, o, null, "SHIPPED");
        assertThat(view.get("cancelable").asBoolean()).isFalse();
        assertThat(view.get("waybills").get(0).get("expectedDeliveryDt").asString()).isEqualTo("2026-12-10");   // 출발 + 2영업일 (DC-231 A)
        assertThat(m.call("POST", "/api/members/orders/" + o.no() + "/cancel", null, 409).get("code").asString()).isEqualTo("ORDER_NOT_CANCELABLE");

        clock.set(day(9, 18, 0));
        deliver(waybill, day(9, 14, 0));
        statusIs(m, o, null, "DELIVERED");
        sendNotices();
        noticed("DLV_SHIPPED", null);
        noticed("DLV_DELIVERED", waybill);

        // 2-11 배송 완료 + 7일: 하루 전에는 그대로, 지나면 자동 확정
        clock.set(day(16, 2, 0));
        ok(confirmBatch.autoConfirm());
        statusIs(m, o, null, "DELIVERED");
        clock.set(day(17, 2, 0));
        ok(confirmBatch.autoConfirm());
        JsonNode done = statusIs(m, o, "COMPLETED", "PURCHASE_CONFIRMED");
        assertThat(done.get("items").get(0).get("purchaseConfirmationMethodCd").asString()).isEqualTo("AUTO");
        moneyIs(o, o.amount(), 0);
        stockIs(0, 0);
    }

    // ================================================================ 3. 예외 흐름

    @Test
    @Order(2)
    @DisplayName("결제 만료(3-1): 기한 30분 안에는 그대로, 지나면 주문 만료·재고 예약 해제, 그 뒤 결제 시작은 거절")
    void paymentExpiry() {
        clock.set(day(17, 10, 0));
        Member m = join();
        Placed o = order(m, 1);
        stockIs(1, 0);
        clock.set(day(17, 10, 29));
        ok(paymentBatch.expireOverdueOrders());
        statusIs(m, o, "PAYMENT_PENDING", "PAYMENT_PENDING");
        stockIs(1, 0);
        clock.set(day(17, 10, 31));
        ok(paymentBatch.expireOverdueOrders());
        statusIs(m, o, "PAYMENT_EXPIRED", "PAYMENT_EXPIRED");
        stockIs(0, 0);
        assertThat(m.call("POST", "/api/members/orders/" + o.no() + "/payments", Map.of("paymentMethodCd", "CARD"), 409).get("code").asString()).isEqualTo("ORDER_NOT_PAYABLE");
        assertThat(count("SELECT COUNT(*) FROM PAY_PAYMENT WHERE ORDER_ID = ?", o.id())).isZero();
    }

    @Test
    @Order(3)
    @DisplayName("출고 전 취소(3-3)와 환불 처리(3-6): 배송비까지 전액 환불, 재고 할당 해제, 환불 완료 안내, 다시 취소해도 환불은 한 번")
    void cancelBeforeShipment() {
        clock.set(day(17, 14, 0));
        Member m = join();
        Placed o = order(m, 1);
        pay(m, o);
        stockIs(0, 1);
        assertThat(m.order(o).get("cancelable").asBoolean()).isTrue();
        JsonNode v = m.call("POST", "/api/members/orders/" + o.no() + "/cancel", null, 200);
        assertThat(v.get("orderStatusCd").asString()).isEqualTo("ALL_CANCELED");
        m.call("POST", "/api/members/orders/" + o.no() + "/cancel", null, 200);
        statusIs(m, o, "ALL_CANCELED", "CANCELED");
        stockIs(0, 0);
        moneyIs(o, o.amount(), o.amount());
        assertThat(m.order(o).get("refunds")).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", String.class, o.id())).isEqualTo("CANCELED");
        sendNotices();
        noticed("PAY_REFUND_COMPLETED", refundId(o));
    }

    @Test
    @Order(4)
    @DisplayName("결품(3-5): 2장 중 1장 피킹 결품 → 1장 값 환불·재고 조정, 남은 1장 출고 → 배송 완료 → 고객 구매 확정")
    void pickShortage() {
        clock.set(day(18, 10, 0));
        Member m = join();
        Placed o = order(m, 2);
        assertThat(o.amount()).isEqualTo(2 * PRICE);   // 5만 원 이상 무료배송
        pay(m, o);
        sendNotices();
        Request r = request(o);
        assertThat(admin(WAREHOUSE, "POST", "/shipment-requests/" + r.id() + "/release", null, 200).get("done").asBoolean()).isTrue();
        Map<String, Object> notice = Map.of("qty", 1, "noticeNo", "SCENARIO0001");
        assertThat(admin(WAREHOUSE, "POST", "/shipment-request-items/" + r.itemId() + "/pick-shortage", notice, 200).get("done").asBoolean()).isTrue();
        assertThat(admin(WAREHOUSE, "POST", "/shipment-request-items/" + r.itemId() + "/pick-shortage", notice, 200).get("done").asBoolean()).isFalse();   // 같은 통지는 한 번만
        expectedNormal -= 1;
        stockIs(0, 1);
        moneyIs(o, o.amount(), PRICE);
        assertThat(m.order(o).get("items").get(0).get("canceledQty").asInt()).isEqualTo(1);
        sendNotices();
        noticed("ORD_SUPPLY_DIFFICULTY", o.itemId());
        noticed("PAY_REFUND_COMPLETED", refundId(o));

        long waybill = pack(r, 1);
        expectedNormal -= 1;
        stockIs(0, 0);
        clock.set(day(19, 15, 0));
        deliver(waybill, day(19, 13, 0));
        String itemNo = statusIs(m, o, null, "DELIVERED").get("items").get(0).get("orderItemNo").asString();
        m.call("POST", "/api/members/orders/" + o.no() + "/items/" + itemNo + "/purchase-confirmation", null, 200);
        statusIs(m, o, "COMPLETED", "PURCHASE_CONFIRMED");
        moneyIs(o, o.amount(), PRICE);
    }

    @Test
    @Order(5)
    @DisplayName("철회 반품(3-4): 2장 중 1장 반품 → 무료배송 기준이 깨져 면제 배송비를 뺀 환불, 정상품 재고 복구, 남은 1장은 구매 확정")
    void withdrawalReturn() {
        clock.set(day(21, 10, 0));
        Member m = join();
        Placed o = order(m, 2);
        pay(m, o);
        sendNotices();
        clock.set(day(21, 15, 0));
        long waybill = ship(request(o), 2);
        expectedNormal -= 2;
        clock.set(day(22, 18, 0));
        deliver(waybill, day(22, 11, 0));
        statusIs(m, o, null, "DELIVERED");

        clock.set(day(24, 11, 0));
        long version = count("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", o.itemId());
        Map<String, Object> ret = new java.util.HashMap<>(Map.of("qty", 1, "normalQty", 1, "defectiveQty", 0,
                "receiptChannelCd", "PHONE", "receivedAt", day(23, 10, 0).toString(), "arrivedDt", "2026-12-24", "memo", "단순 변심", "rowVersion", version));
        ret.put("expectedRefundAmt", admin(WAREHOUSE, "POST", "/order-items/" + o.itemId() + "/withdrawal-returns/preview", ret, 200).get("refundAmt").asLong());
        assertThat(admin(WAREHOUSE, "POST", "/order-items/" + o.itemId() + "/withdrawal-returns", ret, 400).get("code").asString()).isEqualTo("INVALID_REQUEST");   // 검수 사유를 고르지 않음
        ret.put("confirmedReasonCd", "SIMPLE_CHANGE_OF_MIND");   // 검수한 사람이 고른 사유 (IM-1425 A)
        JsonNode r = admin(WAREHOUSE, "POST", "/order-items/" + o.itemId() + "/withdrawal-returns", ret, 200);
        assertThat(r.get("waivedDeliveryFeeDeductedAmt").asLong()).isEqualTo(DELIVERY_FEE);   // 남은 39,000원 < 50,000원 (OC-373 B)
        expectedNormal += 1;
        stockIs(0, 0);
        moneyIs(o, o.amount(), PRICE - DELIVERY_FEE);
        sendNotices();
        noticed("PAY_REFUND_COMPLETED", refundId(o));

        String itemNo = m.order(o).get("items").get(0).get("orderItemNo").asString();
        m.call("POST", "/api/members/orders/" + o.no() + "/items/" + itemNo + "/purchase-confirmation", null, 200);
        statusIs(m, o, "COMPLETED", "PURCHASE_CONFIRMED");
    }

    /** 검증 전 새벽 집계 2개 (통계 01:30, 상품 판매 01:20). DB 이벤트라 세션 시각을 시나리오 날짜로 바꿔 부른다. 시스템 매일 검증이 원천과 대조한다 (IM-738 A) */
    private void aggregate(LocalDate base) {
        // 테스트 데이터의 통계 행은 화면 예시로 손으로 적은 값이라 주문과 맞지 않는다. 날짜별 상품 합계 대조(STB-57)가 그 날까지 보므로 먼저 지우고 새로 집계한 날만 남긴다
        jdbc.update("DELETE FROM SYS_STAT_DAILY_SALES");
        jdbc.update("DELETE FROM PRD_SKU_SALES_DAILY_STAT");
        long before = jdbc.queryForObject("SELECT MAX(BATCH_RUN_ID) FROM SYS_BATCH_RUN", Long.class);
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) c -> {
            try (var st = c.createStatement()) {
                st.execute("SET TIMESTAMP = UNIX_TIMESTAMP('" + base.plusDays(1) + " 01:30:00')");
                try {
                    for (String p : List.of("PRD_SALES_AGGREGATE_RUN", "SYS_STAT_DAILY_AGGREGATE_RUN")) st.execute("CALL " + p + "('SCHEDULED', NULL, '" + base + "', NULL)");
                } finally {
                    st.execute("SET TIMESTAMP = DEFAULT");
                }
            }
            return null;
        });
        assertThat(jdbc.queryForList("SELECT r.BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE r.BATCH_RUN_ID > ?"
                + " AND j.JOB_CD IN ('PRD_SALES_AGGREGATE', 'SYS_STAT_DAILY_AGGREGATE')", String.class, before)).containsExactly("SUCCEEDED", "SUCCEEDED");
    }

    @Test
    @Order(6)
    @DisplayName("출고 확정 무효: 2박스 출발 → 1박스 되돌림·취소 안내 → 남은 박스도 되돌려 출고 무효·출고 대기 → 다시 출고 → 출고 일시 정정 → 배송 완료")
    void dispatchVoid() {
        clock.set(day(24, 13, 0));
        Member m = join();
        Placed o = order(m, 2);
        pay(m, o);
        sendNotices();
        Request r = request(o);
        admin(WAREHOUSE, "POST", "/shipment-requests/" + r.id() + "/release", null, 200);
        long s = admin(WAREHOUSE, "POST", "/shipments", Map.of("shipmentRequestIds", List.of(r.id())), 201).get("shipmentId").asLong();
        List<Long> boxes = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            long w = admin(WAREHOUSE, "POST", "/shipments/" + s + "/waybills", Map.of("lines", List.of(Map.of("shipmentRequestItemId", r.itemId(), "qty", 1, "rowVer", itemVer(r.itemId()))), "boxSizeCd", "SMALL"), 201).get("waybillId").asLong();
            admin(WAREHOUSE, "POST", "/waybills/" + w + "/pack-verification", Map.of("methodCd", "BARCODE_SCAN"), 204);
            boxes.add(w);
        }
        assertThat(admin(WAREHOUSE, "POST", "/shipments/" + s + "/dispatch", null, 200).get("done").asBoolean()).isTrue();
        expectedNormal -= 2;
        stockIs(0, 0);
        sendNotices();

        // 박스 1개만 남아 있었다
        Map<String, Object> one = Map.of("waybillIds", List.of(boxes.get(1)), "reasonCd", "NOT_LOADED", "reasonDesc", "상차 누락", "notPickedUpConfirmed", true, "cancelWork", false);
        assertThat(admin(WAREHOUSE, "POST", "/shipments/" + s + "/dispatch-void", one, 200).get("shipmentStatusCd").asString()).isEqualTo("SHIPPED");
        expectedNormal += 1;
        stockIs(0, 1);
        assertThat(statusIs(m, o, null, "SHIPPED").get("waybills")).hasSize(1);
        sendNotices();
        noticed("DLV_DISPATCH_VOIDED", s);

        // 나머지도 떠나지 않았다
        Map<String, Object> all = Map.of("reasonCd", "WRONG_CONFIRM", "reasonDesc", "트럭이 오지 않음", "notPickedUpConfirmed", true, "cancelWork", true);
        JsonNode v = admin(WAREHOUSE, "POST", "/shipments/" + s + "/dispatch-void", all, 200);
        assertThat(v.get("shipmentStatusCd").asString()).isEqualTo("DISPATCH_VOIDED");
        assertThat(v.get("workCanceledRequestIds").get(0).asLong()).isEqualTo(r.id());
        expectedNormal += 1;
        stockIs(0, 2);
        JsonNode view = statusIs(m, o, null, "SHIPMENT_REQUESTED");
        assertThat(view.get("waybills")).isEmpty();
        assertThat(view.get("cancelable").asBoolean()).isTrue();

        clock.set(day(24, 15, 0));
        long w = ship(r, 2);
        expectedNormal -= 2;
        stockIs(0, 0);
        long again = count("SELECT SHIPMENT_ID FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", w);
        clock.set(day(24, 17, 0));
        admin(WAREHOUSE, "POST", "/shipments/" + again + "/shipped-at-correction", Map.of("shippedAt", day(24, 16, 30).toString(), "reasonDesc", "다음 집화에 떠남"), 204);
        assertThat(count("SELECT COUNT(*) FROM ORD_ORDER_RECORD WHERE ORDER_ID = ? AND ORDER_CHANGE_TYPE_CD = 'FULFILLMENT_TIME_CORRECTION'", o.id())).isEqualTo(1);
        clock.set(day(24, 22, 0));
        deliver(w, day(24, 21, 0));
        statusIs(m, o, null, "DELIVERED");
        moneyIs(o, o.amount(), 0);
    }

    // ================================================================ 4. 매일 도는 작업 (4-1, 4-2)

    @Test
    @Order(7)
    @DisplayName("매일 검증·재고 대사(4-1, 4-2): 여섯 흐름을 마친 DB에 위반 0건, 새 재고 예외는 결품 1건뿐, 이 SKU 재고 = 원장 합계 = 14장")
    void dailyChecks() {
        assertThat(expectedNormal).isEqualTo(14);
        stockIs(0, 0);
        assertThat(jdbc.queryForList("SELECT e.STOCK_EXCEPTION_TYPE_CD FROM INV_STOCK_EXCEPTION e JOIN INV_STOCK s ON s.STOCK_ID = e.STOCK_ID WHERE s.SKU_ID = ?", String.class, skuId))
                .containsExactly("FIELD_DISCOVERY");
        clock.set(day(25, 6, 0));
        aggregate(LocalDate.of(2026, 12, 24));
        Map<String, BatchRunRow> runs = new LinkedHashMap<>();
        runs.put("상품", displayBatch.dailyCheck());
        runs.put("주문", orderCheck.dailyCheck());
        runs.put("결제", paymentCheck.dailyCheck());
        runs.put("배송", deliveryCheck.dailyCheck());
        runs.put("재고", stockRecon.recon());
        runs.put("시스템", systemCheck.dailyCheck());
        runs.put("공통코드", codeCheck.dailyCheck());
        List<String> violations = new ArrayList<>();
        runs.forEach((name, run) -> {
            ok(run);
            JsonNode checks = JSON.readTree(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, run.batchRunId)).get("checks");
            assertThat(checks).as(name + " 규칙").isNotEmpty();
            checks.forEach(c -> {
                if (c.get("violations").asLong() > 0) violations.add(name + " " + c);
            });
        });
        assertThat(violations).isEmpty();
    }

    // ================================================================ 고객 동작

    record Placed(long id, String no, long itemId, long amount) {}

    /** 2-5 화면 금액(quote)을 그대로 보내 주문 */
    private Placed order(Member m, int qty) {
        List<?> items = List.of(Map.of("skuId", skuId, "qty", qty));
        JsonNode q = m.call("POST", "/api/members/orders/quote", Map.of("orderEntryPath", "CART", "items", items), 200);
        Map<String, Object> body = Map.of("orderEntryPath", "CART", "items", items, "expectedPaymentAmt", q.get("paymentAmt").asLong(), "appliedTermsVer", q.get("appliedTermsVer").asString(),
                "address", Map.of("recipientNm", "김수령", "recipientPhone", "010-1234-5678", "postalCode", "06236", "roadAddr", "서울특별시 강남구 테헤란로 123",
                        "detailAddress", "101동 1001호", "deliveryPlaceCd", "DOOR", "legalDongCd", "1168010100"));
        String no = m.call("POST", "/api/members/orders", body, 201).get("orderNo").asString();
        Map<String, Object> r = jdbc.queryForMap("SELECT o.ORDER_ID, i.ORDER_ITEM_ID FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID WHERE o.ORDER_NO = ?", no);
        return new Placed(((Number) r.get("ORDER_ID")).longValue(), no, ((Number) r.get("ORDER_ITEM_ID")).longValue(), q.get("paymentAmt").asLong());
    }

    /** 2-6 결제 시작 → 결제 창 인증 → 승인 */
    private void pay(Member m, Placed o) {
        String no = m.call("POST", "/api/members/orders/" + o.no() + "/payments", Map.of("paymentMethodCd", "CARD"), 201).get("paymentNo").asString();
        JsonNode p = m.call("POST", "/api/members/payments/" + no + "/confirm", Map.of("paymentKey", "pk-" + UUID.randomUUID(), "amount", o.amount()), 200);
        assertThat(p.get("paymentStatusCd").asString()).isEqualTo("APPROVED");
    }

    private JsonNode statusIs(Member m, Placed o, String orderStatus, String itemStatus) {
        JsonNode v = m.order(o);
        if (orderStatus != null && !orderStatus.equals("PAID_OR_LATER")) assertThat(v.get("orderStatusCd").asString()).isEqualTo(orderStatus);
        assertThat(v.get("items").get(0).get("orderItemStatusCd").asString()).isEqualTo(itemStatus);
        return v;
    }

    // ================================================================ 창고 동작

    record Request(long id, long itemId) {}

    /** 물류 담당이 출고 목록에서 주문번호로 찾아 상세를 연다 */
    private Request request(Placed o) {
        JsonNode list = admin(WAREHOUSE, "GET", "/shipments?orderNo=" + o.no(), null, 200);
        assertThat(list.get("totalCnt").asInt()).isEqualTo(1);
        long id = list.get("items").get(0).get("SHIPMENT_REQUEST_ID").asLong();
        JsonNode d = admin(WAREHOUSE, "GET", "/shipments/" + id, null, 200);
        assertThat(d.get("items")).hasSize(1);
        return new Request(id, d.get("items").get(0).get("SHIPMENT_REQUEST_ITEM_ID").asLong());
    }

    /** 2-8·2-9 작업 지시 → 출고 → 송장 → 포장 확인 → 출발 */
    private long ship(Request r, int qty) {
        assertThat(admin(WAREHOUSE, "POST", "/shipment-requests/" + r.id() + "/release", null, 200).get("done").asBoolean()).isTrue();
        return pack(r, qty);
    }

    private long pack(Request r, int qty) {
        long s = admin(WAREHOUSE, "POST", "/shipments", Map.of("shipmentRequestIds", List.of(r.id())), 201).get("shipmentId").asLong();
        long w = admin(WAREHOUSE, "POST", "/shipments/" + s + "/waybills", Map.of("lines", List.of(Map.of("shipmentRequestItemId", r.itemId(), "qty", qty, "rowVer", itemVer(r.itemId()))), "boxSizeCd", "MEDIUM"), 201)
                .get("waybillId").asLong();
        admin(WAREHOUSE, "POST", "/waybills/" + w + "/pack-verification", Map.of("methodCd", "BARCODE_SCAN"), 204);
        assertThat(admin(WAREHOUSE, "POST", "/shipments/" + s + "/dispatch", null, 200).get("done").asBoolean()).isTrue();
        return w;
    }

    private void deliver(long waybillId, LocalDateTime at) {
        assertThat(admin(WAREHOUSE, "POST", "/waybills/" + waybillId + "/delivery", Map.of("deliveredAt", at.toString(), "basisDesc", "택배사 조회 화면 배달 완료"), 200)
                .get("done").asBoolean()).isTrue();
    }

    // ================================================================ 정합성

    /** 이 SKU의 이천 재고: 정상 = 기대값 = 원장 합계, 예약·할당 = 살아 있는 확보 합계 */
    private void stockIs(int reserved, int allocated) {
        Map<String, Object> s = jdbc.queryForMap("SELECT STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY, RESERVED_QTY, ALLOCATED_QTY FROM INV_STOCK WHERE SKU_ID = ? AND WAREHOUSE_ID = 1", skuId);
        assertThat(s).containsEntry("NORMAL_QTY", expectedNormal).containsEntry("DEFECTIVE_QTY", 0).containsEntry("RESERVED_QTY", reserved).containsEntry("ALLOCATED_QTY", allocated);
        assertThat(count("SELECT SUM(NORMAL_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE STOCK_ID = ?", s.get("STOCK_ID"))).as("원장 합계").isEqualTo(expectedNormal);
        assertThat(count("SELECT COALESCE(SUM(REMAINING_COMMITTED_QTY), 0) FROM INV_STOCK_COMMITMENT WHERE STOCK_ID = ?", s.get("STOCK_ID"))).as("남은 확보").isEqualTo(reserved + allocated);
        assertThat(guest("GET", "/api/products/skus?ids=" + skuId, 200).toString()).contains("\"soldOut\":false");
    }

    /** 승인 금액과 환불 금액이 주문 상세·결제·환불 요청·PG 취소에서 모두 같음 */
    private void moneyIs(Placed o, long approved, long refunded) {
        Map<String, Object> p = jdbc.queryForMap("SELECT PAYMENT_ID, APPROVED_AMT, PG_CANCELED_AMT, REFUND_PENDING_AMT FROM PAY_PAYMENT WHERE ORDER_ID = ?", o.id());
        assertThat(((Number) p.get("APPROVED_AMT")).longValue()).isEqualTo(approved);
        assertThat(((Number) p.get("PG_CANCELED_AMT")).longValue()).as("결제 취소 누계").isEqualTo(refunded);
        assertThat(((Number) p.get("REFUND_PENDING_AMT")).longValue()).as("처리 중 금액").isZero();
        assertThat(count("SELECT COALESCE(SUM(REFUND_AMT), 0) FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID = ? AND PAYMENT_REFUND_PROCESS_STATUS_CD = 'COMPLETED'", p.get("PAYMENT_ID"))).as("PG 취소").isEqualTo(refunded);
        assertThat(count("SELECT COALESCE(SUM(PAYMENT_REFUND_AMT), 0) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? AND REFUND_REQUEST_STATUS_CD = 'COMPLETED'", o.id())).as("환불 요청").isEqualTo(refunded);
        assertThat(count("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? AND REFUND_REQUEST_STATUS_CD <> 'COMPLETED'", o.id())).as("끝나지 않은 환불").isZero();
    }

    private long refundId(Placed o) {
        return count("SELECT REFUND_REQUEST_ID FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", o.id());
    }

    /** 발송 배치 → 결과 조회 대기 시간 뒤 결과 조회 배치 (2-7) */
    private void sendNotices() {
        notices.send();
        clock.at.updateAndGet(t -> t.plus(Duration.ofMinutes(6)));
        notices.inquire();
    }

    /** 이 종류의 알림이 실제로 도달했는지. key가 NULL이면 이 종류의 마지막 행 */
    private void noticed(String type, Long key) {
        assertThat(jdbc.queryForList("SELECT NOTIFICATION_SEND_STATUS_CD FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = ?"
                + (key == null ? "" : " AND SEND_KEY_VAL LIKE '" + type + ":" + key + "%'") + " ORDER BY NOTIFICATION_SEND_ID DESC LIMIT 1", String.class, type))
                .as(type + " " + key).containsExactly("DELIVERED");
    }

    private static void ok(BatchRunRow r) {
        assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    // ================================================================ HTTP: 고객

    private JsonNode guest(String method, String path, int status) {
        return send(request(method, path, null), status).body();
    }

    /** 2-1 본인인증 → 가입, 2-2 로그인 */
    private Member join() {
        String ci = "CI-" + UUID.randomUUID();
        String txn = send(request("POST", "/api/members/identity-verifications", Map.of("method", "MOBILE_PHONE")), 200).body().get("transactionNo").asString();
        String phone = String.format("010%08d", Math.abs(ci.hashCode()) % 100_000_000);
        idv.prepare(txn, new IdentityResult(true, null, "김민지", LocalDate.of(1995, 3, 14), "FEMALE", false, phone, "SKT", ci));
        String join = send(request("POST", "/api/members/identity-verifications/" + txn + "/complete", null), 204).cookie("SHOP_JOIN");
        String email = "s" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        List<?> consents = List.of(Map.of("item", "TERMS_OF_SERVICE", "agreed", true), Map.of("item", "PRIVACY_NOTICE", "agreed", true));
        send(request("POST", "/api/members/signup", Map.of("email", email, "password", MEMBER_PW, "consents", consents)).header("Cookie", "SHOP_JOIN=" + join), 201);
        return new Member(email);
    }

    /** 액세스 토큰(15분)이 끝날 때쯤 다시 로그인하는 고객 화면 */
    class Member {
        final String email;
        String token;
        Instant until = Instant.MIN;

        Member(String email) { this.email = email; }

        JsonNode call(String method, String path, Object body, int status) {
            if (!clock.instant().isBefore(until)) {
                token = send(request("POST", "/api/members/login", Map.of("email", email, "password", MEMBER_PW, "deviceIdentifier", "scenario")), 200).body().get("accessToken").asString();
                until = clock.instant().plus(Duration.ofMinutes(10));
            }
            return send(request(method, path, body).header("Authorization", "Bearer " + token).header("Idempotency-Key", UUID.randomUUID().toString()), status).body();
        }

        JsonNode order(Placed o) {
            return call("GET", "/api/members/orders/" + o.no(), null, 200);
        }
    }

    // ================================================================ HTTP: 관리자

    record AdminSession(String cookie, String csrf, Instant until) {}

    private JsonNode admin(String loginId, String method, String path, Object body, int status) {
        AdminSession s = sessions.get(loginId);
        if (s == null || !clock.instant().isBefore(s.until())) sessions.put(loginId, s = login(loginId));
        return send(request(method, "/api/admin" + path, body).header("Cookie", s.cookie()).header("X-CSRF-Token", s.csrf()).header("X-Access-Reason", "ORDER_DELIVERY"), status).body();
    }

    /** 1-1 로그인 → 문자 인증번호로 2차 인증 */
    private AdminSession login(String loginId) {
        Reply r = send(request("POST", "/api/admin/auth/login", Map.of("loginId", loginId, "password", ADMIN_PW)), 200);
        String csrf = r.cookie("SHOP_ADMIN_CSRF"), cookie = "SHOP_ADMIN_SESSION=" + r.cookie("SHOP_ADMIN_SESSION") + "; SHOP_ADMIN_CSRF=" + csrf;
        send(request("POST", "/api/admin/auth/mfa", Map.of("code", messages.lastCode(adminPhone(ADMIN_IDS.get(loginId))))).header("Cookie", cookie).header("X-CSRF-Token", csrf), 204);
        return new AdminSession(cookie, csrf, clock.instant().plus(Duration.ofMinutes(20)));
    }

    private static String adminPhone(long id) {
        return String.format("0109000%04d", id);
    }

    // ================================================================ HTTP 공통

    record Reply(JsonNode body, List<String> cookies) {
        String cookie(String name) {
            return cookies.stream().filter(c -> c.startsWith(name + "=")).map(c -> c.substring(name.length() + 1, c.indexOf(';'))).findFirst().orElseThrow();
        }
    }

    private HttpRequest.Builder request(String method, String path, Object body) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("Content-Type", "application/json").header("X-Sales-Channel", "PC")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
    }

    private Reply send(HttpRequest.Builder b, int status) {
        HttpRequest q = b.build();
        try {
            HttpResponse<String> r = http.send(q, HttpResponse.BodyHandlers.ofString());
            assertThat(r.statusCode()).as(q.method() + " " + q.uri().getPath() + " → " + r.body()).isEqualTo(status);
            return new Reply(r.body().isBlank() ? JSON.createObjectNode() : JSON.readTree(r.body()), r.headers().allValues("Set-Cookie"));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private long itemVer(long shipmentRequestItemId) {
        return jdbc.queryForObject("SELECT ROW_VER FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", Long.class, shipmentRequestItemId);
    }
}
