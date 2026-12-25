package com.shop.scenario;

import com.shop.TestcontainersConfiguration;
import com.shop.pickup.courier.FakeReturnCourierClient;
import com.shop.pickup.courier.FakeReturnCourierClient.Trouble;
import com.shop.pickup.courier.ReturnCourierClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2차 배송 회수의 전체 흐름 (4번): 주문 → 출고 → 배송 완료 → 반품 신청 → 회수 요청과 접수 → 추적 → 도착과 세기 → 회수 완료 → 반품 확인 → 환불.
 * 택배사 이벤트만 가짜 택배사에 넣고 나머지는 모두 실제 서버에 HTTP로 부른다. 규칙 하나하나와 겹치는 처리는 PickupFlowTest(16번)와 23번의 시험이 본다.
 * <ul>
 *   <li>흐름마다 보는 것: 센 수량 = 재고에 들어온 수량 = 반품 수량, 환불 금액 = PG 취소 금액. 회수가 끝나는 것만으로는 돈과 재고가 움직이지 않는다.</li>
 *   <li>반품 확인의 수량은 사람이 다시 넣지 않고 회수에서 센 값을 읽어 보낸다. 서버가 두 값을 대조하는 일은 아직 정해지지 않아 여기서 정하지 않는다.</li>
 *   <li>회수 중에 자동 구매 확정이 도는 것이 맞는지(STB-59)는 사용자 결정 대기라 상태를 단정하지 않고, 어느 쪽이든 끝의 돈과 재고가 같은지만 본다.</li>
 *   <li>택배사가 잃어버린 상품은 환불해야 하지만(확정설계_배송 20장) 재고에 넣지 않고 환불만 하는 처리가 아직 없다. 그 돈은 이 시험이 다루지 않는다.</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, Phase2Shop.Clocks.class})
@TestPropertySource(properties = "shop.admin.cookie-secure=false")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DirtiesContext
class PickupScenarioTest extends Phase2Shop {

    @Autowired FakeReturnCourierClient courier;

    // ================================================================ 흐름

    @Test
    @Order(1)
    @DisplayName("3벌 중 2벌 반품: 한 박스로 회수, 정상 1·불량 1. 회수가 끝나도 돈과 재고는 그대로이고, 반품 확인 뒤 면제 배송비를 뺀 75,000원이 환불된다")
    void partialReturn() {
        Member m = join();
        Placed o = bought(m, 7, 3);
        Claim c = apply(m, o, day(10, 10, 0), 2);
        Pickup p = pickup(c, 2);
        assertThat(p.trackingNos()).hasSize(1);
        String no = p.trackingNos().get(0);

        event(no, "PICKUP", day(11, 14, 0));
        clock.set(day(11, 15, 0));
        track(p, no);
        assertThat(detail(p).at("/request/PICKUP_REQUEST_STATUS_CD").asString()).isEqualTo("PICKUP_BOOKED");
        event(no, "ARRIVE", day(14, 10, 0));
        clock.set(day(14, 11, 0));
        track(p, no);
        untouched(o, c);
        assertThat(count(p, no, 2)).isEqualTo("PICKUP_COMPLETED");
        untouched(o, c);

        clock.set(day(17, 2, 0));
        ok(confirmBatch.autoConfirm());   // 배송 완료 8일째. 확정되든 보류되든 아래 결과는 같아야 한다 (STB-59)
        clock.set(day(17, 11, 0));
        JsonNode r = confirmReturn(p, o, c, 1, 1);
        assertThat(r.get("waivedDeliveryFeeDeductedAmt").asLong()).isEqualTo(DELIVERY_FEE);   // 남은 39,000원 < 50,000원 (OC-373 B)
        settled(m, o, c, p, 2, 2 * PRICE - DELIVERY_FEE);
        assertThat(jdbc.queryForObject("SELECT CAST(REFUND_BASE_DT AS CHAR) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", String.class, o.id())).isEqualTo("2026-12-14");   // 창고 도착 일자 (PYC-219 B)
        sendNotices();
        noticed("PAY_REFUND_COMPLETED", refundId(o));
        finish(m, o);
        moneyIs(o, o.amount(), 2 * PRICE - DELIVERY_FEE);
    }

    @Test
    @Order(2)
    @DisplayName("3벌 모두 반품, 두 박스 가운데 1벌 박스가 분실: 온 2벌만 재고에 들어오고 2벌 값만 환불, 신청은 1벌이 남아 닫히지 않는다")
    void oneBoxLost() {
        Member m = join();
        Placed o = bought(m, 18, 3);
        Claim c = apply(m, o, day(21, 10, 0), 3);
        Pickup p = pickup(c, 2, 1);
        assertThat(p.trackingNos()).hasSize(2);
        String came = p.trackingNos().get(0), lost = p.trackingNos().get(1);
        for (String no : p.trackingNos()) event(no, "PICKUP", day(22, 14, 0));
        event(came, "ARRIVE", day(23, 10, 0));
        clock.set(day(23, 11, 0));
        for (String no : p.trackingNos()) track(p, no);
        assertThat(count(p, came, 2)).isEqualTo("PICKUP_BOOKED");   // 한 박스가 아직 오는 중
        event(lost, "LOST", day(28, 10, 0));
        clock.set(day(28, 11, 0));
        track(p, lost);
        JsonNode box = box(p, lost);
        JsonNode done = admin(WAREHOUSE, "POST", "/pickup-waybills/" + box.get("PICKUP_WAYBILL_ID").asLong() + "/loss-confirmation", Map.of("rowVersion", box.get("ROW_VER").asLong()), 200);
        assertThat(done.at("/requests/0/statusCd").asString()).isEqualTo("PICKUP_COMPLETED");
        JsonNode item = detail(p).get("items").get(0);
        assertThat(item.get("ARRIVED_QTY").asInt()).isEqualTo(2);
        assertThat(item.get("NOT_ARRIVED_QTY").asInt()).isEqualTo(1);
        assertThat(item.get("COURIER_LOST_QTY").asInt()).isEqualTo(1);
        untouched(o, c);

        confirmReturn(p, o, c, 2, 0);
        stockIs(0, 0);
        returnedIs(o, p, 2);
        moneyIs(o, o.amount(), 2 * PRICE - DELIVERY_FEE);
        assertThat(claimStatus(c)).isEqualTo("APPROVED");
        statusIs(m, o, null, itemStatus(o));
    }

    @Test
    @Order(3)
    @DisplayName("1벌 전량 반품: 접수 답을 잃었다가 조회로 되살려도 택배사 접수는 한 번, 처음 낸 배송비는 빼고 39,000원 환불, 주문은 전체 반품")
    void fullReturnAfterLostResponse() {
        Member m = join();
        Placed o = bought(m, 29, 1);
        assertThat(o.amount()).isEqualTo(PRICE + DELIVERY_FEE);
        Claim c = apply(m, o, day(32, 10, 0), 1);
        long id = create(c);
        String key = "PICKUP:" + id + ":1";
        courier.prepare("BOOK:" + key, Trouble.LOST_RESPONSE);
        JsonNode first = admin(WAREHOUSE, "POST", "/pickups", bookBody(id, 1), 201);
        assertThat(first.get("resultPending").asBoolean()).isTrue();
        assertThat(admin(WAREHOUSE, "POST", "/pickups", bookBody(id, 1), 409).get("code").asString()).isEqualTo("PICKUP_STATE_CONFLICT");
        JsonNode found = admin(WAREHOUSE, "POST", "/pickups/" + first.get("pickupId").asLong() + "/result-check", null, 200);
        assertThat(found.get("resultPending").asBoolean()).isFalse();
        assertThat(courier.bookings("PICKUP:" + id + ":")).isEqualTo(1);
        Pickup p = new Pickup(id, nos(found));

        arrive(p, 33);
        assertThat(count(p, p.trackingNos().get(0), 1)).isEqualTo("PICKUP_COMPLETED");
        untouched(o, c);
        confirmReturn(p, o, c, 1, 0);
        settled(m, o, c, p, 1, PRICE);
        statusIs(m, o, "ALL_RETURNED", "RETURNED");
    }

    @Test
    @Order(4)
    @DisplayName("회수를 접수했다가 고객이 마음을 바꿈: 회수 취소와 철회 뒤 돈·재고 그대로, 다시 1벌만 신청해 회수하면 그만큼만 환불")
    void cancelThenAgain() {
        Member m = join();
        Placed o = bought(m, 36, 2);
        Claim c = apply(m, o, day(39, 10, 0), 2);
        Pickup p = pickup(c, 2);
        admin(WAREHOUSE, "POST", "/pickup-requests/" + p.requestId() + "/cancel", Map.of("reasonDesc", "고객이 철회", "rowVersion", detail(p).at("/request/ROW_VER").asLong()), 200);
        assertThat(detail(p).at("/request/PICKUP_REQUEST_STATUS_CD").asString()).isEqualTo("CANCELED");
        assertThat(courier.isCanceled(p.trackingNos().get(0))).isTrue();
        m.call("POST", "/api/members/orders/" + o.no() + "/returns/" + c.no() + "/withdraw", null, 200);
        assertThat(claimStatus(c)).isEqualTo("WITHDRAWN");
        stockIs(0, 0);
        moneyIs(o, o.amount(), 0);

        Claim again = apply(m, o, day(40, 10, 0), 1);
        Pickup q = pickup(again, 1);
        arrive(q, 41);
        assertThat(count(q, q.trackingNos().get(0), 1)).isEqualTo("PICKUP_COMPLETED");
        confirmReturn(q, o, again, 1, 0);
        settled(m, o, again, q, 1, PRICE - DELIVERY_FEE);
        assertThat(claimStatus(c)).isEqualTo("WITHDRAWN");
        finish(m, o);
    }

    @Test
    @Order(5)
    @DisplayName("1벌만 신청했는데 2벌이 옴: 더 온 1벌은 고객에게 돌려보내고 재고와 환불에는 1벌만 들어간다")
    void excessGoesBack() {
        Member m = join();
        Placed o = bought(m, 44, 2);
        Claim c = apply(m, o, day(47, 10, 0), 1);
        Pickup p = pickup(c, 1);
        arrive(p, 48);
        assertThat(count(p, p.trackingNos().get(0), 2)).isEqualTo("ARRIVAL_CHECKING");
        JsonNode item = detail(p).get("items").get(0);
        assertThat(item.get("ARRIVED_QTY").asInt()).isEqualTo(1);
        assertThat(item.get("EXCESS_ARRIVED_QTY").asInt()).isEqualTo(1);
        admin(WAREHOUSE, "POST", "/pickup-request-items/" + item.get("PICKUP_REQUEST_ITEM_ID").asLong() + "/excess-handling",
                Map.of("handlingCd", "RETURN_TO_CUSTOMER", "rowVersion", item.get("ROW_VER").asLong()), 200);
        assertThat(detail(p).at("/request/PICKUP_REQUEST_STATUS_CD").asString()).isEqualTo("PICKUP_COMPLETED");
        untouched(o, c);
        confirmReturn(p, o, c, 1, 0);
        settled(m, o, c, p, 1, PRICE - DELIVERY_FEE);
        finish(m, o);
    }

    @Test
    @Order(6)
    @DisplayName("한 주문에 택배 회수 1벌과 고객이 직접 부친 1벌: 회수 중에 직접 부친 것이 먼저 와도 환불은 두 번, 면제 배송비는 한 번만 빼고 합이 75,000원 (23번 D-9)")
    void pickupAndDirect() {
        Member m = join();
        Placed o = bought(m, 51, 3);
        Claim c = apply(m, o, day(54, 10, 0), 1);
        Pickup p = pickup(c, 1);
        clock.set(day(55, 10, 0));
        Map<String, Object> direct = Map.of("qty", 1, "normalQty", 1, "defectiveQty", 0, "receiptChannelCd", "PHONE", "receivedAt", day(54, 15, 0).toString(),
                "arrivedDt", day(55, 0, 0).toLocalDate().toString(), "memo", "고객 직접 발송", "rowVersion", count("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", o.itemId()));
        admin(WAREHOUSE, "POST", "/order-items/" + o.itemId() + "/withdrawal-returns", direct, 409);   // 회수 중인 상품인지 직접 부친 상품인지 밝히지 않으면 받지 않는다 (D23-18)
        moneyIs(o, o.amount(), 0);
        stockIs(0, 0);
        Map<String, Object> sent = new java.util.HashMap<>(direct);
        sent.put("sentByCustomer", true);
        admin(WAREHOUSE, "POST", "/order-items/" + o.itemId() + "/withdrawal-returns", sent, 200);
        expectedNormal += 1;
        stockIs(0, 0);
        moneyIs(o, o.amount(), PRICE);   // 남은 2벌 78,000원은 아직 무료배송 기준 이상

        arrive(p, 55);
        assertThat(count(p, p.trackingNos().get(0), 1)).isEqualTo("PICKUP_COMPLETED");
        moneyIs(o, o.amount(), PRICE);
        JsonNode r = confirmReturn(p, o, c, 1, 0);
        assertThat(r.get("waivedDeliveryFeeDeductedAmt").asLong()).isEqualTo(DELIVERY_FEE);
        stockIs(0, 0);
        assertThat(returnedQty(o)).isEqualTo(2);
        moneyIs(o, o.amount(), 2 * PRICE - DELIVERY_FEE);
        assertThat(m.order(o).get("refunds")).hasSize(2);
        assertThat(count("SELECT COUNT(*) FROM CLM_CLAIM WHERE ORDER_ID = ? AND CLAIM_STATUS_CD <> 'COMPLETED'", o.id())).isZero();
        finish(m, o);
    }

    /** 고객 신청 한 번은 반품 1건이라 묶음 번호가 같은 두 건은 지금 API로 생기지 않는다. 묶음 번호만 DB에서 맞춘다 (PickupFlowTest와 같은 방법) */
    @Test
    @Order(7)
    @DisplayName("두 반품을 한 박스로 회수: 한 번 세면 두 회수가 함께 끝나고, 반품 확인 두 번에 환불 두 건, 면제 배송비는 둘째에서 한 번만 빼고 합이 75,000원")
    void twoReturnsInOneBox() {
        Member m = join();
        Placed o = bought(m, 60, 3);
        Claim a = apply(m, o, day(63, 10, 0), 1);
        clock.set(day(63, 11, 0));
        String itemNo = m.order(o).get("items").get(0).get("orderItemNo").asString();
        m.call("POST", "/api/members/orders/" + o.no() + "/returns", Map.of("items", List.of(Map.of("orderItemNo", itemNo, "qty", 1, "reasonCd", "SIMPLE_CHANGE_OF_MIND"))), 201);
        Claim b = new Claim(jdbc.queryForObject("SELECT CLAIM_NO FROM CLM_CLAIM WHERE ORDER_ID = ? AND CLAIM_NO <> ?", String.class, o.id(), a.no()), day(63, 11, 0), 1);
        assertThat(jdbc.update("UPDATE CLM_CLAIM x JOIN CLM_CLAIM y ON y.CLAIM_NO = ? SET x.REQUEST_GROUP_NO = y.REQUEST_GROUP_NO WHERE x.CLAIM_NO = ?", a.no(), b.no())).isEqualTo(1);

        List<Long> requests = List.of(create(a), create(b));
        List<Map<String, Object>> lines = new ArrayList<>(), counted = new ArrayList<>();
        for (long id : requests) {
            long item = detail(new Pickup(id, List.of())).get("items").get(0).get("PICKUP_REQUEST_ITEM_ID").asLong();
            lines.add(Map.of("pickupRequestItemId", item, "qty", 1));
            counted.add(Map.of("pickupRequestItemId", item, "countedQty", 1, "damagedQty", 0));
        }
        List<String> nos = nos(admin(WAREHOUSE, "POST", "/pickups", Map.of("pickupRequestIds", requests, "boxes", List.of(Map.of("boxSizeCd", "LARGE", "lines", lines))), 201));
        assertThat(nos).hasSize(1);
        Pickup p = new Pickup(requests.get(0), nos), q = new Pickup(requests.get(1), nos);
        arrive(p, 64);
        JsonNode box = box(p, nos.get(0));
        JsonNode done = admin(WAREHOUSE, "POST", "/pickup-waybills/" + box.get("PICKUP_WAYBILL_ID").asLong() + "/count", Map.of("methodCd", "BARCODE_SCAN", "lines", counted, "rowVersion", box.get("ROW_VER").asLong()), 200);
        assertThat(done.get("requests")).hasSize(2);
        for (JsonNode x : done.get("requests")) assertThat(x.get("statusCd").asString()).isEqualTo("PICKUP_COMPLETED");
        untouched(o, a);

        assertThat(confirmReturn(p, o, a, 1, 0).get("waivedDeliveryFeeDeductedAmt").asLong()).isZero();
        stockIs(0, 0);
        moneyIs(o, o.amount(), PRICE);
        assertThat(confirmReturn(q, o, b, 1, 0).get("waivedDeliveryFeeDeductedAmt").asLong()).isEqualTo(DELIVERY_FEE);
        stockIs(0, 0);
        moneyIs(o, o.amount(), 2 * PRICE - DELIVERY_FEE);
        assertThat(returnedQty(o)).isEqualTo(2);
        assertThat(claimStatus(a)).isEqualTo("COMPLETED");
        assertThat(claimStatus(b)).isEqualTo("COMPLETED");
        assertThat(m.order(o).get("refunds")).hasSize(2);
        finish(m, o);
    }

    @Test
    @Order(8)
    @DisplayName("매일 검증과 재고 대사: 일곱 흐름을 마친 DB에 위반 0건, 남은 재고는 정상 13·불량 1이고 원장 합계와 같다")
    void dailyChecks() {
        assertThat(expectedNormal).isEqualTo(13);
        assertThat(expectedDefective).isEqualTo(1);
        stockIs(0, 0);
        assertThat(violations(day(68, 0, 0).toLocalDate())).isEmpty();
        // 23번 X-5의 날짜: 회수에 남은 이름과 주소는 주문과 같은 날에 파기된다. 끝나지 않은 주문이면 둘 다 비어 있다 (탈퇴 회원의 정보를 옮기는 일은 아직 없음)
        String pickups = "SELECT COUNT(*) FROM DLV_PICKUP_REQUEST q JOIN ORD_ORDER_DETAIL d ON d.ORDER_ID = q.ORDER_ID LEFT JOIN DLV_PICKUP p ON p.PICKUP_ID = q.CURRENT_PICKUP_ID"
                + " JOIN ORD_ORDER o ON o.ORDER_ID = q.ORDER_ID AND o.ORDERED_AT >= '2026-12-07 13:00:00' AND q.CREATED_AT >= '2026-12-07 13:00:00'";   // 미리 넣어 둔 시험 자료의 회수는 뺀다
        assertThat(jdbc.queryForObject(pickups + " WHERE NOT (q.PII_RETENTION_BASE_DT <=> d.PII_RETENTION_BASE_DT AND q.PII_RETENTION_END_DT <=> d.PII_RETENTION_END_DT)"
                + " OR (p.PICKUP_ID IS NOT NULL AND NOT (p.PII_RETENTION_BASE_DT <=> d.PII_RETENTION_BASE_DT AND p.PII_RETENTION_END_DT <=> d.PII_RETENTION_END_DT))", Integer.class)).isZero();
        assertThat(jdbc.queryForObject(pickups + " WHERE p.PII_RETENTION_END_DT IS NOT NULL", Integer.class)).as("끝난 주문의 회수").isPositive();
    }

    // ================================================================ 반품 신청과 회수

    record Claim(String no, LocalDateTime at, int qty) {}
    record Pickup(long requestId, List<String> trackingNos) {}

    /** 고객이 주문 상세에서 반품을 신청한다. 신청만으로는 돈과 재고가 움직이지 않는다 */
    Claim apply(Member m, Placed o, LocalDateTime at, int qty) {
        clock.set(at);
        String itemNo = m.order(o).get("items").get(0).get("orderItemNo").asString();
        JsonNode v = m.call("POST", "/api/members/orders/" + o.no() + "/returns",
                Map.of("items", List.of(Map.of("orderItemNo", itemNo, "qty", qty, "reasonCd", "SIMPLE_CHANGE_OF_MIND"))), 201);
        List<String> open = new ArrayList<>();
        v.get("claims").forEach(x -> {
            if (x.get("claimStatusCd").asString().equals("APPROVED")) open.add(x.get("claimNo").asString());
        });
        assertThat(open).hasSize(1);
        Claim c = new Claim(open.get(0), at, qty);
        untouched(o, c);
        return c;
    }

    long create(Claim c) {
        return admin(WAREHOUSE, "POST", "/pickup-requests", Map.of("claimNo", c.no()), 201).get("pickupRequestId").asLong();
    }

    Map<String, Object> bookBody(long requestId, int... qtyByBox) {
        long item = admin(WAREHOUSE, "GET", "/pickup-requests/" + requestId, null, 200).get("items").get(0).get("PICKUP_REQUEST_ITEM_ID").asLong();
        List<Object> boxes = new ArrayList<>();
        for (int q : qtyByBox) boxes.add(Map.of("boxSizeCd", "MEDIUM", "lines", List.of(Map.of("pickupRequestItemId", item, "qty", q))));
        return Map.of("pickupRequestIds", List.of(requestId), "boxes", boxes);
    }

    /** 회수 요청을 만들고 박스마다 담을 수량으로 택배 접수 */
    Pickup pickup(Claim c, int... qtyByBox) {
        long id = create(c);
        JsonNode b = admin(WAREHOUSE, "POST", "/pickups", bookBody(id, qtyByBox), 201);
        assertThat(b.get("resultPending").asBoolean()).isFalse();
        return new Pickup(id, nos(b));
    }

    static List<String> nos(JsonNode booking) {
        List<String> l = new ArrayList<>();
        booking.get("trackingNos").forEach(n -> l.add(n.asString()));
        return l;
    }

    JsonNode detail(Pickup p) {
        return admin(WAREHOUSE, "GET", "/pickup-requests/" + p.requestId(), null, 200);
    }

    JsonNode box(Pickup p, String no) {
        for (JsonNode b : detail(p).get("boxes")) if (b.get("TRACKING_NO").asString().equals(no)) return b;
        throw new AssertionError("박스가 없음 " + no);
    }

    /** 가짜 택배사에 이벤트를 넣는다. 서버는 다시 읽을 때 받는다 */
    void event(String no, String code, LocalDateTime at) {
        courier.addEvent(no, new ReturnCourierClient.Event(code, code, at, null, code + "-" + at, "이천", null, null));
    }

    void track(Pickup p, String no) {
        admin(WAREHOUSE, "POST", "/pickup-waybills/" + box(p, no).get("PICKUP_WAYBILL_ID").asLong() + "/tracking-refresh", null, 200);
    }

    /** d일 14:00에 가져가 다음 날 10:00에 도착. 끝나면 다음 날 11:00 */
    void arrive(Pickup p, int d) {
        for (String no : p.trackingNos()) {
            event(no, "PICKUP", day(d, 14, 0));
            event(no, "ARRIVE", day(d + 1, 10, 0));
        }
        clock.set(day(d + 1, 11, 0));
        for (String no : p.trackingNos()) track(p, no);
    }

    /** 박스를 세고 회수 요청의 상태를 돌려준다 */
    String count(Pickup p, String no, int qty) {
        JsonNode b = box(p, no);
        long item = b.get("lines").get(0).get("PICKUP_REQUEST_ITEM_ID").asLong();
        return admin(WAREHOUSE, "POST", "/pickup-waybills/" + b.get("PICKUP_WAYBILL_ID").asLong() + "/count", Map.of("methodCd", "BARCODE_SCAN",
                "lines", List.of(Map.of("pickupRequestItemId", item, "countedQty", qty, "damagedQty", 0)), "rowVersion", b.get("ROW_VER").asLong()), 200).at("/requests/0/statusCd").asString();
    }

    // ================================================================ 반품 확인과 대조

    /** 물류 담당이 회수에서 센 수량과 도착 일자로 반품을 확인한다 */
    JsonNode confirmReturn(Pickup p, Placed o, Claim c, int normal, int defective) {
        JsonNode d = detail(p);
        int arrived = d.get("items").get(0).get("ARRIVED_QTY").asInt();
        assertThat(normal + defective).as("센 수량").isEqualTo(arrived);
        Map<String, Object> body = new HashMap<>(Map.of("qty", arrived, "normalQty", normal, "defectiveQty", defective, "receiptChannelCd", "PHONE",
                "receivedAt", c.at().toString(), "arrivedDt", d.at("/request/LAST_BOX_ARRIVED_AT").asString().substring(0, 10), "memo", "택배 회수"));
        body.put("rowVersion", count("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", o.itemId()));
        admin(WAREHOUSE, "POST", "/order-items/" + o.itemId() + "/withdrawal-returns", body, 409);   // 온 길을 고르지 않으면 받지 않는다 (D23-18)
        body.put("sentByCustomer", false);
        JsonNode r = admin(WAREHOUSE, "POST", "/order-items/" + o.itemId() + "/withdrawal-returns", body, 200);
        admin(WAREHOUSE, "POST", "/order-items/" + o.itemId() + "/withdrawal-returns", body, 409);   // 두 번 눌러도 한 번
        expectedNormal += normal;
        expectedDefective += defective;
        return r;
    }

    /** 아직 반품 확인 전: 재고, 돈, 반품 수량이 그대로이고 신청은 승인됨 */
    void untouched(Placed o, Claim c) {
        stockIs(0, 0);
        moneyIs(o, o.amount(), 0);
        assertThat(returnedQty(o)).isZero();
        assertThat(claimStatus(c)).isEqualTo("APPROVED");
    }

    void settled(Member m, Placed o, Claim c, Pickup p, int qty, long refund) {
        stockIs(0, 0);
        returnedIs(o, p, qty);
        moneyIs(o, o.amount(), refund);
        assertThat(claimStatus(c)).isEqualTo("COMPLETED");
        assertThat(m.order(o).get("refunds")).hasSize(1);
    }

    /** 회수에서 센 수량 = 주문 상품의 반품 수량 = 재고 원장에 들어온 수량 */
    void returnedIs(Placed o, Pickup p, int qty) {
        assertThat(detail(p).get("items").get(0).get("ARRIVED_QTY").asInt()).as("센 수량").isEqualTo(qty);
        assertThat(returnedQty(o)).as("반품 수량").isEqualTo(qty);
        assertThat(count("SELECT COALESCE(SUM(NORMAL_DELTA_QTY + DEFECTIVE_DELTA_QTY), 0) FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL LIKE ?", "WITHDRAW_RETURN:" + o.itemId() + ":%")).as("재고 원장").isEqualTo(qty);
    }

    long returnedQty(Placed o) {
        return count("SELECT RETURNED_QTY FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", o.itemId());
    }

    String itemStatus(Placed o) {
        return jdbc.queryForObject("SELECT ORDER_ITEM_STATUS_CD FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", String.class, o.itemId());
    }

    String claimStatus(Claim c) {
        return jdbc.queryForObject("SELECT CLAIM_STATUS_CD FROM CLM_CLAIM WHERE CLAIM_NO = ?", String.class, c.no());
    }

    /** 남은 수량을 구매 확정하면(이미 확정됐어도 200) 주문이 끝난다 */
    void finish(Member m, Placed o) {
        String itemNo = m.order(o).get("items").get(0).get("orderItemNo").asString();
        m.call("POST", "/api/members/orders/" + o.no() + "/items/" + itemNo + "/purchase-confirmation", null, 200);
        statusIs(m, o, "COMPLETED", "PURCHASE_CONFIRMED");
    }
}
