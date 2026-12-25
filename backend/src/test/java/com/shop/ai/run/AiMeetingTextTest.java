package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AiMeetingTextTest {

    @Test
    @DisplayName("총괄의 글에서 가격 결재를 말한 문장만 뺀다. 결제의 승인과 환불, 다른 부분의 문장은 남는다")
    void without() {
        for (String s : List.of("가격 변경 요청은 승인하는 편이 낫습니다.", "PCR-20261209-001은 문제없어 보입니다.", "할인 요청은 통과시켜도 됩니다.", "이 건은 반려가 맞습니다.", "결재를 서두르세요."))
            assertThat(AiMeeting.without("출고가 밀렸습니다. " + s + "\n재고를 확인하세요.")).as(s).isEqualTo("출고가 밀렸습니다. 재고를 확인하세요.");
        for (String s : List.of("결제 승인 결과를 모르는 건이 있습니다.", "카드 승인 뒤 멈춘 주문입니다.", "할인 금액을 뺀 매출입니다.", "MW26FWKN103 재고가 적습니다.")) assertThat(AiMeeting.without(s)).isEqualTo(s);
    }
}
