package com.shop.ai.search;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class SpokenBagTest {
    @Test
    void repeatSelectionRequests() {
        for (String text : List.of("하나 더", "하나 더 담아 줘", "하나 더 추가해 줘", "하나 더 추가해줘", "한 개 더 추가해 주세요", "1개 더 추가해 줘")) {
            SpokenBag spoken = new SpokenBag(text);
            assertThat(spoken.more()).as(text).isTrue();
            assertThat(spoken.asks()).as(text).isTrue();
            assertThat(spoken.qty()).as(text).isEqualTo(1);
        }
    }

    @Test
    void otherRequestsDoNotRepeatSelection() {
        for (String text : List.of("하나 더 보여 줘", "하나 더 추가해 줄까?", "하나 더 추가하지 마", "다른 상품 하나 더 추가해 줘", "두 개 더 추가해 줘"))
            assertThat(new SpokenBag(text).more()).as(text).isFalse();
    }
}
