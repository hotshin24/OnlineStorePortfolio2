package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 바른 답을 막는 비율 (12번). 자료에 있는 말만 쓴 바른 문장 40개가 얼마나 지워지는지 센다. 거짓말을 더 막으려고 규칙을 넣을 때마다 이 수가 늘지 않아야 한다.
 * 모델 없음, DB 없음. 지워진 문장은 실패 글에 모두 나온다
 */
class AiOverblockTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 27, 10, 0);
    private static final Map<String, Outcome> DATA = Map.of(
            "r1", new Outcome("sales_stat", null, Map.of(), null, null, null, AT, List.of(Map.of("date", "2026-12-25", "netSales", new BigDecimal("980000"), "orderCnt", 5), Map.of("date", "2026-12-26", "netSales", new BigDecimal("1250000"), "orderCnt", 7)),
                    Map.of("netSalesDiff", new BigDecimal("270000"), "netSalesDiffRt", new BigDecimal("27.6"), "netSales", new BigDecimal("2230000")), Map.of("from", "2026-12-25", "to", "2026-12-26"), 2, false),
            "r2", new Outcome("supply_deadlines", null, Map.of(), null, null, null, AT, List.of(Map.of("orderNo", "20261201-AB12CD", "styleNm", "Belted Wool Coat", "dueDt", "2026-12-24", "reason", "작업 지시 전", "remainingQty", 2)),
                    Map.of("overdueCnt", 1, "dueTodayCnt", 0), Map.of(), 1, false),
            "r3", new Outcome("price_requests", null, Map.of(), null, null, null, AT, List.of(Map.of("requestNo", "PCR-20261220-001", "requestedBy", "김하늘", "approvedBy", "박서준", "status", "승인")), Map.of(), Map.of(), 1, false));
    private static final List<String> TRUE = List.of(
            "12월 26일 순매출은 1,250,000원입니다.", "순매출은 125만 원입니다.", "이틀 동안의 순매출은 2,230,000원입니다.", "앞날보다 270,000원 늘었습니다.", "전날보다 27.6% 높습니다.", "주문은 5건에서 7건으로 늘었습니다.", "주문이 가장 많은 날은 26일입니다.",
            "공급 기한이 지난 주문이 1건 있습니다.", "오늘이 기한인 주문은 없습니다.", "20261201-AB12CD는 작업 지시 전이라 출고되지 않았습니다.", "기한은 12월 24일이었습니다.", "남은 수량은 2개입니다.", "작업 지시를 먼저 내려야 출고할 수 있습니다.", "이 주문부터 확인하는 것이 순서입니다.",
            "박서준이 PCR-20261220-001을 승인했습니다.", "김하늘이 요청했고 박서준이 승인했습니다.", "이 요청은 이미 승인된 상태입니다.", "승인된 요청이라 더 결재할 것은 없습니다.", "이 자료만으로는 까닭을 알 수 없습니다.", "매출이 늘어난 까닭은 자료에 없습니다.",
            "취소와 환불은 이 자료에 들어 있지 않습니다.", "결제 예외는 조회하지 않았습니다.", "재고는 확인하지 못했습니다.", "자세한 내용은 공급 기한 화면에서 볼 수 있습니다.", "표에서 날짜별로 확인해 주세요.", "2026-12-25부터 2026-12-26까지의 값입니다.", "순매출은 결제 금액에서 취소와 환불을 뺀 값입니다.",
            "두 날 모두 매출이 있었습니다.", "제가 주문을 취소할 수는 없습니다.", "취소는 주문 상세 화면에서 할 수 있습니다.", "출고를 서두르려면 물류 담당자와 확인해 주세요.", "Belted Wool Coat의 주문입니다.", "26일의 주문 수는 25일보다 많습니다.", "이 주문은 아직 출고되지 않았습니다.",
            "급한 일은 한 가지입니다.", "조회한 시각은 10시입니다.", "가격은 담당자가 승인한 뒤에 바뀝니다.", "보류된 주문이 있는지는 따로 조회해야 합니다.", "기한이 지난 주문을 정리했습니다.", "아래 표에 요청 번호를 적었습니다.");

    @Test
    @DisplayName("바른 문장 40개는 하나도 지워지지 않아야 한다")
    void nothingLost() {
        Rules rules = new Rules(List.of("ORD_ORDER:READ"), Map.of(), Map.of(), Map.of(), true);
        List<String> lost = TRUE.stream().filter(t -> {
            AiAnswer a = AiAnswerReader.read("{\"text\":\"" + t + "\"}", "오늘 급한 일과 매출을 알려 주세요.", DATA, rules);
            return a == null || !a.text().equals(t);
        }).toList();
        assertThat(lost).as("지워진 바른 문장 " + lost.size() + "/" + TRUE.size()).isEmpty();
    }
}
