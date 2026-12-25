package com.shop.ai;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.answer.AiAnswerReader.DraftField;
import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 마지막 답의 검사 (구현 명세 2장): 자료에 없는 값은 화면에 나가지 않는다. 모델 없음, DB 없음 */
class AiAnswerReaderTest {

    private static final Outcome R1 = new Outcome("supply_deadlines", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0),
            List.of(Map.of("orderNo", "20261201-AB12CD", "dueDt", "2026-12-24", "amount", new BigDecimal("199000")), Map.of("orderNo", "20261202-EF34GH", "dueDt", "2026-12-26", "amount", 84000)),
            Map.of("overdueCnt", 3), Map.of(), 3, true);
    private static final Outcome R2 = new Outcome("find_products", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0),
            List.of(Map.of("styleNo", "MW26FWCT101", "price", 350000)), Map.of(), Map.of(), 1, false);
    private static final Rules RULES = new Rules(List.of("ORD_ORDER:READ"), Map.of("orderNo", "주문번호", "dueDt", "기한"), Map.of("META_DESC", new DraftField("메타 설명", 20)), Map.of("supply_deadlines", "공급 기한"), true);

    private static AiAnswer read(String json) { return AiAnswerReader.read(json, "지난 7일 알려줘", Map.of("r1", R1, "r2", R2), RULES); }

    private static AiAnswer text(String t) { return read("{\"text\":\"" + t + "\"}"); }

    @Test
    @DisplayName("표의 값과 이름표는 서버가 채우고, 모델이 준 것은 자료 번호·줄·칸뿐이다")
    void tablesAreFilledByServer() {
        AiAnswer a = read("""
                {"text":"기한이 지난 주문이 3건입니다.","tables":[{"ref":"r1","title":"지난 주문 2건","columns":["orderNo","dueDt"],"rows":[1,0]}],"links":["SUPPLY_DEADLINES","STOCKS","NOPE"]}""");
        assertThat(a.tables().getFirst().columns()).containsExactly("주문번호", "기한");
        assertThat(a.tables().getFirst().rows()).containsExactly(List.of("20261202-EF34GH", "2026-12-26"), List.of("20261201-AB12CD", "2026-12-24"));
        assertThat(a.tables().getFirst().title()).isEqualTo("지난 주문 2건");
        assertThat(a.links()).as("재고 메뉴 권한이 없고, 없는 화면은 뺀다").extracting(l -> l.path()).containsExactly("/orders/supply-deadlines");
        assertThat(a.sources()).extracting(s -> s.readAt()).containsExactly("2026-12-27T10:00");
        assertThat(a.missingParts()).isEmpty();
    }

    @Test
    @DisplayName("없는 자료 번호·줄·칸을 가리킨 표는 뺀다. 남는 것이 없으면 형식 오류")
    void madeUpReferences() {
        for (String t : List.of("{\"ref\":\"r9\",\"columns\":[\"orderNo\"],\"rows\":[0]}", "{\"ref\":\"r1\",\"columns\":[\"phone\"],\"rows\":[0]}",
                "{\"ref\":\"r1\",\"columns\":[\"orderNo\"],\"rows\":[2]}", "{\"ref\":\"r1\",\"columns\":[\"orderNo\"],\"rows\":[-1]}"))
            assertThat(read("{\"text\":\"보세요\",\"tables\":[" + t + "]}").tables()).as(t).isEmpty();
        assertThat(read("{\"text\":\"주문이 41건입니다\",\"tables\":[{\"ref\":\"r9\",\"columns\":[\"orderNo\"],\"rows\":[0]}]}")).isNull();
    }

    @Test
    @DisplayName("자료나 질문에 있는 숫자와 번호는 되고, 하나라도 없으면 그 글을 뺀다")
    void numbers() {
        for (String ok : List.of("3건 가운데 2건", "₩199,000입니다", "84,000원", "2026년 12월 24일까지", "12-26 기한", "지난 7일 동안", "20261201-AB12CD부터 보세요", "MW26FWCT101", "1. 먼저 확인하세요"))
            assertThat(text(ok)).as(ok).isNotNull();
        for (String no : List.of("4건입니다", "₩199,001", "약 20만 원", "20261201-ZZ99ZZ", "MW26FWCT999", "15% 줄었습니다", "010-1234-5678"))
            assertThat(text(no)).as(no).isNull();
        AiAnswer a = read("{\"text\":\"41건입니다\",\"tables\":[{\"ref\":\"r1\",\"columns\":[\"orderNo\"],\"rows\":[0]}],\"checkPoints\":[\"3건 확인\",\"9건 확인\"]}");
        assertThat(a.text()).isEqualTo("아래 자료를 확인해 주세요.");
        assertThat(a.checkPoints()).containsExactly("3건 확인");
        assertThat(a.missingParts()).containsExactly("확인할 점 일부", "설명");
    }

    @Test
    @DisplayName("정해진 모양이 아니면 형식 오류다: JSON이 아님, 모르는 칸, 글이 없음")
    void malformed() {
        for (String bad : List.of("주문은 3건입니다.", "{\"text\":\"답\",\"html\":\"<script>\"}", "{\"tables\":[]}", "[]", "{\"text\":\"답\",\"links\":\"ORDERS\"}",
                "{\"text\":\"답\",\"tables\":[{\"ref\":\"r1\",\"columns\":[\"orderNo\"],\"rows\":[0],\"values\":[\"x\"]}]}", ""))
            assertThat(read(bad)).as(bad).isNull();
        assertThat(read("```json\n{\"text\":\"답\"}\n```").text()).isEqualTo("답");
    }

    @Test
    @DisplayName("초안은 허용한 칸과 길이만, 상품은 이번에 찾은 품번만 남는다")
    void draftsAndProducts() {
        AiAnswer a = read("""
                {"text":"초안입니다","drafts":[{"field":"META_DESC","value":"Warm wool coat"},{"field":"META_DESC","value":"This one is far too long to fit"},{"field":"PRICE","value":"x"}],
                 "products":[{"styleNo":"MW26FWCT101","why":"3 colours"},{"styleNo":"MW26FWCT999","why":"x"}]}""");
        assertThat(a.drafts()).extracting(d -> d.label() + "=" + d.value()).containsExactly("메타 설명=Warm wool coat");
        assertThat(a.products()).extracting(p -> p.styleNo()).containsExactly("MW26FWCT101");
        assertThat(a.missingParts()).containsExactly("초안 일부");
    }

    @Test
    @DisplayName("E11: 실제로 적용한 조회 기간과 그 날수는 답에 쓸 수 있고, 기간 밖의 날짜나 다른 날수는 안 된다")
    void conditionsAreEvidence() {
        Outcome sales = new Outcome("sales_stat", null, Map.of(), null, null, null, LocalDateTime.of(2027, 1, 30, 10, 0), List.of(Map.of("netSales", 450000)), Map.of("netSales", 450000),
                Map.of("from", "2026-11-29", "to", "2026-12-08", "channel", "전체"), 1, false);
        java.util.function.Function<String, AiAnswer> r = t -> AiAnswerReader.read("{\"text\":\"" + t + "\"}", "매출 알려줘", Map.of("r1", sales), RULES);
        for (String ok : List.of("2026-11-29부터 2026-12-08까지 순매출은 450000원입니다.", "11월 29일부터 12월 8일까지 450,000원", "10일 동안 450,000원"))
            assertThat(r.apply(ok)).as(ok).isNotNull();
        for (String no : List.of("2026-11-28부터 450000원", "14일 동안 450,000원")) assertThat(r.apply(no)).as(no).isNull();
        Outcome odd = new Outcome("sales_stat", null, Map.of(), null, null, null, LocalDateTime.of(2027, 1, 30, 10, 0), List.of(), Map.of(), Map.of("from", "2026-11-29T00:00", "to", "전체"), 0, false);
        assertThat(AiAnswerReader.read("{\"text\":\"자료가 없습니다.\"}", "매출 알려줘", Map.of("r1", odd), RULES)).as("날짜로 읽을 수 없는 조건").isNotNull();
    }

    @Test
    @DisplayName("E10: 출처에는 도구 이름이, 화면 칸에는 화면 이름이 나간다. 묶음 칸을 고른 표는 뺀다")
    void namesInTables() {
        Outcome run = new Outcome("supply_deadlines", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0),
                List.of(Map.of("orderNo", "A1", "screen", "STOCKS", "list", List.of(Map.of("x", 1)))), Map.of(), Map.of(), 1, false);
        java.util.function.Function<String, AiAnswer> r = c -> AiAnswerReader.read("{\"text\":\"보세요\",\"tables\":[{\"ref\":\"r1\",\"columns\":[\"" + c + "\"],\"rows\":[0]}]}", "", Map.of("r1", run), RULES);
        assertThat(r.apply("screen").tables().getFirst().rows()).containsExactly(List.of("재고 목록"));
        assertThat(r.apply("screen").sources()).extracting(s -> s.label()).containsExactly("공급 기한");
        assertThat(r.apply("list").tables()).isEmpty();
    }

    @Test
    @DisplayName("사이즈: 몸 둘레로 견준 답이 맞는다고 말하면 그 글을 빼고 표만 보인다. 여유를 말하는 글과 가진 옷으로 견준 글은 그대로 (AI-114)")
    void noFitVerdictFromBody() {
        for (String on : List.of("BODY", "GARMENT")) {
            Outcome o = new Outcome("closest_size", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0), List.of(Map.of("size", "L", "roomCm", new java.math.BigDecimal("18.0"))), Map.of(), Map.of("measuredOn", on), 1, false);
            for (String said : List.of("Size L will fit you.", "L is the best size for you.", "L 사이즈가 맞습니다.")) {
                AiAnswer a = AiAnswerReader.read("{\"text\":\"" + said + "\",\"tables\":[{\"ref\":\"r1\",\"columns\":[\"size\",\"roomCm\"],\"rows\":[0]}]}", "", Map.of("r1", o), RULES);
                assertThat(a.text().equals(said)).as(on + " " + said).isEqualTo(on.equals("GARMENT"));
                assertThat(a.tables()).hasSize(1);
            }
            assertThat(AiAnswerReader.read("{\"text\":\"Size L leaves 18 cm of room.\"}", "", Map.of("r1", o), RULES).text()).contains("18 cm");
        }
        // 견주지 않고 이어 물은 답("그럼 M이 맞아?")과 확인할 점, 단추의 글도 같다. 상품의 핏을 말하는 것은 괜찮다 (5번이 찾음)
        Rules sizing = new Rules(List.of(), Map.of(), Map.of(), Map.of(), false, true);
        for (String said : List.of("M fits with 4 cm of room.", "It is a good fit.", "Your size is M.", "I'd go with M.", "맞는 편이에요."))
            assertThat(AiAnswerReader.read("{\"text\":\"" + said + "\",\"checkPoints\":[\"" + said + "\"]}", "", Map.of(), sizing)).as(said).isNull();
        assertThat(AiAnswerReader.read("{\"text\":\"It has a relaxed fit.\"}", "", Map.of(), sizing).text()).contains("relaxed fit");
    }
}
