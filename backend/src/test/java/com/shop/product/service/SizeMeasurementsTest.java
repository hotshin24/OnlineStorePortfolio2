package com.shop.product.service;

import com.shop.product.domain.ProductDetail;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 실측 예외 합치기와 제조국 이름 (STB-74, STB-82, PC-148 A). DB 없음 */
class SizeMeasurementsTest {

    private static final String STYLE = "{\"M\":{\"TOTAL_LENGTH\":64,\"CHEST_WIDTH\":52},\"XL\":{\"TOTAL_LENGTH\":68,\"CHEST_WIDTH\":58}}";
    private static final String SET = "{\"1\":{\"M\":{\"TOTAL_LENGTH\":70}},\"2\":{\"M\":{\"TOTAL_LENGTH\":98}}}";

    private static ProductDetail.Color color(String... sizeAndOverride) {
        ProductDetail.Color c = new ProductDetail.Color();
        for (int i = 0; i < sizeAndOverride.length; i += 2) {
            ProductDetail.Sku k = new ProductDetail.Sku();
            k.sizeCd = sizeAndOverride[i];
            k.sizeMeasurementOverrideJson = sizeAndOverride[i + 1];
            c.skus.add(k);
        }
        return c;
    }

    @Test
    @DisplayName("다른 부위만 덮고 나머지는 스타일 값 그대로. 예외가 없거나 값이 같으면 null")
    void single() {
        assertThat(SizeMeasurements.ofColor(STYLE, color("M", null, "XL", "{\"TOTAL_LENGTH\":66}")))
                .isEqualTo("{\"M\":{\"TOTAL_LENGTH\":64,\"CHEST_WIDTH\":52},\"XL\":{\"TOTAL_LENGTH\":66,\"CHEST_WIDTH\":58}}");
        assertThat(SizeMeasurements.ofColor(STYLE, color("M", null, "XL", null))).isNull();
        assertThat(SizeMeasurements.ofColor(STYLE, color("XL", "{\"TOTAL_LENGTH\":68}"))).isNull();
        assertThat(SizeMeasurements.ofColor(null, color("S", "{\"TOTAL_LENGTH\":60}"))).isEqualTo("{\"S\":{\"TOTAL_LENGTH\":60}}");
    }

    @Test
    @DisplayName("세트는 구성품 번호로 나눈 예외만 합치고, 어느 구성품인지 모르는 예외는 쓰지 않는다")
    void set() {
        assertThat(SizeMeasurements.ofColor(SET, color("M", "{\"2\":{\"TOTAL_LENGTH\":96}}")))
                .isEqualTo("{\"1\":{\"M\":{\"TOTAL_LENGTH\":70}},\"2\":{\"M\":{\"TOTAL_LENGTH\":96}}}");
        assertThat(SizeMeasurements.ofColor(SET, color("M", "{\"TOTAL_LENGTH\":96}"))).isNull();
    }

    private static com.shop.product.domain.DisplaySource.Sku sku(long id, long color, String size, String override) {
        var k = new com.shop.product.domain.DisplaySource.Sku();
        k.skuId = id;
        k.styleColorId = color;
        k.sizeCd = size;
        k.displayYn = "Y";
        k.sizeMeasurementOverrideJson = override;
        return k;
    }

    @Test
    @DisplayName("표시 기록 (STB-106): 네이비 XL 66과 크림 XL 68이 둘 다 남고 화면의 컬러별 표와 같다. 다른 컬러가 없으면 전과 같은 모양과 해시")
    void sizeGuide() throws Exception {
        var s = new com.shop.product.domain.DisplaySource.Style();
        s.sizeMeasurementJson = STYLE;
        var navy = sku(1, 11, "XL", "{\"TOTAL_LENGTH\":66}");
        var cream = sku(2, 12, "XL", null);
        DisplayContents.Entry e = DisplayContents.sizeGuide(s, java.util.List.of(navy, cream));
        assertThat(e.schemaVer()).isEqualTo(2);
        var json = DisplayContents.JSON.readTree(e.contentJson());
        assertThat(json.at("/공통/XL/TOTAL_LENGTH").asInt()).isEqualTo(68);
        assertThat(json.at("/컬러별/11/XL/TOTAL_LENGTH").asInt()).isEqualTo(66);
        assertThat(json.at("/컬러별/11/M/CHEST_WIDTH").asInt()).isEqualTo(52);
        assertThat(json.at("/컬러별/12").isMissingNode()).isTrue();
        assertThat(json.at("/컬러별/11")).isEqualTo(DisplayContents.JSON.readTree(SizeMeasurements.ofColor(STYLE, color("XL", "{\"TOTAL_LENGTH\":66}"))));
        assertThat(DisplayContents.sizeGuide(s, java.util.List.of(cream, navy)).hash()).isEqualTo(e.hash());

        DisplayContents.Entry plain = DisplayContents.sizeGuide(s, java.util.List.of(cream));
        assertThat(plain.schemaVer()).isEqualTo(1);
        assertThat(plain.hash()).isEqualTo(DisplayContents.hash(DisplayContents.canonical(DisplayContents.readMap(STYLE)), null));
        assertThat(DisplayContents.sizeGuide(s, java.util.List.of()).hash()).isEqualTo(plain.hash());

        // 공개되지 않은 컬러와 숨긴 사이즈는 기록에 넣지 않는다
        var hidden = sku(3, 11, "M", "{\"TOTAL_LENGTH\":60}");
        hidden.displayYn = "N";
        assertThat(DisplayContents.shownSkus(java.util.List.of(navy, cream, hidden), java.util.Set.of(12L))).containsExactly(cream);
        assertThat(DisplayContents.shownSkus(java.util.List.of(navy, hidden), java.util.Set.of(11L))).containsExactly(navy);

        s.sizeMeasurementJson = null;
        assertThat(DisplayContents.sizeGuide(s, java.util.List.of(cream))).isNull();

        // 옛 모양에서 새 모양으로: 바뀐 항목은 새로 생긴 컬러뿐
        var old = new com.shop.product.domain.DisplaySource.OpenHist();
        old.contentJson = plain.contentJson();
        assertThat(DisplayVersioner.changedKeys(old, e)).isEqualTo("[\"컬러 11\"]");
    }

    @Test
    @DisplayName("화면의 제조국 (STB-107): 아는 코드만 이름으로, 모르는 값과 이미 이름인 값과 고시가 아닌 값은 받은 글자 그대로")
    void countryOnScreen() {
        assertThat(DisplayContents.noticeForScreen("{\"제조국\":\"PT\",\"소재\":\"면\"}")).contains("\"제조국\":\"포르투갈\"", "\"소재\":\"면\"");
        assertThat(DisplayContents.noticeForScreen("{\"제조국\":\"CN, VN\"}")).isEqualTo("{\"제조국\":\"중국, 베트남\"}");
        assertThat(DisplayContents.noticeForScreen("{\"제조국\":\"중국, PT (입고 시기에 따라 다름)\"}")).isEqualTo("{\"제조국\":\"중국, PT (입고 시기에 따라 다름)\"}");
        for (String same : new String[]{"{ \"제조국\": \"포르투갈\" }", "{\"제조국\":\"ZZ\"}", "{\"제조국\":\"pt\"}", "{\"제조국\":\"PTX\"}", "{\"제조국\":\"\"}", "{\"제조국\":7}", "{\"소재\":\"PT\"}", "[]", null})
            assertThat(DisplayContents.noticeForScreen(same)).isEqualTo(same);
    }

    @Test
    @DisplayName("제조국: 전에 이름을 적어 둔 10개는 그대로, 나머지 나라도 한글, 나라 코드가 아니면 적은 그대로")
    void country() {
        String[][] before = {{"KR", "대한민국"}, {"CN", "중국"}, {"VN", "베트남"}, {"IT", "이탈리아"}, {"JP", "일본"}, {"BD", "방글라데시"}, {"ID", "인도네시아"}, {"MM", "미얀마"}, {"TR", "튀르키예"}, {"IN", "인도"}};
        for (String[] b : before) assertThat(DisplayContents.countryNm(b[0])).isEqualTo(b[1]);
        assertThat(DisplayContents.countryNm("PT")).isEqualTo("포르투갈");
        assertThat(DisplayContents.countryNm("FR")).isEqualTo("프랑스");
        for (String c : java.util.Locale.getISOCountries()) assertThat(DisplayContents.countryNm(c)).as(c).containsPattern("[가-힣]");
        assertThat(DisplayContents.countryNm("ZZ")).isEqualTo("ZZ");
        assertThat(DisplayContents.countryNm("kr")).isEqualTo("kr");
        assertThat(DisplayContents.countryNms(java.util.List.of("CN", "VN"))).isEqualTo("중국, 베트남 (입고 시기에 따라 다름)");
        assertThat(DisplayContents.countryNms(java.util.List.of("KR", "KR"))).isEqualTo("대한민국");
    }
}
