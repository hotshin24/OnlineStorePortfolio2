package com.shop.order.service;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.Hasher;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 로그인 없는 주문 조회 (구현 IM-954 A). 테스트 데이터에서 창고를 떠난 회원 주문 하나를 골라 쓰고, 회원 이메일 해시는 시험용 값으로 바꾼 뒤 되돌린다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class OrderLookupTest {

    static final String EMAIL = "lookup@example.com";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired Hasher hasher;
    @Autowired OrderLookupLimiter limiter;
    final JsonMapper json = JsonMapper.builder().build();

    String orderNo;
    String postal;
    String trackingNo;
    long memberId;
    byte[] savedHash;

    @BeforeEach
    void pick() {
        limiter.clear();
        Map<String, Object> o = jdbc.queryForMap("""
                SELECT o.ORDER_NO, o.MEMBER_ID, d.POSTAL_CODE_VAL, MIN(w.TRACKING_NO) TRACKING_NO
                  FROM ORD_ORDER o
                  JOIN ORD_ORDER_DETAIL d ON d.ORDER_ID = o.ORDER_ID
                  JOIN MBR_MEMBER_DETAIL m ON m.MEMBER_ID = o.MEMBER_ID
                  JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID
                  JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.ORDER_ITEM_ID = i.ORDER_ITEM_ID
                  JOIN DLV_SHIPMENT_WAYBILL_ITEM wi ON wi.SHIPMENT_REQUEST_ITEM_ID = ri.SHIPMENT_REQUEST_ITEM_ID
                  JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_WAYBILL_ID = wi.SHIPMENT_WAYBILL_ID AND w.SHIPMENT_WAYBILL_STATUS_CD <> 'WAYBILL_CANCELED'
                  JOIN DLV_SHIPMENT s ON s.SHIPMENT_ID = w.SHIPMENT_ID AND s.SHIPPED_AT IS NOT NULL
                 GROUP BY o.ORDER_ID, o.ORDER_NO, o.MEMBER_ID, d.POSTAL_CODE_VAL ORDER BY o.ORDER_ID LIMIT 1""");
        orderNo = (String) o.get("ORDER_NO");
        postal = (String) o.get("POSTAL_CODE_VAL");
        trackingNo = (String) o.get("TRACKING_NO");
        memberId = ((Number) o.get("MEMBER_ID")).longValue();
        savedHash = jdbc.queryForObject("SELECT EMAIL_HASH FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", byte[].class, memberId);
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET EMAIL_HASH = ? WHERE MEMBER_ID = ?", hasher.hmac(hasher.currentVersion(), EMAIL), memberId);
    }

    @AfterEach
    void restore() {
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET EMAIL_HASH = ? WHERE MEMBER_ID = ?", savedHash, memberId);
        limiter.clear();
    }

    private MvcResult call(String no, String zip, String email) throws Exception {
        return mvc.perform(post("/api/orders/lookup").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("orderNo", no, "postalCode", zip, "email", email)))).andReturn();
    }

    private static String code(MvcResult r) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), "$.code");
    }

    @Test
    @DisplayName("세 가지가 맞으면 로그인 없이 상태·상품·송장, 이름·주소·연락처·금액은 없음 (대소문자·앞뒤 공백 무시)")
    void found() throws Exception {
        MvcResult r = call("  " + orderNo.toLowerCase() + " ", postal, " Lookup@Example.com ");
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        String body = r.getResponse().getContentAsString();
        assertThat((String) JsonPath.read(body, "$.orderNo")).isEqualTo(orderNo);
        List<String> tracking = JsonPath.read(body, "$.waybills[*].trackingNo");
        assertThat(tracking).contains(trackingNo);
        Map<String, Object> top = JsonPath.read(body, "$");
        assertThat(top.keySet()).containsExactlyInAnyOrder("orderNo", "orderStatusCd", "orderedAt", "items", "waybills");
        Map<String, Object> item = JsonPath.read(body, "$.items[0]");
        assertThat(item.keySet()).noneMatch(k -> k.contains("Amt") || k.toLowerCase().contains("recipient") || k.contains("Addr"));
        assertThat(r.getResponse().getHeader("Cache-Control")).contains("no-store");
    }

    @Test
    @DisplayName("하나라도 틀리면 모두 같은 404, 빈 칸은 400")
    void notFound() throws Exception {
        for (String[] x : new String[][]{{"20200101-ZZZZZZ", postal, EMAIL}, {orderNo, "00000", EMAIL}, {orderNo, postal, "other@example.com"}}) {
            MvcResult r = call(x[0], x[1], x[2]);
            assertThat(r.getResponse().getStatus()).isEqualTo(404);
            assertThat(code(r)).isEqualTo("ORDER_NOT_FOUND");
        }
        assertThat(call(orderNo, postal, " ").getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("탈퇴해서 이메일이 지워진 회원의 주문은 조회되지 않음")
    void withdrawnMember() throws Exception {
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET EMAIL_HASH = NULL WHERE MEMBER_ID = ?", memberId);
        assertThat(call(orderNo, postal, EMAIL).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("10번 틀리면 맞는 정보도 429, 맞게 조회한 것은 세지 않음")
    void limit() throws Exception {
        for (int i = 0; i < 12; i++) assertThat(call(orderNo, postal, EMAIL).getResponse().getStatus()).isEqualTo(200);
        for (int i = 0; i < OrderLookupLimiter.MAX_FAILURES; i++)
            assertThat(call(orderNo, postal, "other@example.com").getResponse().getStatus()).isEqualTo(404);
        MvcResult r = call(orderNo, postal, EMAIL);
        assertThat(r.getResponse().getStatus()).isEqualTo(429);
        assertThat(code(r)).isEqualTo("ORDER_LOOKUP_LIMIT_EXCEEDED");
    }

    @Test
    @DisplayName("동시에 50번 세도 상한 10번까지만, 30분이 지나면 다시")
    void limiterConcurrent() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-20T00:00:00Z"));
        OrderLookupLimiter l = new OrderLookupLimiter(new Clock() {
            @Override public ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId z) { return this; }
            @Override public Instant instant() { return now.get(); }
        });
        AtomicInteger ok = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(16)) {
            for (int i = 0; i < 50; i++) pool.submit(() -> { if (l.acquire("IP:1")) ok.incrementAndGet(); });
        }
        assertThat(ok.get()).isEqualTo(OrderLookupLimiter.MAX_FAILURES);
        now.set(now.get().plus(OrderLookupLimiter.WINDOW).plusSeconds(1));
        assertThat(l.acquire("IP:1")).isTrue();
    }
}
