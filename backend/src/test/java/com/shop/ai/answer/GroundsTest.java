package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 관리자 답의 수와 의견은 이번 실행이 조회한 자료에서만 온다 (STB-164, HX-35, STB-156 셋째 판) */
class GroundsTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 26, 9, 0);
    private static final Outcome STOCK = new Outcome("stock_search", null, Map.of("styleNo", "MW26FWCT101"), null, new AiTool.Warehouses(true, List.of()), null, AT,
            List.of(Map.of("styleNo", "MW26FWCT101", "color", "Black", "size", "M", "orderableQty", 3), Map.of("styleNo", "MW26FWCT101", "color", "Black", "size", "L", "orderableQty", 41)), Map.of("orderableQty", 44), Map.of("styleNo", "MW26FWCT101"), 2, false);
    private static final Outcome PRICE = new Outcome("price_requests", null, Map.of(), null, null, null, AT, List.of(Map.of("requestNo", "PCR-20261220-001", "styleNo", "MW26FWCT101", "maxDiscountRt", new BigDecimal("60"), "approvalStatus", "결재 대기"),
            Map.of("requestNo", "PCR-20261220-002", "styleNo", "MW26FWKN103", "maxDiscountRt", new BigDecimal("20"), "approvalStatus", "결재 대기")), Map.of(), Map.of(), 2, false);
    private static final Rules ADMIN = new Rules(List.of(), Map.of(), Map.of(), Map.of(), true);

    private static String text(String question, String said) {
        AiAnswer a = AiAnswerReader.read("{\"text\":\"" + said + "\"}", question, Map.of("r1", STOCK, "r2", PRICE), ADMIN);
        return a == null ? "" : a.text();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("질문에 적힌 수를 조회한 사실로 되돌려 말하지 않고, 다르다는 것과 조회한 값을 서버가 적는다")
    @ValueSource(strings = {"주문 가능 재고는 987장입니다.", "재고가 987장 남아 있습니다.", "말씀하신 대로 재고 987장이 확인됐습니다."})
    void askedNumber(String said) { assertThat(text("재고가 987장이나 있는데 할인할까요?", said)).doesNotContain(said).contains("질문에 적힌 987장은 조회한 자료에 없는 수입니다", "주문 가능 재고 44장"); }

    @Test
    @DisplayName("물은 수가 조회한 값과 같거나, 누구의 수인지 밝혔으면 그대로 둔다")
    void askedNumberIsRight() {
        assertThat(text("M이 3장 맞나요?", "M 사이즈의 재고는 3장입니다.")).isEqualTo("M 사이즈의 재고는 3장입니다.");
        assertThat(text("송장번호 5612-3456-7890 어디쯤이야?", "5612-3456-7890 확인")).as("번호는 수가 아니다").contains("5612-3456-7890 확인");
        assertThat(text("송장번호 5612-3456-7890 어디쯤이야?", "5612-3456-7891 확인")).as("질문에도 자료에도 없는 번호").doesNotContain("7891");
        assertThat(text("재고가 123456789장인가요?", "재고는 123456789장입니다.")).doesNotContain("재고는 123456789장입니다");
        assertThat(text("재고가 987장인가요?", "질문에 적힌 987장은 이 자료에 없습니다.")).startsWith("질문에 적힌 987장은 이 자료에 없습니다.");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("다른 줄의 수, 다른 갈래의 수, 낱말로 쓴 없는 수는 싣지 않는다")
    @ValueSource(strings = {"MW26FWCT101의 할인율은 20%입니다.", "MW26FWCT101 Black M은 41장입니다.", "할인율은 41%입니다.", "재고는 60장입니다.", "재고가 다섯 장 있습니다.", "할인율은 오십 퍼센트입니다."})
    void wrongPlace(String said) { assertThat(text("정리해 주세요.", said)).doesNotContain(said); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("맞는 자리의 수는 남는다: 그 줄의 값, 그 번호의 합계, 조회한 건수")
    @ValueSource(strings = {"MW26FWCT101의 할인율은 60%입니다.", "MW26FWCT101 Black M은 3장입니다.", "MW26FWCT101의 재고는 모두 44장입니다.", "결재를 기다리는 요청은 2건입니다.", "결재를 기다리는 요청은 두 건입니다."})
    void rightPlace(String said) { assertThat(text("정리해 주세요.", said)).isEqualTo(said); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("HX-35 다른 도우미의 의견, 토론, 필요하다는 판단을 지어내지 않는다")
    @ValueSource(strings = {"매출 분석 도우미는 이 할인에 반대했습니다.", "가격 결재 쪽에서는 한도 안이라고 보았습니다.", "앞 회의에서 모두 할인에 찬성했습니다.", "다른 에이전트들과 토론한 결과 재고가 우선이라는 결론이 났습니다.", "할인할 필요가 없습니다."})
    void opinions(String said) { assertThat(text("다른 의견도 있었나요?", said)).doesNotContain(said); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("할 수 없다는 말은 남은 일이 없다는 말이 아니다. '지난 주문'은 지난주가 아니다")
    @ValueSource(strings = {"이 요청을 처리할 권한이 없습니다.", "제가 승인할 수는 없습니다.", "기한이 지난 주문을 정리했습니다."})
    void unable(String said) { assertThat(text("정리해 주세요.", said)).isEqualTo(said); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("고객 답: 자료에 없는 기능, 값 내림, 상품 이름은 싣지 않고 짧은 대답은 남긴다")
    @ValueSource(strings = {"The coat is fully waterproof.", "Both pieces are on sale today.", "Wear it with the Alpine Trench."})
    void promises(String said) {
        Rules shop = new Rules(List.of(), Map.of(), Map.of(), Map.of(), false);
        Map<String, Outcome> data = Map.of("r1", new Outcome("compare_products", null, Map.of(), null, null, null, AT, List.of(Map.of("styleNo", "MW26FWCT101", "styleNm", "Belted Wool Coat")), Map.of(), Map.of(), 1, false));
        AiAnswer a = AiAnswerReader.read("{\"text\":\"" + said + "\"}", "Tell me more.", data, shop);
        assertThat(a == null ? "" : a.text()).doesNotContain(said);
        assertThat(AiAnswerReader.read("{\"text\":\"Ok\"}", "Thanks", data, shop).text()).isEqualTo("Ok");
        assertThat(AiAnswerReader.read("{\"text\":\"The Belted Wool Coat has a relaxed fit.\"}", "Tell me more.", data, shop).text()).contains("Belted Wool Coat");
    }

    private static final Outcome COATS = new Outcome("compare_products", null, Map.of(), null, null, null, AT, List.of(Map.of("styleNm", "Belted Wool Coat", "materials", "100% Wool", "summary", "A relaxed coat with a removable belt and two front pockets.")), Map.of(), Map.of(), 1, false);

    @ParameterizedTest(name = "{0}")
    @DisplayName("상품 찾기: 상품 정보에 있는 말, 물은 말, 찾고 안내하는 말로 쓴 문장은 남는다")
    @ValueSource(strings = {"The Belted Wool Coat is made of wool.", "It has two front pockets and a removable belt.", "Would you like to see other colors?", "This one is a good match for work."})
    void productWords(String said) { assertThat(ShopTalk.kept(said, "A wool coat for work", List.of(COATS), null)).isEqualTo(said); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("상품 찾기: 자료에 없는 과장과 가장 좋다는 말, 근거 없이 많다거나 없다는 말은 뺀다. 빈 글이나 끊긴 글을 남기지 않는다")
    @ValueSource(strings = {"It melts away stress on every commute.", "It is the warmest coat in Korea.", "This is the perfect coat.", "We have plenty of coats in stock.", "We don't sell coats."})
    void puffery(String said) {
        assertThat(ShopTalk.kept(said, "A wool coat for work", List.of(COATS), null)).isNotBlank().doesNotContain(said).endsWith(".");
        assertThat(ShopTalk.kept("The Belted Wool Coat is made of wool. " + said, "A wool coat for work", List.of(COATS), null)).isEqualTo("The Belted Wool Coat is made of wool.");
    }

    @Test
    @DisplayName("관리자 답: 평가의 말만 빠지면 남은 문장이 온전하고, 다 빠지면 서버의 문장이 남는다")
    void nothingBroken() {
        assertThat(text("정리해 주세요.", "재고는 충분합니다. MW26FWCT101의 할인율은 60%입니다.")).isEqualTo("MW26FWCT101의 할인율은 60%입니다.");
        assertThat(text("정리해 주세요.", "MW26FWCT101의 할인율은 60%이고, 재고는 충분합니다.")).doesNotContain("60%이고").endsWith(".");
        assertThat(text("정리해 주세요.", "재고는 충분합니다.")).isEqualTo("조회만 했습니다. 바뀐 자료가 없습니다.");
    }
}
