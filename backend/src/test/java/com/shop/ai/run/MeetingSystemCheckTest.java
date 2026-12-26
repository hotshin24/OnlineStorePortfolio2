package com.shop.ai.run;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class MeetingSystemCheckTest {
    @Test
    void finishedExecutionKeepsUnverifiedCountSeparate() {
        var rows = AiCatalog.checkJobs().stream().map(job -> Map.<String, Object>of(
                "jobCd", job, "status", "성공", "violatedCnt", 0L, "unverifiedCnt", 2L)).toList();
        var result = AiMeeting.check(outcome(rows));
        assertThat(result.finished()).isTrue();
        assertThat(result.doneCnt()).isEqualTo(result.jobCnt());
        assertThat(result.unverifiedCnt()).isEqualTo(rows.size() * 2L);
    }

    @Test
    void missingExecutionIsUnfinished() {
        var result = AiMeeting.check(outcome(List.of()));
        assertThat(result.finished()).isFalse();
        assertThat(result.doneCnt()).isZero();
    }

    private Outcome outcome(List<Map<String, Object>> rows) {
        return new Outcome("batch_runs", null, Map.of(), null, null, null,
                LocalDateTime.of(2026, 12, 26, 12, 0), rows, Map.of(), Map.of(), rows.size(), false);
    }
}
