package com.shop.scenario;

import com.shop.pickup.courier.FakeReturnCourierClient;
import com.shop.pickup.courier.ReturnCourierClient;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 흐름 시험이 함께 쓰는 택배 회수의 동작: 반품 신청 → 접수 → 추적 → 도착과 세기 → 반품 확인 (4번) */
abstract class PickupShop extends Phase2Shop {

    @Autowired FakeReturnCourierClient courier;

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
        // 화면처럼 환불 예정액을 먼저 보고 그 금액을 확인으로 보낸다 (STB-111)
        body.put("sentByCustomer", false);
        body.put("expectedRefundAmt", admin(WAREHOUSE, "POST", "/order-items/" + o.itemId() + "/withdrawal-returns/preview", body, 200).get("refundAmt").asLong());
        body.put("confirmedReasonCd", "SIMPLE_CHANGE_OF_MIND");   // 검수한 사람이 고른 사유 (IM-1425 A)
        body.remove("sentByCustomer");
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
