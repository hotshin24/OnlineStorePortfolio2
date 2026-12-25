package com.shop.scenario;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.promotion.PromotionPolicy;
import com.shop.promotion.service.DiscountPolicyService;
import com.shop.promotion.service.DiscountPolicyService.PolicyInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2차 쿠폰의 전체 흐름 (4번): 코드로 받기 → 주문에 쓰기 → 결제 → 배송 → 취소, 결품, 반품. 실제 서버에 HTTP로 부른다.
 * 금액은 결정(PM-3 A, PM-13 A, OC-97 A, OC-373 B, 결품과 반품의 수량 나눔)으로 손으로 셈한 값이고 서버의 답에서 옮긴 것이 아니다.
 * 받을 수 있는 회원과 한도는 CouponPolicyTest(20번), 여러 할인을 함께 나누는 규칙은 OrderDiscountFlowTest(16번), 겹치는 처리는 23번이 본다.
 * 할인 정책을 등록하는 관리자 API가 아직 없어 쿠폰은 서비스를 바로 부르고, 즉시 할인은 행을 넣는다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, Phase2Shop.Clocks.class, CouponApprovalLimits.class})
@TestPropertySource(properties = "shop.admin.cookie-secure=false")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DirtiesContext
class CouponScenarioTest extends PickupShop {

    static final String TEN = "FLOWTEN", BIG = "FLOWBIG", ITEM = "FLOWITEM", FREE = "FLOWFREE", DEEP = "FLOWDEEP";
    @Autowired DiscountPolicyService policies;

    @Test
    @Order(1)
    @DisplayName("10% 쿠폰(최대 10,000원)으로 3벌 107,000원 결제. 1벌 반품은 낸 값의 1/3(35,666원)만, 나머지 2벌 반품은 면제 배송비를 뺀 68,334원, 쿠폰은 모두 반품한 뒤에만 돌아온다")
    void rateCouponAndReturns() {
        clock.set(day(7, 10, 0));
        policy(TEN, "RATE", null, new BigDecimal(10), 10_000L);
        policy(BIG, "FIXED_AMOUNT", 30_000L, null, null);
        Member m = join();
        clock.set(day(7, 13, 0));
        long coupon = receive(m, TEN);
        Placed o = orderWith(m, 3, coupon);
        assertThat(o.amount()).as("117,000 - 10,000, 무료배송").isEqualTo(107_000);
        couponIs(coupon, "RESERVED", o);
        pay(m, o);
        couponIs(coupon, "USED", o);
        sendNotices();
        clock.set(day(8, 10, 0));
        long waybill = ship(request(o), 3);
        expectedNormal -= 3;
        clock.set(day(9, 18, 0));
        deliver(waybill, day(9, 14, 0));
        moneyIs(o, 107_000, 0);

        giveBack(o, 1, day(10, 11, 0));
        moneyIs(o, 107_000, 35_666);
        couponIs(coupon, "USED", o);
        giveBack(o, 2, day(10, 15, 0));
        moneyIs(o, 107_000, 104_000);
        couponIs(coupon, "AVAILABLE", null);
        statusIs(m, o, "ALL_RETURNED", "RETURNED");
    }

    @Test
    @Order(2)
    @DisplayName("30,000원 쿠폰으로 무료배송 기준 아래가 되면 배송비를 받는다(51,000원). 출고 전 취소하면 모두 환불하고 쿠폰이 돌아와 다시 쓰고, 1벌 결품이면 24,000원만 환불하고 쿠폰은 쓴 그대로다")
    void fixedCouponCancelReuseShortage() {
        clock.set(day(12, 13, 0));
        Member m = join();
        long coupon = receive(m, BIG);
        Placed first = orderWith(m, 2, coupon);
        assertThat(first.amount()).as("78,000 - 30,000 + 배송비 3,000").isEqualTo(51_000);
        pay(m, first);
        couponIs(coupon, "USED", first);
        assertThat(m.call("POST", "/api/members/orders/" + first.no() + "/cancel", null, 200).get("orderStatusCd").asString()).isEqualTo("ALL_CANCELED");
        moneyIs(first, 51_000, 51_000);
        couponIs(coupon, "AVAILABLE", null);
        stockIs(0, 0);

        Placed o = orderWith(m, 2, coupon);
        assertThat(o.amount()).isEqualTo(51_000);
        pay(m, o);
        sendNotices();
        clock.set(day(13, 10, 0));
        Request r = request(o);
        assertThat(admin(WAREHOUSE, "POST", "/shipment-requests/" + r.id() + "/release", null, 200).get("done").asBoolean()).isTrue();
        assertThat(admin(WAREHOUSE, "POST", "/shipment-request-items/" + r.itemId() + "/pick-shortage", Map.of("qty", 1, "noticeNo", "COUPONFLOW01"), 200).get("done").asBoolean()).isTrue();
        expectedNormal -= 1;
        stockIs(0, 1);
        moneyIs(o, 51_000, 24_000);
        couponIs(coupon, "USED", o);
        long waybill = pack(r, 1);
        expectedNormal -= 1;
        clock.set(day(14, 18, 0));
        deliver(waybill, day(14, 14, 0));
        statusIs(m, o, null, "DELIVERED");
        moneyIs(o, 51_000, 24_000);
        stockIs(0, 0);
    }

    @Test
    @Order(3)
    @DisplayName("결제하지 않고 30분이 지나면 주문이 만료되고 쿠폰이 돌아온다. 그 사이 같은 쿠폰으로 다른 주문은 못 한다")
    void unpaidOrderGivesCouponBack() {
        clock.set(day(15, 13, 0));
        Member m = join();
        long coupon = receive(m, BIG);
        Placed o = orderWith(m, 2, coupon);
        couponIs(coupon, "RESERVED", o);
        stockIs(2, 0);
        assertThat(quote(m, 2, coupon).get("unusedCoupons")).as("이미 다른 주문이 잡은 쿠폰").hasSize(1);
        clock.set(day(15, 13, 31));
        ok(paymentBatch.expireOverdueOrders());
        statusIs(m, o, "PAYMENT_EXPIRED", "PAYMENT_EXPIRED");
        couponIs(coupon, "AVAILABLE", null);
        stockIs(0, 0);
    }

    @Test
    @Order(4)
    @DisplayName("5,000원 상품 쿠폰과 배송비 쿠폰을 함께 써 1벌 34,000원. 출고 전 취소하면 둘 다 돌아오고, 다시 써서 받은 뒤 반품하면 34,000원 환불, 상품 쿠폰만 돌아온다. 2벌이면 이미 무료배송이라 배송비 쿠폰은 쓰이지 않는다")
    void productAndDeliveryCoupons() {
        clock.set(day(17, 10, 0));
        policy("PRODUCT_COUPON", ITEM, "FIXED_AMOUNT", 5_000L, null, null, 0);
        policy("DELIVERY_FEE_COUPON", FREE, "FREE_SHIPPING", null, null, null, 0);
        Member m = join();
        clock.set(day(17, 13, 0));
        long item = receive(m, ITEM), fee = receive(m, FREE);

        JsonNode two = m.call("POST", "/api/members/orders/quote", body(2, item, null, fee), 200);
        assertThat(two.get("paymentAmt").asLong()).as("78,000 - 5,000, 기준을 넘어 무료배송").isEqualTo(73_000);
        assertThat(two.get("unusedCoupons").get(String.valueOf(fee)).asString()).isEqualTo("ALREADY_FREE");

        Placed first = place(m, body(1, item, null, fee));
        assertThat(first.amount()).as("39,000 - 5,000, 배송비 3,000은 쿠폰").isEqualTo(34_000);
        couponIs(item, "RESERVED", first);
        couponIs(fee, "RESERVED", first);
        pay(m, first);
        assertThat(m.call("POST", "/api/members/orders/" + first.no() + "/cancel", null, 200).get("orderStatusCd").asString()).isEqualTo("ALL_CANCELED");
        moneyIs(first, 34_000, 34_000);
        couponIs(item, "AVAILABLE", null);
        couponIs(fee, "AVAILABLE", null);

        Placed o = place(m, body(1, item, null, fee));
        pay(m, o);
        couponIs(item, "USED", o);
        couponIs(fee, "USED", o);
        sendNotices();
        clock.set(day(18, 10, 0));
        long waybill = ship(request(o), 1);
        expectedNormal -= 1;
        clock.set(day(19, 18, 0));
        deliver(waybill, day(19, 14, 0));
        giveBack(o, 1, day(20, 11, 0));
        moneyIs(o, 34_000, 34_000);
        couponIs(item, "AVAILABLE", null);
        couponIs(fee, "USED", o);
        statusIs(m, o, "ALL_RETURNED", "RETURNED");
    }

    @Test
    @Order(5)
    @DisplayName("골드 1%와 15% 즉시 할인이 겹친 3벌 98,280원. 1벌씩 반품하면 32,760원, 기준 아래가 되는 둘째는 면제 배송비를 뺀 29,760원, 마지막은 32,760원")
    void gradeAndInstantDiscount() {
        clock.set(day(21, 10, 0));
        instantDiscount("15.0", day(21, 9, 0), day(22, 0, 0));
        Member m = join();
        String no = jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER ORDER BY MEMBER_ID DESC LIMIT 1", String.class);
        JsonNode g = admin(ROOT, "GET", "/members/" + no + "/grade", null, 200);
        admin(ROOT, "PUT", "/members/" + no + "/manual-grade", Map.of("gradeCd", "GOLD", "endDt", "2027-03-31", "reason", "흐름 시험", "seen", Map.of("gradeAppliedAt", g.get("gradeAppliedAt").asString())), 200);
        clock.set(day(21, 13, 0));
        Placed o = place(m, body(3, null, null, null));
        assertThat(o.amount()).as("117,000 - 등급 1,170 - 즉시 할인 17,550, 무료배송").isEqualTo(98_280);
        pay(m, o);
        sendNotices();
        clock.set(day(22, 10, 0));
        long waybill = ship(request(o), 3);
        expectedNormal -= 3;
        clock.set(day(23, 18, 0));
        deliver(waybill, day(23, 14, 0));
        giveBack(o, 1, day(24, 11, 0));
        moneyIs(o, 98_280, 32_760);
        giveBack(o, 1, day(24, 15, 0));
        moneyIs(o, 98_280, 62_520);
        giveBack(o, 1, day(25, 11, 0));
        moneyIs(o, 98_280, 95_280);
        statusIs(m, o, "ALL_RETURNED", "RETURNED");
    }

    @Test
    @Order(6)
    @DisplayName("쿠폰을 쓴 3벌 주문의 1벌을 택배로 회수: 회수가 끝나도 돈과 쿠폰은 그대로, 반품 확인 뒤 낸 값의 1/3(35,666원)에서 반품 배송비를 뺀 32,666원만 환불하고 쿠폰은 쓴 그대로다")
    void couponOrderPickup() {
        clock.set(day(26, 13, 0));
        Member m = join();
        long coupon = receive(m, TEN);
        Placed o = orderWith(m, 3, coupon);
        assertThat(o.amount()).isEqualTo(107_000);
        pay(m, o);
        sendNotices();
        clock.set(day(27, 10, 0));
        long waybill = ship(request(o), 3);
        expectedNormal -= 3;
        clock.set(day(28, 18, 0));
        deliver(waybill, day(28, 14, 0));
        Claim c = apply(m, o, day(29, 10, 0), 1);
        Pickup p = pickup(c, 1);
        arrive(p, 30);
        assertThat(count(p, p.trackingNos().get(0), 1)).isEqualTo("PICKUP_COMPLETED");
        untouched(o, c);
        couponIs(coupon, "USED", o);
        assertThat(confirmReturn(p, o, c, 1, 0).get("waivedDeliveryFeeDeductedAmt").asLong()).as("남은 71,334원은 기준 위").isZero();
        settled(m, o, c, p, 1, 32_666);   // 35,666원에서 택배 회수의 반품 배송비 3,000원을 뺌 (CL-217 A)
        couponIs(coupon, "USED", o);
        finish(m, o);
    }

    @Test
    @Order(7)
    @DisplayName("74,000원 쿠폰으로 2벌을 7,000원에 산 주문: 1벌씩 나눠 확인하면 첫 환불(2,000원)이 반품 배송비보다 적어 0원이고, 모자란 1,000원은 다음 환불에서 빼 1,000원만 환불한다")
    void feeCarriedToNextRefund() {
        clock.set(day(34, 10, 0));
        policy(DEEP, "FIXED_AMOUNT", 74_000L, null, null);
        Member m = join();
        clock.set(day(34, 13, 0));
        long coupon = receive(m, DEEP);
        Placed o = orderWith(m, 2, coupon);
        assertThat(o.amount()).as("78,000 - 74,000 + 배송비 3,000").isEqualTo(7_000);
        pay(m, o);
        sendNotices();
        clock.set(day(35, 10, 0));
        long waybill = ship(request(o), 2);
        expectedNormal -= 2;
        clock.set(day(36, 18, 0));
        deliver(waybill, day(36, 14, 0));
        Claim c = apply(m, o, day(37, 10, 0), 2);
        Pickup p = pickup(c, 2);
        arrive(p, 38);
        assertThat(count(p, p.trackingNos().get(0), 2)).isEqualTo("PICKUP_COMPLETED");
        untouched(o, c);

        assertThat(confirmOne(o, c, day(39, 0, 0).toLocalDate().toString())).as("2,000 - 배송비 3,000").isZero();
        moneyIs(o, 7_000, 0);
        assertThat(count("SELECT CUSTOMER_SHIPPING_FEE_AMT FROM CLM_CLAIM WHERE CLAIM_NO = ?", c.no())).as("먼저 낸 배송비").isEqualTo(2_000);
        couponIs(coupon, "USED", o);
        assertThat(confirmOne(o, c, day(39, 0, 0).toLocalDate().toString())).as("2,000 - 남은 배송비 1,000").isEqualTo(1_000);
        moneyIs(o, 7_000, 1_000);
        assertThat(count("SELECT CUSTOMER_SHIPPING_FEE_AMT FROM CLM_CLAIM WHERE CLAIM_NO = ?", c.no())).isEqualTo(3_000);
        assertThat(claimStatus(c)).isEqualTo("COMPLETED");
        couponIs(coupon, "AVAILABLE", null);
        statusIs(m, o, "ALL_RETURNED", "RETURNED");
    }

    /** 회수로 온 상품을 한 벌만 확인한다. 화면처럼 예정액을 먼저 본다. @return 저장이 알려 준 환불 금액 */
    private long confirmOne(Placed o, Claim c, String arrivedDt) {
        String url = "/order-items/" + o.itemId() + "/withdrawal-returns";
        Map<String, Object> body = new HashMap<>(Map.of("qty", 1, "normalQty", 1, "defectiveQty", 0, "receiptChannelCd", "PHONE", "receivedAt", c.at().toString(), "arrivedDt", arrivedDt, "memo", "한 벌씩 확인", "sentByCustomer", false,
                "rowVersion", count("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", o.itemId())));
        long expected = admin(WAREHOUSE, "POST", url + "/preview", body, 200).get("refundAmt").asLong();
        body.put("expectedRefundAmt", expected);
        body.put("confirmedReasonCd", "SIMPLE_CHANGE_OF_MIND");   // 검수한 사람이 고른 사유 (IM-1425 A)
        JsonNode r = admin(WAREHOUSE, "POST", url, body, 200);
        expectedNormal += 1;
        stockIs(0, 0);
        long got = r.path("refundAmt").asLong(0);
        assertThat(got).as("미리 본 금액").isEqualTo(expected);
        return got;
    }

    @Test
    @Order(8)
    @DisplayName("매일 검증과 재고 대사 위반 0건. 발급 누계 = 쿠폰 수 = 실적의 발급 수, 상품에 나눈 쿠폰 할인의 합 = 주문의 쿠폰 할인")
    void dailyChecks() {
        assertThat(violations(day(47, 0, 0).toLocalDate())).isEmpty();
        for (String code : List.of(TEN, BIG, ITEM, FREE, DEEP)) {
            Map<String, Object> r = jdbc.queryForMap("SELECT DISCOUNT_POLICY_ID, ISSUED_QTY FROM PRM_DISCOUNT_POLICY_RULE WHERE PUBLIC_COUPON_CD = ?", code);
            long issued = ((Number) r.get("ISSUED_QTY")).longValue();
            assertThat(issued).isEqualTo(code.equals(TEN) || code.equals(BIG) ? 2 : 1);
            assertThat(count("SELECT COUNT(*) FROM PRM_MEMBER_COUPON WHERE DISCOUNT_POLICY_ID = ?", r.get("DISCOUNT_POLICY_ID"))).isEqualTo(issued);
            assertThat(count("SELECT COALESCE(SUM(METRIC_DELTA_VAL), 0) FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE STAT_METRIC_CD = 'ISSUED_COUPON_CNT' AND DISCOUNT_POLICY_ID = ?", r.get("DISCOUNT_POLICY_ID"))).isEqualTo(issued);
        }
        assertThat(count("SELECT COUNT(*) FROM ORD_ORDER o WHERE o.COUPON_DISCOUNT_AMT <> (SELECT COALESCE(SUM(d.ITEM_PRODUCT_COUPON_DISCOUNT_AMT + d.ITEM_CART_COUPON_DISCOUNT_AMT), 0)"
                + " FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = o.ORDER_ID) AND o.ORDERED_AT >= '2026-12-07 13:00:00'")).isZero();
    }

    // ================================================================

    void policy(String code, String method, Long amt, BigDecimal rate, Long max) {
        policy("CART_COUPON", code, method, amt, rate, max, 50_000);
    }

    void policy(String type, String code, String method, Long amt, BigDecimal rate, Long max, long min) {
        LocalDateTime start = LocalDateTime.now(clock).plusHours(1);
        DiscountPolicyService.Detail made = ActorContext.callAs(Actor.admin(1), () -> policies.create(1, new PolicyInput(type, "흐름 시험 " + code, "Flow coupon", null, method, amt, rate, max, min, start, day(40, 0, 0), true, true,
                null, false, false, false, "DAYS_AFTER_ISSUE", null, 60, "CODE_ENTRY", code, 10, 1, "ALL", null, List.of(), "흐름 시험"), null));
        // 돈으로 미리 셀 수 없는 혜택(배송비)은 결재를 거친다. 만든 사람이 아닌 관리자 7이 승인한다
        if ("PENDING".equals(made.policy().approvalStatusCd))
            ActorContext.callAs(Actor.admin(7), () -> policies.approve(7, made.policy().discountPolicyNo, made.policy().rowVer, "흐름 시험 승인", null));
        assertThat("DELIVERY_FEE_COUPON".equals(type)).as("결재가 필요한 정책").isEqualTo("PENDING".equals(made.policy().approvalStatusCd));
    }

    /** 즉시 할인을 등록하는 서비스가 아직 없어(쿠폰만 됨) 시험 자료의 즉시 할인 행을 본떠 넣는다. 이 상품에만 건다 */
    void instantDiscount(String rate, LocalDateTime from, LocalDateTime to) {
        long style = count("SELECT c.STYLE_ID FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID WHERE k.SKU_ID = ?", skuId), id = count("SELECT MAX(DISCOUNT_POLICY_ID) + 1 FROM PRM_DISCOUNT_POLICY"), src = 104;
        assertThat(jdbc.queryForObject("SELECT DISCOUNT_POLICY_TYPE_CD FROM PRM_DISCOUNT_POLICY WHERE DISCOUNT_POLICY_ID = ?", String.class, src)).isEqualTo("INSTANT_DISCOUNT");
        Map<String, Object> p = new HashMap<>(Map.of("DISCOUNT_POLICY_ID", id, "DISCOUNT_POLICY_NO", "PRM26990001", "BENEFIT_METHOD_CD", "RATE", "DISCOUNT_RT", new BigDecimal(rate), "MIN_PURCHASE_AMT", 0, "GRADE_DISCOUNT_STACKABLE_YN", "Y", "POLICY_START_AT", from, "POLICY_END_AT", to));
        p.put("DISCOUNT_AMT", null);
        p.put("MAX_DISCOUNT_AMT", null);
        Map<String, Object> rule = new HashMap<>(Map.of("DISCOUNT_POLICY_ID", id));
        for (String c : List.of("BUDGET_AMT", "BUDGET_EXHAUSTION_BASE_AMT", "BUDGET_EXHAUSTED_AT", "BUDGET_STATUS_CHANGED_AT", "BUDGET_ARCHIVED_LEDGER_ID", "BUDGET_ARCHIVED_AT")) rule.put(c, null);
        for (String c : List.of("BUDGET_RESERVED_AMT", "BUDGET_USED_AMT", "BUDGET_ARCHIVED_USED_AMT")) rule.put(c, 0);
        copyRow("PRM_DISCOUNT_POLICY", "DISCOUNT_POLICY_ID", src, p);
        copyRow("PRM_DISCOUNT_POLICY_RULE", "DISCOUNT_POLICY_ID", src, rule);
        copyRow("PRM_DISCOUNT_POLICY_TARGET", "DISCOUNT_POLICY_TARGET_ID", 1, Map.of("DISCOUNT_POLICY_TARGET_ID", count("SELECT MAX(DISCOUNT_POLICY_TARGET_ID) + 1 FROM PRM_DISCOUNT_POLICY_TARGET"), "DISCOUNT_POLICY_ID", id, "STYLE_ID", style, "TARGET_APPLY_START_AT", from));
    }

    void copyRow(String table, String pk, long from, Map<String, Object> over) {
        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND GENERATION_EXPRESSION = '' ORDER BY ORDINAL_POSITION", String.class, table);
        List<Object> args = new java.util.ArrayList<>();
        List<String> vals = new java.util.ArrayList<>();
        for (String c : cols) {
            vals.add(over.containsKey(c) ? "?" : c);
            if (over.containsKey(c)) args.add(over.get(c));
        }
        args.add(from);
        assertThat(jdbc.update("INSERT INTO " + table + " (" + String.join(", ", cols) + ") SELECT " + String.join(", ", vals) + " FROM " + table + " WHERE " + pk + " = ?", args.toArray())).isEqualTo(1);
    }

    long receive(Member m, String code) {
        JsonNode r = m.call("POST", "/api/members/me/coupons/code", Map.of("code", code.toLowerCase()), 201);
        assertThat(r.get("issued").asBoolean()).isTrue();
        long id = r.get("coupon").get("memberCouponId").asLong();
        couponIs(id, "AVAILABLE", null);
        return id;
    }

    Map<String, Object> cart(int qty, long coupon) {
        return new HashMap<>(Map.of("orderEntryPath", "CART", "items", List.of(Map.of("skuId", skuId, "qty", qty)), "cartMemberCouponId", coupon));
    }

    JsonNode quote(Member m, int qty, long coupon) { return m.call("POST", "/api/members/orders/quote", cart(qty, coupon), 200); }

    /** 쿠폰을 고른 주문서의 금액을 그대로 보내 주문 */
    Placed orderWith(Member m, int qty, long coupon) { return place(m, cart(qty, coupon)); }

    /** 상품, 장바구니, 배송비 쿠폰을 고른 주문서 */
    Map<String, Object> body(int qty, Long item, Long cart, Long fee) {
        Map<String, Object> line = new HashMap<>(Map.of("skuId", skuId, "qty", qty)), b = new HashMap<>(Map.of("orderEntryPath", "CART"));
        if (item != null) line.put("memberCouponId", item);
        if (cart != null) b.put("cartMemberCouponId", cart);
        if (fee != null) b.put("deliveryFeeMemberCouponId", fee);
        b.put("items", List.of(line));
        return b;
    }

    Placed place(Member m, Map<String, Object> b) {
        JsonNode q = m.call("POST", "/api/members/orders/quote", b, 200);
        assertThat(q.get("unusedCoupons")).isEmpty();
        b.put("expectedPaymentAmt", q.get("paymentAmt").asLong());
        b.put("appliedTermsVer", q.get("appliedTermsVer").asString());
        b.put("address", Map.of("recipientNm", "김수령", "recipientPhone", "010-1234-5678", "postalCode", "06236", "roadAddr", "서울특별시 강남구 테헤란로 123", "detailAddress", "103동 " + ++addressNo + "호", "deliveryPlaceCd", "DOOR", "legalDongCd", "1168010100"));
        String no = m.call("POST", "/api/members/orders", b, 201).get("orderNo").asString();
        Map<String, Object> r = jdbc.queryForMap("SELECT o.ORDER_ID, i.ORDER_ITEM_ID FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID WHERE o.ORDER_NO = ?", no);
        return new Placed(((Number) r.get("ORDER_ID")).longValue(), no, ((Number) r.get("ORDER_ITEM_ID")).longValue(), q.get("paymentAmt").asLong());
    }

    /** 쿠폰의 상태, 걸린 주문, 마지막 이력이 같은 말을 하는지 */
    void couponIs(long id, String status, Placed o) {
        Map<String, Object> c = jdbc.queryForMap("SELECT COUPON_STATUS_CD, COALESCE(RESERVED_ORDER_ID, USED_ORDER_ID) AS ORDER_ID, ROW_VER FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", id);
        assertThat(c.get("COUPON_STATUS_CD")).isEqualTo(status);
        assertThat(c.get("ORDER_ID")).isEqualTo(o == null ? null : o.id());
        assertThat(jdbc.queryForObject("SELECT AFTER_STATUS_CD FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID = ? AND AFTER_MEMBER_COUPON_ROW_VER = ?", String.class, id, c.get("ROW_VER"))).as("이력의 마지막 상태").isEqualTo(status);
    }

    void giveBack(Placed o, int qty, LocalDateTime at) {
        clock.set(at);
        // 고객이 직접 부친 반품이라 반품 배송비는 빼지 않는다. 화면처럼 환불 예정액을 먼저 보고 그 금액을 확인으로 보낸다 (STB-111)
        String url = "/order-items/" + o.itemId() + "/withdrawal-returns";
        Map<String, Object> body = new java.util.HashMap<>(Map.of("qty", qty, "normalQty", qty, "defectiveQty", 0, "receiptChannelCd", "PHONE",
                "receivedAt", at.minusHours(1).toString(), "arrivedDt", at.toLocalDate().toString(), "memo", "단순 변심", "rowVersion", count("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", o.itemId())));
        body.put("expectedRefundAmt", admin(WAREHOUSE, "POST", url + "/preview", body, 200).get("refundAmt").asLong());
        body.put("confirmedReasonCd", "SIMPLE_CHANGE_OF_MIND");   // 검수한 사람이 고른 사유 (IM-1425 A)
        admin(WAREHOUSE, "POST", url, body, 200);
        expectedNormal += qty;
        stockIs(0, 0);
    }
}

/** 결재 기준값의 행이 아직 없는 DB라(20번) 시험에서만 정한다. 이 시험의 정책은 기준 안이라 결재 없이 열린다 */
@TestConfiguration(proxyBeanMethods = false)
class CouponApprovalLimits {
    @Bean
    @Primary
    PromotionPolicy flowLimits(CodeCache cache) {
        return new PromotionPolicy(cache) {
            @Override public Optional<BigDecimal> approvalDiscountRtLimit() { return Optional.of(new BigDecimal(50)); }
            @Override public Optional<Long> approvalBudgetAmtLimit() { return Optional.of(10_000_000L); }
        };
    }
}
