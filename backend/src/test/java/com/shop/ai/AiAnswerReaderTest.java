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

    private static AiAnswer draft(Object notice, String value) {
        Map<String, Object> row = new java.util.HashMap<>(Map.of("styleNo", "MW26FWCT101", "styleNm", "Belted Coat", "designerNote", "A waterproof cashmere dream", "missing", List.of("고시 항목 소재")));
        row.put("notice", notice);
        Outcome o = new Outcome("style_info", null, Map.of(), null, null, null, java.time.LocalDateTime.of(2026, 12, 27, 10, 0), List.of(row), Map.of(), Map.of(), 1, false);
        return AiAnswerReader.read("{\"text\":\"초안입니다.\",\"drafts\":[{\"field\":\"META_DESC\",\"value\":\"" + value + "\"}]}", "", Map.of("r1", o), RULES);
    }

    @Test
    @DisplayName("초안에 등록되지 않은 소재, 나라, 기능의 말이 있으면 지우지 않고 확인할 말을 붙인다. 앞서 적어 둔 문구는 근거가 아니다")
    void draftFacts() {
        Map<String, Object> notice = Map.of("제품 소재", "100% Wool", "제조국", "이탈리아");
        assertThat(draft(notice, "Wool made in Italy").drafts().getFirst().toCheck()).isNull();
        assertThat(draft(notice, "Cashmere blend").drafts().getFirst().toCheck()).containsExactly("cashmere");
        assertThat(draft(notice, "Waterproof, Spain").drafts().getFirst().toCheck()).containsExactly("waterproof", "Spain");
        assertThat(draft(Map.of("제품 소재", "Recycled polyester"), "Recycled polyester").drafts().getFirst().toCheck()).as("고시에 적힌 말").isNull();
    }

    @Test
    @DisplayName("고시의 소재가 비어 있으면 초안을 보이지 않고 채울 항목부터 알린다")
    void noFactsNoDraft() {
        for (Object notice : new Object[]{null, Map.of("제조국", "이탈리아"), Map.of("제품 소재", " ")}) {
            AiAnswer a = draft(notice, "A calm coat");
            assertThat(a.drafts()).isEmpty();
            assertThat(a.text()).contains("소재가 비어", "고시 항목 소재");
        }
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
        Outcome style = new Outcome("style_info", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0), List.of(Map.of("styleNo", "MW26FWCT101", "notice", Map.of("제품 소재", "Wool"))), Map.of(), Map.of(), 1, false);
        AiAnswer a = AiAnswerReader.read("""
                {"text":"초안입니다","drafts":[{"field":"META_DESC","value":"Warm wool coat"},{"field":"META_DESC","value":"This one is far too long to fit"},{"field":"PRICE","value":"x"}],
                 "products":[{"styleNo":"MW26FWCT101","why":"3 colours"},{"styleNo":"MW26FWCT999","why":"x"}]}""", "", Map.of("r2", R2, "r3", style), RULES);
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
    @org.junit.jupiter.api.DisplayName("줄마다 상세 화면 (AI-123): 서버가 번호로 주소를 만든다. 그 메뉴를 볼 수 없거나, 번호의 모양이 다르거나, 재고 대사의 실행 번호면 주소가 없다")
    void rowPaths() {
        var rows = java.util.List.<Map<String, Object>>of(com.shop.ai.tool.AiTool.row("orderNo", "20261209-AB12CD", "runId", 7L), com.shop.ai.tool.AiTool.row("orderNo", "../admin", "runId", 8L));
        java.util.function.BiFunction<String, java.util.List<String>, java.util.List<String>> paths = (tool, menus) -> AiAnswerReader.read("{\"text\":\"확인하세요.\",\"tables\":[{\"ref\":\"r1\",\"title\":\"\",\"columns\":[\"orderNo\"],\"rows\":[0,1]}]}", "",
                Map.of("r1", new com.shop.ai.tool.AiToolGate.Outcome(tool, null, Map.of(), null, null, null, java.time.LocalDateTime.of(2026, 12, 9, 10, 0), rows, Map.of(), Map.of(), 2, false)),
                new AiAnswerReader.Rules(menus, Map.of(), Map.of(), Map.of(), true)).tables().getFirst().rowPaths();
        org.assertj.core.api.Assertions.assertThat(paths.apply("supply_deadlines", java.util.List.of("ORD_ORDER:READ"))).containsExactly("/orders/20261209-AB12CD", null);
        org.assertj.core.api.Assertions.assertThat(paths.apply("batch_runs", java.util.List.of("SYS_BATCH:READ"))).containsExactly("/batches/runs/7", "/batches/runs/8");
        org.assertj.core.api.Assertions.assertThat(paths.apply("recon_runs", java.util.List.of("SYS_BATCH:READ", "INV_STOCK:READ"))).isNull();
        org.assertj.core.api.Assertions.assertThat(paths.apply("supply_deadlines", java.util.List.of("ORD_ORDER:WRITE"))).isNull();
    }

    @Test
    @DisplayName("일반 설명: 사이즈를 권하거나 고객 한 사람에게 하는 말은 빼고, 옷과 모델을 설명하는 글은 둔다 (치수-한계 B)")
    void generalExplanation() {
        Rules general = new Rules(List.of(), Map.of(), Map.of(), Map.of(), false, true);
        Outcome o = new Outcome("product_info", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0), List.of(Map.of("cm", 58, "heightCm", 188, "a", 96, "b", 175)), Map.of(), Map.of(), 1, false);
        java.util.function.Function<String, AiAnswer> r = s -> AiAnswerReader.read("{\"text\":\"" + s + "\"}", "", Map.of("r1", o), general);
        for (String s : List.of("Choose size M.", "Take the M.", "We suggest M.", "Pick a medium.", "Order one size up.", "Size up for a looser look.", "Take your usual size.", "It runs true to size.", "M fits most people.", "M should be fine for you.",
                "For a 96 cm chest, M is a good choice.", "If you are 175 cm tall, L works well.", "You will want an L.", "Most shoppers choose M.", "The cut is relaxed. Go for L.")) assertThat(r.apply(s)).as(s).isNull();
        for (String s : List.of("The model is 188 cm and wears M.", "Size M: chest 58 cm.", "Lay a coat you like flat.", "The relaxed cut leaves room for layers.", "It has a large front pocket.", "The fit is relaxed and the fabric is heavy.")) assertThat(r.apply(s)).as(s).isNotNull();
    }
}
