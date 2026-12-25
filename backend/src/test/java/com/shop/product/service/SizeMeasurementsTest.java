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
