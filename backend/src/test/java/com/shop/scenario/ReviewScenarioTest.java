package com.shop.scenario;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpRequest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 3차 상품평의 전체 흐름 (4번): 주문 → 배송 완료 → 쓰기 → 상품 상세의 목록과 요약 → 신고와 관리자 처리 → 지우기, 반품.
 * 실제 서버에 HTTP로 부른다. 규칙 하나하나와 겹치는 처리는 ReviewFlowTest(18번)와 23번의 시험이 본다.
 * 여기서 보는 것: 내가 산 것만 쓸 수 있는지, 고객에게 보이는 목록과 상품의 상품평 수·평균이 단계마다 맞는지, 상품평이 돈과 재고를 움직이지 않는지.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, Phase2Shop.Clocks.class})
@TestPropertySource(properties = "shop.admin.cookie-secure=false")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DirtiesContext
class ReviewScenarioTest extends Phase2Shop {

    static final String GOOD = "색이 사진과 같고 어깨가 편해요. 겨울 내내 잘 입을 것 같아요.";
    Member writer;
    Placed bought;
    long reviewId;

    @Test
    @Order(1)
    @DisplayName("받기 전에는 쓸 수 없고, 받으면 쓸 수 있는 목록에 나와 쓰고, 다른 고객이 보는 목록과 요약에 한 번 나온다. 두 번째는 거절")
    void write() {
        clock.set(day(7, 13, 0));
        writer = join();
        Placed o = order(writer, 1);
        pay(writer, o);
        assertThat(post(writer, o, 5, GOOD, 409).get("code").asString()).isEqualTo("REVIEW_NOT_WRITABLE");
        sendNotices();
        clock.set(day(8, 10, 0));
        long waybill = ship(request(o), 1);
        expectedNormal -= 1;
        assertThat(post(writer, o, 5, GOOD, 409).get("code").asString()).isEqualTo("REVIEW_NOT_WRITABLE");
        clock.set(day(9, 18, 0));
        deliver(waybill, day(9, 14, 0));
        bought = o;

        JsonNode can = writer.call("GET", "/api/members/me/reviews/writable", null, 200);
        assertThat(can.get("items")).hasSize(1);
        assertThat(can.get("items").get(0).get("orderNo").asString()).isEqualTo(o.no());
        JsonNode mine = post(writer, o, 5, GOOD, 201);
        reviewId = mine.get("reviewId").asLong();
        assertThat(mine.get("status").asString()).isEqualTo("PUBLISHED");
        assertThat(post(writer, o, 4, GOOD, 409).get("code").asString()).isEqualTo("REVIEW_ALREADY_WRITTEN");
        assertThat(writer.call("GET", "/api/members/me/reviews/writable", null, 200).get("items")).isEmpty();
        Member other = join();
        assertThat(post(other, o, 1, GOOD, 404).get("code").asString()).isIn("ORDER_NOT_FOUND", "REVIEW_NOT_FOUND");   // 남의 주문

        listed(1);
        assertThat(guest("GET", "/api/products/" + styleNo + "/reviews", 200).get("items").get(0).get("rating").asInt()).isEqualTo(5);
        summary(1, 5.0);
        same(o);
    }

    @Test
    @Order(2)
    @DisplayName("고치면 목록과 평균이 새 값이 된다. 구매 확정을 해도 상품평은 그대로다")
    void edit() {
        clock.set(day(10, 11, 0));
        int ver = writer.call("GET", "/api/members/me/reviews/" + reviewId, null, 200).get("rowVersion").asInt();
        JsonNode e = put(writer, reviewId, ver, 3, "다시 입어 보니 소매가 조금 짧아요. 그래도 따뜻해요.", 200);
        assertThat(e.get("rating").asInt()).isEqualTo(3);
        assertThat(put(writer, reviewId, ver, 1, GOOD, 409).get("code").asString()).isEqualTo("ROW_VERSION_CONFLICT");
        summary(1, 3.0);
        String itemNo = writer.order(bought).get("items").get(0).get("orderItemNo").asString();
        writer.call("POST", "/api/members/orders/" + bought.no() + "/items/" + itemNo + "/purchase-confirmation", null, 200);
        listed(1);
        same(bought);
    }

    @Test
    @Order(3)
    @DisplayName("서로 다른 회원 5명이 신고하면 목록에서 사라지고 수와 평균은 그대로(PM-133 A), 관리자가 기각하면 다시 보인다")
    void reportedAndDismissed() {
        clock.set(day(11, 10, 0));
        List<Member> five = new ArrayList<>();
        for (int i = 0; i < 5; i++) five.add(join());
        for (int i = 0; i < 5; i++) {
            listed(1);
            five.get(i).call("POST", "/api/members/reviews/" + reviewId + "/reports", Map.of("target", "BODY", "reason", "UNRELATED"), 201);
        }
        listed(0);
        assertThat(writer.call("GET", "/api/members/me/reviews/" + reviewId, null, 200).get("status").asString()).isEqualTo("HIDDEN");
        summary(1, 3.0);

        JsonNode d = admin(MD, "GET", "/reviews/" + reviewId, null, 200);
        List<Long> seen = new ArrayList<>();
        d.get("reports").forEach(r -> seen.add(r.get("reportId").asLong()));
        assertThat(seen).hasSize(5);
        admin(MD, "POST", "/reviews/" + reviewId + "/reports/dismiss",
                Map.of("target", "BODY", "seenReportIds", seen, "falseReportIds", List.of(), "comment", "상품과 관계있는 글입니다.", "rowVersion", d.get("rowVersion").asInt()), 200);
        listed(1);
        summary(1, 3.0);
    }

    @Test
    @Order(4)
    @DisplayName("쓴 사람이 지우면 목록과 요약에서 빠지고 다시 쓸 수 없다")
    void delete() {
        clock.set(day(12, 10, 0));
        writer.call("DELETE", "/api/members/me/reviews/" + reviewId, null, 204);
        listed(0);
        summary(0, null);
        assertThat(post(writer, bought, 5, GOOD, 409).get("code").asString()).isEqualTo("REVIEW_ALREADY_WRITTEN");
        same(bought);
    }

    @Test
    @Order(5)
    @Disabled("반품이 상품평을 숨기는 1차 연결(18번의 6단계) 뒤에 켠다")
    @DisplayName("2벌 중 1벌만 반품하면 상품평은 그대로, 모두 반품하면 숨고 수에서 빠진다 (23번 X-6)")
    void returnedAll() {
        Member m = join();
        Placed o = bought(m, 14, 2);
        post(m, o, 4, GOOD, 201);
        summary(1, 4.0);
        giveBack(o, day(17, 10, 0));
        listed(1);
        giveBack(o, day(17, 15, 0));
        listed(0);
        summary(0, null);
        moneyIs(o, o.amount(), 2 * PRICE - DELIVERY_FEE);
    }

    @Test
    @Order(6)
    @DisplayName("매일 검증과 재고 대사: 상품평이 오간 DB에 1차 규칙 위반 0건")
    void dailyChecks() {
        stockIs(0, 0);
        assertThat(violations(day(20, 0, 0).toLocalDate())).isEmpty();
    }

    // ================================================================

    /** 고객이 보는 목록의 수 */
    void listed(int n) {
        assertThat(guest("GET", "/api/products/" + styleNo + "/reviews", 200).get("items")).hasSize(n);
    }

    /** 10분 집계를 돌린 뒤 상품의 상품평 수와 평균 */
    void summary(int n, Double average) {
        LocalDateTime now = LocalDateTime.now(clock);
        jdbc.execute((ConnectionCallback<Void>) c -> {
            try (var st = c.createStatement()) {
                st.execute("SET TIMESTAMP = UNIX_TIMESTAMP('" + now.withNano(0).toString().replace('T', ' ') + "')");
                try {
                    st.execute("CALL PRM_REVIEW_AGGREGATE_RUN('SCHEDULED', NULL, NULL, NULL)");
                } finally {
                    st.execute("SET TIMESTAMP = DEFAULT");
                }
            }
            return null;
        });
        JsonNode s = guest("GET", "/api/products/" + styleNo + "/reviews/summary", 200);
        assertThat(s.get("reviewCount").asInt()).isEqualTo(n);
        if (average == null) assertThat(s.get("averageRating") == null || s.get("averageRating").isNull()).isTrue();
        else assertThat(s.get("averageRating").asDouble()).isEqualTo(average);
    }

    /** 상품평은 돈과 재고를 움직이지 않는다 */
    void same(Placed o) {
        stockIs(0, 0);
        moneyIs(o, o.amount(), 0);
    }

    /** 고객센터 접수로 1벌을 직접 보내 반품 */
    void giveBack(Placed o, LocalDateTime at) {
        clock.set(at);
        admin(WAREHOUSE, "POST", "/order-items/" + o.itemId() + "/withdrawal-returns", Map.of("qty", 1, "normalQty", 1, "defectiveQty", 0, "receiptChannelCd", "PHONE",
                "receivedAt", at.minusHours(1).toString(), "arrivedDt", at.toLocalDate().toString(), "memo", "단순 변심", "rowVersion", count("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", o.itemId())), 200);
        expectedNormal += 1;
        stockIs(0, 0);
    }

    JsonNode post(Member m, Placed o, int rating, String body, int status) {
        String itemNo = jdbc.queryForObject("SELECT ORDER_ITEM_NO FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", String.class, o.id());
        return form(m, "POST", "/api/members/orders/" + o.no() + "/items/" + itemNo + "/review", new HashMap<>(Map.of("rating", rating, "sizeFeedback", "TRUE_TO_SIZE", "body", body)), status);
    }

    JsonNode put(Member m, long id, int version, int rating, String body, int status) {
        return form(m, "PUT", "/api/members/me/reviews/" + id, new HashMap<>(Map.of("rating", rating, "sizeFeedback", "SMALL", "body", body, "rowVersion", version, "keepMediaIds", List.of())), status);
    }

    /** 글(JSON)만 든 multipart 요청 */
    JsonNode form(Member m, String method, String path, Map<String, Object> review, int status) {
        m.call("GET", "/api/members/me", null, 200);   // 토큰이 끝났으면 다시 로그인
        String b = "----shop" + UUID.randomUUID();
        String text = "--" + b + "\r\nContent-Disposition: form-data; name=\"review\"\r\nContent-Type: application/json\r\n\r\n" + JSON.writeValueAsString(review) + "\r\n--" + b + "--\r\n";
        return send(HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port + path)).header("Content-Type", "multipart/form-data; boundary=" + b).header("X-Sales-Channel", "PC")
                .header("Authorization", "Bearer " + m.token).method(method, HttpRequest.BodyPublishers.ofString(text)), status).body();
    }
}
