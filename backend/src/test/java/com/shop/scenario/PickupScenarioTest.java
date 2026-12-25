package com.shop.scenario;

import com.shop.TestcontainersConfiguration;
import com.shop.pickup.courier.FakeReturnCourierClient.Trouble;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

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
 *   <li>택배사가 잃어버린 상품은 재고에 넣지 않고 환불만 한다 (CL-219 A). 상자째 분실, 상자 안의 부족, 택배사가 처음에 거절한 경우를 본다.</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, Phase2Shop.Clocks.class})
@TestPropertySource(properties = "shop.admin.cookie-secure=false")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DirtiesContext
class PickupScenarioTest extends PickupShop {

    /** 편도 반품 배송비. 택배로 회수한 단순 변심이면 회수 한 번에 한 번 뺀다. 직접 부친 것과 분실분에서는 빼지 않는다 (CL-217 A, DC-261 A) */
    static final long RETURN_FEE = 3_000;

    // ================================================================ 흐름

    @Test
    @Order(1)
    @DisplayName("3벌 중 2벌 반품: 한 박스로 회수, 정상 1·불량 1. 회수가 끝나도 돈과 재고는 그대로이고, 반품 확인 뒤 면제 배송비와 반품 배송비를 뺀 72,000원이 환불된다")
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
        settled(m, o, c, p, 2, 72_000);
        feeIs(c, RETURN_FEE, null);
        assertThat(jdbc.queryForObject("SELECT CAST(REFUND_BASE_DT AS CHAR) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", String.class, o.id())).isEqualTo("2026-12-14");   // 창고 도착 일자 (PYC-219 B)
        sendNotices();
        noticed("PAY_REFUND_COMPLETED", refundId(o));
        finish(m, o);
        moneyIs(o, o.amount(), 72_000);
    }

    @Test
    @Order(2)
    @DisplayName("3벌 모두 반품, 두 박스 가운데 1벌 박스가 분실: 반품 확인 뒤 온 2벌 72,000원과 분실 1벌 39,000원이 따로 환불된다. 재고에는 2벌만 들어오고 신청과 주문은 끝난다 (CL-219 A)")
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
        lossSettled(m, o, c, p, 2, 1, List.of(72_000L, 39_000L));
        feeIs(c, RETURN_FEE, null);
        statusIs(m, o, "ALL_RETURNED", "RETURNED");
        // 같은 분실을 다시 확정해도 환불은 늘지 않는다
        JsonNode again = box(p, lost);
        try {
            admin(WAREHOUSE, "POST", "/pickup-waybills/" + again.get("PICKUP_WAYBILL_ID").asLong() + "/loss-confirmation", Map.of("rowVersion", again.get("ROW_VER").asLong()), 200);
        } catch (AssertionError alreadyClosed) {
            // 거절해도 된다. 돈이 그대로인지만 본다
        }
        moneyIs(o, o.amount(), 111_000);
    }

    @Test
    @Order(3)
    @DisplayName("1벌 전량 반품: 접수 답을 잃었다가 조회로 되살려도 택배사 접수는 한 번, 처음 낸 배송비와 반품 배송비는 빼고 36,000원 환불, 주문은 전체 반품")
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
        settled(m, o, c, p, 1, 36_000);
        feeIs(c, RETURN_FEE, null);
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
        settled(m, o, again, q, 1, 33_000);
        feeIs(again, RETURN_FEE, null);
        feeIs(c, 0, null);   // 철회한 신청에는 배송비가 남지 않는다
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
        settled(m, o, c, p, 1, 33_000);
        feeIs(c, RETURN_FEE, null);
        finish(m, o);
    }

    @Test
    @Order(6)
    @DisplayName("한 주문에 택배 회수 1벌과 고객이 직접 부친 1벌: 회수 중에 직접 부친 것이 먼저 와도 환불은 두 번, 면제 배송비는 한 번만, 반품 배송비는 택배로 온 1벌에서만 빼고 합이 72,000원 (23번 D-9)")
    void pickupAndDirect() {
        Member m = join();
        Placed o = bought(m, 51, 3);
        Claim c = apply(m, o, day(54, 10, 0), 1);
        Pickup p = pickup(c, 1);
        clock.set(day(55, 10, 0));
        Map<String, Object> direct = new java.util.HashMap<>(Map.of("qty", 1, "normalQty", 1, "defectiveQty", 0, "receiptChannelCd", "PHONE", "receivedAt", day(54, 15, 0).toString(),
                "arrivedDt", day(55, 0, 0).toLocalDate().toString(), "memo", "고객 직접 발송", "rowVersion", count("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", o.itemId())));
        direct.put("confirmedReasonCd", "SIMPLE_CHANGE_OF_MIND");   // 검수한 사람이 고른 사유 (IM-1425 A)
        direct.put("sentByCustomer", true);
        direct.put("expectedRefundAmt", admin(WAREHOUSE, "POST", "/order-items/" + o.itemId() + "/withdrawal-returns/preview", direct, 200).get("refundAmt").asLong());
        direct.remove("sentByCustomer");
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
        moneyIs(o, o.amount(), 72_000);
        assertThat(m.order(o).get("refunds")).hasSize(2);
        assertThat(count("SELECT COUNT(*) FROM CLM_CLAIM WHERE ORDER_ID = ? AND CLAIM_STATUS_CD <> 'COMPLETED'", o.id())).isZero();
        finish(m, o);
    }

    /** 고객 신청 한 번은 반품 1건이라 묶음 번호가 같은 두 건은 지금 API로 생기지 않는다. 묶음 번호만 DB에서 맞춘다 (PickupFlowTest와 같은 방법) */
    @Test
    @Order(7)
    @DisplayName("두 반품을 한 박스로 회수: 한 번 세면 두 회수가 함께 끝나고, 반품 확인 두 번에 환불 두 건, 반품 배송비는 첫째에서, 면제 배송비는 둘째에서 한 번만 빼고 합이 72,000원")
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
        moneyIs(o, o.amount(), 36_000);
        assertThat(confirmReturn(q, o, b, 1, 0).get("waivedDeliveryFeeDeductedAmt").asLong()).isEqualTo(DELIVERY_FEE);
        stockIs(0, 0);
        moneyIs(o, o.amount(), 72_000);
        assertThat(returnedQty(o)).isEqualTo(2);
        assertThat(claimStatus(a)).isEqualTo("COMPLETED");
        assertThat(claimStatus(b)).isEqualTo("COMPLETED");
        feeIs(a, RETURN_FEE, null);
        feeIs(b, 0, "SAME_PICKUP_CHARGED");
        assertThat(m.order(o).get("refunds")).hasSize(2);
        finish(m, o);
    }

    @Test
    @Order(8)
    @DisplayName("상자는 왔는데 2벌 중 1벌이 없음: 온 1벌은 36,000원을 먼저 환불하고, 없는 1벌은 택배사가 인정해야 36,000원을 환불한다. 배상액 20,000원과 상관없고 재고는 1벌만 는다. 결정을 두 사람이 함께 저장하거나 나중에 고쳐도 환불은 한 번")
    void missingInsideTheBox() {
        Member m = join();
        Placed o = bought(m, 70, 3);
        Claim c = apply(m, o, day(73, 10, 0), 2);
        Pickup p = pickup(c, 2);
        arrive(p, 74);
        String no = p.trackingNos().get(0);
        count(p, no, 1);
        JsonNode b = box(p, no);
        long boxId = b.get("PICKUP_WAYBILL_ID").asLong(), item = b.get("lines").get(0).get("PICKUP_REQUEST_ITEM_ID").asLong();
        long lineVer = count("SELECT ROW_VER FROM DLV_PICKUP_WAYBILL_ITEM WHERE PICKUP_WAYBILL_ID = ? AND PICKUP_REQUEST_ITEM_ID = ?", boxId, item);
        admin(WAREHOUSE, "POST", "/pickup-waybills/" + boxId + "/items/" + item + "/difference",
                Map.of("courierLostQty", 1, "notPackedQty", 0, "otherBoxQty", 0, "rowVersion", lineVer), 200);
        untouched(o, c);
        assertThat(confirmReturn(p, o, c, 1, 0).get("waivedDeliveryFeeDeductedAmt").asLong()).isZero();
        moneyIs(o, o.amount(), 36_000);
        assertThat(claimStatus(c)).as("1벌은 아직 정해지지 않음").isEqualTo("APPROVED");

        String at = day(75, 12, 0).toString(), url = "/accidents/pickup";
        clock.set(day(75, 13, 0));
        JsonNode a = admin(WAREHOUSE, "POST", url, Map.of("waybillId", boxId, "type", "PARTIAL_LOSS", "detection", "RETURN_INSPECTION", "detectedAt", at, "pastChecked", false), 201);
        url += "/" + a.get("accidentId").asLong();
        a = admin(WAREHOUSE, "POST", url + "/items", Map.of("requestItemIds", List.of(item), "rowVersion", a.get("rowVersion").asLong()), 200);
        a = admin(WAREHOUSE, "POST", url + "/notification", Map.of("at", at, "rowVersion", a.get("rowVersion").asLong()), 200);
        a = admin(WAREHOUSE, "POST", url + "/acceptance", Map.of("caseNo", "CJ-FLOW-1", "at", at, "rowVersion", a.get("rowVersion").asLong()), 200);
        a = admin(WAREHOUSE, "POST", url + "/claim", Map.of("amount", 39_000, "at", at, "rowVersion", a.get("rowVersion").asLong()), 200);
        moneyIs(o, o.amount(), 36_000);   // 등록하고 청구한 것만으로는 환불하지 않는다
        // 두 사람이 같은 결정을 함께 저장: 하나만 되고 환불도 한 번
        String decisionUrl = url + "/decision";
        Map<String, Object> decision = Map.of("decisionCd", "APPROVED_PARTIAL", "approvedAmt", 20_000, "at", at, "rowVersion", a.get("rowVersion").asLong());
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        java.util.function.Supplier<Integer> press = () -> {
            try {
                go.await();
                admin(WAREHOUSE, "POST", decisionUrl, decision, 200);
                return 1;
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            } catch (AssertionError refused) {
                return 0;
            }
        };
        var one = java.util.concurrent.CompletableFuture.supplyAsync(press);
        var two = java.util.concurrent.CompletableFuture.supplyAsync(press);
        go.countDown();
        assertThat(one.join() + two.join()).as("저장된 결정").isEqualTo(1);
        lossSettled(m, o, c, p, 1, 1, List.of(36_000L, 36_000L));

        // 같은 결정을 다시 보내면 거절한다. 잘못 적은 결정을 거절로, 다시 전액 승인으로 고쳐도 이미 한 환불은 늘지도 줄지도 않는다
        admin(WAREHOUSE, "POST", decisionUrl, decision, 409);
        String versionOf = "SELECT ROW_VER FROM DLV_PICKUP_WAYBILL_ACCIDENT WHERE PICKUP_WAYBILL_ACCIDENT_ID = ?";
        long accident = a.get("accidentId").asLong();
        admin(WAREHOUSE, "POST", decisionUrl, Map.of("decisionCd", "APPROVED_PARTIAL", "approvedAmt", 20_000, "at", at, "rowVersion", count(versionOf, accident)), 409);
        admin(WAREHOUSE, "PUT", decisionUrl, Map.of("decisionCd", "REJECTED", "approvedAmt", 0, "rejectionReason", "다른 건의 답을 잘못 적음", "at", at, "rowVersion", count(versionOf, accident)), 200);
        lossSettled(m, o, c, p, 1, 1, List.of(36_000L, 36_000L));
        admin(WAREHOUSE, "PUT", decisionUrl, Map.of("decisionCd", "APPROVED_FULL", "approvedAmt", 39_000, "at", at, "rowVersion", count(versionOf, accident)), 200);
        lossSettled(m, o, c, p, 1, 1, List.of(36_000L, 36_000L));
        finish(m, o);
    }

    @Test
    @Order(9)
    @DisplayName("택배 기사가 못 가져가 다시 접수하고, 가져갔다는 소식 없이 도착한 1벌: 한 번만 환불되고 배송비 둘을 빼고 36,000원. 재접수해도 반품 배송비는 한 번 (DC-267 A, DC-269 A)")
    void failedThenArrivedWithoutPickupNews() {
        Member m = join();
        Placed o = bought(m, 80, 1);
        Claim c = apply(m, o, day(83, 10, 0), 1);
        Pickup first = pickup(c, 1);
        event(first.trackingNos().get(0), "PICKUP_FAIL", day(84, 18, 0));
        clock.set(day(84, 19, 0));
        track(first, first.trackingNos().get(0));
        assertThat(detail(first).at("/request/PICKUP_REQUEST_STATUS_CD").asString()).isEqualTo("PICKUP_FAILED");
        untouched(o, c);

        Pickup p = new Pickup(first.requestId(), nos(admin(WAREHOUSE, "POST", "/pickups", bookBody(first.requestId(), 1), 201)));
        assertThat(p.trackingNos()).doesNotContainAnyElementsOf(first.trackingNos());
        String no = p.trackingNos().get(0);
        event(no, "ARRIVE", day(86, 10, 0));
        clock.set(day(86, 11, 0));
        track(p, no);
        assertThat(count(p, no, 1)).isEqualTo("PICKUP_COMPLETED");
        assertThat(jdbc.queryForObject("SELECT PICKED_UP_AT FROM DLV_PICKUP_WAYBILL WHERE TRACKING_NO = ?", java.sql.Timestamp.class, no)).as("모르는 집화 시각은 비워 둔다").isNull();
        confirmReturn(p, o, c, 1, 0);
        settled(m, o, c, p, 1, 36_000);
        feeIs(c, RETURN_FEE, null);
        statusIs(m, o, "ALL_RETURNED", "RETURNED");
    }

    @Test
    @Order(10)
    @DisplayName("한 상자로 보내기로 한 두 반품 가운데 하나를 철회: 남은 하나가 반품 배송비를 한 번 내고 36,000원 환불. 철회한 쪽에는 배송비가 남지 않는다 (승인 조건: 부분 철회 뒤 재계산)")
    void withdrawOneOfTwoInOneBox() {
        Member m = join();
        Placed o = bought(m, 87, 3);
        Claim a = apply(m, o, day(90, 10, 0), 1);
        clock.set(day(90, 11, 0));
        String itemNo = m.order(o).get("items").get(0).get("orderItemNo").asString();
        m.call("POST", "/api/members/orders/" + o.no() + "/returns", Map.of("items", List.of(Map.of("orderItemNo", itemNo, "qty", 1, "reasonCd", "SIMPLE_CHANGE_OF_MIND"))), 201);
        Claim b = new Claim(jdbc.queryForObject("SELECT CLAIM_NO FROM CLM_CLAIM WHERE ORDER_ID = ? AND CLAIM_NO <> ?", String.class, o.id(), a.no()), day(90, 11, 0), 1);
        assertThat(jdbc.update("UPDATE CLM_CLAIM x JOIN CLM_CLAIM y ON y.CLAIM_NO = ? SET x.REQUEST_GROUP_NO = y.REQUEST_GROUP_NO WHERE x.CLAIM_NO = ?", a.no(), b.no())).isEqualTo(1);
        List<Long> requests = List.of(create(a), create(b));
        List<Map<String, Object>> lines = new ArrayList<>();
        for (long id : requests) lines.add(Map.of("pickupRequestItemId", detail(new Pickup(id, List.of())).get("items").get(0).get("PICKUP_REQUEST_ITEM_ID").asLong(), "qty", 1));
        List<String> nos = nos(admin(WAREHOUSE, "POST", "/pickups", Map.of("pickupRequestIds", requests, "boxes", List.of(Map.of("boxSizeCd", "LARGE", "lines", lines))), 201));

        m.call("POST", "/api/members/orders/" + o.no() + "/returns/" + a.no() + "/withdraw", null, 200);
        assertThat(claimStatus(a)).isEqualTo("WITHDRAWN");
        Pickup q = new Pickup(requests.get(1), nos);
        event(nos.get(0), "PICKUP", day(91, 14, 0));
        event(nos.get(0), "ARRIVE", day(92, 10, 0));
        clock.set(day(92, 11, 0));
        track(q, nos.get(0));
        JsonNode box = box(q, nos.get(0));
        // 철회한 상품은 상자에 들어 있지 않았다
        admin(WAREHOUSE, "POST", "/pickup-waybills/" + box.get("PICKUP_WAYBILL_ID").asLong() + "/count", Map.of("methodCd", "BARCODE_SCAN", "lines",
                List.of(Map.of("pickupRequestItemId", lines.get(0).get("pickupRequestItemId"), "countedQty", 0, "damagedQty", 0), Map.of("pickupRequestItemId", lines.get(1).get("pickupRequestItemId"), "countedQty", 1, "damagedQty", 0)),
                "rowVersion", box.get("ROW_VER").asLong()), 200);
        moneyIs(o, o.amount(), 0);
        assertThat(confirmReturn(q, o, b, 1, 0).get("waivedDeliveryFeeDeductedAmt").asLong()).as("남은 78,000원은 기준 위").isZero();
        settled(m, o, b, q, 1, 36_000);
        feeIs(b, RETURN_FEE, null);
        feeIs(a, 0, null);
        finish(m, o);
    }

    @Test
    @Order(11)
    @DisplayName("상자는 왔는데 2벌 중 1벌이 없고 택배사가 처음에 거절함: 거절만으로는 환불하지 않고 신청도 끝나지 않는다. 이의를 내 인정받은 뒤 온 1벌을 확인하면 36,000원씩 두 건이 한 번씩만 환불된다")
    void missingRefusedThenAccepted() {
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE PASSWORD_CHANGED_AT IS NOT NULL", day(96, 9, 0));   // 앞의 흐름들로 석 달이 지나 관리자 비밀번호의 90일이 끝난다. 이 시험이 볼 것이 아니다
        Member m = join();
        Placed o = bought(m, 97, 3);
        Claim c = apply(m, o, day(100, 10, 0), 2);
        Pickup p = pickup(c, 2);
        arrive(p, 101);
        String no = p.trackingNos().get(0);
        count(p, no, 1);
        JsonNode b = box(p, no);
        long boxId = b.get("PICKUP_WAYBILL_ID").asLong(), item = b.get("lines").get(0).get("PICKUP_REQUEST_ITEM_ID").asLong();
        long lineVer = count("SELECT ROW_VER FROM DLV_PICKUP_WAYBILL_ITEM WHERE PICKUP_WAYBILL_ID = ? AND PICKUP_REQUEST_ITEM_ID = ?", boxId, item);
        admin(WAREHOUSE, "POST", "/pickup-waybills/" + boxId + "/items/" + item + "/difference",
                Map.of("courierLostQty", 1, "notPackedQty", 0, "otherBoxQty", 0, "rowVersion", lineVer), 200);

        clock.set(day(102, 13, 0));
        String at = day(102, 12, 0).toString(), url = "/accidents/pickup";
        JsonNode a = admin(WAREHOUSE, "POST", url, Map.of("waybillId", boxId, "type", "PARTIAL_LOSS", "detection", "RETURN_INSPECTION", "detectedAt", at, "pastChecked", false), 201);
        url += "/" + a.get("accidentId").asLong();
        a = admin(WAREHOUSE, "POST", url + "/items", Map.of("requestItemIds", List.of(item), "rowVersion", a.get("rowVersion").asLong()), 200);
        a = admin(WAREHOUSE, "POST", url + "/notification", Map.of("at", at, "rowVersion", a.get("rowVersion").asLong()), 200);
        a = admin(WAREHOUSE, "POST", url + "/acceptance", Map.of("caseNo", "CJ-FLOW-2", "at", at, "rowVersion", a.get("rowVersion").asLong()), 200);
        a = admin(WAREHOUSE, "POST", url + "/claim", Map.of("amount", 39_000, "at", at, "rowVersion", a.get("rowVersion").asLong()), 200);
        a = admin(WAREHOUSE, "POST", url + "/decision", Map.of("decisionCd", "REJECTED", "approvedAmt", 0, "rejectionReason", "포장 상태가 온전함", "at", at, "rowVersion", a.get("rowVersion").asLong()), 200);
        moneyIs(o, o.amount(), 0);
        assertThat(claimStatus(c)).as("거절됐다고 신청이 말없이 끝나지 않는다").isEqualTo("APPROVED");
        stockIs(0, 0);

        clock.set(day(103, 13, 0));
        String later = day(103, 12, 0).toString();
        a = admin(WAREHOUSE, "POST", url + "/objection", Map.of("ground", "창고 도착 때 무게가 1벌만큼 모자람", "at", later, "rowVersion", a.get("rowVersion").asLong()), 200);
        moneyIs(o, o.amount(), 0);
        admin(WAREHOUSE, "POST", url + "/decision", Map.of("decisionCd", "APPROVED_FULL", "approvedAmt", 39_000, "at", later, "rowVersion", a.get("rowVersion").asLong()), 200);
        moneyIs(o, o.amount(), 0);   // 온 1벌의 확인을 기다린다
        confirmReturn(p, o, c, 1, 0);
        lossSettled(m, o, c, p, 1, 1, List.of(36_000L, 36_000L));
        feeIs(c, RETURN_FEE, null);
        finish(m, o);
    }

    /** 고객이 낸 반품 배송비와 받지 않은 까닭 (CL-217 A) */
    private void feeIs(Claim c, long amt, String waiver) {
        Map<String, Object> r = jdbc.queryForMap("SELECT CUSTOMER_SHIPPING_FEE_AMT, SHIPPING_FEE_WAIVER_REASON_CD FROM CLM_CLAIM WHERE CLAIM_NO = ?", c.no());
        assertThat(((Number) r.get("CUSTOMER_SHIPPING_FEE_AMT")).longValue()).as("반품 배송비").isEqualTo(amt);
        assertThat(r.get("SHIPPING_FEE_WAIVER_REASON_CD")).as("받지 않은 까닭").isEqualTo(waiver);
    }

    /** 온 것과 분실된 것의 환불이 끝남: 반품 수량은 둘의 합, 재고 원장은 온 것만, 환불은 값마다 한 건 */
    private void lossSettled(Member m, Placed o, Claim c, Pickup p, int came, int lost, List<Long> refunds) {
        stockIs(0, 0);
        assertThat(detail(p).get("items").get(0).get("ARRIVED_QTY").asInt()).as("센 수량").isEqualTo(came);
        assertThat(returnedQty(o)).as("반품 수량").isEqualTo(came + lost);
        assertThat(count("SELECT COALESCE(SUM(NORMAL_DELTA_QTY + DEFECTIVE_DELTA_QTY), 0) FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL LIKE ?", "WITHDRAW_RETURN:" + o.itemId() + ":%")).as("재고에 들어온 수량").isEqualTo(came);
        assertThat(jdbc.queryForList("SELECT PAYMENT_REFUND_AMT FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? ORDER BY REFUND_REQUEST_ID", Long.class, o.id())).isEqualTo(refunds);
        moneyIs(o, o.amount(), refunds.stream().mapToLong(Long::longValue).sum());
        assertThat(claimStatus(c)).isEqualTo("COMPLETED");
        assertThat(m.order(o).get("refunds")).hasSize(refunds.size());
    }

    @Test
    @Order(12)
    @DisplayName("매일 검증과 재고 대사: 열한 흐름을 마친 DB에 위반 0건, 남은 재고는 정상 7·불량 1이고 원장 합계와 같다")
    void dailyChecks() {
        assertThat(expectedNormal).isEqualTo(7);
        assertThat(expectedDefective).isEqualTo(1);
        stockIs(0, 0);
        // 아홉째 흐름은 가져갔다는 소식 없이 도착한 박스다. 잘못이 아니라 보여 주기만 하는 규칙(DC-269 A)이 그 한 박스를 보인다. 그 밖에는 하나도 없어야 한다
        assertThat(violations(day(115, 0, 0).toLocalDate())).singleElement(org.assertj.core.api.InstanceOfAssertFactories.STRING).contains("PICKUP_TIME_UNKNOWN", "\"violations\":1}");
        // 23번 X-5의 날짜: 회수에 남은 이름과 주소는 주문과 같은 날에 파기된다. 끝나지 않은 주문이면 둘 다 비어 있다 (탈퇴 회원의 정보를 옮기는 일은 아직 없음)
        String pickups = "SELECT COUNT(*) FROM DLV_PICKUP_REQUEST q JOIN ORD_ORDER_DETAIL d ON d.ORDER_ID = q.ORDER_ID LEFT JOIN DLV_PICKUP p ON p.PICKUP_ID = q.CURRENT_PICKUP_ID"
                + " JOIN ORD_ORDER o ON o.ORDER_ID = q.ORDER_ID AND o.ORDERED_AT >= '2026-12-07 13:00:00' AND q.CREATED_AT >= '2026-12-07 13:00:00'";   // 미리 넣어 둔 시험 자료의 회수는 뺀다
        assertThat(jdbc.queryForObject(pickups + " WHERE NOT (q.PII_RETENTION_BASE_DT <=> d.PII_RETENTION_BASE_DT AND q.PII_RETENTION_END_DT <=> d.PII_RETENTION_END_DT)"
                + " OR (p.PICKUP_ID IS NOT NULL AND NOT (p.PII_RETENTION_BASE_DT <=> d.PII_RETENTION_BASE_DT AND p.PII_RETENTION_END_DT <=> d.PII_RETENTION_END_DT))", Integer.class)).isZero();
        assertThat(jdbc.queryForObject(pickups + " WHERE p.PII_RETENTION_END_DT IS NOT NULL", Integer.class)).as("끝난 주문의 회수").isPositive();
    }
}
