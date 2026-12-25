package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.PriceChangeService.CreateInput;
import com.shop.product.service.PriceChangeService.Line;
import com.shop.product.service.SetComponentService;
import com.shop.product.service.StyleAdminService;
import com.shop.product.service.StyleAdminService.Basic;
import com.shop.product.service.StyleAdminService.ColorInput;
import com.shop.product.service.StyleAdminService.ContentInput;
import com.shop.product.service.StyleAdminService.Created;
import com.shop.product.service.StyleAdminService.Saved;
import com.shop.product.service.StyleAdminService.SkuInput;
import com.shop.product.service.StyleLifecycleService;
import com.shop.product.service.StyleLifecycleService.Action;
import jakarta.servlet.http.Cookie;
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
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.sql.Statement;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 상품 판매 상태·출시 전 취소·승인 전 삭제·세트 구성·데이터 변경 로그 (구현 IM-265 A~IM-276 A). 시각은 2026-12-06(일) 12:00 KST.
 * 테스트 데이터: 스타일 2 니트(컬러 3: SKU 4·5·9, 단종 컬러 7), 스타일 4 티셔츠(컬러 5, SKU 7), 세트 스타일 3 파자마(세트 SKU 6 = SKU 7 + SKU 8, 사용함·확인함),
 * 결제 대기 주문 4(회원 2, SKU 2, 결제 기한 11-20 22:38). MD 7 md.kim(작성), 9 qa.park(승인), 3 plan.lee(작성·승인), 12 md.choi(브랜드 3만).
 * 테스트 데이터 행의 상태 칸은 끝나면 되돌리고, 새로 넣은 행은 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, StyleLifecycleTest.Clocks.class})
class StyleLifecycleTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    /** 니트 단종 시각: 진행 중 출고 예정일 기록(13번)이 시작한 12-10 15:00 뒤 */
    static final LocalDateTime KNIT_END = LocalDateTime.of(2026, 12, 11, 12, 0);
    static final LocalDateTime SALE = LocalDateTime.of(2026, 12, 8, 10, 0);
    static final long MD = 7, APPROVER = 9, PLANNER = 3, BRAND = 1, SEASON = 4, CARDIGAN = 27, SET_SKU = 6;
    static final String PW = "Shop!Pass2026";
    static final long[] ADMINS = {7, 12};
    static final String STATUS_COLS = "SALE_STATUS_CD, DISCONTINUED_AT, DISCONTINUATION_REASON_CD, ROW_VER, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT";

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired StyleAdminService styles;
    @Autowired StyleLifecycleService lifecycle;
    @Autowired SetComponentService sets;
    @Autowired PriceChangeService prices;
    @Autowired PaymentService payments;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxStyle, maxColor, maxSku, maxStatus, maxPrice, maxReq, maxReserved, maxChange, maxSession, maxCode, maxLog, maxAction;
    List<Map<String, Object>> savedStyles, savedColors, savedSkus, savedSet, savedAdmins, savedColorMaster, savedHist, savedMediaRetain;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxStyle = max("STYLE_ID", "PRD_STYLE");
        maxColor = max("STYLE_COLOR_ID", "PRD_STYLE_COLOR");
        maxSku = max("SKU_ID", "PRD_SKU");
        maxStatus = max("STATUS_HIST_ID", "SYS_STATUS_HIST");
        maxPrice = max("PRICE_HIST_ID", "PRD_PRICE_HIST");
        maxReq = max("PRICE_CHANGE_REQUEST_ID", "PRD_PRICE_CHANGE_REQUEST");
        maxReserved = max("RETIRED_KEY_ID", "SYS_RETIRED_KEY");
        maxChange = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        savedStyles = jdbc.queryForList("SELECT STYLE_ID, " + STATUS_COLS + " FROM PRD_STYLE");
        savedColors = jdbc.queryForList("SELECT STYLE_COLOR_ID, SALE_STATUS_CHANGED_AT, " + STATUS_COLS + " FROM PRD_STYLE_COLOR");
        savedSkus = jdbc.queryForList("SELECT SKU_ID, SIZE_NOTICE_CN, SALE_STATUS_CHANGED_AT, " + STATUS_COLS + " FROM PRD_SKU");
        savedHist = jdbc.queryForList("SELECT STYLE_DISPLAY_CONTENT_HIST_ID, DISPLAY_END_AT, DISPLAY_END_REASON_CD, RETAIN_UNTIL_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM PRD_STYLE_DISPLAY_CONTENT_HIST");
        savedMediaRetain = jdbc.queryForList("SELECT STYLE_MEDIA_ID, FILE_RETAIN_UNTIL_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM PRD_STYLE_MEDIA");
        savedSet = jdbc.queryForList("SELECT * FROM PRD_SET_COMPONENT");
        savedColorMaster = jdbc.queryForList("SELECT COLOR_ID, FIRST_USED_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM PRD_COLOR");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 12)");
    }

    @AfterEach
    void restore() {
        jdbc.execute((ConnectionCallback<Object>) con -> {
            try (Statement s = con.createStatement()) {
                s.execute("SET FOREIGN_KEY_CHECKS = 0");
                s.execute("DELETE FROM PRD_SET_COMPONENT");
                s.execute("DELETE FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID > " + maxPrice);
                s.execute("DELETE FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_ID > " + maxReq);
                s.execute("DELETE FROM INV_STOCK WHERE SKU_ID > " + maxSku);
                s.execute("DELETE FROM PRD_SKU WHERE SKU_ID > " + maxSku);
                s.execute("DELETE FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID > " + maxColor);
                s.execute("DELETE FROM PRD_STYLE_CONTENT WHERE STYLE_ID > " + maxStyle);
                s.execute("DELETE FROM PRD_STYLE_SALE_DETAIL WHERE STYLE_ID > " + maxStyle);
                s.execute("DELETE FROM PRD_STYLE WHERE STYLE_ID > " + maxStyle);
                s.execute("DELETE FROM SYS_STATUS_HIST WHERE STATUS_HIST_ID > " + maxStatus);
                s.execute("DELETE FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_ID > " + maxReserved);
                s.execute("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > " + maxChange);
                s.execute("SET FOREIGN_KEY_CHECKS = 1");
            }
            return null;
        });
        for (Map<String, Object> r : savedSet) insert("PRD_SET_COMPONENT", r);
        restoreRows("PRD_STYLE_DISPLAY_CONTENT_HIST", "STYLE_DISPLAY_CONTENT_HIST_ID", savedHist);
        restoreRows("PRD_STYLE_MEDIA", "STYLE_MEDIA_ID", savedMediaRetain);
        restoreRows("PRD_STYLE", "STYLE_ID", savedStyles);
        restoreRows("PRD_STYLE_COLOR", "STYLE_COLOR_ID", savedColors);
        restoreRows("PRD_SKU", "SKU_ID", savedSkus);
        restoreRows("PRD_COLOR", "COLOR_ID", savedColorMaster);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    // ---------------------------------------------------------------- 판매 상태 (IM-266 A~IM-268 A)

    @Test
    @DisplayName("판매 중지 → 다시 중지 409 → 재개, 기타 사유는 상세 필수, 컬러·SKU 단위도 같음, 상태 이력에 사유")
    void suspendResume() {
        assertError(() -> as(MD, () -> lifecycle.changeStyle(4, Action.SUSPEND, "OTHER", null)), ErrorCode.STYLE_INPUT_INVALID);
        assertError(() -> as(MD, () -> lifecycle.changeStyle(4, Action.SUSPEND, "SEASON_END", null)), ErrorCode.STYLE_INPUT_INVALID);
        as(MD, () -> lifecycle.changeStyle(4, Action.SUSPEND, "QUALITY_ISSUE", "봉제 불량 신고"));
        assertThat(saleStatus("PRD_STYLE", "STYLE_ID", 4)).isEqualTo("SUSPENDED");
        Map<String, Object> h = lastHist("PRD_STYLE", 4);
        assertThat(h).containsEntry("BEFORE_STATUS_CD", "ON_SALE").containsEntry("AFTER_STATUS_CD", "SUSPENDED")
                .containsEntry("STATUS_CHANGE_REASON_CD", "QUALITY_ISSUE").containsEntry("STATUS_CHANGE_REASON_CN", "봉제 불량 신고").containsEntry("CREATED_BY", "7");
        assertError(() -> as(MD, () -> lifecycle.changeStyle(4, Action.SUSPEND, "QUALITY_ISSUE", null)), ErrorCode.STYLE_STATE_CONFLICT);
        as(MD, () -> lifecycle.changeStyle(4, Action.RESUME, null, null));
        assertThat(saleStatus("PRD_STYLE", "STYLE_ID", 4)).isEqualTo("ON_SALE");
        assertThat(lastHist("PRD_STYLE", 4).get("STATUS_CHANGE_REASON_CD")).isNull();

        as(MD, () -> lifecycle.changeColor(5, Action.SUSPEND, "CONTENT_ERROR", null));
        assertThat(saleStatus("PRD_STYLE_COLOR", "STYLE_COLOR_ID", 5)).isEqualTo("SUSPENDED");
        assertThat(jdbc.queryForObject("SELECT SALE_STATUS_CHANGED_AT FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = 5", LocalDateTime.class)).isEqualTo(NOW);
        as(MD, () -> lifecycle.changeSku(7, Action.SUSPEND, "STOCK_ISSUE", null));
        assertThat(saleStatus("PRD_SKU", "SKU_ID", 7)).isEqualTo("SUSPENDED");
        // 법령 위반 사유 (상품 PC-346 A, 구현 IM-323 A)
        as(MD, () -> lifecycle.changeSku(8, Action.SUSPEND, "LEGAL_ISSUE", "KC 인증 확인 중"));
        assertThat(lastHist("PRD_SKU", 8).get("STATUS_CHANGE_REASON_CD")).isEqualTo("LEGAL_ISSUE");
        assertError(() -> as(MD, () -> lifecycle.changeSku(7, Action.RESUME, null, "x".repeat(335))), ErrorCode.STYLE_INPUT_INVALID);
    }

    @Test
    @DisplayName("스타일 단종: 컬러·SKU도 같은 시각·사유로 단종(이미 단종인 컬러 7·SKU 11은 그대로), 대체 사유 400, 단종 뒤 재개 409")
    void discontinueCascade() {
        clock.set(KNIT_END);
        assertError(() -> as(APPROVER, () -> lifecycle.changeStyle(2, Action.DISCONTINUE, "REPLACED", null)), ErrorCode.STYLE_INPUT_INVALID);
        LocalDateTime before7 = jdbc.queryForObject("SELECT DISCONTINUED_AT FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = 7", LocalDateTime.class);
        StyleLifecycleService.Result r = as(APPROVER, () -> lifecycle.changeStyle(2, Action.DISCONTINUE, "SEASON_END", "26FW 정리"));
        assertThat(r.cascadedColorIds()).containsExactly(3L);
        assertThat(r.cascadedSkuIds()).containsExactlyInAnyOrder(4L, 5L, 9L);
        assertThat(jdbc.queryForList("SELECT DISCONTINUED_AT FROM PRD_SKU WHERE SKU_ID IN (4, 5, 9)", LocalDateTime.class)).containsOnly(KNIT_END);
        assertThat(jdbc.queryForList("SELECT DISCONTINUATION_REASON_CD FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = 3", String.class)).containsOnly("SEASON_END");
        assertThat(jdbc.queryForObject("SELECT DISCONTINUED_AT FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = 7", LocalDateTime.class)).isEqualTo(before7);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE STATUS_HIST_ID > ? AND AFTER_STATUS_CD = 'DISCONTINUED'"
                + " AND STATUS_CHANGE_REASON_CD = 'SEASON_END'", Integer.class, maxStatus)).isEqualTo(5);   // 스타일 1 + 컬러 1 + SKU 3
        assertError(() -> as(APPROVER, () -> lifecycle.changeStyle(2, Action.RESUME, null, null)), ErrorCode.STYLE_STATE_CONFLICT);
        assertError(() -> as(APPROVER, () -> lifecycle.changeStyle(2, Action.DISCONTINUE, "SEASON_END", null)), ErrorCode.STYLE_STATE_CONFLICT);
    }

    @Autowired com.shop.product.service.ProductDisplayService display;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.shop.product.mapper.ProductDisplayMapper displayMapper;

    private static final String OPEN = "SELECT STYLE_DISPLAY_CONTENT_HIST_ID FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ? AND DISPLAY_END_AT IS NULL ORDER BY 1";

    @Test
    @DisplayName("STB-122 스타일 단종: 진행 중 표시 기록(출고 예정일·SKU 행 포함)이 모두 단종 일시·사유 단종·보존 6개월로 끝나고, 이미 끝난 기록과 다른 스타일은 그대로, 뒤의 노출 전환이 새 기록을 만들지 않음")
    void discontinueClosesDisplay() {
        clock.set(KNIT_END);
        List<Long> open = jdbc.queryForList(OPEN, Long.class, 2);
        assertThat(open).contains(16L);   // 니트 고시
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = 2 AND DISPLAY_END_AT IS NULL AND STYLE_DISPLAY_CONTENT_TYPE_CD = 'SHIPMENT_SCHEDULE'", Integer.class)).isPositive();
        List<Map<String, Object>> others = jdbc.queryForList("SELECT * FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID <> 2 OR DISPLAY_END_AT IS NOT NULL ORDER BY 1");
        int rows = jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST", Integer.class);

        as(APPROVER, () -> lifecycle.changeStyle(2, Action.DISCONTINUE, "SEASON_END", null));
        assertThat(jdbc.queryForList(OPEN, Long.class, 2)).isEmpty();
        for (long id : open)
            assertThat(jdbc.queryForMap("SELECT DISPLAY_END_AT, DISPLAY_END_REASON_CD, RETAIN_UNTIL_AT, UPDATED_BY FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_DISPLAY_CONTENT_HIST_ID = ?", id))
                    .containsEntry("DISPLAY_END_AT", KNIT_END).containsEntry("DISPLAY_END_REASON_CD", "DISCONTINUED")
                    .containsEntry("RETAIN_UNTIL_AT", KNIT_END.plusMonths(6)).containsEntry("UPDATED_BY", String.valueOf(APPROVER));
        for (Map<String, Object> o : others) {
            Map<String, Object> n = jdbc.queryForMap("SELECT * FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_DISPLAY_CONTENT_HIST_ID = ?", o.get("STYLE_DISPLAY_CONTENT_HIST_ID"));
            assertThat(n.get("DISPLAY_END_AT")).isEqualTo(o.get("DISPLAY_END_AT"));
            assertThat(n.get("DISPLAY_END_REASON_CD")).isEqualTo(o.get("DISPLAY_END_REASON_CD"));
            assertThat(n.get("RETAIN_UNTIL_AT")).isEqualTo(o.get("RETAIN_UNTIL_AT"));
        }
        // 매일 검증은 끝난 상품을 "고시 없음"으로 세지 않는다
        assertThat(displayMapper.check("DISPLAY_MISSING", 100)).doesNotContain("PRD_STYLE:2");

        clock.set(KNIT_END.plusHours(1));
        for (boolean on : new boolean[]{false, true}) {
            long v = jdbc.queryForObject("SELECT ROW_VER FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = 3", Long.class);
            as(APPROVER, () -> display.setColorDisplay(3, on, v));
            long k = jdbc.queryForObject("SELECT ROW_VER FROM PRD_SKU WHERE SKU_ID = 5", Long.class);
            as(APPROVER, () -> display.setSkuDisplay(5, on, k));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST", Integer.class)).isEqualTo(rows);
    }

    @Autowired com.shop.product.service.ProductQueryService query;

    @Test
    @DisplayName("컬러만 단종 (단종컬러-1 B): 상세에 판매 종료로 남고 표시 기록도 이어지지만, 상세·장바구니에서 살 수 없고 새 주문과 결제가 막히며, 이미 산 주문의 컬러는 그대로")
    @org.springframework.transaction.annotation.Transactional
    void discontinuedColorStaysButCannotBeBought() {
        String coat = "MW26FWCT001";   // 컬러 1 = SKU 1, 2. 주문 1·4·5가 이 컬러를 샀고 주문 4는 결제를 기다린다
        assertThat(coatColor(coat).saleState).isEqualTo("ON_SALE");
        productOrders.requireOrderable(SalesChannel.PC, List.of(1L), NOW);   // 단종 전에는 주문과 결제가 된다
        LocalDateTime paying = LocalDateTime.of(2026, 11, 20, 22, 0);
        LocalDateTime orderedAt = jdbc.queryForObject("SELECT ORDERED_AT FROM ORD_ORDER WHERE ORDER_ID = 4", LocalDateTime.class);
        productOrders.requirePayable(orderPayments.lines(4), orderedAt, paying);
        List<Long> open = jdbc.queryForList(OPEN, Long.class, 1);
        assertThat(open).isNotEmpty();
        List<Map<String, Object>> sold = jdbc.queryForList("SELECT * FROM ORD_ORDER_ITEM WHERE SKU_ID IN (1, 2) ORDER BY ORDER_ITEM_ID");
        assertThat(sold).hasSizeGreaterThan(1);

        as(APPROVER, () -> lifecycle.changeColor(1, Action.DISCONTINUE, "SEASON_END", null));
        var color = coatColor(coat);   // 화면에는 남는다
        assertThat(color.saleState).isEqualTo("ENDED");
        assertThat(color.skus).isNotEmpty().noneMatch(k -> k.purchasable);
        assertThat(query.bagSkus(SalesChannel.PC, List.of(1L))).singleElement().satisfies(b -> {
            assertThat(b.saleState).isEqualTo("ENDED");
            assertThat(b.purchasable).isFalse();
            assertThat(b.sizes).isNotEmpty().noneMatch(z -> z.purchasable);
        });
        assertError(() -> productOrders.requireOrderable(SalesChannel.PC, List.of(1L), NOW), ErrorCode.PRODUCT_NOT_ORDERABLE);
        assertError(() -> productOrders.requirePayable(orderPayments.lines(4), orderedAt, paying), ErrorCode.PRODUCT_NOT_ORDERABLE);
        assertThat(jdbc.queryForList(OPEN, Long.class, 1)).isEqualTo(open);   // 보이는 동안 표시 기록도 이어진다
        assertThat(jdbc.queryForList("SELECT * FROM ORD_ORDER_ITEM WHERE SKU_ID IN (1, 2) ORDER BY ORDER_ITEM_ID"))
                .usingRecursiveComparison().isEqualTo(sold);   // 이미 산 컬러의 이름과 금액은 그대로
    }

    private com.shop.product.domain.ProductDetail.Color coatColor(String styleNo) {
        return query.detail(SalesChannel.PC, styleNo).colors.stream().filter(c -> c.styleColorId == 1L).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("STB-122 표시 기록 하나를 닫지 못하면 단종과 먼저 닫은 기록까지 모두 되돌아감")
    void discontinueRollsBackTogether() {
        clock.set(KNIT_END);
        List<Long> open = jdbc.queryForList(OPEN, Long.class, 2);
        assertThat(open.size()).isGreaterThan(1);
        long last = open.get(open.size() - 1);
        org.mockito.Mockito.doReturn(0).when(displayMapper).closeHist(org.mockito.ArgumentMatchers.eq(last), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> as(APPROVER, () -> lifecycle.changeStyle(2, Action.DISCONTINUE, "SEASON_END", null)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForList(OPEN, Long.class, 2)).isEqualTo(open);
        assertThat(saleStatus("PRD_STYLE", "STYLE_ID", 2)).isEqualTo("ON_SALE");
        assertThat(saleStatus("PRD_STYLE_COLOR", "STYLE_COLOR_ID", 3)).isEqualTo("ON_SALE");
        assertThat(max("STATUS_HIST_ID", "SYS_STATUS_HIST")).isEqualTo(maxStatus);
    }

    @Test
    @DisplayName("결제 시작 다시 확인: 주문 뒤 SKU를 판매 중지하면 결제 대기 주문의 결제 시작이 PRODUCT_NOT_ORDERABLE")
    void paymentStartBlocked() {
        clock.set(LocalDateTime.of(2026, 11, 20, 22, 0));   // 주문 4 결제 기한 22:38 전
        long payments0 = max("PAYMENT_ID", "PAY_PAYMENT");
        as(MD, () -> lifecycle.changeSku(2, Action.SUSPEND, "PRICE_ERROR", null));
        BusinessException e = assertError(() -> payments.start(2, "20261120-B5N7WE", SalesChannel.PC, UUID.randomUUID().toString(), "127.0.0.1",
                new PaymentStartRequest("CARD", null)), ErrorCode.PRODUCT_NOT_ORDERABLE);
        assertThat(e.properties().get("skuIds").toString()).isEqualTo("[2]");
        assertThat(max("PAYMENT_ID", "PAY_PAYMENT")).isEqualTo(payments0);
        assertThat(jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_ID = 4", String.class)).isEqualTo("PAYMENT_PENDING");
    }

    @Autowired com.shop.order.service.OrderPaymentSupport orderPayments;
    @Autowired com.shop.product.service.ProductOrderService productOrders;

    /** 결제 시작 때 다시 확인 (STB-69). 고친 값은 트랜잭션과 함께 되돌린다. 주문 4 = 코트 블랙 L(SKU 2) 1장, 가격 이력 1, 고시 2 */
    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.CsvSource(delimiter = '|', textBlock = """
            스타일 판매 종료 | UPDATE PRD_STYLE SET SALE_END_AT = '2026-11-20 21:59:00' WHERE STYLE_ID = 1
            스타일이 먼저 끝남 (컬러 종료일은 뒤) | UPDATE PRD_STYLE s JOIN PRD_STYLE_COLOR c ON c.STYLE_ID = s.STYLE_ID SET s.SALE_END_AT = '2026-11-20 21:59:00', c.SALE_END_AT = '2026-12-31 00:00:00' WHERE c.STYLE_COLOR_ID = 1
            컬러를 내림 | UPDATE PRD_STYLE_COLOR SET DISPLAY_END_AT = '2026-11-20 21:59:00' WHERE STYLE_COLOR_ID = 1
            다른 스타일의 가격 행 | UPDATE ORD_ORDER_ITEM SET PRICE_HIST_ID = 3 WHERE ORDER_ITEM_ID = 5
            다른 스타일의 고시 버전 | UPDATE ORD_ORDER_ITEM SET STYLE_DISPLAY_CONTENT_HIST_ID = 16 WHERE ORDER_ITEM_ID = 5
            """)
    @org.springframework.transaction.annotation.Transactional
    void payableRecheck(String name, String sql) {
        LocalDateTime now = LocalDateTime.of(2026, 11, 20, 22, 0);
        LocalDateTime orderedAt = jdbc.queryForObject("SELECT ORDERED_AT FROM ORD_ORDER WHERE ORDER_ID = 4", LocalDateTime.class);
        productOrders.requirePayable(orderPayments.lines(4), orderedAt, now);   // 고치기 전에는 통과
        assertThat(jdbc.update(sql)).isPositive();
        assertError(() -> productOrders.requirePayable(orderPayments.lines(4), orderedAt, now), ErrorCode.PRODUCT_NOT_ORDERABLE);
    }

    @Test
    @DisplayName("결제 시작 다시 확인: 주문 뒤 줄어든 1회 한도를 넘으면 거절, 주문 뒤 끝난 가격은 주문한 금액 그대로 통과 (STB-69)")
    @org.springframework.transaction.annotation.Transactional
    void payableRecheckLimitAndEndedPrice() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 20, 22, 0);
        LocalDateTime orderedAt = jdbc.queryForObject("SELECT ORDERED_AT FROM ORD_ORDER WHERE ORDER_ID = 4", LocalDateTime.class);
        jdbc.update("UPDATE PRD_PRICE_HIST SET APPLY_END_AT = ?, ENDED_AT = ? WHERE PRICE_HIST_ID = 1", now.minusMinutes(1), now.minusMinutes(1));
        productOrders.requirePayable(orderPayments.lines(4), orderedAt, now);
        var lines = orderPayments.lines(4);
        lines.getFirst().qty = 2;
        jdbc.update("UPDATE PRD_SKU SET PER_ORDER_LIMIT_QTY = 1 WHERE SKU_ID = 2");
        assertError(() -> productOrders.requirePayable(lines, orderedAt, now), ErrorCode.PURCHASE_LIMIT_EXCEEDED);
    }

    // ---------------------------------------------------------------- 출시 전 취소 (IM-269 A)

    @Test
    @DisplayName("출시 전 취소: 검수 요청을 거두고 결재 대기 가격 행 철회, 이력 2행, 그 뒤 수정·판매 상태·재취소 409, 삭제는 가격 이력 때문에 409")
    void drop() {
        long id = draft(SALE);
        Saved st = as(MD, () -> styles.changeStage(MD, id, 0, "SALES_REGISTRATION"));
        long rv = st.rowVer();
        LocalDateTime start = NOW.plusDays(3);
        as(MD, () -> prices.create(MD, new CreateInput("최초 가격", null, List.of(
                new Line("LIST_PRICE", id, null, null, BigDecimal.valueOf(89_000), start, null, "INITIAL"),
                new Line("SALE_PRICE", id, null, null, BigDecimal.valueOf(89_000), start, null, "INITIAL")), null)));
        as(MD, () -> styles.requestInspection(MD, id, rv));
        assertError(() -> as(APPROVER, () -> lifecycle.drop(APPROVER, id, "TOO_LATE", null)), ErrorCode.STYLE_INPUT_INVALID);

        StyleLifecycleService.Dropped d = as(APPROVER, () -> lifecycle.drop(APPROVER, id, "SAMPLE_REJECTED", "샘플 3차 불합격"));
        assertThat(d.withdrawnPriceHistIds()).hasSize(2);
        Map<String, Object> s = style(id);
        assertThat(s).containsEntry("STYLE_STAGE_CD", "PRE_LAUNCH_CANCELED").containsEntry("REGISTRATION_STATUS_CD", "DRAFT")
                .containsEntry("PRE_LAUNCH_CANCEL_REASON_CD", "SAMPLE_REJECTED");
        assertThat(s.get("PRE_LAUNCH_CANCELED_AT")).isNotNull();
        assertThat(jdbc.queryForList("SELECT PRICE_REVOCATION_REASON_CN FROM PRD_PRICE_HIST WHERE STYLE_ID = ?", String.class, id)).containsOnly("출시 전 취소");
        List<Map<String, Object>> hs = jdbc.queryForList("SELECT * FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRD_STYLE' AND TARGET_ROW_ID = ?"
                + " AND STATUS_HIST_ID > ? AND CREATED_BY = '9' ORDER BY STATUS_HIST_ID", id, maxStatus);
        assertThat(hs).extracting(h -> h.get("STATUS_COLUMN_NM") + ":" + h.get("AFTER_STATUS_CD") + ":" + h.get("STATUS_CHANGE_REASON_CD"))
                .containsExactly("REGISTRATION_STATUS_CD:DRAFT:PRE_LAUNCH_DROPPED", "STYLE_STAGE_CD:PRE_LAUNCH_CANCELED:SAMPLE_REJECTED");

        long rv2 = l(style(id).get("ROW_VER"));
        assertError(() -> as(MD, () -> styles.updateBasic(MD, id, rv2, basic(SALE))), ErrorCode.STYLE_NOT_EDITABLE);
        assertError(() -> as(APPROVER, () -> lifecycle.drop(APPROVER, id, "PLAN_CHANGED", null)), ErrorCode.STYLE_STATE_CONFLICT);
        assertError(() -> as(MD, () -> lifecycle.changeStyle(id, Action.SUSPEND, "OTHER", "x")), ErrorCode.STYLE_STATE_CONFLICT);
        BusinessException e = assertError(() -> as(APPROVER, () -> lifecycle.delete(id)), ErrorCode.STYLE_DELETE_BLOCKED);
        assertThat(e.properties().get("references").toString()).contains("PRICE_HIST");
        assertError(() -> as(APPROVER, () -> lifecycle.drop(APPROVER, 2, "PLAN_CHANGED", null)), ErrorCode.STYLE_STATE_CONFLICT);   // 승인 뒤
    }

    // ---------------------------------------------------------------- 승인 전 삭제 (IM-270 A~IM-272 A)

    @Test
    @DisplayName("승인 전 삭제: 딸린 행 삭제·품번 보관, 같은 시즌 다음 품번은 002, 승인한 스타일은 409")
    void deleteDraft() {
        long id = draft(null);
        as(MD, () -> styles.changeStage(MD, id, 0, "SALES_REGISTRATION"));   // 상태 이력 1행
        String no = (String) style(id).get("STYLE_NO");
        assertThat(no).isEqualTo("MW27SSKN001");
        // SKU 등록 때 생긴 수량 0 현재고 행은 함께 지우고, 재고가 들어간 행이 있으면 막는다 (구현 IM-620 A)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK WHERE SKU_ID > ?", Integer.class, maxSku)).isPositive();
        jdbc.update("UPDATE INV_STOCK SET DEFECTIVE_QTY = 1 WHERE SKU_ID > ?", maxSku);
        assertThat(assertError(() -> as(APPROVER, () -> lifecycle.delete(id)), ErrorCode.STYLE_DELETE_BLOCKED).properties().get("references").toString()).contains("STOCK");
        LimitSeed.raise(jdbc, id);
        assertThat(assertError(() -> as(APPROVER, () -> lifecycle.delete(id)), ErrorCode.STYLE_DELETE_BLOCKED).properties().get("references").toString()).contains("DISCOUNT_LIMIT_CHANGE");
        LimitSeed.restore(jdbc);
        jdbc.update("UPDATE INV_STOCK SET DEFECTIVE_QTY = 0 WHERE SKU_ID > ?", maxSku);
        StyleLifecycleService.Deleted d = as(APPROVER, () -> lifecycle.delete(id));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK WHERE SKU_ID > ?", Integer.class, maxSku)).isZero();
        assertThat(d.reservedStyleNo()).isEqualTo(no);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE WHERE STYLE_ID = ?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_COLOR WHERE STYLE_ID = ?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_SKU WHERE SKU_ID > ?", Integer.class, maxSku)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_CONTENT WHERE STYLE_ID = ?", Integer.class, id)).isZero();
        Map<String, Object> rk = jdbc.queryForMap("SELECT * FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_ID > ?", maxReserved);
        assertThat(rk).containsEntry("RETIRED_KEY_TYPE_CD", "STYLE_NO").containsEntry("RETIRED_KEY_VAL", no)
                .containsEntry("SOURCE_TABLE_NM", "PRD_STYLE").containsEntry("RETIREMENT_REASON_CD", "PRE_APPROVAL_DELETE");
        assertThat(l(rk.get("SOURCE_ROW_ID"))).isEqualTo(id);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRD_STYLE' AND TARGET_ROW_ID = ?", Integer.class, id))
                .as("상태 이력은 남김").isPositive();

        Created next = as(MD, () -> styles.create(MD, BRAND, SEASON, basic(null)));
        assertThat(next.styleNo()).isEqualTo("MW27SSKN002");
        BusinessException e = assertError(() -> as(APPROVER, () -> lifecycle.delete(1)), ErrorCode.STYLE_DELETE_BLOCKED);
        assertThat(e.getMessage()).contains("최초 승인");
    }

    @Test
    @DisplayName("동시성 ① 같은 시즌에서 삭제와 새 품번 발급: 시즌 행 잠금으로 어느 순서든 002 (보관 품번을 다시 쓰지 않음)")
    void concurrentDeleteAndCreate() throws Exception {
        long id = draft(null);
        List<String> out = run2(() -> as(APPROVER, () -> lifecycle.delete(id)).reservedStyleNo(),
                () -> as(PLANNER, () -> styles.create(PLANNER, BRAND, SEASON, basic(null))).styleNo());
        assertThat(out).containsExactly("MW27SSKN001", "MW27SSKN002");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE WHERE STYLE_NO = 'MW27SSKN001'", Integer.class)).isZero();
    }

    // ---------------------------------------------------------------- 세트 구성 (IM-273 A)

    @Test
    @DisplayName("세트 구성: 사용한 행의 구성 칸 409, 순번·자기 자신·단품 아님 400, 표시 칸만 바꾸면 확인 유지·변경 로그, 새 행 → 저장자 확인 409 → 다른 관리자 확인")
    void setComponents() {
        assertError(() -> as(MD, () -> sets.save(SET_SKU, List.of(line(7, 1, 2, "상의"), line(8, 2, 1, "하의")))), ErrorCode.SET_COMPONENT_LOCKED);
        assertError(() -> as(MD, () -> sets.save(SET_SKU, List.of(line(7, 1, 1, "상의")))), ErrorCode.SET_COMPONENT_INVALID);
        assertError(() -> as(MD, () -> sets.save(SET_SKU, List.of(line(7, 1, 1, "상의"), line(6, 2, 1, "하의")))), ErrorCode.SET_COMPONENT_INVALID);
        assertError(() -> as(MD, () -> sets.save(7, List.of(line(8, 1, 1, "하의")))), ErrorCode.SET_COMPONENT_INVALID);   // 세트 스타일 아님

        List<Map<String, Object>> cur = sets.list(SET_SKU);   // PUT은 목록 전체: 지금 값에서 표시 이름만 바꿈
        List<SetComponentService.Line> same = List.of(fromRow(cur.get(0), "파자마 상의"), fromRow(cur.get(1), (String) cur.get(1).get("COMPONENT_DISPLAY_NM")));
        SetComponentService.Saved s = as(MD, () -> sets.save(SET_SKU, same));
        assertThat(s.verificationCleared()).isZero();
        assertThat(jdbc.queryForList("SELECT VERIFIED_AT FROM PRD_SET_COMPONENT WHERE SET_SKU_ID = 6", LocalDateTime.class)).doesNotContainNull();
        List<Map<String, Object>> logs = jdbc.queryForList("SELECT * FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
        assertThat(logs).singleElement().satisfies(g -> {
            assertThat(g).containsEntry("TARGET_TABLE_NM", "PRD_SET_COMPONENT").containsEntry("CHANGE_CHANNEL_CD", "SCREEN").containsEntry("CHANGE_REASON_CN", "구성 SKU 7");
            assertThat(g.get("CHANGED_COLUMN_JSON").toString()).isEqualTo("[\"COMPONENT_DISPLAY_NM\"]");
            assertThat(g.get("AFTER_VALUE_JSON").toString()).contains("파자마 상의");
        });
        as(MD, () -> sets.save(SET_SKU, same));
        assertThat(max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG")).as("바뀐 칸 없으면 로그 없음").isEqualTo(l(logs.get(0).get("DATA_CHANGE_LOG_ID")));

        // 사용 전 세트로 되돌려 구성 바꾸기·확인
        jdbc.update("UPDATE PRD_SET_COMPONENT SET FIRST_USED_AT = NULL, LAST_USED_AT = NULL, BREAKDOWN_COMPONENT_TOTAL_QTY = 0, REPACK_COMPONENT_TOTAL_QTY = 0 WHERE SET_SKU_ID = 6");
        SetComponentService.Saved s2 = as(MD, () -> sets.save(SET_SKU, List.of(line(7, 2, 1, "상의"), line(1, 1, 1, "코트"))));
        assertThat(s2.verificationCleared()).isEqualTo(1);   // 7번 행 순번이 바뀜
        assertThat(jdbc.queryForList("SELECT COMPONENT_SKU_ID FROM PRD_SET_COMPONENT WHERE SET_SKU_ID = 6 ORDER BY PIECE_SN", Long.class)).containsExactly(1L, 7L);
        assertError(() -> as(MD, () -> sets.verify(MD, SET_SKU)), ErrorCode.SET_VERIFY_SELF);
        SetComponentService.Verified v = as(APPROVER, () -> sets.verify(APPROVER, SET_SKU));
        assertThat(v.verifiedLines()).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT VERIFIED_BY_ADMIN_USER_ID FROM PRD_SET_COMPONENT WHERE SET_SKU_ID = 6", Long.class)).containsOnly(APPROVER);
        assertThat(sets.list(SET_SKU)).hasSize(2);
    }

    @Test
    @DisplayName("동시성 ② 같은 세트 SKU 구성 저장 두 건: 세트 SKU 행 잠금으로 차례로, 둘 다 성공하고 결과는 한쪽 목록")
    void concurrentSetSave() throws Exception {
        jdbc.update("UPDATE PRD_SET_COMPONENT SET FIRST_USED_AT = NULL, LAST_USED_AT = NULL, BREAKDOWN_COMPONENT_TOTAL_QTY = 0, REPACK_COMPONENT_TOTAL_QTY = 0 WHERE SET_SKU_ID = 6");
        List<String> out = run2(() -> outcome(() -> as(MD, () -> sets.save(SET_SKU, List.of(line(7, 1, 1, "A"), line(1, 2, 1, "A"))))),
                () -> outcome(() -> as(PLANNER, () -> sets.save(SET_SKU, List.of(line(7, 1, 1, "B"), line(8, 2, 1, "B"))))));
        assertThat(out).containsOnly("OK");
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT COMPONENT_SKU_ID, COMPONENT_DISPLAY_NM FROM PRD_SET_COMPONENT WHERE SET_SKU_ID = 6 ORDER BY PIECE_SN");
        assertThat(rows).hasSize(2);
        Set<Object> names = rows.stream().map(r -> r.get("COMPONENT_DISPLAY_NM")).collect(Collectors.toSet());
        assertThat(names).hasSize(1);
        assertThat(l(rows.get(1).get("COMPONENT_SKU_ID"))).isEqualTo("A".equals(names.iterator().next()) ? 1L : 8L);
    }

    // ---------------------------------------------------------------- 데이터 변경 로그 (IM-274 A)

    @Test
    @DisplayName("데이터 변경 로그: 판매 조건 저장은 바뀐 칸만 이전·이후 값, 같은 값 저장은 로그 없음, 상품명 변경")
    void changeLog() {
        long id = draft(null);
        long before = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        long rv = l(style(id).get("ROW_VER"));
        as(MD, () -> styles.updateBasic(MD, id, rv, new Basic("울 카디건 2", CARDIGAN, "UNISEX", null, null, null, null, MD, null, null, null, null, null, null)));
        Map<String, Object> g = jdbc.queryForMap("SELECT * FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", before);
        assertThat(g).containsEntry("TARGET_TABLE_NM", "PRD_STYLE");
        assertThat(g.get("BEFORE_VALUE_JSON").toString()).contains("울 카디건");
        assertThat(g.get("AFTER_VALUE_JSON").toString()).contains("울 카디건 2");
        long after1 = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        as(MD, () -> styles.updateBasic(MD, id, rv + 1, new Basic("울 카디건 2", CARDIGAN, "UNISEX", null, null, null, null, MD, null, null, null, null, null, null)));
        assertThat(max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG")).isEqualTo(after1);
    }

    // ---------------------------------------------------------------- 파는 상품의 사이즈 안내 (사이즈수정 A)

    @Test
    @DisplayName("사이즈 안내 수정: 문구 한 칸만 바뀌고 앞뒤 문구와 고친 사람, 시각이 변경 기록에 남는다. 같은 문구는 기록하지 않고, 167자를 넘거나 옛 행 버전이면 거절")
    void sizeNotice() {
        String rest = "SELECT JSON_OBJECT('m', SIZE_MEASUREMENT_OVERRIDE_JSON, 'd', DISPLAY_YN, 's', SORT_SN, 'b', BARCODE_NO, 'e', EXTRA_PRICE_AMT, 'x', BOX_SIZE_CD) FROM PRD_SKU WHERE SKU_ID = 9";
        String before = jdbc.queryForObject("SELECT SIZE_NOTICE_CN FROM PRD_SKU WHERE SKU_ID = 9", String.class), others = jdbc.queryForObject(rest, String.class);
        long v = skuVer(9);
        assertThat(as(MD, () -> styles.updateSizeNotice(9, v, "  Runs 2cm shorter.  ")).rowVer()).isEqualTo(v + 1);
        assertThat(jdbc.queryForObject("SELECT CONCAT(SIZE_NOTICE_CN, '/', ROW_VER, '/', UPDATED_BY) FROM PRD_SKU WHERE SKU_ID = 9", String.class)).isEqualTo("Runs 2cm shorter./" + (v + 1) + "/7");
        assertThat(jdbc.queryForObject(rest, String.class)).isEqualTo(others);
        Map<String, Object> log = jdbc.queryForMap("SELECT * FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);   // 한 행뿐
        assertThat(log).containsEntry("TARGET_TABLE_NM", "PRD_SKU").containsEntry("TARGET_ROW_ID", 9L).containsEntry("CREATED_BY", "7");
        assertThat(log.toString()).contains(before, "Runs 2cm shorter.", "SIZE_NOTICE_CN").doesNotContain("SIZE_MEASUREMENT_OVERRIDE_JSON");
        assertThat(log.get("LOGGED_AT").toString()).startsWith(NOW.toLocalDate().toString());

        assertThat(as(MD, () -> styles.updateSizeNotice(9, v + 1, "Runs 2cm shorter.")).rowVer()).isEqualTo(v + 1);
        assertThatThrownBy(() -> as(MD, () -> styles.updateSizeNotice(9, v, "Old"))).isInstanceOf(com.shop.common.persistence.RowVersionConflictException.class);
        assertError(() -> as(MD, () -> styles.updateSizeNotice(9, v + 1, "a".repeat(168))), ErrorCode.STYLE_INPUT_INVALID);
        as(MD, () -> styles.updateSizeNotice(9, v + 1, " "));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_SKU WHERE SKU_ID = 9 AND SIZE_NOTICE_CN IS NULL", Integer.class)).isEqualTo(1);
        long draftSku = jdbc.queryForObject("SELECT MAX(k.SKU_ID) FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID WHERE c.STYLE_ID = ?", Long.class, draft(null));
        assertError(() -> as(MD, () -> styles.updateSizeNotice(draftSku, 0, "New")), ErrorCode.STYLE_NOT_EDITABLE);   // 승인 전은 SKU 편집에서
    }

    @Test
    @DisplayName("동시성: 두 관리자가 같은 SKU의 사이즈 안내를 함께 고치면 한 명만 되고 다른 한 명은 행 버전 충돌. 변경 기록도 하나")
    void sizeNoticeTogether() throws Exception {
        long v = skuVer(9);
        List<String> r = run2(() -> noticeOutcome(MD, v, "First"), () -> noticeOutcome(12, v, "Second"));
        assertThat(r).containsExactlyInAnyOrder("OK", "CONFLICT");
        assertThat(skuVer(9)).isEqualTo(v + 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", Integer.class, maxChange)).isEqualTo(1);
    }

    private String noticeOutcome(long admin, long rowVer, String text) {
        try {
            as(admin, () -> styles.updateSizeNotice(9, rowVer, text));
            return "OK";
        } catch (com.shop.common.persistence.RowVersionConflictException e) {
            return "CONFLICT";
        }
    }

    private long skuVer(long id) { return jdbc.queryForObject("SELECT ROW_VER FROM PRD_SKU WHERE SKU_ID = ?", Long.class, id); }

    // ---------------------------------------------------------------- HTTP (IM-275 A)

    @Test
    @DisplayName("HTTP: 작성 권한 MD의 판매 중지 200·단종 403·삭제 403, 담당 브랜드 밖 403, 세트 구성 조회 200")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : ADMINS)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        Login kim = login("md.kim", 7);
        mvc.perform(kim.with(post("/api/admin/styles/4/sale-status")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\": \"SUSPEND\", \"reasonCd\": \"QUALITY_ISSUE\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saleStatusCd").value("SUSPENDED"));
        mvc.perform(kim.with(post("/api/admin/styles/4/sale-status")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\": \"DISCONTINUE\", \"reasonCd\": \"SEASON_END\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(kim.with(delete("/api/admin/styles/4")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(kim.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/admin/skus/6/set-components")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        Login choi = login("md.choi", 12);
        mvc.perform(choi.with(post("/api/admin/skus/7/sale-status")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\": \"SUSPEND\", \"reasonCd\": \"QUALITY_ISSUE\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        // 사이즈 안내 (사이즈수정 A): 담당 브랜드 밖 403, 다른 칸을 함께 보내면 400이고 아무것도 바뀌지 않음
        String notice = "/api/admin/skus/9/size-notice", old = jdbc.queryForObject("SELECT SIZE_NOTICE_CN FROM PRD_SKU WHERE SKU_ID = 9", String.class);
        long ver = skuVer(9);
        mvc.perform(choi.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(notice)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rowVer\": " + ver + ", \"sizeNotice\": \"x\"}")).andExpect(status().isForbidden());
        for (String extra : List.of("\"sizeMeasurementOverride\": {}", "\"displayYn\": \"N\"", "\"itemNotice\": {}", "\"countryOfOriginCd\": \"KR\""))
            mvc.perform(kim.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(notice)).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"rowVer\": " + ver + ", \"sizeNotice\": \"x\", " + extra + "}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STYLE_INPUT_INVALID"));
        assertThat(jdbc.queryForObject("SELECT SIZE_NOTICE_CN FROM PRD_SKU WHERE SKU_ID = 9", String.class)).isEqualTo(old);
        assertThat(saleStatus("PRD_SKU", "SKU_ID", 7)).isEqualTo("ON_SALE");
        // 된 작업만 1행씩, 거절된 요청은 남지 않음 (STB-85)
        assertThat(actionLogs()).containsExactly("STATUS_CHANGE PRD_STYLE 판매 상태 변경");
        assertThat(jdbc.queryForObject("SELECT CONCAT(TARGET_ROW_ID, ' ', REFERENCE_JSON->>'$.\"동작\"', ' ', REFERENCE_JSON->>'$.\"사유코드\"') FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?",
                String.class, maxAction)).isEqualTo("4 SUSPEND QUALITY_ISSUE");
        mvc.perform(kim.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(notice)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rowVer\": " + ver + ", \"sizeNotice\": \"Runs short.\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.rowVer").value(ver + 1));
        assertThat(actionLogs()).hasSize(2).last().asString().contains("사이즈 안내 수정");
    }

    /** 이 시험이 남긴 관리자 작업 로그: 유형, 대상 테이블, 작업 (STB-85) */
    private List<String> actionLogs() {
        return jdbc.queryForList("SELECT CONCAT(ACTION_TYPE_CD, ' ', TARGET_TABLE_NM, ' ', REFERENCE_JSON->>'$.\"작업\"') FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID",
                String.class, maxAction);
    }

    // ---------------------------------------------------------------- 도우미

    /** 작성 중 스타일 + 컬러 1 + SKU 1 + 상세 콘텐츠 */
    private long draft(LocalDateTime sale) {
        Created c = as(MD, () -> styles.create(MD, BRAND, SEASON, basic(sale)));
        Saved nv = as(MD, () -> styles.addColor(MD, c.styleId(), new ColorInput(3L, null, "네이비", null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null)));
        as(MD, () -> styles.addSku(MD, nv.id(), new SkuInput("M", null, null, null, null, null, null, null, null, null, null, null, null, null)));
        as(MD, () -> styles.updateContent(MD, c.styleId(), new ContentInput(0, "(주)모노웨이브", null, "[\"KR\"]", null, "{\"소재\": \"울 100%\"}", null,
                "{\"M\": {\"총장\": 64}}", null, null, null, null, null, null, null, null, null, null,
                null, null, null, "{\"CLOSURE_TYPE\": \"BUTTON\"}", null, null, null, null, null, null)));
        return c.styleId();
    }

    private static Basic basic(LocalDateTime saleStart) {
        return new Basic("울 카디건", CARDIGAN, "UNISEX", null, null, null, null, MD, saleStart, null, null, null, null, null);
    }

    private static SetComponentService.Line line(long sku, int piece, int qty, String nm) {
        return new SetComponentService.Line(sku, qty, piece, piece == 1 ? "TOP" : "BOTTOM", null, null, null, null, null, null, null, nm, piece,
                null, null, null);
    }

    private static SetComponentService.Line fromRow(Map<String, Object> r, String displayNm) {
        return new SetComponentService.Line(l(r.get("COMPONENT_SKU_ID")), (int) l(r.get("COMPONENT_QTY")), (int) l(r.get("PIECE_SN")),
                (String) r.get("COMPONENT_ROLE_CD"), (String) r.get("BREAKDOWN_LABEL_ACTION_CD"), (String) r.get("BREAKDOWN_LABEL_POSITION_CN"),
                (String) r.get("REPACK_LABEL_ACTION_CD"), i(r.get("BREAKDOWN_WORK_SORT_SN")), i(r.get("REPACK_WORK_SORT_SN")),
                (String) r.get("BREAKDOWN_WORK_INSTRUCTION_CN"), (String) r.get("REPACK_WORK_INSTRUCTION_CN"), displayNm, i(r.get("COMPONENT_DISPLAY_SORT_SN")),
                (String) r.get("COMPONENT_PURCHASE_LINK_YN"), (String) r.get("SET_PURCHASE_LINK_YN"),
                r.get("COMPONENT_PREVIEW_STYLE_MEDIA_ID") == null ? null : l(r.get("COMPONENT_PREVIEW_STYLE_MEDIA_ID")));
    }

    private static Integer i(Object o) {
        return o == null ? null : ((Number) o).intValue();
    }

    private String saleStatus(String table, String pk, long id) {
        return jdbc.queryForObject("SELECT SALE_STATUS_CD FROM " + table + " WHERE " + pk + " = ?", String.class, id);
    }

    private Map<String, Object> lastHist(String table, long id) {
        return jdbc.queryForMap("SELECT * FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = ? AND TARGET_ROW_ID = ? ORDER BY STATUS_HIST_ID DESC LIMIT 1", table, id);
    }

    private void restoreRows(String table, String pk, List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            List<String> cols = r.keySet().stream().filter(c -> !c.equals(pk)).toList();
            List<Object> args = new ArrayList<>();
            cols.forEach(c -> args.add(r.get(c)));
            args.add(r.get(pk));
            jdbc.update("UPDATE " + table + " SET " + cols.stream().map(c -> c + " = ?").collect(Collectors.joining(", ")) + " WHERE " + pk + " = ?", args.toArray());
        }
    }

    private void insert(String table, Map<String, Object> r) {
        jdbc.update("INSERT INTO " + table + " (" + String.join(", ", r.keySet()) + ") VALUES (" + r.keySet().stream().map(c -> "?").collect(Collectors.joining(", "))
                + ")", r.values().toArray());
    }

    private static <T> T as(long admin, Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(admin), work);
    }

    private static String outcome(Runnable r) {
        try {
            r.run();
            return "OK";
        } catch (BusinessException e) {
            return e.code().name();
        }
    }

    private static <T> List<T> run2(Callable<T> a, Callable<T> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<T> fa = ex.submit(() -> { go.await(); return a.call(); });
            Future<T> fb = ex.submit(() -> { go.await(); return b.call(); });
            go.countDown();
            return List.of(fa.get(60, TimeUnit.SECONDS), fb.get(60, TimeUnit.SECONDS));
        } finally {
            ex.shutdownNow();
        }
    }

    private static BusinessException assertError(Runnable r, ErrorCode code) {
        try {
            r.run();
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return e;
        }
        throw new AssertionError("오류가 나지 않음: " + code);
    }

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login(String loginId, long adminId) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}")).andExpect(status().isNoContent());
        return l;
    }

    private static String phone(long id) {
        return String.format("0109000%04d", id);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    private Map<String, Object> style(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_STYLE WHERE STYLE_ID = ?", id);
    }

    private static long l(Object o) {
        return ((Number) o).longValue();
    }
}
