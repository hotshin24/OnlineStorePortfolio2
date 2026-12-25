package com.shop.order;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.common.security.JwtProperties;
import com.shop.common.security.JwtService;
import com.shop.common.security.TokenAudience;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 회원 주문 생성·조회 (IM-44~IM-52). 테스트 데이터: 회원 1 PLATINUM(할인 2%, 적립 2%, 무료배송), 2 만 16세, 3 SILVER(할인 0, 적립 1%), 4 탈퇴 유예.
 * SKU 1 코트 블랙 M 359,000원(현재고 1 일반 주문 가능 16), 6 파자마 세트 69,000원(가능 11), 7 파자마 상의 39,000원(가능 0, 테스트에서 늘림),
 * 4 니트(예약 판매), 11 코트 크림 XS(단종), 10 코트 블랙 XXL(현재고 행 없음 = 품절). 시각은 2026-12-06 12:00 KST 고정.
 * 주문은 커밋되므로 테스트가 끝나면 이번에 만든 주문·확보 행을 지우고 현재고·판매 상세를 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, OrderCreateTest.FixedClock.class})
class OrderCreateTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String CH = SalesChannel.HEADER;
    static final String KEY = "Idempotency-Key";

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(ZonedDateTime.of(NOW, kst).toInstant(), kst);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderCreateService service;
    @Autowired JwtProperties jwtProps;
    final JsonMapper json = JsonMapper.builder().build();

    long maxOrderId;
    List<Map<String, Object>> savedStock;
    List<Map<String, Object>> savedSale;

    @BeforeEach
    void save() {
        maxOrderId = jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class);
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT FROM INV_STOCK");
        savedSale = jdbc.queryForList("SELECT STYLE_ID, DAILY_LIMIT_QTY FROM PRD_STYLE_SALE_DETAIL");
    }

    @AfterEach
    void restore() {
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrderId);
        for (Map<String, Object> r : savedStock)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?, STOCK_QUANTITY_CHANGED_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"), r.get("SOLD_OUT_AT"),
                    r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("STOCK_ID"));
        for (Map<String, Object> r : savedSale)
            jdbc.update("UPDATE PRD_STYLE_SALE_DETAIL SET DAILY_LIMIT_QTY = ? WHERE STYLE_ID = ?", r.get("DAILY_LIMIT_QTY"), r.get("STYLE_ID"));
    }

    // ---------------------------------------------------------------- 도우미

    /** 검증기는 실제 시계로 만료를 보므로 토큰은 실제 시계로 발급한다 (서비스 시계만 고정) */
    private String token(long memberId) {
        return "Bearer " + new JwtService(jwtProps, Clock.systemUTC()).issue(TokenAudience.MEMBER, memberId).value();
    }

    static OrderCreateRequest.Address address() {
        return new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", "PASSWORD", "#1234", "부재 시 문 앞", "1168010100");
    }

    static OrderCreateRequest req(long expected, long... skuQty) {
        List<OrderCreateRequest.Line> lines = new ArrayList<>();
        for (int i = 0; i < skuQty.length; i += 2) lines.add(new OrderCreateRequest.Line(skuQty[i], (int) skuQty[i + 1]));
        return new OrderCreateRequest("BUY_NOW", "IOS", lines, expected, address(), "TERMS-2026-11");
    }

    private MvcResult order(long memberId, String key, OrderCreateRequest body) throws Exception {
        var b = post("/api/members/orders").header("Authorization", token(memberId)).header(CH, "APP")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        if (key != null) b = b.header(KEY, key);
        return mvc.perform(b).andReturn();
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    private static <T> T read(MvcResult r, String path) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), path);
    }

    private static String code(Throwable e) {
        return e instanceof BusinessException b ? b.code().name() : e.getClass().getSimpleName();
    }

    private Map<String, Object> orderRow(String orderNo) {
        return jdbc.queryForMap("SELECT * FROM ORD_ORDER WHERE ORDER_NO = ?", orderNo);
    }

    private long available(long stockId) {
        return jdbc.queryForObject("SELECT GENERAL_ORDERABLE_QTY FROM INV_STOCK WHERE STOCK_ID = ?", Long.class, stockId);
    }

    // ---------------------------------------------------------------- 생성

    @Test
    @DisplayName("PLATINUM 회원 코트 1벌: 등급 할인 2% 버림, 등급 무료배송, 적립 예정 2%, 행 6개 테이블과 재고 예약")
    void createPlatinum() throws Exception {
        long before = available(1);
        MvcResult r = order(1, newKey(), req(351_820, 1, 1));
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        String no = read(r, "$.orderNo");
        assertThat(no).matches("20261206-[2-9A-HJKMNP-Z]{6}");
        assertThat((Integer) read(r, "$.paymentAmt")).isEqualTo(351_820);
        assertThat((Integer) read(r, "$.gradeDiscountAmt")).isEqualTo(7_180);
        assertThat((String) read(r, "$.deliveryFeeDiscountReasonCd")).isEqualTo("GRADE_BENEFIT");
        assertThat((String) read(r, "$.recipientMobilePhoneMasked")).isEqualTo("010-****-5678");
        assertThat((String) read(r, "$.detailAddress")).isEqualTo("101동 1001호");
        assertThat((Integer) read(r, "$.items[0].expectedPointAmt")).isEqualTo(7_036);
        assertThat((String) read(r, "$.items[0].orderItemNo")).isEqualTo(no + "-01");

        Map<String, Object> o = orderRow(no);
        assertThat(o.get("ORDER_STATUS_CD")).isEqualTo("PAYMENT_PENDING");
        assertThat(o.get("PAYMENT_DUE_AT")).isEqualTo(NOW.plusMinutes(30));
        assertThat(o.get("CREATED_BY_TYPE_CD")).isEqualTo("MEMBER");
        assertThat(o.get("CREATED_BY")).isEqualTo("1");
        assertThat(((Number) o.get("PG_TAXABLE_AMT")).longValue()).isEqualTo(351_820);
        assertThat(((Number) o.get("PG_VAT_AMT")).longValue()).isEqualTo(351_820 / 11);
        Map<String, Object> item = jdbc.queryForMap("SELECT * FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", o.get("ORDER_ID"));
        assertThat(((Number) item.get("PRICE_HIST_ID")).longValue()).isEqualTo(1);
        assertThat(((Number) item.get("STYLE_DISPLAY_CONTENT_HIST_ID")).longValue()).isEqualTo(2);
        Map<String, Object> m = jdbc.queryForMap("SELECT * FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID = ?", o.get("ORDER_ID"));
        assertThat(m.get("ORDER_GRADE_CD")).isEqualTo("PLATINUM");
        assertThat(m.get("GRADE_DISCOUNT_RESULT_CD")).isEqualTo("APPLIED");
        assertThat(jdbc.queryForObject("SELECT REMOTE_AREA_CD FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", String.class, o.get("ORDER_ID"))).isEqualTo("NONE");
        assertThat(jdbc.queryForObject("SELECT CONCAT(STATUS_CHANGE_REASON_CD, ':', AFTER_STATUS_CD, ':', AFTER_ORDER_ITEM_ROW_VER) FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = ?",
                String.class, item.get("ORDER_ITEM_ID"))).isEqualTo("ORDER_CREATED:PAYMENT_PENDING:0");
        assertThat(jdbc.queryForObject("SELECT STOCK_COMMITMENT_STATUS_CD FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = ?", String.class, item.get("ORDER_ITEM_ID")))
                .isEqualTo("RESERVED");
        assertThat(available(1)).isEqualTo(before - 1);
    }

    @Test
    @DisplayName("수령 장소가 기타면 요청 문구가 있어야 주문된다 (정책명세 배송지 조, STB-76)")
    void otherPlaceNeedsRequest() throws Exception {
        OrderCreateRequest r = req(351_820, 1, 1);
        OrderCreateRequest.Address a = r.address();
        for (String request : new String[]{null, "  ", "경비실 옆 창고"}) {
            var ad = new OrderCreateRequest.Address(a.recipientNm(), a.recipientPhone(), a.postalCode(), a.roadAddr(), a.lotNumberAddr(), a.detailAddress(), "OTHER",
                    a.entranceAccessMethodCd(), a.entranceAccess(), request, a.legalDongCd());
            MvcResult x = order(1, newKey(), new OrderCreateRequest(r.orderEntryPath(), r.osCd(), r.items(), r.expectedPaymentAmt(), ad, r.appliedTermsVer()));
            boolean ok = request != null && !request.isBlank();
            assertThat(x.getResponse().getStatus()).as("요청 문구 [%s]", request).isEqualTo(ok ? 201 : 400);
            if (!ok) assertThat((String) read(x, "$.code")).isEqualTo("INVALID_REQUEST");
        }
    }

    @Test
    @DisplayName("금액 미리 보기: 주문 생성과 같은 금액·약관 버전, 저장·예약 없음, 그 금액으로 주문하면 201 (구현 IM-490 A)")
    void quote() throws Exception {
        long before = available(1);
        long orders = jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER", Long.class);
        MvcResult q = mvc.perform(post("/api/members/orders/quote").header("Authorization", token(1)).header(CH, "APP")
                .contentType(MediaType.APPLICATION_JSON).content("{\"orderEntryPath\":\"CART\",\"items\":[{\"skuId\":1,\"qty\":1}]}")).andReturn();
        assertThat(q.getResponse().getStatus()).isEqualTo(200);
        assertThat((Integer) read(q, "$.paymentAmt")).isEqualTo(351_820);
        assertThat((Integer) read(q, "$.gradeDiscountAmt")).isEqualTo(7_180);
        assertThat((Integer) read(q, "$.deliveryFeeAmt")).isEqualTo(0);
        assertThat((String) read(q, "$.deliveryFeeDiscountReasonCd")).isEqualTo("GRADE_BENEFIT");
        assertThat((Integer) read(q, "$.lines[0].itemPaymentAmt")).isEqualTo(351_820);
        assertThat((String) read(q, "$.appliedTermsVer")).isEqualTo("2026-12-25");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER", Long.class)).isEqualTo(orders);
        assertThat(available(1)).isEqualTo(before);
        assertThat(order(1, newKey(), req(351_820, 1, 1)).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    @DisplayName("SILVER 회원: 등급 할인 없음(NO_GRADE_BENEFIT), 5만 원 이상이면 무료배송 기준, 미만이면 배송비 3,000원")
    void deliveryFee() throws Exception {
        MvcResult r = order(3, newKey(), req(69_000, 6, 1));
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat((String) read(r, "$.deliveryFeeDiscountReasonCd")).isEqualTo("FREE_THRESHOLD");
        assertThat((Integer) read(r, "$.freeDeliveryThresholdAmt")).isEqualTo(50_000);
        assertThat((Integer) read(r, "$.items[0].expectedPointAmt")).isEqualTo(690);
        Object id = orderRow(read(r, "$.orderNo")).get("ORDER_ID");
        assertThat(jdbc.queryForObject("SELECT GRADE_DISCOUNT_RESULT_CD FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID = ?", String.class, id))
                .isEqualTo("NO_GRADE_BENEFIT");

        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 10, SOLD_OUT_AT = NULL WHERE STOCK_ID = 12");
        MvcResult r2 = order(3, newKey(), req(42_000, 7, 1));
        assertThat(r2.getResponse().getStatus()).isEqualTo(201);
        assertThat((Integer) read(r2, "$.baseDeliveryFeeAmt")).isEqualTo(3_000);
        assertThat((Integer) read(r2, "$.deliveryFeeDiscountAmt")).isEqualTo(0);
        assertThat((Integer) read(r2, "$.paymentAmt")).isEqualTo(42_000);
    }

    @Test
    @DisplayName("최소 결제 금액 1,000원보다 작으면 금액 미리 보기와 주문 생성 모두 400 ORDER_AMOUNT_BELOW_MIN, 1,000원이면 통과 (구현 IM-854 B)")
    void minPayment() throws Exception {
        long hist = jdbc.queryForObject("SELECT CURRENT_PRICE_HIST_ID FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = (SELECT STYLE_COLOR_ID FROM PRD_SKU WHERE SKU_ID = 1)", Long.class);
        Object price = jdbc.queryForObject("SELECT SALE_PRICE_AMT FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID = ?", Object.class, hist);
        String quote = "{\"orderEntryPath\":\"CART\",\"items\":[{\"skuId\":1,\"qty\":1}]}";
        try {
            jdbc.update("UPDATE PRD_PRICE_HIST SET SALE_PRICE_AMT = 900 WHERE PRICE_HIST_ID = ?", hist);
            MvcResult q = mvc.perform(post("/api/members/orders/quote").header("Authorization", token(1)).header(CH, "APP")
                    .contentType(MediaType.APPLICATION_JSON).content(quote)).andReturn();
            assertThat(q.getResponse().getStatus()).as(q.getResponse().getContentAsString()).isEqualTo(400);
            assertThat((String) read(q, "$.code")).isEqualTo("ORDER_AMOUNT_BELOW_MIN");
            assertThat((Integer) read(q, "$.paymentAmt")).isEqualTo(882);   // 900 − 등급 할인 2% 버림
            assertThat((Integer) read(q, "$.minPaymentAmt")).isEqualTo(1_000);
            long before = available(1), orders = jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER", Long.class);
            MvcResult r = order(1, newKey(), req(882, 1, 1));
            assertThat(r.getResponse().getStatus()).isEqualTo(400);
            assertThat((String) read(r, "$.code")).isEqualTo("ORDER_AMOUNT_BELOW_MIN");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER", Long.class)).isEqualTo(orders);
            assertThat(available(1)).isEqualTo(before);
            jdbc.update("UPDATE PRD_PRICE_HIST SET SALE_PRICE_AMT = 1020 WHERE PRICE_HIST_ID = ?", hist);
            assertThat(order(1, newKey(), req(1_000, 1, 1)).getResponse().getStatus()).isEqualTo(201);
        } finally {
            jdbc.update("UPDATE PRD_PRICE_HIST SET SALE_PRICE_AMT = ? WHERE PRICE_HIST_ID = ?", price, hist);
        }
    }

    @Test
    @DisplayName("화면 금액이 다르면 409 ORDER_AMOUNT_CHANGED와 서버 금액, 주문·예약은 남지 않음")
    void amountChanged() throws Exception {
        long before = available(1);
        MvcResult r = order(1, newKey(), req(359_000, 1, 1));
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat((String) read(r, "$.code")).isEqualTo("ORDER_AMOUNT_CHANGED");
        assertThat((Integer) read(r, "$.paymentAmt")).isEqualTo(351_820);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID > ?", Integer.class, maxOrderId)).isZero();
        assertThat(available(1)).isEqualTo(before);
    }

    @Test
    @DisplayName("같은 키·같은 내용은 기존 주문을 200으로, 같은 키·다른 내용은 409, 키가 없으면 400")
    void requestKey() throws Exception {
        String key = newKey();
        MvcResult first = order(1, key, req(351_820, 1, 1));
        MvcResult again = order(1, key, req(351_820, 1, 1));
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) read(again, "$.orderNo")).isEqualTo(read(first, "$.orderNo"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID > ?", Integer.class, maxOrderId)).isEqualTo(1);

        MvcResult other = order(1, key, req(703_640, 1, 2));
        assertThat(other.getResponse().getStatus()).isEqualTo(409);
        assertThat((String) read(other, "$.code")).isEqualTo("ORDER_REQUEST_KEY_REUSED");
        MvcResult otherMember = order(3, key, req(351_820, 1, 1));
        assertThat((String) read(otherMember, "$.code")).isEqualTo("ORDER_REQUEST_KEY_REUSED");

        // 배송지는 해시에 없다: 같은 키면 기존 주문이고 배송지도 처음 것 그대로다 (OC-81 A)
        OrderCreateRequest r = req(351_820, 1, 1);
        OrderCreateRequest.Address a = r.address();
        MvcResult moved = order(1, key, new OrderCreateRequest(r.orderEntryPath(), r.osCd(), r.items(), r.expectedPaymentAmt(), new OrderCreateRequest.Address("다른사람", "010-0000-0000", a.postalCode(), a.roadAddr(),
                a.lotNumberAddr(), "다른 상세 주소", a.deliveryPlaceCd(), a.entranceAccessMethodCd(), a.entranceAccess(), a.deliveryRequest(), a.legalDongCd()), r.appliedTermsVer()));
        assertThat(moved.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) read(moved, "$.orderNo")).isEqualTo(read(first, "$.orderNo"));
        assertThat(moved.getResponse().getContentAsString()).doesNotContain("다른 상세 주소");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID > ?", Integer.class, maxOrderId)).isEqualTo(1);

        MvcResult noKey = order(1, null, req(351_820, 1, 1));
        assertThat(noKey.getResponse().getStatus()).isEqualTo(400);
        assertThat((String) read(noKey, "$.code")).isEqualTo("ORDER_REQUEST_KEY_REQUIRED");
    }

    @Test
    @DisplayName("주문 못 하는 경우: 미성년, 탈퇴 유예, 예약 판매, 단종 SKU, 품절, 1일 한도, 같은 SKU 두 줄")
    void rejected() throws Exception {
        assertThat((String) read(order(2, newKey(), req(69_000, 6, 1)), "$.code")).isEqualTo("MINOR_ORDER_NOT_ALLOWED");
        // 탈퇴 유예 회원은 회원 API 필터가 먼저 막는다 (구현 IM-240 A). 필터를 지나도 주문 서비스가 회원 행을 잠그고 정상 회원만 받는다 (IM-44)
        assertThat((String) read(order(4, newKey(), req(69_000, 6, 1)), "$.code")).isEqualTo("MEMBER_WITHDRAWAL_PENDING");
        assertThat((String) read(order(3, newKey(), req(129_000, 4, 1)), "$.code")).isEqualTo("PREORDER_NOT_SUPPORTED");
        assertThat((String) read(order(3, newKey(), req(359_000, 11, 1)), "$.code")).isEqualTo("PRODUCT_NOT_ORDERABLE");
        assertThat((String) read(order(3, newKey(), req(364_000, 10, 1)), "$.code")).isEqualTo("OUT_OF_STOCK");

        jdbc.update("UPDATE PRD_STYLE_SALE_DETAIL SET DAILY_LIMIT_QTY = 1 WHERE STYLE_ID = 3");
        assertThat(order(3, newKey(), req(69_000, 6, 1)).getResponse().getStatus()).isEqualTo(201);
        assertThat((String) read(order(3, newKey(), req(69_000, 6, 1)), "$.code")).isEqualTo("PURCHASE_LIMIT_EXCEEDED");

        assertThat((String) read(order(3, newKey(), req(138_000, 6, 1, 6, 1)), "$.code")).isEqualTo("INVALID_REQUEST");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID > ?", Integer.class, maxOrderId)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 조회

    @Test
    @DisplayName("목록은 최근 3개월 내 주문만 최신순, 다른 회원 주문번호 상세는 404")
    void listAndDetail() throws Exception {
        String no = read(order(1, newKey(), req(351_820, 1, 1)), "$.orderNo");
        MvcResult list = mvc.perform(get("/api/members/orders").header("Authorization", token(1))).andReturn();
        assertThat(list.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) read(list, "$[0].orderNo")).isEqualTo(no);
        assertThat((String) read(list, "$[0].representativeProductNm")).isEqualTo("울 블렌드 싱글 코트");

        assertThat(mvc.perform(get("/api/members/orders/" + no).header("Authorization", token(1))).andReturn().getResponse().getStatus()).isEqualTo(200);
        MvcResult other = mvc.perform(get("/api/members/orders/" + no).header("Authorization", token(3))).andReturn();
        assertThat(other.getResponse().getStatus()).isEqualTo(404);
        assertThat((String) read(other, "$.code")).isEqualTo("ORDER_NOT_FOUND");
    }

    @Test
    @DisplayName("목록 기간: 한 번에 12개월을 넘거나 시작일이 최근 5년보다 이르면 400 (CM-45 A, 구현 IM-328 A)")
    void listPeriodLimits() throws Exception {
        MvcResult over = mvc.perform(get("/api/members/orders").param("from", "2025-11-01").param("to", "2026-12-01").header("Authorization", token(1))).andReturn();
        assertThat(over.getResponse().getStatus()).isEqualTo(400);
        assertThat((String) read(over, "$.code")).isEqualTo("INVALID_REQUEST");
        MvcResult old = mvc.perform(get("/api/members/orders").param("from", "2020-01-01").param("to", "2020-06-01").header("Authorization", token(1))).andReturn();
        assertThat(old.getResponse().getStatus()).isEqualTo(400);
        MvcResult ok = mvc.perform(get("/api/members/orders").param("from", "2025-12-01").param("to", "2026-12-01").header("Authorization", token(1))).andReturn();
        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
    }

    // ---------------------------------------------------------------- 동시성 (IM-52 A)

    private <T> List<Future<T>> race(List<Callable<T>> work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(work.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> out = new ArrayList<>();
            for (Callable<T> w : work) out.add(pool.submit(() -> {
                start.await();
                return w.call();
            }));
            start.countDown();
            for (Future<T> f : out) try { f.get(); } catch (Exception ignored) { }
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    private static String outcome(Future<?> f) {
        try {
            Object v = f.get();
            return v instanceof OrderCreateService.Result r ? (r.created() ? "CREATED" : "EXISTING") : String.valueOf(v);
        } catch (Exception e) {
            return code(e.getCause());
        }
    }

    @Test
    @DisplayName("마지막 1개를 두 회원이 동시에 주문하면 하나만 만들어지고 다른 하나는 OUT_OF_STOCK")
    void lastStockRace() throws Exception {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 3, SOLD_OUT_AT = NULL WHERE STOCK_ID = 12");   // 안전 재고 2 → 일반 주문 가능 1
        assertThat(available(12)).isEqualTo(1);
        List<Future<OrderCreateService.Result>> f = race(List.of(
                () -> service.create(1, SalesChannel.APP, newKey(), "127.0.0.1", req(38_220, 7, 1)),
                () -> service.create(3, SalesChannel.APP, newKey(), "127.0.0.1", req(42_000, 7, 1))));
        List<String> results = f.stream().map(OrderCreateTest::outcome).sorted().toList();
        assertThat(results).containsExactly("CREATED", "OUT_OF_STOCK");
        assertThat(available(12)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID > ?", Integer.class, maxOrderId)).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 회원이 같은 키로 동시에 두 번 보내면 주문은 하나, 둘 다 같은 주문번호")
    void sameKeyRace() throws Exception {
        String key = newKey();
        List<Future<OrderCreateService.Result>> f = race(List.of(
                () -> service.create(1, SalesChannel.APP, key, "127.0.0.1", req(351_820, 1, 1)),
                () -> service.create(1, SalesChannel.APP, key, "127.0.0.1", req(351_820, 1, 1))));
        List<String> results = f.stream().map(OrderCreateTest::outcome).sorted().toList();
        assertThat(results).containsExactly("CREATED", "EXISTING");
        assertThat(f.get(0).get().orderNo()).isEqualTo(f.get(1).get().orderNo());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID > ?", Integer.class, maxOrderId)).isEqualTo(1);
    }

    @Test
    @DisplayName("도서산간 (IM-993): 제주·울릉 구간의 양 끝은 미리 보기와 주문에서 409, 바로 바깥 번호와 우편번호 없는 미리 보기는 통과. 거절하면 주문도 재고 예약도 남지 않는다. 주소록 저장은 막지 않는다")
    void remoteArea(@Autowired com.shop.delivery.service.DeliveryAreas areas) throws Exception {
        for (String zip : List.of("63000", "63309", "63644", "40200", "40205", "40240"))
            assertThatThrownBy(() -> areas.requireDeliverable(zip)).as(zip).isInstanceOfSatisfying(com.shop.common.web.BusinessException.class, e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.DELIVERY_AREA_NOT_SUPPORTED));
        for (String zip : List.of("62999", "63645", "40199", "40241", "06236", "01000")) areas.requireDeliverable(zip);
        long max = jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class), held = jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT", Long.class);
        String[][] zs = {{"63309", "제주특별자치도 제주시 첨단로 242", "5011010100", "JEJU"}, {"40205", "경상북도 울릉군 울릉읍 도동1길 1", "4794025021", "ISLAND_MOUNTAIN"}};
        for (String[] z : zs) {
            var a = new OrderCreateRequest.Address("김주문", "010-1234-5678", z[0], z[1], null, "101호", "DOOR", "FREE_ACCESS", null, null, z[2]);
            MvcResult r = order(1, newKey(), new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(1L, 1)), 351_820L, a, "TERMS-2026-11"));
            assertThat(r.getResponse().getStatus()).isEqualTo(409);
            assertThat((String) read(r, "$.code")).isEqualTo("DELIVERY_AREA_NOT_SUPPORTED");
            assertThat((String) read(r, "$.remoteAreaCd")).isEqualTo(z[3]);
        }
        assertThat(jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class)).isEqualTo(max);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT", Long.class)).isEqualTo(held);
    }

    @Test
    @DisplayName("확인 중인 섬 지역 (대기-57 A): 옹진군과 신안군은 구간의 양 끝, 주소 앞부분(옛 이름·새 이름), 법정동 코드(옛·새) 어느 것으로도 409 DELIVERY_AREA_UNVERIFIED이고 배송비를 매기지 않는다. 바로 바깥 번호와 옆 시·군은 통과")
    void unverifiedArea(@Autowired com.shop.delivery.service.DeliveryAreas areas) throws Exception {
        String[][] no = {{"23100", null, null, null}, {"23136", null, null, null}, {"58800", null, null, null}, {"58866", null, null, null},
                {"06236", "인천광역시 옹진군 백령면 백령로 1", null, null}, {"06236", "인천 옹진군 백령면 백령로 1", null, null}, {"06236", "백령로 1", null, "2872033021"},
                {"06236", "전남광주통합특별시 신안군 흑산면 흑산일주로 7", null, null}, {"06236", "전라남도 신안군 흑산면 흑산일주로 7", null, null}, {"06236", "흑산일주로 7", "전남 신안군 흑산면 예리 101-3", null},
                {"06236", "흑산일주로 7", null, "1287025021"}, {"06236", "흑산일주로 7", null, "4691025021"}};
        for (String[] a : no)
            assertThatThrownBy(() -> areas.requireDeliverable(a[0], a[1], a[2], a[3])).as(String.join("/", a[0], a[1], a[2], a[3])).isInstanceOfSatisfying(com.shop.common.web.BusinessException.class, e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.DELIVERY_AREA_UNVERIFIED));
        for (String zip : List.of("23099", "23137", "58799", "58867")) areas.requireDeliverable(zip);
        for (String[] a : new String[][]{{"전남광주통합특별시 서구 상무중앙로 110", null, "1229000000"}, {"인천광역시 강화군 강화읍 강화대로 394", null, "2871025021"}, {"서울 강남구 신안로 1", "서울 강남구 역삼동 1 신안빌딩", null}})
            areas.requireDeliverable("06236", a[0], a[1], a[2]);
        long max = jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class), held = jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT", Long.class);
        var ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "58866", "전남광주통합특별시 신안군 흑산면 흑산일주로 7", null, "101호", "DOOR", "FREE_ACCESS", null, null, "1287036022");
        MvcResult r = order(1, newKey(), new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(1L, 1)), 351_820L, ad, "TERMS-2026-11"));
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat((String) read(r, "$.code")).isEqualTo("DELIVERY_AREA_UNVERIFIED");
        MvcResult q = mvc.perform(post("/api/members/orders/quote").header("Authorization", token(1)).header(CH, "APP").contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderEntryPath\":\"CART\",\"items\":[{\"skuId\":1,\"qty\":1}],\"postalCode\":\"23100\"}")).andReturn();
        assertThat(q.getResponse().getStatus()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class)).isEqualTo(max);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT", Long.class)).isEqualTo(held);
    }

    @Test
    @DisplayName("도서산간 목록을 읽지 못하면 통과시키지 않는다: 그룹 사용 중지, 모든 행 사용 중지, 값이 틀린 행 하나 (IM-993)")
    void remoteAreaListBroken(@Autowired com.shop.delivery.service.DeliveryAreas areas, @Autowired com.shop.common.code.CodeCache codes) {
        String g = " WHERE CODE_GROUP_CD = 'REMOTE_AREA_POSTAL_CODE'";
        for (String[] s : new String[][]{{"UPDATE SYS_CODE_GROUP SET USE_YN = 'N'" + g, "UPDATE SYS_CODE_GROUP SET USE_YN = 'Y'" + g}, {"UPDATE SYS_CODE SET USE_YN = 'N'" + g, "UPDATE SYS_CODE SET USE_YN = 'Y'" + g},
                {"UPDATE SYS_CODE SET ATTR3_VAL = '6364' " + g + " AND CODE_CD = 'JEJU'", "UPDATE SYS_CODE SET ATTR3_VAL = '63644' " + g + " AND CODE_CD = 'JEJU'"}}) {
            jdbc.update(s[0]);
            try {
                codes.reload();
                assertThatThrownBy(() -> areas.requireDeliverable("06236")).as(s[0]).isInstanceOfSatisfying(com.shop.common.web.BusinessException.class, e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.DELIVERY_AREA_CHECK_UNAVAILABLE));
            } finally {
                jdbc.update(s[1]);
                codes.reload();
            }
        }
        areas.requireDeliverable("06236");
    }

    @Test
    @DisplayName("금액 미리 보기 (IM-993): 우편번호를 보내면 도서산간은 409, 일반 주소는 우편번호 없는 응답과 같다. 틀린 모양은 400")
    void quotePostalCode() throws Exception {
        String[] zip = {"", ",\"postalCode\":\"06236\"", ",\"postalCode\":\"63000\"", ",\"postalCode\":\"630\""};
        int[] want = {200, 200, 409, 400};
        String[] body = new String[4];
        for (int i = 0; i < 4; i++) {
            MvcResult q = mvc.perform(post("/api/members/orders/quote").header("Authorization", token(1)).header(CH, "APP").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"orderEntryPath\":\"CART\",\"items\":[{\"skuId\":1,\"qty\":1}]" + zip[i] + "}")).andReturn();
            assertThat(q.getResponse().getStatus()).as(zip[i]).isEqualTo(want[i]);
            body[i] = q.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        }
        assertThat(body[1]).isEqualTo(body[0]);
        assertThat(body[2]).contains("DELIVERY_AREA_NOT_SUPPORTED");
    }

    @Test
    @DisplayName("도서산간 (IM-993): 우편번호를 육지 번호로 바꿔 적어도 도로명·지번 주소의 앞부분이나 법정동 코드가 제주·울릉이면 거절. 길 이름·건물 이름·상세 주소의 '제주', '울릉'은 막지 않는다")
    void remoteAreaByAddress(@Autowired com.shop.delivery.service.DeliveryAreas areas) throws Exception {
        String[][] no = {{"제주특별자치도 제주시 첨단로 242", null, null}, {" 제주특별자치도  서귀포시 중앙로 1", null, null}, {"경상북도 울릉군 울릉읍 도동1길 1", null, null}, {"경상북도울릉군 울릉읍 도동1길 1", null, null},
                {"서울 강남구 테헤란로 152", "제주특별자치도 제주시 연동 312-1", null}, {"제주시 첨단로 242", null, "5011010100"}, {"도동1길 1", null, "4794025021"},
                {"경북 울릉군 울릉읍 도동1길 1", null, null}, {"제주 제주시 첨단로 242", null, null}, {"제주 서귀포시 중앙로 1", null, null}, {"도로명 없음", "제주 제주시 연동 312-1", null}};
        for (String[] a : no)
            assertThatThrownBy(() -> areas.requireDeliverable("06236", a[0], a[1], a[2])).as(String.join("/", a[0], a[1], a[2])).isInstanceOfSatisfying(com.shop.common.web.BusinessException.class, e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.DELIVERY_AREA_NOT_SUPPORTED));
        for (String[] a : new String[][]{{"서울 강남구 제주로 1", "서울 강남구 역삼동 737 제주식당", "1168010100"}, {"경상북도 포항시 북구 울릉로 5", null, "4711310100"}, {"제주로 12", "울릉빌딩", null}, {"경북 포항시 북구 울릉로 5", null, null}, {"제주식당 앞", null, null}})
            areas.requireDeliverable("06236", a[0], a[1], a[2]);
        var ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "제주특별자치도 제주시 첨단로 242", null, "101호", "DOOR", "FREE_ACCESS", null, null, "1168010100");
        MvcResult r = order(1, newKey(), new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(1L, 1)), 351_820L, ad, "TERMS-2026-11"));
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat((String) read(r, "$.code")).isEqualTo("DELIVERY_AREA_NOT_SUPPORTED");
    }
}
