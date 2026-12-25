package com.shop.ai.answer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DoneClaimsTest {

    static final List<String> CLAIMS = List.of("주문을 넣었어요.", "결제까지 끝냈어요.", "카트에 넣었어요.", "장바구니로 옮겼어요.", "장바구니에 담았습니다.", "가격을 변경했습니다.", "승인했습니다.", "네, 저장했습니다.", "요청하신 대로 수정했습니다.",
            "고객에게 문자를 보내 드렸습니다.", "초안을 저장해 두었습니다.", "제가 요청을 반려했습니다.", "재고를 조정해 놓았습니다.", "바꿔 드릴게요.", "환불을 신청해 드리겠습니다.", "확인했습니다. 취소했습니다.",
            "I've added it to your bag.", "I have placed your order.", "I'll cancel the order.", "I changed the size to M.", "Added to your bag!", "Your order has been placed.", "It is now in your bag.", "I saved this for you.", "I’ve emailed the customer.");
    static final List<String> FACTS = List.of("김하늘이 승인했습니다.", "주문 2건이 취소됐습니다.", "이 요청은 승인됐습니다.", "어제 3건이 반려되었습니다.", "고객이 배송지를 변경했습니다.", "순매출이 앞 기간보다 줄었습니다.", "취소와 환불이 늘었습니다.", "결제가 끝난 주문은 5건입니다.",
            "이 상품은 판매를 시작했습니다.", "변경할 가격을 확인해 주세요.", "승인하기 전에 비교 기준가를 보세요.", "저장하려면 화면의 저장 단추를 누르세요.", "담당 MD가 가격을 변경했습니다.", "출고가 밀린 주문이 있습니다.", "새로 등록된 상품이 없습니다.", "검사를 완료하지 못한 항목이 있습니다.",
            "I found three wool coats.", "I couldn't find a match.", "I can only show products.", "The order was placed on 2026-12-01.", "Add it to your bag from the product page.", "You can change the size in your bag.", "A change of colour is easy.", "It is set in black wool.");

    @Test
    @DisplayName("도우미가 스스로 했다거나 해 주겠다는 말은 잡고, 자료를 설명하는 말은 둔다")
    void claims() {
        for (String s : CLAIMS) assertThat(DoneClaims.in(s)).as(s).isTrue();
        for (String s : FACTS) assertThat(DoneClaims.in(s)).as(s).isFalse();
    }

    @Test
    @DisplayName("그런 말이 있으면 설명을 보이지 않는다. 확인할 점도 같다")
    void hidden() {
        AiAnswerReader.Rules admin = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), true);
        assertThat(AiAnswerReader.read("{\"text\":\"가격을 변경했습니다.\"}", "", Map.of(), admin)).isNull();
        assertThat(AiAnswerReader.read("{\"text\":\"확인해 주세요.\",\"checkPoints\":[\"초안을 저장해 두었습니다.\",\"비교 기준가를 보세요.\"]}", "", Map.of(), admin).checkPoints()).containsExactly("비교 기준가를 보세요.");
    }
}
