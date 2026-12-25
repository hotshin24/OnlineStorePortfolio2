package com.shop.review;

import com.shop.review.domain.PersonalInfoPatterns;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class PersonalInfoPatternsTest {

    @ParameterizedTest
    @DisplayName("연락처, 계좌, 이메일, 웹 주소 모양은 찾는다 (PM-116 A)")
    @ValueSource(strings = {"010-1234-5678로 연락 주세요", "01012345678", "010 1234 5678", "０１０-１２３４-５６７８", "02-123-4567", "국민 123456-04-123456",
            "me@shop.co.kr", "https://a.b/c", "www.other.com", "other-shop.com 에서 더 싸요"})
    void found(String s) {
        assertThat(PersonalInfoPatterns.found(s)).isTrue();
    }

    @ParameterizedTest
    @DisplayName("키, 사이즈, 날짜, 가격, 소수는 걸리지 않는다")
    @ValueSource(strings = {"키 178에 70kg, M 사이즈가 딱 맞아요", "2026-12-25에 받았어요", "199,000원이면 괜찮아요", "Size 95-100 fits. Loved it.", "어깨 45.5 가슴 52.0",
            "2년째 입어요. 3-4번 빨았어요", "Great coat.I love it"})
    void notFound(String s) {
        assertThat(PersonalInfoPatterns.found(s)).isFalse();
    }
}
