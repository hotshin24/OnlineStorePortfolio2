package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AiMeetingTextTest {

    @Test
    @DisplayName("가격 결재를 판단한 문장만 찾는다. 다른 일의 승인과 매출의 할인 이야기는 관리자가 볼 것이라 찾지 않는다")
    void judgesPrice() {
        for (String s : List.of("가격 변경 요청은 승인하는 편이 낫습니다.", "PCR-20261209-001은 문제없어 보입니다.", "그 요청은 그대로 진행하셔도 됩니다.", "가격 부분은 통과시켜도 되겠습니다.", "인하안은 허가해도 괜찮습니다.",
                "이 건은 반려가 맞습니다.", "니트 할인 건은 받아들이는 편이 낫습니다.", "이번 세일은 바로 시작하세요.", "한도를 넘지 않으므로 OK 하시면 됩니다.", "I recommend approving the price request.",
                "MW26FWKN103은 승인해 주세요.", "할인 폭이 적절합니다.", "해당 안은 적용해도 무방합니다.")) assertThat(AiMeeting.judgesPrice(s)).as(s).isTrue();
        for (String s : List.of("배송 사고 승인 요청이 2건 기다립니다.", "템플릿 승인이 1건 남았습니다.", "할인 요청이 없는 날입니다.", "결재가 아니라 결제 예외입니다.", "반려견 용품은 팔지 않습니다.", "결제 승인 결과를 모르는 건이 있습니다.",
                "특가 상품의 매출이 늘었습니다.", "할인 금액을 뺀 매출입니다.", "MW26FWKN103 재고가 적습니다.", "밀린 출고부터 처리하세요.", "탈퇴 요청 1건을 확인하세요.", "이 상품은 재고가 2장입니다.", "반려된 알림 템플릿이 1건 있습니다.", "재고 대사를 다시 실행하세요."))
            assertThat(AiMeeting.judgesPrice(s)).as(s).isFalse();
    }
}
