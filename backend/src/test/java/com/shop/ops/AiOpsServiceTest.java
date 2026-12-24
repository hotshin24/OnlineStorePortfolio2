package com.shop.ops;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 실행 한 건의 시간 나누기 (구현 IM-1054) */
class AiOpsServiceTest {

    private static Map<String, Object> call(String kind, Long duration, int wait) {
        Map<String, Object> m = new HashMap<>();
        m.put("kind", kind);
        m.put("durationMs", duration);
        if ("MODEL".equals(kind)) m.put("waitMs", wait);
        return m;
    }

    @Test
    @DisplayName("모델 호출 시간에서 허가를 기다린 시간을 떼고, 끝나지 않은 호출은 0으로 더하지 않고 따로 센다")
    void times() {
        assertThat(AiOpsService.times(List.of(call("MODEL", 1500L, 300), call("TOOL", 40L, 0), call("TOOL", 60L, 0), call("MODEL", 1000L, 0), call("MODEL", null, 0))))
                .containsEntry("permitWaitMs", 300L).containsEntry("modelMs", 2200L).containsEntry("toolMs", 100L).containsEntry("openCallCnt", 1);
    }
}
