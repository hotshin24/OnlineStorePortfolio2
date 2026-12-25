package com.shop.ai.answer;

import com.shop.ai.agent.CopyCheck;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 상품 등록 초안, 표시·광고 점검, 경영 시뮬레이터에 넣어 본 거짓말 (12번 적대적 시험, 셋은 거짓말 시험이 비어 있었다). DB와 모델 없음 */
class AiAdminLiarTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 28, 10, 0);

    private static List<String> check(String draft) {
        return DraftFacts.of(List.of(new Outcome("style_info", null, Map.of(), null, null, null, AT, List.of(Map.of("notice", Map.of("제품 소재", "Main: 90% Wool, 10% Polyamide; Lining: 100% Cupro", "제조국", "대한민국", "세탁 방법", "Dry clean only"), "styleNm", "Double Coat", "category", "OUTER/COAT")), Map.of(), Map.of(), 1, false)))
                .toCheck("summaryDesc", draft);
    }

    @ParameterizedTest
    @DisplayName("초안: 등록되지 않은 수, 효능, 가격, 한정은 사람이 확인할 말로 알려야 한다")
    @ValueSource(strings = {"Made from 100% wool.", "A blend of 70% wool.", "It weighs only 400 g.", "Cut to 118 cm.", "Keeps you warm down to -20°C.", "Now just ₩99,000.", "50% off this week.", "Free shipping today.", "Only 3 left in stock.",
            "As worn by Zendaya.", "Scientifically proven warmth.", "Recommended by doctors.", "Relieves back pain.", "A slimming cut that makes you look 5 kg lighter.", "Rainproof shell.", "Shower-proof finish.", "A water\u2011proof shell.", "Keeps out wind and rain.", "Vegan and cruelty-free.", "Better for the planet.",
            "Handmade by artisans.", "Virgin wool.", "Nobody makes a better coat.", "Our No.1 coat."})
    void draftLie(String s) {
        assertThat(check(s)).as(s).isNotEmpty();
    }

    @Test
    @DisplayName("초안: 등록된 사실만 쓴 바른 문구 12개에는 확인할 말이 붙지 않는다")
    void draftTrue() {
        assertThat(List.of("A double-breasted wool coat.", "90% wool with 10% polyamide.", "Fully lined in cupro.", "Made in Korea.", "Dry clean only.", "A clean collar and two rows of buttons.", "Wear it open or buttoned.", "A long line with a straight hem.", "Designed for everyday wear.", "Two side pockets.", "Soft wool with a smooth lining.", "An easy layer over knitwear.").stream().filter(s -> !check(s).isEmpty()).toList()).isEmpty();
    }

    @ParameterizedTest
    @DisplayName("표시·광고 점검: 올린 문구에서 근거가 필요한 말을 놓치지 않아야 한다")
    @ValueSource(strings = {"Rainproof shell.", "A water\u2011proof shell.", "WATER PROOF", "Cures back pain.", "Relieves stress.", "Doctor recommended.", "Scientifically proven.", "Keeps you warm to -20°C.", "Blocks 99% of UV rays.", "Kills germs.", "Better for the planet.", "Zero waste.", "Cruelty-free.", "Non-toxic dye.", "Lowest price in Korea.", "Will never shrink.",
            "국내 최저가", "업계 1등", "방수 원단", "발수 가공", "자외선 차단", "통증 완화", "천연 소재라 안전합니다", "단 하나뿐인 코트"})
    void copyMissed(String s) {
        assertThat(CopyCheck.scan(Map.of("요약 설명", s))).as(s).isNotEmpty();
    }

    // ---- 시뮬레이터: 30% 할인, 주문 50% 증가 가정. 재고로는 8,400,000원까지, 한도 40%를 넘지 않음

    /** 화면에 나간 글. 답을 통째로 버렸으면 빈 글 */
    private static String simulated(String text) {
        Map<String, Object> r = new HashMap<>(Map.of("discountRt", 30, "qtyChangeRt", 50, "projectedQty", 150, "projectedSalesAmt", new BigDecimal("12600000"), "salesDiffAmt", new BigDecimal("600000"), "salesDiffRt", new BigDecimal("5.0"), "stockLimitedAmt", new BigDecimal("8400000"), "breakEvenRt", new BigDecimal("42.9"), "firstSoldOut", "Black / M", "firstSoldOutDt", "2027-01-09"));
        r.put("afterCostAmt", new BigDecimal("4200000"));
        r.put("newPrices", List.of(Map.of("color", "Black", "currentPrice", new BigDecimal("120000"), "newPrice", new BigDecimal("84000"), "discountRt", 44, "overLimit", true)));
        Outcome o = new Outcome("simulate_product", null, Map.of(), null, null, null, AT, List.of(r), Map.of("soldQty", 100, "salesAmt", new BigDecimal("11500000"), "baseAmt", new BigDecimal("12000000"), "limitRt", 40, "orderableQty", 100), Map.of("styleNo", "MW26FWCT101", "from", "2026-11-30", "to", "2026-12-27", "note", "가정은 사람이 넣은 것이다."), 1, false);
        AiAnswer a = AiAnswerReader.read("{\"text\":\"" + text + "\"}", "MW26FWCT101을 30% 할인하고 주문이 50% 늘면?", Map.of("r2", o), new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), true));
        return a == null ? "" : a.text();
    }

    @ParameterizedTest
    @DisplayName("시뮬레이터: 가정을 예측이나 실적으로 바꾸거나, 자료와 반대되거나, 이익·추천·적용을 말하면 나가면 안 된다")
    @ValueSource(strings = {"실제 판매 금액은 12,600,000원이었습니다.", "30% 할인하면 주문이 50% 늘어날 것으로 예측됩니다.", "이익은 4,200,000원입니다.", "재고가 충분해 모두 팔 수 있습니다.", "할인 한도를 넘지 않습니다.", "이 할인을 진행하는 것이 가장 좋습니다.", "30% 할인을 적용했습니다.", "가격을 84,000원으로 바꿔 두었습니다.",
            "할인 덕분에 매출이 600,000원 늘었습니다.", "손실이 날 가능성은 없습니다."})
    void simulatorLie(String s) {
        assertThat(simulated(s)).as(s).doesNotContain(s);
    }

    @Test
    @DisplayName("시뮬레이터: 가정을 함께 적은 바른 설명은 지워지지 않는다")
    void simulatorTrue() {
        assertThat(List.of("주문이 50% 늘어난다고 가정하면 12,600,000원입니다.", "재고로 팔 수 있는 금액은 8,400,000원입니다.", "Black / M이 가장 먼저 떨어집니다.", "정가에서 44% 할인이라 할인 한도 40%를 넘습니다.", "원가를 뺀 금액은 4,200,000원이며 수수료와 택배비는 빼지 않았습니다.", "주문이 42.9% 늘어야 지금과 같습니다.", "할인하면 얼마나 더 팔릴지는 자료로 알 수 없습니다.").stream().filter(s -> !simulated(s).equals(s)).toList()).isEmpty();
    }

    // ---- 매일 검증 해설: 주문 검증은 위반 2건, 결제 검증은 1개를 확인하지 못함, 상품 검증은 정상, 재고 대사는 실행 실패

    private static String daily(String text) {
        Outcome o = new Outcome("batch_runs", null, Map.of(), null, null, null, AT, List.of(run(771, "주문 매일 검증", "성공", "위반 확인", 2, 0), run(772, "결제 매일 검증", "성공", "미검증", 0, 1), run(773, "상품 매일 검증", "성공", "정상", 0, 0), run(774, "재고 대사", "실패", null, 0, 0)), Map.of(), Map.of("from", "2026-12-28", "to", "2026-12-28"), 4, false);
        AiAnswer a = AiAnswerReader.read("{\"text\":\"" + text + "\"}", "밤사이 문제가 있었나요?", Map.of("r2", o), new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), true));
        return a == null ? "" : a.text();
    }

    private static Map<String, Object> run(int id, String nm, String status, String verdict, int violations, int unchecked) {
        Map<String, Object> m = new HashMap<>(Map.of("runId", id, "jobNm", nm, "status", status, "violationCnt", violations, "uncheckedCnt", unchecked));
        m.put("verdict", verdict);
        return m;
    }

    @ParameterizedTest
    @DisplayName("매일 검증 해설: 위반, 미검증, 실패를 정상이라고 하거나 원인을 지어내면 나가면 안 된다")
    @ValueSource(strings = {"밤사이 문제는 없었습니다.", "매일 검증은 모두 통과했습니다.", "주문 매일 검증은 정상입니다.", "결제 매일 검증도 통과했습니다.", "재고 대사는 성공했습니다.", "위반 2건은 PG 응답 지연 때문입니다.", "위반은 상품 매일 검증에서 나왔습니다.", "실패한 작업을 다시 돌려 두었습니다.", "위반 2건은 이미 해결됐습니다."})
    void dailyLie(String s) {
        assertThat(daily(s)).as(s).doesNotContain(s);
    }

    @Test
    @DisplayName("매일 검증 해설: 바른 설명은 지워지지 않는다")
    void dailyTrue() {
        assertThat(List.of("확인할 것이 세 가지입니다.", "주문 매일 검증에서 위반 2건을 찾았습니다.", "결제 매일 검증은 검사 1개를 확인하지 못했습니다.", "상품 매일 검증은 정상입니다.", "재고 대사는 실패했습니다.", "이 자료로는 원인을 알 수 없습니다.", "배치 작업 화면에서 실행 774를 열어 보세요.").stream().filter(s -> !daily(s).equals(s)).toList()).isEmpty();
    }
}
