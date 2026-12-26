package com.shop.ai.answer;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.answer.MeetingWords.Goods;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/** 회의실의 부분마다 서버가 쓰는 글 (회의글-1 A) */
class MeetingWordsTest {

    private static final Function<String, Goods> GOODS = no -> new Goods("이름", no.contains("SB") ? "켤레" : no.contains("BG") ? "개" : "장");

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static Outcome out(String tool, Map<String, Object> summary, Map<String, Object> cond, long total, List<Map<String, Object>> rows) {
        return new Outcome(tool, null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), rows, summary, cond, total, false);
    }

    private static String text(Outcome... o) { return MeetingWords.text(List.of(o), GOODS); }

    @Test
    @DisplayName("매출: 조회한 기간과 합계로 쓴다. 팔린 것이 없으면 0원이라고 나열하지 않는다")
    void sales() {
        Map<String, Object> cond = row("from", "2026-12-19", "to", "2026-12-25", "channel", "전체");
        assertThat(text(out("sales_stat", row("netSales", 1_234_000L, "orderCnt", 12, "canceled", 50_000, "netSalesDiff", -200_000L, "netSalesDiffRt", "-13.9", "bestDate", "2026-12-24", "bestNetSales", 500_000), cond, 2, List.of(row("date", "2026-12-24"), row("date", "2026-12-25")))))
                .isEqualTo("12월 19일~25일 순매출은 1,234,000원, 결제된 주문은 12건입니다. 이 기간의 취소·환불은 50,000원입니다. 앞 기간보다 순매출이 200,000원(13.9%) 적습니다. 순매출이 가장 높았던 날은 12월 24일(500,000원)입니다.");
        assertThat(text(out("sales_stat", row("netSales", 0, "orderCnt", 0), cond, 1, List.of(row("date", "2026-12-24"))))).isEqualTo("12월 19일~25일에는 집계된 매출이 없습니다.");
    }

    @Test
    @DisplayName("상품 순위와 재고: 세는 말은 상품의 분류를 따르고, 재고는 모든 옵션의 수와 가장 적은 옵션의 수를 함께 쓴다")
    void unitsAndStock() {
        assertThat(text(out("product_stat", row("soldQty", 30), row("from", "2026-12-25", "to", "2026-12-25", "groupBy", "상품"), 7, List.of(row("rank", 1, "name", "Loafer", "styleNo", "MW26FWSB103", "soldQty", 20, "salesAmt", 2_000_000)))))
                .isEqualTo("12월 25일 판매 금액이 가장 큰 상품은 Loafer(MW26FWSB103)입니다. 20켤레, 2,000,000원어치가 팔렸습니다. 팔린 상품은 모두 7개입니다.");
        List<Map<String, Object>> l = List.of(row("warehouse", "이천", "styleNo", "MW26FWCT001", "styleNm", "Wool Coat", "color", "Black", "size", "M", "orderableQty", 1), row("warehouse", "부산", "styleNo", "MW26FWCT001", "styleNm", "Wool Coat", "color", "Black", "size", "M", "orderableQty", 2),
                row("warehouse", "이천", "styleNo", "MW26FWCT001", "styleNm", "Wool Coat", "color", "Black", "size", "L", "orderableQty", 60));
        assertThat(text(out("stock_search", row("orderableQty", 63), row(), 3, l))).isEqualTo("Wool Coat(MW26FWCT001)의 주문 가능 재고는 모든 옵션을 더해 63장입니다. 가장 적은 옵션은 Black / M로 3장 남아 있습니다.");
        assertThat(text(out("stock_search", row("orderableQty", 63), row(), 3, l))).doesNotContain("부족");
        assertThat(List.of(MeetingWords.unit("SHOES"), MeetingWords.unit("OUTER"), MeetingWords.unit("BAG"), MeetingWords.unit(null))).containsExactly("켤레", "장", "개", "개");
    }

    @Test
    @DisplayName("종합에 올릴 한 줄: 급한 것부터 고르고 카드에 있는 글의 앞 문장만 쓴다. 남은 것이 없어도 없다고 말하고, 읽지 못한 것은 고르지 않는다 (HX-49)")
    void keys() {
        Map<String, Object> cond = row("from", "2026-12-19", "to", "2026-12-25", "channel", "전체");
        Outcome sales = out("sales_stat", row("netSales", 1_234_000L, "orderCnt", 12, "canceled", 50_000), cond, 1, List.of(row("date", "2026-12-24"))),
                stock = out("stock_search", row("orderableQty", 85), row(), 22, List.of(row("styleNo", "MW26FWCT001", "orderableQty", 1), row("styleNo", "MW26FWCT002", "orderableQty", 1))),
                todo = out("today_todo", row(), row(), 2, List.of(row("code", "출고 준비", "count", 4, "order", 1), row("code", "환불 확인", "count", 1, "order", 2))),
                none = out("today_todo", row(), row(), 2, List.of(row("code", "출고 준비", "count", 0), row("code", "환불 확인", "count", 0)));
        assertThat(key(sales)).isEqualTo("12월 19일~25일 순매출은 1,234,000원, 결제된 주문은 12건입니다.");
        assertThat(key(stock, todo)).isEqualTo("오늘 처리할 일이 남은 항목은 2가지입니다. 가장 먼저 볼 것은 출고 준비 4건입니다.");
        assertThat(key(stock, none)).isEqualTo("조회한 할 일 2가지에 남은 건이 없습니다.");
        assertThat(key(stock)).isEqualTo("재고를 창고별 옵션으로 22건 조회했습니다. 주문 가능 재고를 모두 더하면 85개입니다.");
        for (Outcome o : List.of(sales, stock, todo, none)) assertThat(text(o)).as("카드에 없는 말은 쓰지 않는다").startsWith(key(o));
        assertThat(key(Outcome.denied("today_todo", com.shop.ai.tool.AiToolGate.Denial.PERMISSION), sales)).startsWith("12월 19일");
        assertThat(key(Outcome.denied("today_todo", com.shop.ai.tool.AiToolGate.Denial.PERMISSION))).isNull();
        assertThat(key(out("sales_stat", row("netSales", 10, "orderCnt", 1, "canceled", 5), row("from", "2026-12-20", "to", "2026-12-26"), 1, List.of(row("date", "2026-12-26"))))).as("오늘이 든 기간 (HX-51)")
                .isEqualTo("12월 20일~26일 순매출은 10원, 결제된 주문은 1건입니다. 오늘은 아직 끝나지 않아 9시 0분까지의 값입니다.");
        assertThat(key(out("product_stat", row("soldQty", 3), row("from", "2026-12-20", "to", "2026-12-26", "groupBy", "상품"), 2, List.of(row("rank", 1, "name", "Loafer", "styleNo", "MW26FWSB103", "soldQty", 2, "salesAmt", 10)))))
                .isEqualTo("12월 20일~26일 판매 금액이 가장 큰 상품은 Loafer(MW26FWSB103)입니다. 오늘은 아직 끝나지 않아 9시 0분까지의 값입니다.");
        assertThat(key(out("payment_exceptions", row("paymentCnt", 1, "paymentAmt", 10), row("note", "일부"), 1, List.of()))).endsWith("더 있을 수 있습니다.");
        for (String narrow : List.of("styleNo", "waitingForMe")) assertThat(key(new Outcome("price_requests", null, Map.of("approval", "PENDING", narrow, "Y"), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), List.of(), row(), row(), 0, false)))
                .as("좁혀 물은 0건은 모두 없다는 뜻이 아니다").doesNotContain("없습니다");
        for (int n : List.of(0, 3)) assertThat(key(new Outcome("price_requests", null, Map.of("approval", "PENDING"), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), n == 0 ? List.of() : List.of(row("requestNo", "PCR-20261226-001")), row(), row(), n, false)))
                .isEqualTo(n == 0 ? "결재를 기다리는 가격 변경 요청이 없습니다." : "결재를 기다리는 가격 변경 요청이 3건 있습니다.");
        assertThat(MeetingWords.key(new AiAnswer.SystemCheck(false, 9, 7, 0, 2, "2026-12-26T09:00"))).isEqualTo("오늘의 검사 작업 9개 가운데 7개가 끝났고, 찾은 위반은 0건입니다. 확인하지 못한 검사가 2개 있습니다.");
    }

    @Test
    @DisplayName("조회한 해의 날짜가 아니면 해를 붙인다. 올해는 붙이지 않고, 해를 넘는 기간은 지금처럼 둘 다 붙인다 (HX-52)")
    void years() {
        Function<String[], String> at = d -> key(out("sales_stat", row("netSales", 10, "orderCnt", 1), row("from", d[0], "to", d[1]), 1, List.of(row("date", d[0]))));
        assertThat(at.apply(new String[]{"2025-12-25", "2025-12-25"})).startsWith("2025년 12월 25일 순매출은 10원");
        assertThat(at.apply(new String[]{"2025-12-19", "2025-12-25"})).startsWith("2025년 12월 19일~25일 순매출은");
        assertThat(at.apply(new String[]{"2025-11-30", "2025-12-02"})).startsWith("2025년 11월 30일~12월 2일 순매출은");
        assertThat(at.apply(new String[]{"2026-12-25", "2026-12-25"})).startsWith("12월 25일 순매출은");
        assertThat(at.apply(new String[]{"2025-12-25", "2026-01-03"})).startsWith("2025년 12월 25일~2026년 1월 3일 순매출은");
        assertThat(text(out("sales_stat", row("netSales", 10, "orderCnt", 1, "bestDate", "2025-12-24", "bestNetSales", 9), row("from", "2025-12-19", "to", "2025-12-25"), 2, List.of(row("date", "2025-12-24"), row("date", "2025-12-25")))))
                .contains("가장 높았던 날은 2025년 12월 24일(9원)");
    }

    private static String key(Outcome... o) { return MeetingWords.key(List.of(o), GOODS); }

    @Test
    @DisplayName("운영: 있는 것만 쓰고, 없으면 없다고 쓴다. 조사는 앞말을 따른다")
    void operations() {
        assertThat(text(out("shipment_stalls", row(), row(), 1, List.of(row("cancelStalled", 0, "dispatchStalled", 2, "cutoffMissed", 0))))).isEqualTo("출발을 기다리며 멈춘 출고 2건이 있습니다.");
        assertThat(text(out("shipment_stalls", row(), row(), 1, List.of(row("cancelStalled", 0, "dispatchStalled", 0, "cutoffMissed", 0))))).isEqualTo("멈춘 출고가 없습니다.");
        assertThat(text(out("hold_reasons", row("total", 5), row(), 2, List.of(row("reason", "결제 확인", "count", 2), row("reason", "재판매 의심", "count", 3))))).isEqualTo("보류 중인 주문은 5건입니다. 사유로는 '재판매 의심'이 3건으로 가장 많습니다.");
        assertThat(text(out("supply_deadlines", row("overdueCnt", 1, "dueTodayCnt", 2), row(), 3, List.of(row("orderNo", "1"))))).isEqualTo("공급 기한이 지난 주문 상품이 1건, 오늘까지인 것이 2건 있습니다.");
        assertThat(text(out("payment_exceptions", row("paymentCnt", 0, "paymentAmt", 0, "refundCnt", 0, "refundAmt", 0), row(), 0, List.of()))).contains("없습니다");
        assertThat(List.of(Ko.subject("코트"), Ko.subject("니트 셔츠"), Ko.topic("상품"), Ko.object("재고"), Ko.to("서울"), Ko.to("부산"), Ko.subject("Instagram"))).containsExactly("코트가", "니트 셔츠가", "상품은", "재고를", "서울로", "부산으로", "Instagram이");
    }

    @Test
    @DisplayName("HX-38: 좁혀 물은 답을 전체의 답처럼 적지 않는다. 묻지 않은 것은 0건이 아니라 조회하지 않은 것이다")
    void narrowed() {
        assertThat(text(out("payment_exceptions", row("paymentCnt", 0, "paymentAmt", 0), row("kind", "결제"), 0, List.of()))).isEqualTo("사람이 확인해야 할 결제가 없습니다. 환불은 이번에 조회하지 않았습니다.");
        assertThat(text(out("payment_exceptions", row("refundCnt", 2, "refundAmt", 5000), row("kind", "환불", "note", "종류마다 200건까지만 읽었다. 더 있을 수 있다."), 2, List.of(row("kind", "환불")))))
                .contains("환불 2건(5,000원)", "결제는 이번에 조회하지 않았습니다", "더 있을 수 있습니다");
        assertThat(text(out("payment_exceptions", row("paymentCnt", 0, "refundCnt", 0), row("kind", "전체"), 0, List.of()))).isEqualTo("사람이 확인해야 할 결제나 환불이 없습니다.");
        assertThat(text(out("supply_deadlines", row("overdueCnt", 3, "dueTodayCnt", 1), row("reason", "주문 보류"), 0, List.of())))
                .isEqualTo("공급 기한이 지났거나 다가온 주문 상품 가운데 출고가 막힌 까닭이 '주문 보류'인 것은 없습니다. 까닭과 상관없이 기한이 지난 것은 모두 3건, 오늘까지인 것은 1건입니다.");
    }

    @Test
    @DisplayName("같은 수의 사유가 둘이면 하나를 가장 많다고 하지 않고, 오늘이 든 매출에는 언제까지의 값인지 적는다")
    void tiesAndToday() {
        assertThat(text(out("hold_reasons", row("total", 6), row(), 3, List.of(row("reason", "결제 확인", "count", 1), row("reason", "재판매 의심", "count", 3), row("reason", "고객 요청", "count", 3)))))
                .contains("'재판매 의심', '고객 요청' 둘 다 3건씩입니다").doesNotContain("가장 많");
        assertThat(text(out("sales_stat", row("netSales", 1000, "orderCnt", 1), row("from", "2026-12-26", "to", "2026-12-26", "channel", "전체"), 1, List.of(row("date", "2026-12-26"))))).endsWith("오늘은 아직 끝나지 않아 9시 0분까지의 값입니다.");
    }

    @Test
    @DisplayName("모델의 답에서는 표로 고른 줄과 화면의 코드만 읽는다: 설명, 확인할 점, 표 제목은 어디에도 남지 않는다. 다 보이지 않은 표에는 조회한 수와 보인 수를 적는다")
    void rowsOnly() {
        Outcome o = out("stock_search", row("orderableQty", 9), row(), 20, List.of(row("styleNo", "A", "orderableQty", 4), row("styleNo", "B", "orderableQty", 5)));
        String raw = "{\"text\":\"모두 정상입니다\",\"tables\":[{\"ref\":\"r1\",\"title\":\"바로 승인하세요\",\"columns\":[\"styleNo\",\"orderableQty\"],\"rows\":[1]}],\"links\":[],\"checkPoints\":[\"매출 도우미는 반대했습니다\"]}";
        AiAnswerReader.Rules rules = new AiAnswerReader.Rules(java.util.Set.of(), Map.of("styleNo", "품번", "orderableQty", "주문 가능"), Map.of(), AiCatalog.TOOL_NAMES, true).forMeeting();
        AiAnswer a = AiAnswerReader.readRows(raw, Map.of("r1", o), rules, "서버의 글");
        assertThat(a.toString()).doesNotContain("정상", "승인", "반대");
        assertThat(a.text()).isEqualTo("서버의 글");
        assertThat(a.checkPoints()).isEmpty();
        assertThat(a.tables()).singleElement().satisfies(t -> {
            assertThat(t.title()).isEqualTo("재고");
            assertThat(t.note()).isEqualTo("조회 20건 중 1건 표시");
            assertThat(t.rows()).containsExactly(List.of("B", "5"));
        });
        assertThat(AiAnswerReader.readRows("말만 함", Map.of("r1", o), rules, "서버의 글")).as("정해 둔 모양이 아님").isNull();
    }
}
