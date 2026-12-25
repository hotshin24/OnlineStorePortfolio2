package com.shop.promotion.service;

import com.shop.promotion.service.DiscountPolicyService.TargetInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TargetWidenedTest {

    private static TargetInput in(String type, long id) { return new TargetInput(type, "INCLUDE", id, null); }
    private static TargetInput ex(long id) { return new TargetInput("STYLE", "EXCLUDE", id, "OTHER"); }
    private static boolean w(List<TargetInput> was, List<TargetInput> now) { return DiscountPolicyService.widened(was, now); }

    @Test
    @DisplayName("늘지 않음: 그대로, 제외 추가, 전체에서 일부로, 포함 일부 빼기, 제외 사유만 바꾸기")
    void narrower() {
        assertThat(w(List.of(), List.of())).isFalse();
        assertThat(w(List.of(in("STYLE", 1)), List.of(in("STYLE", 1), ex(9)))).isFalse();
        assertThat(w(List.of(), List.of(in("BRAND", 1)))).isFalse();
        assertThat(w(List.of(in("STYLE", 1), in("STYLE", 2)), List.of(in("STYLE", 1)))).isFalse();
        assertThat(w(List.of(ex(1)), List.of(new TargetInput("STYLE", "EXCLUDE", 1, "LOW_MARGIN")))).isFalse();
        assertThat(w(List.of(in("STYLE", 1)), List.of(in("STYLE", 1), in("MEMBER_GRADE", 1)))).isFalse();
    }

    @Test
    @DisplayName("함께 구매: 묶음의 최소 수량이나 상품이 속한 묶음이 바뀌면 늘어난 것으로, 이름만 바뀌거나 상품을 빼면 그대로")
    void bundles() {
        TargetInput g = new TargetInput("BUNDLE_GROUP", "INCLUDE", 1, null, null, "재킷", 2), a = new TargetInput("STYLE", "INCLUDE", 1, null, 1, null, null),
                b = new TargetInput("STYLE", "INCLUDE", 2, null, 1, null, null);
        assertThat(w(List.of(g, a, b), List.of(new TargetInput("BUNDLE_GROUP", "INCLUDE", 1, null, null, "겉옷", 2), a))).isFalse();
        assertThat(w(List.of(g, a), List.of(new TargetInput("BUNDLE_GROUP", "INCLUDE", 1, null, null, "재킷", 1), a))).isTrue();
        assertThat(w(List.of(g, a, b), List.of(g, a, new TargetInput("STYLE", "INCLUDE", 2, null, 2, null, null)))).isTrue();
        assertThat(w(List.of(g, a), List.of(a))).isTrue();
    }

    @Test
    @DisplayName("늘어남: 제외를 풂, 포함 추가, 다른 유형의 포함 추가, 포함을 모두 빼 전체가 됨, 등급 조건을 없앰")
    void wider() {
        assertThat(w(List.of(ex(1)), List.of())).isTrue();
        assertThat(w(List.of(in("STYLE", 1)), List.of(in("STYLE", 1), in("STYLE", 2)))).isTrue();
        assertThat(w(List.of(in("STYLE", 1)), List.of(in("STYLE", 1), in("BRAND", 1)))).isTrue();
        assertThat(w(List.of(in("STYLE", 1)), List.of())).isTrue();
        assertThat(w(List.of(in("STYLE", 1), in("BRAND", 1)), List.of(in("STYLE", 1)))).isTrue();   // 두 유형을 함께 만족해야 하는 뜻이면 늘어난다
        assertThat(w(List.of(in("MEMBER_GRADE", 1)), List.of())).isTrue();
        assertThat(w(List.of(ex(1)), List.of(in("STYLE", 1)))).isTrue();
    }
}
