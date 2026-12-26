package com.shop.ai.run;

import com.shop.ai.agent.AiCatalog;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 고객 사진을 실제 업체에 보내는 스위치. DB와 모델을 쓰지 않는다 */
class PhotoLockTest {

    @Test
    @DisplayName("실제 업체에 이어져 있으면 스위치를 켜기 전에는 사진 도우미만 막는다. 가짜 모델이면 열린다")
    void lock() {
        for (String vendor : new String[]{"ANTHROPIC", "FAKE"}) new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null).definitions(vendor).values().forEach(d -> {
            assertThat(AiRunService.photoLocked(d, false)).as(d.code() + vendor).isEqualTo(d.code().equals("IMAGE_PRODUCT_FINDER") && vendor.equals("ANTHROPIC"));
            assertThat(AiRunService.photoLocked(d, true)).isFalse();
        });
    }
}
