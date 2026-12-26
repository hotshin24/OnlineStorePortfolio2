package com.shop.payment.pg;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import tools.jackson.databind.json.JsonMapper;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class TossTestPgClientTest {
    private HttpServer server;
    private TossTestPgClient client;
    private int status;
    private String response;
    private String path, authorization, idempotency, body;
    private final AtomicInteger calls = new AtomicInteger();
    private static final String PAYMENT = """
        {"status":"DONE","paymentKey":"key","orderId":"order","totalAmount":1000,
         "balanceAmount":1000,"method":"카드","approvedAt":"2026-12-26T19:00:00+09:00",
         "lastTransactionKey":"tx","isPartialCancelable":true}
        """;
    @BeforeEach void setup() throws Exception {
        status = 200; response = PAYMENT;
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            calls.incrementAndGet(); path = exchange.getRequestURI().toString();
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            idempotency = exchange.getRequestHeaders().getFirst("Idempotency-Key");
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.start();
        client = new TossTestPgClient("test_gsk_fixture", "local", URI.create("http://localhost:" + server.getAddress().getPort()), Duration.ofSeconds(2));
    }
    @AfterEach void stop() { if (server != null) server.stop(0); }
    @Test void confirmUsesContractHeadersAndFields() {
        assertEquals("DONE", client.confirm("TOSS_PAYMENTS", "key", "order", 1000).status());
        assertEquals("/v1/payments/confirm", path); assertEquals("order", idempotency);
        assertEquals("Basic dGVzdF9nc2tfZml4dHVyZTo=", authorization);
        var json = JsonMapper.builder().build().readTree(body);
        assertEquals(1000, json.path("amount").asLong()); assertEquals("order", json.path("orderId").asText());
        assertFalse(json.has("customerName"));
    }
    @Test void mapsCardEasyPayAndDiscountWithoutInventingCardIdentity() {
        response = PAYMENT.strip().replace("}", """
            ,"discount":{"amount":950},"receipt":{"url":"https://example.invalid/receipt"},
            "card":{"amount":600,"issuerCode":"4V","acquirerCode":"4V","number":"4330****1234",
                    "installmentPlanMonths":3,"isInterestFree":true,"interestPayer":"CARD_COMPANY",
                    "approveNo":"123456","useCardPoint":false,"cardType":"신용","ownerType":"개인"},
            "easyPay":{"provider":"토스페이","amount":400,"discountAmount":0}}
            """);
        PgPayment p = client.confirm("TOSS_PAYMENTS", "key", "order", 1000);
        assertEquals("4V", p.card().issuerCode()); assertEquals(3, p.card().installmentPlanMonths());
        assertEquals(400, p.easyPay().amount()); assertEquals(950L, p.discountAmount());
        assertNull(p.card().authMethod()); assertNull(client.cardIdentifier("TOSS_PAYMENTS", "key", "order"));
        assertEquals("https://example.invalid/receipt", p.receiptUrl());
    }
    @Test void validatesIdentityAmountAndRequiredFields() {
        assertThrows(PgUnknownResultException.class, () -> client.confirm("TOSS_PAYMENTS", "key", "other", 1000));
        assertThrows(PgUnknownResultException.class, () -> client.confirm("TOSS_PAYMENTS", "key", "order", 999));
        response = "{}";
        assertThrows(PgUnknownResultException.class, () -> client.inquire("TOSS_PAYMENTS", "key", "order"));
    }
    @Test void classifiesResponsesWithoutReturningProviderBody() {
        status = 500; response = "{\"message\":\"private\"}";
        var e = assertThrows(PgUnknownResultException.class, () -> client.confirm("TOSS_PAYMENTS", "key", "order", 1000));
        assertFalse(e.getMessage().contains("private"));
        status = 400; response = "{\"code\":\"REJECT_CARD_COMPANY\"}";
        assertEquals("REJECT_CARD_COMPANY", assertThrows(PgDeclinedException.class, () -> client.confirm("TOSS_PAYMENTS", "key", "order", 1000)).code());
        status = 404; response = "{\"code\":\"NOT_FOUND_PAYMENT\"}";
        assertThrows(PgNotFoundException.class, () -> client.inquire("TOSS_PAYMENTS", "key", "order"));
        status = 200; response = "broken";
        assertThrows(PgUnknownResultException.class, () -> client.inquire("TOSS_PAYMENTS", "key", "order"));
    }
    @Test void alreadyCompletedIsVerifiedByInquiry() {
        server.removeContext("/");
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            byte[] bytes = (exchange.getRequestMethod().equals("POST") ? "{\"code\":\"ALREADY_PROCESSED_PAYMENT\"}" : PAYMENT).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(exchange.getRequestMethod().equals("POST") ? 400 : 200, bytes.length);
            exchange.getResponseBody().write(bytes); exchange.close();
        });
        assertEquals("DONE", client.confirm("TOSS_PAYMENTS", "key", "order", 1000).status()); assertEquals(2, calls.get());
    }
    @Test void cancelMatchesItsOwnNumberAndSendsTaxFreeAmount() {
        response = PAYMENT.strip().replace("}", ",\"cancels\":[{\"cancelReason\":\"반품 [order-C001]\",\"cancelAmount\":200,\"cancelStatus\":\"DONE\",\"transactionKey\":\"cancel-tx\",\"canceledAt\":\"2026-12-26T19:01:00+09:00\"}]}");
        assertEquals(200, client.cancel("TOSS_PAYMENTS", "key", "order-C001", 200, 20, "반품").cancelAmount());
        assertEquals("order-C001", idempotency);
        var json = JsonMapper.builder().build().readTree(body);
        assertEquals(20, json.path("taxFreeAmount").asLong());
        assertEquals("반품 [order-C001]", json.path("cancelReason").asText());
        assertThrows(PgNotFoundException.class, () -> client.inquireCancel("TOSS_PAYMENTS", "key", "order-C002"));
    }
    @Test void queryByOrderAndUnknownResponsesRemainUncertain() {
        client.inquire("TOSS_PAYMENTS", null, "order");
        assertEquals("/v1/payments/orders/order", path);
        assertNull(idempotency);
        status = 429; response = "{\"code\":\"TOO_MANY_REQUESTS\"}";
        assertThrows(PgUnknownResultException.class, () -> client.confirm("TOSS_PAYMENTS", "key", "order", 1000));
        status = 200; response = PAYMENT.replace("1000", "1.5");
        assertThrows(PgUnknownResultException.class, () -> client.inquire("TOSS_PAYMENTS", "key", "order"));
    }
    @Test void readTimeoutDoesNotBecomeDecline() throws Exception {
        server.removeContext("/");
        server.createContext("/", exchange -> {
            try { Thread.sleep(200); exchange.close(); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        client = new TossTestPgClient("test_gsk_fixture", "local", URI.create("http://localhost:" + server.getAddress().getPort()), Duration.ofMillis(50));
        assertThrows(PgUnknownResultException.class, () -> client.confirm("TOSS_PAYMENTS", "key", "order", 1000));
    }
    @Test void configurationIsTestOnly() {
        for (String key : new String[]{"", "live_gsk_value", "test_gsk_live_value"})
            assertThrows(IllegalArgumentException.class, () -> new TossTestPgClient(key, "local", URI.create("https://api.tosspayments.com"), Duration.ofSeconds(2)));
        assertThrows(IllegalArgumentException.class, () -> new TossTestPgClient("test_gsk_fixture", "production", URI.create("https://api.tosspayments.com"), Duration.ofSeconds(2)));
    }
    @Test void individualKeyAndDiagnosticsAreSafe() {
        String secret = "test_sk_fixture";
        var individual = new TossTestPgClient(secret, "local", URI.create("https://api.tosspayments.com"), Duration.ofSeconds(2));
        assertFalse(individual.toString().contains(secret));
        status = 400; response = "{\"code\":\"test_sk_fixture\",\"message\":\"test_sk_fixture\"}";
        var error = assertThrows(PgDeclinedException.class, () -> client.confirm("TOSS_PAYMENTS", "key", "order", 1000));
        assertFalse(error.toString().contains(secret));
        assertFalse(error.code().contains(secret));
    }
    @Test void selectionUsesRecordedEnvironment() {
        var fake = new FakePgClient(java.time.Clock.systemUTC());
        var clients = java.util.List.<PgClient>of(fake, client);
        assertSame(fake, PgSelection.select(clients, "TOSS_PAYMENTS", "FAKE"));
        assertSame(client, PgSelection.select(clients, "TOSS_PAYMENTS", "PG_TEST"));
        assertSame(client, PgSelection.select(clients, "TOSS_PAYMENTS", null));
        assertThrows(IllegalStateException.class, () -> PgSelection.select(clients, "OTHER", "PG_TEST"));
        assertThrows(IllegalStateException.class, () -> PgSelection.select(clients, "OTHER", null));
        assertSame(fake, PgSelection.select(java.util.List.of(fake), "TOSS_PAYMENTS", null));
    }
}
