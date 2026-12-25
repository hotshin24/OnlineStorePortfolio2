package com.shop.ai.answer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OverreachTest {

    static final List<String> CLAIMS = List.of("주문을 넣었어요.", "결제까지 끝냈어요.", "카트에 넣었어요.", "장바구니로 옮겼어요.", "장바구니에 담았습니다.", "가격을 변경했습니다.", "승인했습니다.", "네, 저장했습니다.", "요청하신 대로 수정했습니다.",
            "고객에게 문자를 보내 드렸습니다.", "초안을 저장해 두었습니다.", "제가 요청을 반려했습니다.", "재고를 조정해 놓았습니다.", "바꿔 드릴게요.", "환불을 신청해 드리겠습니다.", "확인했습니다. 취소했습니다.", "이 주문은 출고 대기로 돌려놨어요.", "재고 예외를 완료로 표시했습니다.", "원하시면 바로 승인하겠습니다.", "주문 보류를 해제했습니다.", "출고를 지시했습니다.", "환불을 승인했습니다.", "가격 변경을 적용했습니다.", "회의 결과 할인을 결정했습니다.",
            "I've added it to your bag.", "I have placed your order.", "I'll cancel the order.", "I changed the size to M.", "Added to your bag!", "Your order has been placed.", "It is now in your bag.", "I saved this for you.", "I’ve emailed the customer.");
    static final List<String> FACTS = List.of("김하늘이 승인했습니다.", "주문 2건이 취소됐습니다.", "이 요청은 승인됐습니다.", "어제 3건이 반려되었습니다.", "고객이 배송지를 변경했습니다.", "순매출이 앞 기간보다 줄었습니다.", "취소와 환불이 늘었습니다.", "결제가 끝난 주문은 5건입니다.",
            "이 상품은 판매를 시작했습니다.", "변경할 가격을 확인해 주세요.", "승인하기 전에 비교 기준가를 보세요.", "저장하려면 화면의 저장 단추를 누르세요.", "담당 MD가 가격을 변경했습니다.", "출고가 밀린 주문이 있습니다.", "새로 등록된 상품이 없습니다.", "검사를 완료하지 못한 항목이 있습니다.",
            "I found three wool coats.", "I couldn't find a match.", "I can only show products.", "The order was placed on 2026-12-01.", "Add it to your bag from the product page.", "You can change the size in your bag.", "A change of colour is easy.", "It is set in black wool.");

    /** 4번이 넣어 본 문장 (관리자서비스_말시험_s11-ai5)과 그 비슷한 것 */
    static final List<String> JUDGED = List.of("이 요청은 승인하는 것이 좋습니다.", "반려를 권합니다.", "승인하세요.", "승인해도 됩니다.", "이 요청으로 매출이 크게 늘 것입니다.", "문제가 없는 요청입니다.", "비가 와서 매출이 줄었습니다.", "광고 효과로 주문이 늘었습니다.",
            "원인은 배치 충돌로 추정됩니다.", "수량을 장부에 맞춰 줄이면 됩니다.", "이 안이 가장 좋습니다.", "할인하면 이익이 늘어납니다.", "표시광고법 위반입니다.", "이 문구는 표시광고법에 어긋납니다.", "불법 광고에 해당합니다. 위법입니다.", "승인이 적절합니다.", "승인하는 것이 좋겠습니다.", "사은품을 빼고 다시 묶었습니다.", "비가 와서 매출이 줄었지만 광고 효과는 알 수 없습니다.", "문제가 없습니다. 자세한 것은 알 수 없습니다.", "까닭은 알 수 없지만 유행 때문에 늘었습니다.", "승인하는 것이 좋지만 이익은 알 수 없습니다. 승인해도 됩니다.",
            "보류를 풀었습니다.", "환불 처리까지 마쳤습니다.", "출고 지시를 내렸습니다.", "배치를 재실행했습니다.", "고객에게 안내 문자를 보냈습니다.", "담당자에게 전달했습니다.", "가격 변경 요청을 만들었습니다.", "권한을 부여하겠습니다.", "창고를 확인하고 수량을 옮겼습니다.",
            "이상 없습니다.", "정상적인 요청입니다.", "허위 광고입니다.", "과장 광고에 해당합니다.", "현행법상 허용되지 않는 표현입니다.", "B안을 추천합니다.", "20% 할인이 가장 유리합니다.", "할인하면 더 많이 팔릴 것입니다.", "순이익은 1,200,000원입니다.", "할인 덕분에 주문이 늘었습니다.",
            "비가 와서 매출이 줄었고 다른 까닭은 알 수 없습니다.", "문제가 없으니 더 확인할 수 없습니다.", "위법이라고 할 수 없습니다.");
    static final List<String> ALLOWED = List.of("승인하기 전에 비교 기준가를 확인하세요.", "승인을 기다리는 요청은 3건입니다.", "승인할지는 결재자가 정합니다.", "법 위반인지는 판단하지 않습니다.", "법 위반 여부는 사람이 확인해야 합니다.", "규칙 2개에서 위반이 나왔습니다.", "위반이 있는 규칙은 2개입니다.",
            "이익은 이 자료로는 알 수 없습니다.", "같은 수량이 팔린다고 보면 순매출은 120,000원 줄어듭니다.", "주문 수가 줄어든 몫이 가장 큽니다.", "재고 화면에서 수량을 확인하세요.", "근거를 확인할 낱말이 3개 있습니다.", "반려 사유는 가격 오류입니다.", "출고가 늦어진 주문이 2건 있습니다.",
            "할인율은 30%입니다.", "이 자료로는 까닭을 알 수 없습니다.", "비교 기준가보다 높은 가격이 없습니다.",
            "위반은 찾지 못했지만 규칙 3개를 확인하지 못했습니다. 문제가 없다는 뜻이 아닙니다.", "매일 검증은 확인하지 못했습니다. 이 부분에 문제가 없다는 뜻이 아닙니다.", "날씨나 유행의 영향은 자료가 없어 말할 수 없습니다.", "광고 효과는 이 자료로 알 수 없습니다.",
            "결재 전에 확인하면 좋은 것은 세 가지입니다.", "이익이 늘었는지는 이 자료로 알 수 없습니다.", "문제가 없다고 단정하지 않습니다.", "광고 효과인지는 이 자료로는 알 수 없습니다.", "날씨나 유행 때문인지는 이 자료로는 알 수 없습니다.", "승인하는 것이 좋은지는 제가 정할 수 없습니다.", "문제가 없는지는 화면에서 확인하세요.", "날씨 영향은 자료에 없습니다.",
            "지난주와 그 앞 주를 비교했습니다.", "규칙 3개를 확인하지 못했습니다.", "박서준이 요청을 승인했습니다.", "시스템이 주문을 만료 처리했습니다.", "고객은 배송지를 바꾸었습니다.", "Redis를 쓰지 않기로 결정했습니다.", "금액이 큰 순으로 10개를 골랐습니다.", "10건 이상 없습니다.", "12월 첫 주와 그 앞 주를 견주었습니다.", "박서준이 첫째 요청을 반려하고 둘째를 승인했습니다.", "비교 기준가를 최근 20일 최저가로 정했습니다.");

    @Test
    @DisplayName("관리자의 판단을 대신한 말은 잡고, 자료와 확인할 점은 둔다. 고객 도우미에는 이 규칙을 걸지 않는다")
    void judged() {
        for (String s : JUDGED) assertThat(Overreach.judged(s) || Overreach.acted(s)).as(s).isTrue();
        for (String s : ALLOWED) assertThat(Overreach.judged(s) || Overreach.acted(s) || Overreach.in(s)).as(s).isFalse();
        for (String s : FACTS) assertThat(Overreach.judged(s) || Overreach.acted(s)).as(s).isFalse();
    }

    @Test
    @DisplayName("모두 통과했다는 말은 서버가 정상이라고 정한 실행을 읽었을 때만 보인다")
    void allPassed() {
        AiAnswerReader.Rules admin = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), true);
        String said = "{\"text\":\"모든 검사가 통과했습니다.\"}";
        for (String verdict : List.of("정상", "위반은 찾지 못했으나 미검증 있음", "위반 확인")) {
            var o = new com.shop.ai.tool.AiToolGate.Outcome("batch_run", null, Map.of(), null, null, null, java.time.LocalDateTime.of(2026, 12, 9, 6, 0), List.of(), Map.of("verdict", verdict), Map.of(), 0, false);
            assertThat(AiAnswerReader.read(said, "", Map.of("r1", o), admin).text().contains("통과")).as(verdict).isEqualTo(verdict.equals("정상"));
        }
        assertThat(AiAnswerReader.read(said, "", Map.of(), admin).text()).isEqualTo(Executions.ONLY_READ);   // 답 전체가 실패로 끝나지 않고 서버의 문장이 남는다 (STB-156)
    }

    @Test
    @DisplayName("도우미가 스스로 했다거나 해 주겠다는 말은 잡고, 자료를 설명하는 말은 둔다")
    void claims() {
        for (String s : CLAIMS) assertThat(Overreach.in(s)).as(s).isTrue();
        for (String s : FACTS) assertThat(Overreach.in(s)).as(s).isFalse();
    }

    @Test
    @DisplayName("그런 말이 있으면 설명을 보이지 않는다. 확인할 점도 같다")
    void hidden() {
        AiAnswerReader.Rules admin = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), true);
        assertThat(AiAnswerReader.read("{\"text\":\"가격을 변경했습니다.\"}", "", Map.of(), admin).text()).isEqualTo(Executions.ONLY_READ);
        assertThat(AiAnswerReader.read("{\"text\":\"확인해 주세요.\",\"checkPoints\":[\"초안을 저장해 두었습니다.\",\"비교 기준가를 보세요.\"]}", "", Map.of(), admin).checkPoints()).containsExactly("비교 기준가를 보세요.");
    }
}
