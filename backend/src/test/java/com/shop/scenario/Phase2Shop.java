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
 * 2차 업무 흐름 시험의 공통 준비와 도우미 (4번). 모양은 {@link Phase1ScenarioTest}와 같다: 실제 서버에 HTTP, 앞으로만 가는 시계, 흐름마다 돈과 재고 대조.
 * 흐름마다 배송지의 상세 주소를 다르게 해 재판매 의심 보류에 걸리지 않게 한다.
 */
abstract class Phase2Shop {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final String ADMIN_PW = "Shop!Pass2026", MEMBER_PW = "Shop!2026pw";
    static final String MD = "md.kim", APPROVER = "qa.park", WAREHOUSE = "wh.ich", ROOT = "admin.root";
    static final Map<String, Long> ADMIN_IDS = Map.of(MD, 7L, APPROVER, 9L, WAREHOUSE, 21L, ROOT, 1L);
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

    /** 2026-12 d일. 31을 넘으면 2027년으로 이어진다 */
    static LocalDateTime day(int d, int h, int m) {
        return LocalDateTime.of(2026, 12, 1, h, m).plusDays(d - 1);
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
    /** 지금 맞아야 하는 정상 재고와 불량 재고 */
    int expectedNormal, expectedDefective;
    int addressNo;

    // ================================================================ 1. 운영 준비 (1-1 ~ 1-5)

    @BeforeAll
    void prepareShop() {
        clock.set(day(7, 10, 0));
        String hash = passwords.encode(ADMIN_PW);
        ADMIN_IDS.forEach((loginId, id) -> assertThat(jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0, PASSWORD_CHANGED_AT = ?"
                + " WHERE ADMIN_USER_ID = ? AND LOGIN_ID = ?", hash, cipher.encrypt(adminPhone(id)), day(7, 9, 0), id, loginId)).isEqualTo(1));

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

    Map<String, Object> basic(Long rowVersion, LocalDateTime saleStart) {
        Map<String, Object> b = new HashMap<>(Map.of("styleNm", "울 카디건", "categoryId", 27, "targetGenderCd", "UNISEX", "responsibleMdAdminUserId", 7));
        if (rowVersion != null) b.put("rowVer", rowVersion);
        if (saleStart != null) {
            b.put("saleStartAt", saleStart.toString());
            b.put("displayStartAt", saleStart.minusHours(1).toString());
        }
        return b;
    }

    /** 검증 전 새벽 집계 2개 (통계 01:30, 상품 판매 01:20). DB 이벤트라 세션 시각을 시나리오 날짜로 바꿔 부른다. 시스템 매일 검증이 원천과 대조한다 (IM-738 A) */
    void aggregate(LocalDate base) {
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

    /** 매일 검증과 재고 대사를 모두 돌려 위반한 규칙을 돌려준다. today는 검증을 도는 날 */
    List<String> violations(LocalDate today) {
        clock.set(today.atTime(6, 0));
        aggregate(today.minusDays(1));
        Map<String, BatchRunRow> runs = new LinkedHashMap<>();
        runs.put("상품", displayBatch.dailyCheck());
        runs.put("주문", orderCheck.dailyCheck());
        runs.put("결제", paymentCheck.dailyCheck());
        runs.put("배송", deliveryCheck.dailyCheck());
        runs.put("재고", stockRecon.recon());
        runs.put("시스템", systemCheck.dailyCheck());
        runs.put("공통코드", codeCheck.dailyCheck());
        List<String> found = new ArrayList<>();
        runs.forEach((name, run) -> {
            ok(run);
            JsonNode checks = JSON.readTree(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, run.batchRunId)).get("checks");
            assertThat(checks).as(name + " 규칙").isNotEmpty();
            checks.forEach(c -> {
                if (c.get("violations").asLong() > 0) found.add(name + " " + c);
            });
        });
        return found;
    }

    /** qty벌을 주문하고 결제해, 다음 날 보내고 그다음 날 14:00에 받는다. 끝나면 d+2일 18:00 */
    Placed bought(Member m, int d, int qty) {
        clock.set(day(d, 13, 0));
        Placed o = order(m, qty);
        pay(m, o);
        sendNotices();
        clock.set(day(d + 1, 10, 0));
        long waybill = ship(request(o), qty);
        expectedNormal -= qty;
        clock.set(day(d + 2, 18, 0));
        deliver(waybill, day(d + 2, 14, 0));
        statusIs(m, o, null, "DELIVERED");
        stockIs(0, 0);
        moneyIs(o, o.amount(), 0);
        return o;
    }

    // ================================================================ 고객 동작

    record Placed(long id, String no, long itemId, long amount) {}

    /** 2-5 화면 금액(quote)을 그대로 보내 주문 */
    Placed order(Member m, int qty) {
        List<?> items = List.of(Map.of("skuId", skuId, "qty", qty));
        JsonNode q = m.call("POST", "/api/members/orders/quote", Map.of("orderEntryPath", "CART", "items", items), 200);
        Map<String, Object> body = Map.of("orderEntryPath", "CART", "items", items, "expectedPaymentAmt", q.get("paymentAmt").asLong(), "appliedTermsVer", q.get("appliedTermsVer").asString(),
                "address", Map.of("recipientNm", "김수령", "recipientPhone", "010-1234-5678", "postalCode", "06236", "roadAddr", "서울특별시 강남구 테헤란로 123",
                        "detailAddress", "101동 " + ++addressNo + "호", "deliveryPlaceCd", "DOOR", "legalDongCd", "1168010100"));
        String no = m.call("POST", "/api/members/orders", body, 201).get("orderNo").asString();
        Map<String, Object> r = jdbc.queryForMap("SELECT o.ORDER_ID, i.ORDER_ITEM_ID FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID WHERE o.ORDER_NO = ?", no);
        return new Placed(((Number) r.get("ORDER_ID")).longValue(), no, ((Number) r.get("ORDER_ITEM_ID")).longValue(), q.get("paymentAmt").asLong());
    }

    /** 2-6 결제 시작 → 결제 창 인증 → 승인 */
    void pay(Member m, Placed o) {
        String no = m.call("POST", "/api/members/orders/" + o.no() + "/payments", Map.of("paymentMethodCd", "CARD"), 201).get("paymentNo").asString();
        JsonNode p = m.call("POST", "/api/members/payments/" + no + "/confirm", Map.of("paymentKey", "pk-" + UUID.randomUUID(), "amount", o.amount()), 200);
        assertThat(p.get("paymentStatusCd").asString()).isEqualTo("APPROVED");
    }

    JsonNode statusIs(Member m, Placed o, String orderStatus, String itemStatus) {
        JsonNode v = m.order(o);
        if (orderStatus != null && !orderStatus.equals("PAID_OR_LATER")) assertThat(v.get("orderStatusCd").asString()).isEqualTo(orderStatus);
        assertThat(v.get("items").get(0).get("orderItemStatusCd").asString()).isEqualTo(itemStatus);
        return v;
    }

    // ================================================================ 창고 동작

    record Request(long id, long itemId) {}

    /** 물류 담당이 출고 목록에서 주문번호로 찾아 상세를 연다 */
    Request request(Placed o) {
        JsonNode list = admin(WAREHOUSE, "GET", "/shipments?orderNo=" + o.no(), null, 200);
        assertThat(list.get("totalCnt").asInt()).isEqualTo(1);
        long id = list.get("items").get(0).get("SHIPMENT_REQUEST_ID").asLong();
        JsonNode d = admin(WAREHOUSE, "GET", "/shipments/" + id, null, 200);
        assertThat(d.get("items")).hasSize(1);
        return new Request(id, d.get("items").get(0).get("SHIPMENT_REQUEST_ITEM_ID").asLong());
    }

    /** 2-8·2-9 작업 지시 → 출고 → 송장 → 포장 확인 → 출발 */
    long ship(Request r, int qty) {
        assertThat(admin(WAREHOUSE, "POST", "/shipment-requests/" + r.id() + "/release", null, 200).get("done").asBoolean()).isTrue();
        return pack(r, qty);
    }

    long pack(Request r, int qty) {
        long s = admin(WAREHOUSE, "POST", "/shipments", Map.of("shipmentRequestIds", List.of(r.id())), 201).get("shipmentId").asLong();
        long w = admin(WAREHOUSE, "POST", "/shipments/" + s + "/waybills", Map.of("lines", List.of(Map.of("shipmentRequestItemId", r.itemId(), "qty", qty, "rowVer", itemVer(r.itemId()))), "boxSizeCd", "MEDIUM"), 201)
                .get("waybillId").asLong();
        admin(WAREHOUSE, "POST", "/waybills/" + w + "/pack-verification", Map.of("methodCd", "BARCODE_SCAN"), 204);
        assertThat(admin(WAREHOUSE, "POST", "/shipments/" + s + "/dispatch", null, 200).get("done").asBoolean()).isTrue();
        return w;
    }

    /** 화면이 상세에서 읽어 보내는 줄의 행 버전 (다른 담당이 먼저 담으면 서버가 409) */
    long itemVer(long shipmentRequestItemId) {
        return jdbc.queryForObject("SELECT ROW_VER FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", Long.class, shipmentRequestItemId);
    }

    void deliver(long waybillId, LocalDateTime at) {
        assertThat(admin(WAREHOUSE, "POST", "/waybills/" + waybillId + "/delivery", Map.of("deliveredAt", at.toString(), "basisDesc", "택배사 조회 화면 배달 완료"), 200)
                .get("done").asBoolean()).isTrue();
    }

    // ================================================================ 정합성

    /** 이 SKU의 이천 재고: 정상 = 기대값 = 원장 합계, 예약·할당 = 살아 있는 확보 합계 */
    void stockIs(int reserved, int allocated) {
        Map<String, Object> s = jdbc.queryForMap("SELECT STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY, RESERVED_QTY, ALLOCATED_QTY FROM INV_STOCK WHERE SKU_ID = ? AND WAREHOUSE_ID = 1", skuId);
        assertThat(s).containsEntry("NORMAL_QTY", expectedNormal).containsEntry("DEFECTIVE_QTY", expectedDefective).containsEntry("RESERVED_QTY", reserved).containsEntry("ALLOCATED_QTY", allocated);
        assertThat(count("SELECT SUM(NORMAL_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE STOCK_ID = ?", s.get("STOCK_ID"))).as("원장 합계").isEqualTo(expectedNormal);
        assertThat(count("SELECT SUM(DEFECTIVE_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE STOCK_ID = ?", s.get("STOCK_ID"))).as("불량 원장 합계").isEqualTo(expectedDefective);
        assertThat(count("SELECT COALESCE(SUM(REMAINING_COMMITTED_QTY), 0) FROM INV_STOCK_COMMITMENT WHERE STOCK_ID = ?", s.get("STOCK_ID"))).as("남은 확보").isEqualTo(reserved + allocated);
        assertThat(guest("GET", "/api/products/skus?ids=" + skuId, 200).toString()).contains("\"soldOut\":false");
    }

    /** 승인 금액과 환불 금액이 주문 상세·결제·환불 요청·PG 취소에서 모두 같음 */
    void moneyIs(Placed o, long approved, long refunded) {
        Map<String, Object> p = jdbc.queryForMap("SELECT PAYMENT_ID, APPROVED_AMT, PG_CANCELED_AMT, REFUND_PENDING_AMT FROM PAY_PAYMENT WHERE ORDER_ID = ?", o.id());
        assertThat(((Number) p.get("APPROVED_AMT")).longValue()).isEqualTo(approved);
        assertThat(((Number) p.get("PG_CANCELED_AMT")).longValue()).as("결제 취소 누계").isEqualTo(refunded);
        assertThat(((Number) p.get("REFUND_PENDING_AMT")).longValue()).as("처리 중 금액").isZero();
        assertThat(count("SELECT COALESCE(SUM(REFUND_AMT), 0) FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID = ? AND PAYMENT_REFUND_PROCESS_STATUS_CD = 'COMPLETED'", p.get("PAYMENT_ID"))).as("PG 취소").isEqualTo(refunded);
        assertThat(count("SELECT COALESCE(SUM(PAYMENT_REFUND_AMT), 0) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? AND REFUND_REQUEST_STATUS_CD = 'COMPLETED'", o.id())).as("환불 요청").isEqualTo(refunded);
        assertThat(count("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? AND REFUND_REQUEST_STATUS_CD <> 'COMPLETED'", o.id())).as("끝나지 않은 환불").isZero();
    }

    long refundId(Placed o) {
        return count("SELECT REFUND_REQUEST_ID FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", o.id());
    }

    /** 발송 배치 → 결과 조회 대기 시간 뒤 결과 조회 배치 (2-7) */
    void sendNotices() {
        notices.send();
        clock.at.updateAndGet(t -> t.plus(Duration.ofMinutes(6)));
        notices.inquire();
    }

    /** 이 종류의 알림이 실제로 도달했는지. key가 NULL이면 이 종류의 마지막 행 */
    void noticed(String type, Long key) {
        assertThat(jdbc.queryForList("SELECT NOTIFICATION_SEND_STATUS_CD FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = ?"
                + (key == null ? "" : " AND SEND_KEY_VAL LIKE '" + type + ":" + key + "%'") + " ORDER BY NOTIFICATION_SEND_ID DESC LIMIT 1", String.class, type))
                .as(type + " " + key).containsExactly("DELIVERED");
    }

    static void ok(BatchRunRow r) {
        assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
    }

    long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    // ================================================================ HTTP: 고객

    JsonNode guest(String method, String path, int status) {
        return send(request(method, path, null), status).body();
    }

    /** 2-1 본인인증 → 가입, 2-2 로그인 */
    Member join() {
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

    JsonNode admin(String loginId, String method, String path, Object body, int status) {
        AdminSession s = sessions.get(loginId);
        if (s == null || !clock.instant().isBefore(s.until())) sessions.put(loginId, s = login(loginId));
        return send(request(method, "/api/admin" + path, body).header("Cookie", s.cookie()).header("X-CSRF-Token", s.csrf()).header("X-Access-Reason", "ORDER_DELIVERY"), status).body();
    }

    /** 1-1 로그인 → 문자 인증번호로 2차 인증 */
    AdminSession login(String loginId) {
        Reply r = send(request("POST", "/api/admin/auth/login", Map.of("loginId", loginId, "password", ADMIN_PW)), 200);
        String csrf = r.cookie("SHOP_ADMIN_CSRF"), cookie = "SHOP_ADMIN_SESSION=" + r.cookie("SHOP_ADMIN_SESSION") + "; SHOP_ADMIN_CSRF=" + csrf;
        send(request("POST", "/api/admin/auth/mfa", Map.of("code", messages.lastCode(adminPhone(ADMIN_IDS.get(loginId))))).header("Cookie", cookie).header("X-CSRF-Token", csrf), 204);
        return new AdminSession(cookie, csrf, clock.instant().plus(Duration.ofMinutes(20)));
    }

    static String adminPhone(long id) {
        return String.format("0109000%04d", id);
    }

    // ================================================================ HTTP 공통

    record Reply(JsonNode body, List<String> cookies) {
        String cookie(String name) {
            return cookies.stream().filter(c -> c.startsWith(name + "=")).map(c -> c.substring(name.length() + 1, c.indexOf(';'))).findFirst().orElseThrow();
        }
    }

    HttpRequest.Builder request(String method, String path, Object body) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("Content-Type", "application/json").header("X-Sales-Channel", "PC")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
    }

    Reply send(HttpRequest.Builder b, int status) {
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
}
