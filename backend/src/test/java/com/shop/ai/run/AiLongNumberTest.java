package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AiLongNumberTest {

    @Test
    @DisplayName("고객 질문의 긴 숫자: 카드·전화·계좌번호 모양은 막고, 가격·치수·품번·주문번호는 막지 않는다")
    void rule() {
        for (String no : List.of("4111 1111 1111 1111", "내 번호는 010-1234-5678이야", "01012345678", "계좌 110-234-567890")) assertThat(AiRunService.hasLongNumber(no)).as(no).isTrue();
        for (String ok : List.of("under ₩2,000,000", "가슴 52.5cm 키 175", "MW26FWCT001 M 있어?", "주문 20261213-379212 언제 와?", "between 100000 and 200000")) assertThat(AiRunService.hasLongNumber(ok)).as(ok).isFalse();
    }
}
