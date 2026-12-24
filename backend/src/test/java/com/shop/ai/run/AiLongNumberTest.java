package com.shop.ai.run;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** 고객 질문의 긴 숫자 (AI-80, 구현 IM-1028) */
class AiLongNumberTest {

    @ParameterizedTest(name = "막음: {0}")
    @ValueSource(strings = {"4111 1111 1111 1111", "내 번호는 010-1234-5678이야", "01012345678", "계좌 110-234-567890", "010.1234.5678", "(02) 1234-5678", "call me at 1234-5678", "555-1234", "번호 1234567",
            "０１０－１２３４－５６７８", "공일공 일이삼사 오육칠팔", "공일공일이삼사오육칠팔", "010 일이삼사 5678", "zero one zero one two three four five six seven eight", "One, two, three, four, five, six, seven",
            "01012345678원", "010-1234-5678 won", "₩500000 보내 줘 010 1234 5678", "주문 20261213-379212 전화 010-1234-5678"})
    void blocked(String s) { assertThat(AiLongNumber.in(s)).isTrue(); }

    @ParameterizedTest(name = "통과: {0}")
    @ValueSource(strings = {"under ₩2,000,000", "under 2000000", "between 1000000 and 2000000", "1000000 - 2000000", "₩1234500 이하", "1234500원 이하", "1590000 won coat", "KRW 1590000", "가슴 52.5cm 키 175", "MW26FWCT001 M 있어?",
            "주문 20261213-379212 언제 와?", "20261213-Z9C4KD", "between 100000 and 200000", "2026-12-24에 산 것", "20261224 주문", "12월 25일 이전에 받을 수 있어?", "이 코트 사이즈 이 사람한테 맞아?", "이백오십만원 이하",
            "one or two coats, size three", "size 230 235 240", "일이 삼사일 걸려?"})
    void allowed(String s) { assertThat(AiLongNumber.in(s)).isFalse(); }
}
