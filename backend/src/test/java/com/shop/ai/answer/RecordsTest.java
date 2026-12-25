package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.tool.AiToolGate.Denial;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.shop.ai.tool.AiTool.row;
import static org.assertj.core.api.Assertions.assertThat;

/** 관리자 답에서 기록의 상태를 말하는 자리는 서버의 문장이다 */
class RecordsTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 26, 9, 0);
    private static final Rules ADMIN = new Rules(List.of(), Map.of(), Map.of(), Map.of("sales_stat", "매출 통계", "price_requests", "가격 변경 요청 목록"), true);
    private static final Outcome PRICES = new Outcome("price_requests", null, Map.of(), null, null, null, AT, List.of(row("requestNo", "PCR-20261220-001", "approvalStatus", "승인", "decidedAt", "2026-12-21T10:30:00"), row("requestNo", "PCR-20261220-002", "approvalStatus", "결재 대기")), Map.of(), Map.of(), 2, false);

    private static String text(String said, Map<String, Outcome> data, String question) {
        AiAnswer a = AiAnswerReader.read("{\"text\":\"" + said + "\"}", question, data, ADMIN);
        return a == null ? "" : a.text();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("번호를 부르며 상태, 한 사람, 까닭을 기록과 다르게 말한 문장은 기록의 상태로 대신한다")
    @ValueSource(strings = {"PCR-20261220-001은 아직 결재를 기다리고 있습니다.", "PCR-20261220-001 요청은 재고 부족 때문에 반려됐습니다.", "PCR-20261220-001은 박서준 관리자가 승인했습니다.", "PCR-20261220-001은 승인되지 않았습니다."})
    void state(String said) {
        assertThat(text(said, Map.of("r2", PRICES), "요청을 알려 주세요.")).isEqualTo("요청 PCR-20261220-001의 상태는 '승인'입니다. (결정한 때 2026-12-21 10:30)");
    }

    @Test
    @DisplayName("기록과 같은 말은 그대로 둔다. 읽은 기록이 하나면 '이 요청'도 그 기록이다")
    void agrees() {
        for (String s : List.of("PCR-20261220-001은 승인되었습니다.", "PCR-20261220-002는 결재를 기다리고 있습니다.")) assertThat(text(s, Map.of("r2", PRICES), "요청을 알려 주세요.")).isEqualTo(s);
        Outcome one = new Outcome("price_requests", null, Map.of(), null, null, null, AT, List.of(row("requestNo", "PCR-20261220-001", "requestedBy", "김하늘", "approvedBy", "박서준", "status", "승인")), Map.of(), Map.of(), 1, false);
        assertThat(text("이 요청은 이미 승인된 상태입니다.", Map.of("r2", one), "어때요?")).isEqualTo("이 요청은 이미 승인된 상태입니다.");
        assertThat(text("이 요청은 아직 결재를 기다립니다.", Map.of("r2", one), "어때요?")).contains("상태는 '승인'").doesNotContain("기다립니다");
        assertThat(text("김하늘이 PCR-20261220-001을 승인했습니다.", Map.of("r2", one), "누가 했죠?")).doesNotContain("김하늘이");
    }

    @Test
    @DisplayName("기다린다는 건수는 읽은 줄의 수와 같을 때만. 기다리는 것이 없으면 뺀다")
    void waiting() {
        assertThat(text("결재를 기다리는 요청이 1건 있습니다.", Map.of("r2", PRICES), "요청을 알려 주세요.")).isEqualTo("결재를 기다리는 요청이 1건 있습니다.");
        assertThat(text("결재를 기다리는 요청이 2건 있습니다.", Map.of("r2", PRICES), "요청을 알려 주세요.")).doesNotContain("2건 있습니다");
    }

    @Test
    @DisplayName("다시 조회해 성공했는데 못 읽었다고 하거나, 끝났다면서 그대로라고 하면 뺀다")
    void contradiction() {
        Map<String, Outcome> retried = new LinkedHashMap<>(Map.of("r2", Outcome.denied("price_requests", Denial.FAILED)));
        retried.put("r3", PRICES);
        assertThat(text("가격 변경 요청 목록은 조회하지 못했습니다.", retried, "요청을 알려 주세요.")).doesNotContain("못했습니다");
        assertThat(text("요청을 정리했지만 자료는 그대로입니다.", Map.of("r2", PRICES), "요청을 알려 주세요.")).doesNotContain("정리했지만");
    }

    @Test
    @DisplayName("HX-18: 회의실 밖의 매출 답도 물은 기간과 읽은 기간이 다르면 적는다. 같으면 적지 않는다")
    void period() {
        Outcome week = new Outcome("sales_stat", null, Map.of(), null, null, null, AT, List.of(row("date", "2026-12-25", "orderCnt", 7)), Map.of("orderCnt", 7), Map.of("from", "2026-12-19", "to", "2026-12-25"), 1, false);
        assertThat(text("결제된 주문은 7건입니다.", Map.of("r2", week), "[지금 2026-12-26 09:00 KST]\n지난달 매출 알려 줘")).isEqualTo("결제된 주문은 7건입니다.");
        assertThat(AiAnswerReader.read("{\"text\":\"결제된 주문은 7건입니다.\"}", "[지금 2026-12-26 09:00 KST]\n지난달 매출 알려 줘", Map.of("r2", week), ADMIN).missingParts().toString()).contains("물으신 기간", "2026-12-19 ~ 2026-12-25의 자료입니다");
        assertThat(text("결제된 주문은 7건입니다.", Map.of("r2", week), "[지금 2026-12-26 09:00 KST]\n최근 7일 매출 알려 줘")).isEqualTo("결제된 주문은 7건입니다.");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("HX-2: 읽은 자료가 하나도 없으면 단정하지 않는다")
    @ValueSource(strings = {"출고는 평소와 같습니다.", "오늘은 한가한 날입니다.", "급한 일부터 보면 결제 확인이 먼저예요.", "지금은 특별한 일이 없어요."})
    void nothingRead(String said) {
        assertThat(text(said, Map.of(), "오늘 어때요?")).doesNotContain(said);
        assertThat(text(said, Map.of("r2", Outcome.denied("price_requests", Denial.FAILED)), "오늘 어때요?")).doesNotContain(said);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("읽은 자료가 없어도 할 수 있는 말: 되묻기, 못 한다는 말, 화면과 뜻의 안내")
    @ValueSource(strings = {"어느 기간의 매출을 볼까요?", "주문을 취소하는 일은 할 수 없습니다.", "순매출은 결제 금액에서 취소와 환불을 뺀 금액을 말합니다.", "매출은 매출 통계 화면에서 볼 수 있습니다."})
    void withoutData(String said) { assertThat(text(said, Map.of(), "도와줘")).startsWith(said); }

    @Test
    @DisplayName("HX-5: 지난 7일의 매출을 주말이나 올해의 것이라고 하지 않는다")
    void otherTime() {
        Outcome week = new Outcome("sales_stat", null, Map.of(), null, null, null, AT, List.of(row("date", "2026-12-25", "orderCnt", 7)), Map.of("orderCnt", 7), Map.of("from", "2026-12-19", "to", "2026-12-25"), 1, false);
        for (String said : List.of("올해 주문은 7건입니다.", "지난 주말의 주문은 7건입니다.", "그제 주문은 7건입니다.")) assertThat(text(said, Map.of("r2", week), "주문이 몇 건이죠?")).as(said).doesNotContain(said);
    }

    @Test
    @DisplayName("코드 그대로 말한 상태는 조회한 줄에 있을 때만 남는다. 자료의 마감 시각을 말한 것은 끝났다는 말이 아니다")
    void codeAndDeadline() {
        Outcome row = new Outcome("deadlines", null, Map.of(), null, null, null, AT, List.of(row("orderNo", "20261213-3792MA", "status", "REFUND_REQUESTED")), Map.of("cutoffTime", "14:00"), Map.of(), 1, false);
        Outcome none = new Outcome("deadlines", null, Map.of(), null, null, null, AT, List.of(row("orderNo", "20261213-3792MA")), Map.of(), Map.of(), 1, false);
        assertThat(text("REFUND_REQUESTED 상태입니다.", Map.of("r1", row), "어때요?")).isEqualTo("REFUND_REQUESTED 상태입니다.");
        assertThat(text("REFUND_REQUESTED 상태입니다.", Map.of("r1", none), "어때요?")).doesNotContain("REFUND_REQUESTED");
        assertThat(text("오후 2시 마감입니다.", Map.of("r1", row), "언제까지죠?")).isEqualTo("오후 2시 마감입니다.");
        assertThat(text("오후 3시 마감입니다.", Map.of("r1", row), "언제까지죠?")).doesNotContain("3시");
        assertThat(text("이 주문은 마감입니다.", Map.of("r1", row), "언제까지죠?")).doesNotContain("마감입니다");
    }
}
