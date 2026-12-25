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
 * 할인 정책을 등록하는 관리자 API가 아직 없어 등록만 서비스를 바로 부른다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, Phase2Shop.Clocks.class, CouponApprovalLimits.class})
@TestPropertySource(properties = "shop.admin.cookie-secure=false")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DirtiesContext
class CouponScenarioTest extends Phase2Shop {

    static final String TEN = "FLOWTEN", BIG = "FLOWBIG";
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
    @DisplayName("매일 검증과 재고 대사 위반 0건. 발급 누계 = 쿠폰 수 = 실적의 발급 수, 상품에 나눈 쿠폰 할인의 합 = 주문의 쿠폰 할인")
    void dailyChecks() {
        assertThat(violations(day(24, 0, 0).toLocalDate())).isEmpty();
        for (String code : List.of(TEN, BIG)) {
            Map<String, Object> r = jdbc.queryForMap("SELECT DISCOUNT_POLICY_ID, ISSUED_QTY FROM PRM_DISCOUNT_POLICY_RULE WHERE PUBLIC_COUPON_CD = ?", code);
            long issued = ((Number) r.get("ISSUED_QTY")).longValue();
            assertThat(issued).isEqualTo(code.equals(TEN) ? 1 : 2);
            assertThat(count("SELECT COUNT(*) FROM PRM_MEMBER_COUPON WHERE DISCOUNT_POLICY_ID = ?", r.get("DISCOUNT_POLICY_ID"))).isEqualTo(issued);
            assertThat(count("SELECT COALESCE(SUM(METRIC_DELTA_VAL), 0) FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE STAT_METRIC_CD = 'ISSUED_COUPON_CNT' AND DISCOUNT_POLICY_ID = ?", r.get("DISCOUNT_POLICY_ID"))).isEqualTo(issued);
        }
        assertThat(count("SELECT COUNT(*) FROM ORD_ORDER o WHERE o.COUPON_DISCOUNT_AMT <> (SELECT COALESCE(SUM(d.ITEM_PRODUCT_COUPON_DISCOUNT_AMT + d.ITEM_CART_COUPON_DISCOUNT_AMT), 0)"
                + " FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = o.ORDER_ID) AND o.ORDERED_AT >= '2026-12-07 13:00:00'")).isZero();
    }

    // ================================================================

    void policy(String code, String method, Long amt, BigDecimal rate, Long max) {
        ActorContext.callAs(Actor.admin(1), () -> policies.create(1, new PolicyInput("CART_COUPON", "흐름 시험 " + code, "Flow coupon", null, method, amt, rate, max, 50_000, day(7, 11, 0), day(40, 0, 0), true, true,
                null, false, false, false, "DAYS_AFTER_ISSUE", null, 60, "CODE_ENTRY", code, 10, 1, "ALL", null, List.of(), null), null));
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
    Placed orderWith(Member m, int qty, long coupon) {
        JsonNode q = quote(m, qty, coupon);
        assertThat(q.get("unusedCoupons")).isEmpty();
        Map<String, Object> b = cart(qty, coupon);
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
        admin(WAREHOUSE, "POST", "/order-items/" + o.itemId() + "/withdrawal-returns", Map.of("qty", qty, "normalQty", qty, "defectiveQty", 0, "receiptChannelCd", "PHONE",
                "receivedAt", at.minusHours(1).toString(), "arrivedDt", at.toLocalDate().toString(), "memo", "단순 변심", "rowVersion", count("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", o.itemId())), 200);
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
