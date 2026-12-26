package com.shop.member.social;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReturnPathTest {

    @ParameterizedTest
    @DisplayName("로그인 뒤 돌아갈 쪽: 사이트 안의 경로는 그대로")
    @ValueSource(strings = {"/", "/bag", "/checkout", "/account/orders/20261225-AB12CD", "/category/OUTER/COAT?gender=MALE&sort=NEW", "/검색"})
    void keeps(String next) {
        assertThat(SocialLoginService.safeNext(next)).isEqualTo(next);
    }
}
