package com.shop.payment.pg;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;

/** 문서 사본에 따른 테스트 전용 연결. 응답 원문과 인증 값은 예외에 넣지 않는다. */
public final class TossTestPgClient implements PgClient {
    private volatile java.time.Instant lastSuccessAt;
    private volatile java.time.Instant lastFailureAt;
    public Map<String, Object> connectionStatus() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", lastSuccessAt == null && lastFailureAt == null ? "NOT_CALLED" : lastFailureAt != null && (lastSuccessAt == null || lastFailureAt.isAfter(lastSuccessAt)) ? "CHECK_REQUIRED" : "CONNECTED");
        result.put("lastSuccessAt", lastSuccessAt);
        result.put("lastFailureAt", lastFailureAt);
        result.put("scope", "CURRENT_PROCESS_HTTP_CALLS");
        return result;
    }
    private final HttpClient http;
    private final URI base;
    private final Duration timeout;
    private final String authorization;
    private final JsonMapper json = JsonMapper.builder().build();

    public TossTestPgClient(String secret, String environment, URI base, Duration timeout) {
        if (secret == null || !(secret.startsWith("test_gsk_") && secret.length() > 9 || secret.startsWith("test_sk_") && secret.length() > 8) || secret.toLowerCase(Locale.ROOT).contains("live")
                || "production".equalsIgnoreCase(environment == null ? "" : environment.trim())) throw new IllegalArgumentException("토스 테스트 설정을 확인하세요");
        if (!URI.create("https://api.tosspayments.com").equals(base)
                && !("http".equals(base.getScheme()) && Set.of("localhost", "127.0.0.1", "[::1]").contains(base.getHost())))
            throw new IllegalArgumentException("허용되지 않은 테스트 주소");
        if (timeout == null || timeout.isZero() || timeout.isNegative()) throw new IllegalArgumentException("시간 제한 필요");
        this.base = base; this.timeout = timeout;
        this.authorization = "Basic " + Base64.getEncoder().encodeToString((secret + ":").getBytes(StandardCharsets.UTF_8));
        this.http = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build();
    }
    @Override public String environmentCode() { return "PG_TEST"; }
    @Override public boolean supports(String pgCd) { return "TOSS_PAYMENTS".equals(pgCd); }
    @Override public String cardIdentifier(String pgCd, String paymentKey, String orderId) { return null; }

    @Override public PgPayment confirm(String pgCd, String paymentKey, String orderId, long amount) {
        JsonNode n;
        try {
            n = request("POST", "/v1/payments/confirm", orderId, Map.of("paymentKey", paymentKey, "orderId", orderId, "amount", amount), false);
        } catch (AlreadyProcessed e) {
            PgPayment p = inquire(pgCd, paymentKey, orderId);
            validate(p, paymentKey, orderId, amount);
            return p;
        }
        PgPayment p = payment(n);
        validate(p, paymentKey, orderId, amount);
        return p;
    }
    private static void validate(PgPayment p, String key, String order, long amount) {
        if (!Objects.equals(key, p.paymentKey()) || !Objects.equals(order, p.orderId()) || p.totalAmount() != amount
                || !"DONE".equals(p.status()) || p.approvedAt() == null || p.lastTransactionKey() == null)
            throw unknown();
    }
    @Override public PgPayment inquire(String pgCd, String paymentKey, String orderId) {
        PgPayment p = payment(inquiry(paymentKey, orderId));
        if (paymentKey != null && !paymentKey.equals(p.paymentKey())) throw unknown();
        if (orderId != null && !orderId.equals(p.orderId())) throw new PgOrderMismatchException("토스 주문번호 불일치");
        return p;
    }
    private JsonNode inquiry(String key, String order) {
        return request("GET", key == null ? "/v1/payments/orders/" + segment(order) : "/v1/payments/" + segment(key), null, null, true);
    }
    @Override public PgCancel cancel(String pgCd, String paymentKey, String cancelNo, long amount, long taxFreeAmount, String reason) {
        String suffix = " [" + cancelNo + "]";
        String prefix = reason == null ? "취소" : reason;
        if (suffix.length() > 200) throw new IllegalArgumentException("취소번호 길이");
        prefix = prefix.substring(0, Math.min(prefix.length(), 200 - suffix.length()));
        JsonNode n;
        try {
            n = request("POST", "/v1/payments/" + segment(paymentKey) + "/cancel", cancelNo,
                    Map.of("cancelReason", prefix + suffix, "cancelAmount", amount, "taxFreeAmount", taxFreeAmount), false);
        } catch (AlreadyProcessed e) { n = inquiry(paymentKey, null); }
        PgCancel c = findCancel(n, paymentKey, cancelNo);
        if (c.cancelAmount() != amount) throw unknown();
        return c;
    }
    @Override public PgCancel inquireCancel(String pgCd, String paymentKey, String cancelNo) {
        return findCancel(inquiry(paymentKey, null), paymentKey, cancelNo);
    }
    private PgCancel findCancel(JsonNode n, String paymentKey, String cancelNo) {
        payment(n);
        if (!paymentKey.equals(text(n, "paymentKey"))) throw unknown();
        PgCancel found = null;
        for (JsonNode c : n.path("cancels")) {
            String reason = text(c, "cancelReason");
            if (reason != null && reason.endsWith(" [" + cancelNo + "]")) {
                if (found != null) throw unknown();
                found = cancelResult(c, nullableLong(n, "balanceAmount"), text(n.path("receipt"), "url"));
            }
        }
        if (found == null) throw new PgNotFoundException("토스 취소 조회 대상 없음");
        return found;
    }
    private JsonNode request(String method, String path, String key, Map<String, Object> body, boolean inquiry) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(base.resolve(path)).timeout(timeout)
                    .header("Authorization", authorization).header("Accept", "application/json");
            if (key != null) b.header("Idempotency-Key", key);
            if (body == null) b.GET();
            else b.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (r.statusCode() >= 500 || r.statusCode() < 200 || (r.statusCode() >= 300 && r.statusCode() < 400)) throw unknown();
            JsonNode n = json.readTree(r.body());
            if (n == null || !n.isObject()) throw unknown();
            if (r.statusCode() >= 400) {
                String code = text(n, "code");
                if (code == null) throw unknown();
                if (!inquiry && Set.of("ALREADY_PROCESSED_PAYMENT", "ALREADY_COMPLETED_PAYMENT", "ALREADY_CANCELED_PAYMENT", "ALREADY_REFUND_PAYMENT").contains(code)) throw new AlreadyProcessed();
                if (inquiry && "NOT_FOUND_PAYMENT".equals(code)) throw new PgNotFoundException("토스 조회 대상 없음");
                if (inquiry || r.statusCode() == 408 || r.statusCode() == 429 || "ALREADY_PROCESSING_REQUEST".equals(code) || "ALREADY_REFUNDING_PAYMENT".equals(code)) throw unknown();
                throw new PgDeclinedException(code.matches("[A-Z][A-Z0-9_]{0,79}") ? code : "PG_REQUEST_REJECTED", "토스 요청 거절");
            }
            lastSuccessAt = java.time.Instant.now();
            return n;
        } catch (PgDeclinedException | PgNotFoundException | PgUnknownResultException | AlreadyProcessed e) { lastFailureAt = java.time.Instant.now(); throw e;
        } catch (InterruptedException e) { lastFailureAt = java.time.Instant.now(); Thread.currentThread().interrupt(); throw unknown();
        } catch (Exception e) { lastFailureAt = java.time.Instant.now(); throw unknown(); }
    }
    private PgPayment payment(JsonNode n) {
        try {
            String status = required(n, "status");
            if (!Set.of("READY", "IN_PROGRESS", "WAITING_FOR_DEPOSIT", "DONE", "CANCELED", "PARTIAL_CANCELED", "ABORTED", "EXPIRED").contains(status)) throw unknown();
            String key = required(n, "paymentKey"), order = required(n, "orderId");
            long total = number(n, "totalAmount"), balance = number(n, "balanceAmount");
            if (total < 0 || balance < 0 || balance > total) throw unknown();
            JsonNode c = n.path("card"), e = n.path("easyPay");
            PgPayment.Card card = c.isObject() ? new PgPayment.Card(number(c, "amount"), text(c, "issuerCode"), text(c, "acquirerCode"), text(c, "number"),
                    c.path("installmentPlanMonths").asInt(), c.path("isInterestFree").asBoolean(), text(c, "interestPayer"), text(c, "approveNo"), c.path("useCardPoint").asBoolean(), text(c, "cardType"), text(c, "ownerType"), null) : null;
            PgPayment.EasyPay easy = e.isObject() ? new PgPayment.EasyPay(required(e, "provider"), number(e, "amount"), number(e, "discountAmount")) : null;
            List<PgCancel> cancels = new ArrayList<>();
            if (n.hasNonNull("cancels") && !n.path("cancels").isArray()) throw unknown();
            for (JsonNode cancel : n.path("cancels")) cancels.add(cancelResult(cancel, null, text(n.path("receipt"), "url")));
            return new PgPayment(status, key, text(n, "lastTransactionKey"), text(n, "method"), date(n, "approvedAt"), total, balance,
                    nullableLong(n.path("discount"), "amount"), n.path("isPartialCancelable").isBoolean() ? n.path("isPartialCancelable").asBoolean() : null,
                    card, easy, text(n.path("receipt"), "url"), order, List.copyOf(cancels));
        } catch (RuntimeException ex) { throw unknown(); }
    }
    private static PgCancel cancelResult(JsonNode c, Long balance, String receipt) {
        String status = required(c, "cancelStatus"), key = required(c, "transactionKey");
        long amount = number(c, "cancelAmount");
        OffsetDateTime at = date(c, "canceledAt");
        if (amount < 0 || ("DONE".equals(status) && at == null)) throw unknown();
        return new PgCancel(status, key, amount, at, optionalNumber(c, "cardDiscountAmount"), optionalNumber(c, "easyPayDiscountAmount"), optionalNumber(c, "transferDiscountAmount"), balance, receipt);
    }
    private static String text(JsonNode n, String f) { return n.path(f).isString() ? n.path(f).asText() : null; }
    private static String required(JsonNode n, String f) { String s = text(n, f); if (s == null || s.isBlank()) throw unknown(); return s; }
    private static long number(JsonNode n, String f) { if (!n.path(f).isIntegralNumber() || !n.path(f).canConvertToLong()) throw unknown(); return n.path(f).asLong(); }
    private static long optionalNumber(JsonNode n, String f) { return n.hasNonNull(f) ? number(n, f) : 0; }
    private static Long nullableLong(JsonNode n, String f) { return n.hasNonNull(f) ? number(n, f) : null; }
    private static OffsetDateTime date(JsonNode n, String f) { String s = text(n, f); return s == null ? null : OffsetDateTime.parse(s); }
    private static String segment(String s) { return URLEncoder.encode(Objects.requireNonNull(s), StandardCharsets.UTF_8).replace("+", "%20").replace(".", "%2E"); }
    private static PgUnknownResultException unknown() { return new PgUnknownResultException("토스 결과 확인 필요"); }
    private static final class AlreadyProcessed extends RuntimeException {}
}
