package com.shop.resilience;

import com.shop.payment.pg.PgCancel;
import com.shop.payment.pg.PgClient;
import com.shop.payment.pg.PgDeclinedException;
import com.shop.payment.pg.PgNotFoundException;
import com.shop.payment.pg.PgPayment;
import com.shop.payment.pg.PgUnknownResultException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 서버 밖의 가짜 결제사(tools/resilience/fake_pg.py)를 부르는 시험용 어댑터 (구현 IM-1070). 앱 안의 FakePgClient는 승인 기억이 메모리에 있어
 * 서버를 끄면 사라지므로 강제 종료 시험에는 이것을 쓴다. 운영 빌드에는 들어가지 않고(src/test) 내 컴퓨터 주소로만 보낸다.
 */
class HttpPgClient implements PgClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final URI base;
    private final Duration timeout;

    HttpPgClient(String base, Duration timeout) {
        this.base = Loopback.require(base);
        this.timeout = timeout;
    }

    @Override public boolean supports(String pgCd) { return true; }

    @Override
    public PgPayment confirm(String pgCd, String paymentKey, String orderId, long amount) {
        return payment(post("confirm", Map.of("pgCd", pgCd, "paymentKey", paymentKey, "orderId", orderId, "amount", amount)));
    }

    /** 결제 키마다 다른 카드로 본다 (FakePgClient와 같은 값) */
    @Override public String cardIdentifier(String pgCd, String paymentKey, String orderId) { return "fakecard_" + Integer.toHexString(paymentKey.hashCode()); }

    @Override
    public PgPayment inquire(String pgCd, String paymentKey, String orderId) {
        Map<String, Object> b = new LinkedHashMap<>();
        if (paymentKey != null) b.put("paymentKey", paymentKey);
        b.put("orderId", orderId);
        return payment(post("inquire", b));
    }

    @Override
    public PgCancel cancel(String pgCd, String paymentKey, String cancelNo, long amount, long taxFreeAmount, String reason) {
        return canceled(post("cancel", Map.of("paymentKey", paymentKey, "cancelNo", cancelNo, "amount", amount)));
    }

    @Override public PgCancel inquireCancel(String pgCd, String paymentKey, String cancelNo) { return canceled(post("inquire-cancel", Map.of("cancelNo", cancelNo))); }

    private JsonNode post(String op, Map<String, Object> body) {
        HttpResponse<String> r;
        try {
            r = http.send(HttpRequest.newBuilder(base.resolve("/" + op)).timeout(timeout).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new PgUnknownResultException(e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PgUnknownResultException("INTERRUPTED");
        }
        if (r.statusCode() >= 500) throw new PgUnknownResultException("HTTP " + r.statusCode());
        JsonNode j = JSON.readTree(r.body());
        if (r.statusCode() == 404) throw new PgNotFoundException(j.path("code").asString());
        if (r.statusCode() != 200) throw new PgDeclinedException(j.path("code").asString(), j.path("message").asString(""));
        return j;
    }

    private static PgPayment payment(JsonNode j) {
        String key = j.get("paymentKey").asString();
        long amount = j.get("amount").asLong();
        return new PgPayment("DONE", key, "txrd_" + key, "카드", OffsetDateTime.parse(j.get("at").asString()), amount, j.get("balance").asLong(), null, true,
                new PgPayment.Card(amount, "4V", "4V", "43301234****123*", 0, false, null, "00012345", false, "신용", "개인", "APP_CARD"), null, null);
    }

    private static PgCancel canceled(JsonNode j) {
        return new PgCancel("DONE", "txcl_" + j.get("cancelNo").asString(), j.get("amount").asLong(), OffsetDateTime.parse(j.get("at").asString()), 0, 0, 0, null, null);
    }
}
