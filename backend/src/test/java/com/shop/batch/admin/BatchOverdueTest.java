package com.shop.batch.admin;

import com.shop.batch.admin.BatchViews.JobView;
import com.shop.batch.admin.BatchViews.RunView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 돌아야 할 때가 지났는가: 배치 감시의 빠진 실행과 같은 기준 (구현 IM-1093). DB 없음 */
class BatchOverdueTest {

    private static final LocalDateTime LAST = LocalDateTime.of(2026, 12, 24, 5, 30);

    private static JobView job() {
        JobView j = new JobView();
        j.useYn = "Y";
        j.piiPurgeYn = "N";
        j.expectedIntervalMinuteCnt = 1440;
        j.lastRun = new RunView();
        j.lastRun.startedAt = LAST;
        return j;
    }

    private static boolean overdue(JobView j, LocalDateTime now) { return BatchAdminService.overdue(j, Duration.ofMinutes(60), now); }

    @Test
    @DisplayName("다음 날 정해진 시각에 여유 60분을 더한 때까지는 늦지 않고, 1초라도 지나면 늦었다")
    void boundary() {
        assertThat(overdue(job(), LAST.plusDays(1).plusMinutes(60))).isFalse();
        assertThat(overdue(job(), LAST.plusDays(1).plusMinutes(60).plusSeconds(1))).isTrue();
    }

    @Test
    @DisplayName("개인정보 파기 작업은 여유가 없고, 다시 켠 작업은 켠 때부터 센다. 멈춰 두었거나 돈 적이 없으면 늦었다고 하지 않는다")
    void exceptions() {
        LocalDateTime late = LAST.plusDays(1).plusMinutes(30);
        JobView pii = job();
        pii.piiPurgeYn = "Y";
        assertThat(overdue(pii, late)).isTrue();
        JobView resumed = job();
        resumed.useStatusChangedAt = LAST.plusHours(20);
        assertThat(overdue(resumed, LAST.plusDays(1).plusHours(10))).isFalse();
        JobView stopped = job();
        stopped.useYn = "N";
        assertThat(overdue(stopped, LAST.plusDays(9))).isFalse();
        JobView never = job();
        never.lastRun = null;
        assertThat(overdue(never, LAST.plusDays(9))).isFalse();
    }
}
