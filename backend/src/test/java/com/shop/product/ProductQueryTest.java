package com.shop.product;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.order.OrderPolicy;
import com.shop.product.domain.ProductDetail;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 고객 상품 목록·상세 (IM-32~IM-37). 테스트 데이터(tools/pdfgen/testdata/rows.py) 위에서 돈다: 1 울 코트 MW26FWCT001, 2 캐시미어 니트 MW26FWKN002,
 * 3~5 파자마 세트·상의·하의. 지금 시각은 2026-12-06 12:00 KST로 고정. 행을 고치는 테스트는 @Transactional로 끝나면 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ProductQueryTest.FixedClock.class})
class ProductQueryTest {

    static final String CH = "X-Sales-Channel";

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(ZonedDateTime.of(2026, 12, 6, 12, 0, 0, 0, kst).toInstant(), kst);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderPolicy orderProps;
    @Autowired com.shop.product.service.ProductOrderService productOrders;
    @Autowired com.shop.product.service.ProductQueryService products;

    private MvcResult detail(String styleNo, String channel) throws Exception {
        return mvc.perform(get("/api/products/" + styleNo).header(CH, channel)).andReturn();
    }

    private static <T> T read(MvcResult r, String path) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), path);
    }

    @Test
    @DisplayName("정한 상품의 카드: 준 순서대로, 없는 상품과 되풀이는 빠지고, 컬러가 맞으면 먼저 고를 컬러를 준다. 틀린 글이나 30개를 넘으면 400")
    void featuredCards() throws Exception {
        String color = jdbc.queryForObject("SELECT k.COLOR_CD FROM PRD_STYLE_COLOR c JOIN PRD_COLOR k ON k.COLOR_ID = c.COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID "
                + "WHERE s.STYLE_NO = 'MW26FWCT001' ORDER BY c.SORT_SN LIMIT 1", String.class);
        MvcResult r = cards("MW26FWKN002:ZZ,NONE999,MW26FWCT001:" + color + ",MW26FWKN002");
        assertThat(ProductQueryTest.<List<String>>read(r, "$[*].styleNo")).containsExactly("MW26FWKN002", "MW26FWCT001");
        assertThat(ProductQueryTest.<Object>read(r, "$[0].featuredStyleColorId")).isNull();
        int featured = read(r, "$[1].featuredStyleColorId");
        assertThat(ProductQueryTest.<List<Integer>>read(r, "$[1].colors[?(@.colorCd == '" + color + "')].styleColorId")).containsExactly(featured);
        assertThat(ProductQueryTest.<Integer>read(r, "$[1].salePriceAmt")).isPositive();
        assertThat(cards("NONE999").getResponse().getContentAsString()).isEqualTo("[]");
        for (String bad : List.of("", "MW26FWCT001:BK:M", "MW26FWCT001,", "%27 OR 1=1", String.join(",", java.util.Collections.nCopies(31, "MW26FWCT001"))))
            assertThat(cards(bad).getResponse().getStatus()).as(bad).isEqualTo(400);
        assertThat(mvc.perform(get("/api/products/cards").header(CH, "PC")).andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    private MvcResult cards(String items) throws Exception { return mvc.perform(get("/api/products/cards").param("items", items).header(CH, "PC")).andReturn(); }

    @Test
    @Transactional
    @DisplayName("HX-81: 모든 컬러를 숨기면 모든 채널의 목록·상세·추천 카드에서 빠지고 하나를 다시 열면 보인다")
    void stylesWithoutVisibleColorsAreHidden() throws Exception {
        String styleNo = "MW26FWCT001";
        for (String channel : List.of("PC", "MOBILE_WEB", "APP")) {
            assertThat(detail(styleNo, channel).getResponse().getStatus()).isEqualTo(200);
        }
        jdbc.update("UPDATE PRD_STYLE_COLOR SET DISPLAY_YN = 'N' WHERE STYLE_ID = 1");
        for (String channel : List.of("PC", "MOBILE_WEB", "APP")) {
            assertThat(detail(styleNo, channel).getResponse().getStatus()).isEqualTo(404);
            MvcResult list = mvc.perform(get("/api/products").header(CH, channel)).andReturn();
            assertThat(list.getResponse().getStatus()).isEqualTo(200);
            assertThat(list.getResponse().getContentAsString()).doesNotContain(styleNo);
            MvcResult featured = mvc.perform(get("/api/products/cards").param("items", styleNo).header(CH, channel)).andReturn();
            assertThat(featured.getResponse().getStatus()).isEqualTo(200);
            assertThat(featured.getResponse().getContentAsString()).isEqualTo("[]");
        }
        jdbc.update("UPDATE PRD_STYLE_COLOR SET DISPLAY_YN = 'Y' WHERE STYLE_COLOR_ID = (SELECT id FROM (SELECT MIN(STYLE_COLOR_ID) id FROM PRD_STYLE_COLOR WHERE STYLE_ID = 1) x)");
        assertThat(detail(styleNo, "PC").getResponse().getStatus()).isEqualTo(200);
        assertThat(cards(styleNo).getResponse().getContentAsString()).contains(styleNo);
    }

    // ---- 상세 ----

    @Test
    @Transactional
    @DisplayName("상세 검색 노출 제목·설명: 관리자가 적은 값, 비었으면 상품명·요약 설명 (구현 IM-857 A)")
    void metaOverride() throws Exception {
        String style = " WHERE STYLE_ID = (SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_NO = 'MW26FWCT001')";
        jdbc.update("UPDATE PRD_STYLE_CONTENT SET META_TITLE_NM = NULL, META_DESC = ' ', SUMMARY_DESC = '울 100% 싱글 코트'" + style);
        MvcResult auto = detail("MW26FWCT001", "PC");
        assertThat((String) read(auto, "$.metaTitle")).isEqualTo(read(auto, "$.styleNm"));
        assertThat((String) read(auto, "$.metaDescription")).isEqualTo("울 100% 싱글 코트");
        jdbc.update("UPDATE PRD_STYLE_CONTENT SET META_TITLE_NM = '울 싱글 코트 남성 겨울', META_DESC = '겨울 출근용 코트'" + style);
        MvcResult own = detail("MW26FWCT001", "PC");
        assertThat((String) read(own, "$.metaTitle")).isEqualTo("울 싱글 코트 남성 겨울");
        assertThat((String) read(own, "$.metaDescription")).isEqualTo("겨울 출근용 코트");
    }

    @Test
    @DisplayName("상세: 보이는 컬러·사이즈·미디어만, 최종가 = 컬러 판매가 + 추가 금액")
    void coatDetail() throws Exception {
        MvcResult r = detail("MW26FWCT001", "PC");
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) read(r, "$.styleNm")).isEqualTo("울 블렌드 싱글 코트");
        assertThat((String) read(r, "$.categoryPathKeyVal")).isEqualTo("OUTER/COAT/SINGLE");
        assertThat((List<String>) read(r, "$.colors[*].colorDisplayNm")).containsExactly("블랙", "크림");
        assertThat((List<String>) read(r, "$.colors[0].skus[*].sizeCd")).containsExactly("M", "L", "XXL");
        assertThat((List<String>) read(r, "$.colors[1].skus[*].sizeCd")).containsExactly("M"); // XS는 숨김 (PC-140 A)
        assertThat(((Number) read(r, "$.colors[0].skus[2].salePriceAmt")).intValue()).isEqualTo(359000 + 5000); // XXL 추가 금액
        assertThat((String) read(r, "$.colors[0].skus[2].saleState")).isEqualTo("ON_SALE"); // XXL은 12-05 10:00 판매 시작
        assertThat((Boolean) read(r, "$.colors[0].skus[2].soldOut")).isTrue(); // 현재고 행이 없어 품절 (IM-41 A)
        assertThat((Boolean) read(r, "$.colors[0].skus[2].purchasable")).isFalse();
        assertThat((Boolean) read(r, "$.colors[0].skus[0].purchasable")).isTrue(); // M: 이천 16 + 부산 1
        assertThat((String) read(r, "$.colors[0].swatchImageUrl")).endsWith("bk_swatch.jpg");
        // 미디어: 삭제한 썸네일 1, 배치 유형 없는 광고·SNS 7~9, 모바일 웹 전용 6은 빠짐
        assertThat((List<Integer>) read(r, "$.media[*].styleMediaId")).containsExactlyInAnyOrder(2, 4, 11);
        assertThat(r.getResponse().getContentAsString()).contains("\"itemNoticeJson\":{").doesNotContain("styleSaleStatusCd");

        MvcResult m = detail("MW26FWCT001", "MOBILE_WEB");
        assertThat((List<Integer>) read(m, "$.media[*].styleMediaId")).contains(6);
    }

    @Test
    @Transactional
    @DisplayName("상세: 진행 중 고시 버전, 가격 종료·그 뒤 가격, 착용 모델 (IM-413 A, IM-418 A)")
    void detailNoticeAndPriceEnd() throws Exception {
        MvcResult r = detail("MW26FWCT001", "PC");
        Long histId = jdbc.queryForObject("SELECT STYLE_DISPLAY_CONTENT_HIST_ID FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = 1 AND STYLE_DISPLAY_CONTENT_TYPE_CD = 'ITEM_NOTICE'"
                + " AND STYLE_COLOR_ID IS NULL AND SKU_ID IS NULL AND DISPLAY_END_AT IS NULL", Long.class);
        assertThat(((Number) read(r, "$.itemNoticeHistId")).longValue()).isEqualTo(histId);
        assertThat((String) read(r, "$.targetGenderCd")).isEqualTo(jdbc.queryForObject("SELECT TARGET_GENDER_CD FROM PRD_STYLE WHERE STYLE_ID = 1", String.class));
        assertThat(r.getResponse().getContentAsString()).contains("\"itemNotice\":{");
        assertThat((Object) read(r, "$.colors[0].priceApplyEndAt")).isNull(); // 종료 없는 가격이면 둘 다 없음
        assertThat((Object) read(r, "$.colors[0].nextSalePriceAmt")).isNull();

        // 블랙 근거 가격 행에 종료를 주면: 스타일 전체 가격이면 스타일 다음 가격, 컬러 특가면 스타일 판매가로 돌아감
        Long ph = jdbc.queryForObject("SELECT CURRENT_PRICE_HIST_ID FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = (SELECT MIN(STYLE_COLOR_ID) FROM PRD_STYLE_COLOR WHERE STYLE_ID = 1)", Long.class);
        jdbc.update("UPDATE PRD_PRICE_HIST SET APPLY_END_AT = '2026-12-14 23:59:59' WHERE PRICE_HIST_ID = ?", ph);
        jdbc.update("UPDATE PRD_STYLE SET NEXT_SALE_PRICE_AMT = 399000, NEXT_PRICE_APPLY_START_AT = '2026-12-15 00:00:00' WHERE STYLE_ID = 1");
        jdbc.update("UPDATE PRD_STYLE_COLOR SET NEXT_SALE_PRICE_AMT = NULL, NEXT_PRICE_APPLY_START_AT = NULL, FITTING_MODEL_HEIGHT_CM_VAL = 185, FITTING_SIZE_CD = 'L' WHERE STYLE_ID = 1");
        r = detail("MW26FWCT001", "PC");
        assertThat((String) read(r, "$.colors[0].priceApplyEndAt")).startsWith("2026-12-14T23:59:59");
        Number expected = jdbc.queryForObject("SELECT CASE WHEN STYLE_COLOR_ID IS NULL THEN 399000 ELSE (SELECT CURRENT_SALE_PRICE_AMT FROM PRD_STYLE WHERE STYLE_ID = 1) END"
                + " FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID = ?", Number.class, ph);
        assertThat(((Number) read(r, "$.colors[0].nextSalePriceAmt")).intValue()).isEqualTo(expected.intValue());
        assertThat((Integer) read(r, "$.colors[0].fittingModelHeightCmVal")).isEqualTo(185);
        assertThat((String) read(r, "$.colors[0].fittingSizeCd")).isEqualTo("L");
    }

    @Test
    @DisplayName("상세: 공개를 내린 컬러와 검수 대기·반려 미디어는 빠진다")
    void knitDetail() throws Exception {
        MvcResult r = detail("MW26FWKN002", "APP");
        assertThat((List<String>) read(r, "$.colors[*].colorDisplayNm")).containsExactly("네이비"); // 크림은 11-17 내림
        assertThat((String) read(r, "$.colors[0].swatchImageUrl")).endsWith("nv_swatch.jpg"); // 교체본 v2는 검수 대기
        assertThat((List<Integer>) read(r, "$.media[*].styleMediaId")).doesNotContain(10, 13);
    }

    @Test
    @Transactional
    @DisplayName("상세: 공개 배치 전·채널 비노출·판매 중지면 404, 없는 품번도 404")
    void hiddenStyles() throws Exception {
        assertThat((String) read(detail("NOPE0000001", "PC"), "$.code")).isEqualTo("PRODUCT_NOT_FOUND");
        jdbc.update("UPDATE PRD_STYLE SET APP_EXPOSURE_YN = 'N' WHERE STYLE_NO = 'MW26FWPJ001'");
        assertThat(detail("MW26FWPJ001", "APP").getResponse().getStatus()).isEqualTo(404);
        assertThat(detail("MW26FWPJ001", "PC").getResponse().getStatus()).isEqualTo(200);
        jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'SUSPENDED' WHERE STYLE_NO = 'MW26FWTS003'");
        assertThat(detail("MW26FWTS003", "PC").getResponse().getStatus()).isEqualTo(404);
        jdbc.update("UPDATE PRD_STYLE SET FIRST_DISPLAYED_AT = NULL WHERE STYLE_NO = 'MW26FWPT004'"); // 공개 시작 배치 전 (PC-304 A)
        assertThat(detail("MW26FWPT004", "PC").getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @Transactional
    @DisplayName("사이즈 판매 상태: 시작 전·중지는 살 수 없다")
    void skuSaleState() throws Exception {
        jdbc.update("UPDATE PRD_SKU SET SALE_START_AT = '2026-12-10 10:00:00' WHERE SKU_ID = 1");
        jdbc.update("UPDATE PRD_SKU SET SALE_STATUS_CD = 'SUSPENDED' WHERE SKU_ID = 2");
        MvcResult r = detail("MW26FWCT001", "PC");
        assertThat((String) read(r, "$.colors[0].skus[0].saleState")).isEqualTo("COMING_SOON");
        assertThat((Boolean) read(r, "$.colors[0].skus[0].purchasable")).isFalse();
        assertThat((String) read(r, "$.colors[0].skus[1].saleState")).isEqualTo("SUSPENDED");
        assertThat((String) read(r, "$.colors[1].skus[0].saleState")).isEqualTo("ON_SALE");
    }

    /** 상세, 장바구니, 주문이 같은 판정을 하는지 보고 그 판정을 돌려준다 (SKU 1) */
    private String saleState() throws Exception {
        String shown = read(detail("MW26FWCT001", "PC"), "$.colors[0].skus[0].saleState");
        assertThat(products.bagSkus(com.shop.common.web.SalesChannel.PC, List.of(1L)).getFirst().saleState).as("장바구니").isEqualTo(shown);
        Throwable refused = org.assertj.core.api.Assertions.catchThrowable(() -> productOrders.requireOrderable(com.shop.common.web.SalesChannel.PC, List.of(1L), java.time.LocalDateTime.of(2026, 12, 6, 12, 0)));
        assertThat(refused == null).as("주문 (화면은 " + shown + ")").isEqualTo("ON_SALE".equals(shown));
        return shown;
    }

    @Test
    @Transactional
    @DisplayName("판매 기간은 상품, 컬러, 사이즈를 모두 만족해야 하고 상세, 장바구니, 목록, 주문의 판정이 같다 (STB-81, PC-126 A, PC-139 A)")
    void salePeriodIsIntersection() throws Exception {
        String style = "UPDATE PRD_STYLE SET SALE_START_AT = ?, SALE_END_AT = ?, DISPLAY_START_AT = '2026-11-01' WHERE STYLE_NO = 'MW26FWCT001'";
        String color = "UPDATE PRD_STYLE_COLOR SET SALE_START_AT = ?, SALE_END_AT = ? WHERE STYLE_COLOR_ID = (SELECT STYLE_COLOR_ID FROM PRD_SKU WHERE SKU_ID = 1)";
        String sku = "UPDATE PRD_SKU SET SALE_START_AT = ?, SALE_END_AT = ? WHERE SKU_ID = 1";
        jdbc.update(style, "2026-11-01", null);
        jdbc.update(color, (Object) null, null);
        jdbc.update(sku, (Object) null, null);
        assertThat(saleState()).as("빈 값은 제한 없음").isEqualTo("ON_SALE");

        jdbc.update(color, "2026-11-01", "2026-12-31");
        jdbc.update(sku, "2026-11-01", "2026-12-31");
        jdbc.update(style, "2026-11-01", "2026-12-06 12:00:00");
        assertThat(saleState()).as("상품 종료를 앞당김").isEqualTo("ENDED");
        assertThat((String) read(detail("MW26FWCT001", "PC"), "$.colors[0].saleState")).isEqualTo("ENDED");
        assertThat(products.list(com.shop.common.web.SalesChannel.PC, null, null, com.shop.product.service.ProductQueryService.Sort.NEW, null, 100).items().stream().filter(p -> p.styleNo.equals("MW26FWCT001"))
                .flatMap(p -> p.colors.stream()).flatMap(c -> c.sizes.stream())).as("목록").isNotEmpty().allMatch(z -> !z.purchasable);
        jdbc.update(style, "2026-12-10", null);
        assertThat(saleState()).as("상품 시작을 늦춤").isEqualTo("COMING_SOON");
        jdbc.update(style, "2026-11-01", null);
        jdbc.update(color, "2026-11-01", "2026-12-06 11:59:59");
        assertThat(saleState()).as("컬러만 끝남").isEqualTo("ENDED");
        jdbc.update(color, (Object) null, null);
        jdbc.update(sku, "2026-12-07", null);
        assertThat(saleState()).as("사이즈만 아직").isEqualTo("COMING_SOON");
    }

    @Test
    @Transactional
    @DisplayName("재고 표시: 모든 창고 합계로 품절, 임계값 이하일 때만 남은 수량, 컬러·스타일·카드는 묶어서 (IM-41 A)")
    void stockDisplay() throws Exception {
        MvcResult r = detail("MW26FWCT001", "PC");
        assertThat((Object) read(r, "$.colors[0].skus[0].remainingQty")).isNull(); // 블랙 M 합계 17 > 5
        assertThat((Boolean) read(r, "$.colors[0].soldOut")).isFalse();
        // 크림 M(현재고 3): 정상 9 − 안전 재고 2 = 7 → 안전 재고 5로 올리면 4개 남음, 9로 올리면 품절
        jdbc.update("UPDATE INV_STOCK SET SAFETY_STOCK_QTY = 5 WHERE STOCK_ID = 3");
        r = detail("MW26FWCT001", "PC");
        assertThat((Integer) read(r, "$.colors[1].skus[0].remainingQty")).isEqualTo(4);
        jdbc.update("UPDATE INV_STOCK SET SAFETY_STOCK_QTY = 9, SOLD_OUT_AT = '2026-12-06 11:00:00' WHERE STOCK_ID = 3");
        r = detail("MW26FWCT001", "PC");
        assertThat((Boolean) read(r, "$.colors[1].skus[0].soldOut")).isTrue();
        assertThat((Boolean) read(r, "$.colors[1].soldOut")).isTrue(); // 크림은 M 하나뿐
        assertThat((Boolean) read(r, "$.soldOut")).isFalse(); // 블랙이 남음
        // 목록 카드: 파자마 상의(SKU 7, 현재고 정상 2 = 안전 재고 2)는 품절, 니트는 판매 중
        MvcResult list = mvc.perform(get("/api/products?category=TOP").header(CH, "PC")).andReturn();
        assertThat((List<Boolean>) read(list, "$.items[*].soldOut")).containsExactly(true, false, false);
    }

    @Test
    @Transactional
    @DisplayName("배송비 조건: 주문 설정값 그대로, 일반·묶음 가능이면 따로 배송비 없음, 단독 배송이나 묶음 불가면 있음 (PC-330 A, IM-166~IM-168 A)")
    void deliveryFee() throws Exception {
        jdbc.update("UPDATE PRD_STYLE_SALE_DETAIL d JOIN PRD_STYLE s ON s.STYLE_ID = d.STYLE_ID"
                + " SET d.DELIVERY_TYPE_CD = 'NORMAL', d.BUNDLE_DELIVERY_YN = 'Y' WHERE s.STYLE_NO = 'MW26FWKN002'");
        jdbc.update("UPDATE PRD_STYLE_SALE_DETAIL d JOIN PRD_STYLE s ON s.STYLE_ID = d.STYLE_ID"
                + " SET d.DELIVERY_TYPE_CD = 'SEPARATE', d.BUNDLE_DELIVERY_YN = 'N' WHERE s.STYLE_NO = 'MW26FWCT001'");
        MvcResult knit = detail("MW26FWKN002", "PC");
        assertThat((Integer) read(knit, "$.deliveryFee.freeShippingThresholdAmt")).isEqualTo(orderProps.freeShippingThreshold().intValue());
        assertThat((Integer) read(knit, "$.deliveryFee.baseDeliveryFeeAmt")).isEqualTo((int) orderProps.baseDeliveryFee());
        assertThat((Integer) read(knit, "$.deliveryFee.returnDeliveryFeeAmt")).isEqualTo((int) orderProps.returnDeliveryFee());
        assertThat((Boolean) read(knit, "$.deliveryFee.remoteAreaExtraFee")).isTrue();
        assertThat((Boolean) read(knit, "$.deliveryFee.separateCharge")).isFalse();
        assertThat((String) read(knit, "$.bundleDeliveryYn")).isEqualTo("Y");
        MvcResult coat = detail("MW26FWCT001", "PC");
        assertThat((String) read(coat, "$.deliveryTypeCd")).isEqualTo("SEPARATE");
        assertThat((Boolean) read(coat, "$.deliveryFee.separateCharge")).isTrue();
        // 테스트 데이터에 없는 경우: 일반 배송이지만 묶음 불가 (PC-298 A 유리병 향수 예)
        jdbc.update("UPDATE PRD_STYLE_SALE_DETAIL d JOIN PRD_STYLE s ON s.STYLE_ID = d.STYLE_ID"
                + " SET d.BUNDLE_DELIVERY_YN = 'N' WHERE s.STYLE_NO = 'MW26FWKN002'");
        assertThat((Boolean) read(detail("MW26FWKN002", "PC"), "$.deliveryFee.separateCharge")).isTrue();
    }

    @Test
    @DisplayName("배송비 조건 값: 설정값이 바뀌면 그대로 따라가고, 무료배송 기준이 없으면 null (IM-167 A)")
    void deliveryFeeValues() {
        ProductDetail.DeliveryFee f = ProductDetail.DeliveryFee.of(70_000L, 3_500, 4_000, "NORMAL", "Y");
        assertThat(f.freeShippingThresholdAmt()).isEqualTo(70_000L);
        assertThat(f.baseDeliveryFeeAmt()).isEqualTo(3_500);
        assertThat(f.returnDeliveryFeeAmt()).isEqualTo(4_000);
        assertThat(f.separateCharge()).isFalse();
        assertThat(ProductDetail.DeliveryFee.of(null, 3_000, 3_000, "NORMAL", "Y").freeShippingThresholdAmt()).isNull();
    }

    @Test
    @DisplayName("판매 채널 헤더가 없으면 400")
    void channelRequired() throws Exception {
        MvcResult r = mvc.perform(get("/api/products/MW26FWCT001")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat((String) read(r, "$.code")).isEqualTo("SALES_CHANNEL_REQUIRED");
    }

    // ---- 목록 ----

    private List<Integer> allPages(String query, int size) throws Exception {
        List<Integer> ids = new ArrayList<>();
        String cursor = null;
        for (int i = 0; i < 10; i++) {
            MvcResult r = mvc.perform(get("/api/products?" + query + "&size=" + size + (cursor == null ? "" : "&cursor=" + cursor)).header(CH, "PC")).andReturn();
            assertThat(r.getResponse().getStatus()).isEqualTo(200);
            List<Integer> page = read(r, "$.items[*].styleId");
            assertThat(page.size()).isLessThanOrEqualTo(size);
            ids.addAll(page);
            cursor = read(r, "$.nextCursor");
            if (cursor == null) return ids;
        }
        throw new AssertionError("페이지가 끝나지 않음");
    }

    @Test
    @DisplayName("목록: 관리 분류 경로 아래 상품을 신상품순으로, 커서로 나눠 읽는다")
    void listByCategory() throws Exception {
        assertThat(allPages("category=TOP", 2)).containsExactly(4, 3, 2); // 파자마 상의·세트(11-01) → 니트(09-01)
        assertThat(allPages("category=TOP/KNIT", 2)).containsExactly(2);
        assertThat(allPages("category=OUTER", 40)).containsExactly(1);
    }

    @Test
    @Transactional
    @DisplayName("목록 개수: 첫 쪽만 조건에 맞는 전체 수, 다음 쪽은 null (IM-396 A)")
    void listTotalCount() throws Exception {
        MvcResult first = mvc.perform(get("/api/products?category=TOP&size=2").header(CH, "PC")).andReturn();
        assertThat((Integer) read(first, "$.totalCnt")).isEqualTo(3);
        String cursor = read(first, "$.nextCursor");
        MvcResult next = mvc.perform(get("/api/products?category=TOP&size=2&cursor=" + cursor).header(CH, "PC")).andReturn();
        assertThat((Object) read(next, "$.totalCnt")).isNull();
        assertThat((Integer) read(mvc.perform(get("/api/products").header(CH, "PC")).andReturn(), "$.totalCnt")).isEqualTo(5);
        jdbc.update("UPDATE PRD_STYLE SET TARGET_GENDER_CD = 'MALE' WHERE STYLE_ID = 2");
        assertThat((Integer) read(mvc.perform(get("/api/products?category=TOP&gender=MALE").header(CH, "PC")).andReturn(), "$.totalCnt")).isEqualTo(1);
        assertThat((Integer) read(mvc.perform(get("/api/products?category=OUTER&gender=MALE").header(CH, "PC")).andReturn(), "$.totalCnt")).isEqualTo(0);
    }

    @Test
    @DisplayName("목록: 낮은 가격순 커서, 카드에 썸네일·컬러칩")
    void listByPrice() throws Exception {
        List<Integer> ids = allPages("sort=PRICE_ASC", 2);
        assertThat(ids).hasSize(5);
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT STYLE_ID FROM PRD_STYLE ORDER BY COALESCE(LOWEST_SALE_PRICE_AMT, CURRENT_SALE_PRICE_AMT), STYLE_ID");
        assertThat(ids).containsExactlyElementsOf(rows.stream().map(m -> ((Number) m.get("STYLE_ID")).intValue()).toList());

        MvcResult r = mvc.perform(get("/api/products?category=OUTER").header(CH, "PC")).andReturn();
        assertThat((String) read(r, "$.items[0].thumbnailUrl")).endsWith("bk_thumb_v2.jpg");
        assertThat((List<String>) read(r, "$.items[0].colors[*].colorDisplayNm")).containsExactly("블랙", "크림");
    }

    @Test
    @DisplayName("목록: 정렬이 다른 커서나 깨진 커서는 400")
    void badCursor() throws Exception {
        MvcResult first = mvc.perform(get("/api/products?size=1").header(CH, "PC")).andReturn();
        String cursor = read(first, "$.nextCursor");
        MvcResult r = mvc.perform(get("/api/products?sort=PRICE_ASC&cursor=" + cursor).header(CH, "PC")).andReturn();
        assertThat((String) read(r, "$.code")).isEqualTo("INVALID_CURSOR");
        assertThat((String) read(mvc.perform(get("/api/products?cursor=zzz").header(CH, "PC")).andReturn(), "$.code")).isEqualTo("INVALID_CURSOR");
    }

    @Test
    @Transactional
    @DisplayName("목록: 성별 조건은 그 성별 상품만, 공용은 조건 없을 때만 (IM-363 B)")
    void listByGender() throws Exception {
        assertThat(allPages("gender=FEMALE", 40)).hasSize(5); // 테스트 데이터 5개 모두 여성
        assertThat(allPages("gender=MALE", 40)).isEmpty();
        jdbc.update("UPDATE PRD_STYLE SET TARGET_GENDER_CD = 'UNISEX' WHERE STYLE_ID = 1");
        jdbc.update("UPDATE PRD_STYLE SET TARGET_GENDER_CD = 'MALE' WHERE STYLE_ID = 2");
        assertThat(allPages("gender=MALE", 40)).containsExactly(2);
        assertThat(allPages("gender=FEMALE", 40)).doesNotContain(1, 2).hasSize(3);
        assertThat(allPages("sort=NEW", 40)).contains(1, 2); // 성별 조건이 없으면 공용도
        assertThat(allPages("category=TOP&gender=MALE", 40)).containsExactly(2);
        assertThat(mvc.perform(get("/api/products?gender=KIDS").header(CH, "PC")).andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("목록 카드 사이즈: 컬러마다 보이는 SKU와 최종가·품절·구매 가능, 판정은 상세와 같다 (IM-356 B)")
    void cardSizes() throws Exception {
        MvcResult r = mvc.perform(get("/api/products?category=OUTER").header(CH, "PC")).andReturn();
        assertThat((List<String>) read(r, "$.items[0].colors[0].sizes[*].sizeCd")).containsExactly("M", "L", "XXL");
        assertThat((List<String>) read(r, "$.items[0].colors[1].sizes[*].sizeCd")).containsExactly("M"); // XS 숨김
        assertThat(((Number) read(r, "$.items[0].colors[0].sizes[2].salePriceAmt")).intValue()).isEqualTo(359000 + 5000);
        assertThat((Boolean) read(r, "$.items[0].colors[0].sizes[2].soldOut")).isTrue();
        assertThat((Boolean) read(r, "$.items[0].colors[0].sizes[2].purchasable")).isFalse();
        assertThat((Boolean) read(r, "$.items[0].colors[0].sizes[0].purchasable")).isTrue();
        assertThat(r.getResponse().getContentAsString()).doesNotContain("saleStatusCd");
        // 상세와 같은 SKU ID
        MvcResult d = detail("MW26FWCT001", "PC");
        assertThat((List<Integer>) read(r, "$.items[0].colors[0].sizes[*].skuId")).isEqualTo(read(d, "$.colors[0].skus[*].skuId"));
    }

    @Test
    @DisplayName("세트 구성 (PC-109 A, PC-157 A): 세트 상세에 확인된 구성품 2개(표시 이름·낱개 링크·품절), 낱개 상세에 그 세트 링크")
    void setLinks() throws Exception {
        MvcResult set = detail("MW26FWPJ001", "PC");
        assertThat(set.getResponse().getStatus()).isEqualTo(200);
        assertThat((Integer) read(set, "$.setComponents.length()")).isEqualTo(2);
        assertThat((List<String>) read(set, "$.setComponents[*].displayNm")).containsExactlyInAnyOrder("긴팔 상의", "밴딩 팬츠");
        assertThat((List<String>) read(set, "$.setComponents[*].linkStyleNo")).containsExactlyInAnyOrder("MW26FWTS003", "MW26FWPT004");
        MvcResult top = detail("MW26FWTS003", "PC");
        assertThat((Integer) read(top, "$.setComponents.length()")).isZero();
        assertThat((String) read(top, "$.partOfSets[0].styleNo")).isEqualTo("MW26FWPJ001");
    }

    @Test
    @Transactional
    @DisplayName("상세 이야기 콘텐츠: STORY_JSON 그대로, STYLE INFO 품번은 보이는 상품만 저장 순서대로 (PC-357 A, IM-438 A·IM-439 B)")
    void detailStory() throws Exception {
        assertThat((Object) read(detail("MW26FWCT001", "PC"), "$.story")).isNull();
        jdbc.update("UPDATE PRD_STYLE_CONTENT SET STORY_JSON = ? WHERE STYLE_ID = 1",
                "{\"keyPoints\": [{\"type\": \"FIT\", \"title\": \"FIT\", \"text\": \"Long length\"}], \"styleInfo\": [\"MW26FWKN002\", \"NOPE0000\", \"MW26FWCT001\"]}");
        MvcResult r = detail("MW26FWCT001", "PC");
        assertThat((String) read(r, "$.story.keyPoints[0].text")).isEqualTo("Long length");
        assertThat((Integer) read(r, "$.storyStyles.length()")).isEqualTo(2);
        assertThat((String) read(r, "$.storyStyles[0].styleNo")).isEqualTo("MW26FWKN002");
        assertThat((Object) read(r, "$.storyStyles[0].categoryNm")).isNotNull();
        assertThat((Object) read(r, "$.storyStyles[0].colorDisplayNm")).isNotNull();
        assertThat((String) read(r, "$.storyStyles[1].styleNo")).isEqualTo("MW26FWCT001");
    }

    @Test
    @DisplayName("장바구니 줄: SKU 목록 → 상품 정보·지금 가격·품절, 보이지 않는 SKU는 빠지고 50개 넘으면 400 (IM-383 A)")
    void bagSkus() throws Exception {
        MvcResult r = mvc.perform(get("/api/products/skus?ids=1,10,999999").header(CH, "PC")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat((Integer) read(r, "$.length()")).isEqualTo(2);
        assertThat((String) read(r, "$[0].styleNo")).isEqualTo("MW26FWCT001");
        assertThat((String) read(r, "$[0].colorCd")).isEqualTo("BK");
        assertThat((String) read(r, "$[0].sizeCd")).isEqualTo("M");
        assertThat((Boolean) read(r, "$[0].purchasable")).isTrue();
        assertThat((Object) read(r, "$[0].salePriceAmt")).isNotNull();
        assertThat((Boolean) read(r, "$[1].soldOut")).isTrue(); // 코트 블랙 XXL: 현재고 행 없음
        assertThat((Boolean) read(r, "$[1].purchasable")).isFalse();
        String many = java.util.stream.IntStream.rangeClosed(1, 51).mapToObj(String::valueOf).collect(java.util.stream.Collectors.joining(","));
        r = mvc.perform(get("/api/products/skus?ids=" + many).header(CH, "PC")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat((String) read(r, "$.code")).isEqualTo("BAG_SKU_LIMIT_EXCEEDED");
    }

    @Test
    @DisplayName("장바구니 쪽: 줄마다 같은 컬러 사이즈 목록(품절 표시)과 배송비·반품 안내 값 (IM-450 A, IM-451 A)")
    void bagSizesAndDeliveryPolicy() throws Exception {
        MvcResult r = mvc.perform(get("/api/products/skus?ids=1").header(CH, "PC")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        java.util.List<String> sizes = read(r, "$[0].sizes[*].sizeCd");
        assertThat(sizes).contains("M", "L", "XXL");                     // 코트 블랙의 보이는 사이즈
        java.util.List<Boolean> xxl = read(r, "$[0].sizes[?(@.sizeCd == 'XXL')].soldOut");
        assertThat(xxl).containsExactly(true);                            // 현재고 행 없음 → 품절
        java.util.List<Boolean> m = read(r, "$[0].sizes[?(@.sizeCd == 'M')].purchasable");
        assertThat(m).containsExactly(true);
        r = mvc.perform(get("/api/products/delivery-policy").header(CH, "PC")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(((Number) read(r, "$.baseDeliveryFeeAmt")).longValue()).isEqualTo(3000L);
        assertThat(((Number) read(r, "$.freeShippingThresholdAmt")).longValue()).isEqualTo(50000L);
        assertThat((Integer) read(r, "$.withdrawalDays")).isEqualTo(7);
    }

    @Test
    @Transactional
    @DisplayName("목록 카드 제품 컷: 보이는 컬러의 메인 이미지, 없으면 null (IM-365 A)")
    void cardHoverImage() throws Exception {
        MvcResult r = mvc.perform(get("/api/products?category=OUTER").header(CH, "PC")).andReturn();
        assertThat((Object) read(r, "$.items[0].hoverImageUrl")).isNull(); // 테스트 데이터에 메인 이미지 없음
        jdbc.update("UPDATE PRD_STYLE_MEDIA SET MEDIA_TYPE_CD = 'MAIN', MALL_DISPLAY_CHANNEL_CD = NULL WHERE STYLE_MEDIA_ID = 6");
        r = mvc.perform(get("/api/products?category=OUTER").header(CH, "PC")).andReturn();
        assertThat((String) read(r, "$.items[0].hoverImageUrl")).endsWith("bk_detail_m.jpg");
        assertThat((String) read(r, "$.items[0].thumbnailUrl")).endsWith("bk_thumb_v2.jpg");
        // 컬러마다: 블랙은 자기 썸네일·제품 컷과 컬러 코드, 크림은 사진이 없어 null (화면이 스타일 값을 씀)
        assertThat((String) read(r, "$.items[0].colors[0].colorCd")).isEqualTo("BK");
        assertThat((String) read(r, "$.items[0].colors[0].thumbnailUrl")).endsWith("bk_thumb_v2.jpg");
        assertThat((String) read(r, "$.items[0].colors[0].hoverImageUrl")).endsWith("bk_detail_m.jpg");
        assertThat((Object) read(r, "$.items[0].colors[1].thumbnailUrl")).isNull();
    }

    // ---- 카테고리 트리 (IM-350 A) ----

    @Test
    @DisplayName("카테고리 트리: 사용 중 대·중·소를 정렬 순으로, 영문 이름과 하위 포함 보이는 스타일 수")
    void categoryTree() throws Exception {
        MvcResult r = mvc.perform(get("/api/categories").header(CH, "PC")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat((List<String>) read(r, "$[*].pathKey")).containsExactly("OUTER", "TOP", "BOTTOM", "DRESS", "SHOES", "BAG", "ACC");
        assertThat((String) read(r, "$[0].name")).isEqualTo("Outer");
        assertThat((String) read(r, "$[0].children[0].children[1].pathKey")).isEqualTo("OUTER/COAT/SINGLE");
        assertThat(((Number) read(r, "$[0].children[0].children[1].styleCnt")).intValue()).isEqualTo(1); // 울 블렌드 싱글 코트
        assertThat(((Number) read(r, "$[0].styleCnt")).intValue()).isEqualTo(1);                       // 대분류는 하위 합계
        assertThat(((Number) read(r, "$[6].styleCnt")).intValue()).isZero();                            // 패션잡화에는 상품 없음
        assertThat(mvc.perform(get("/api/categories")).andReturn().getResponse().getStatus()).isEqualTo(400);
    }
}
