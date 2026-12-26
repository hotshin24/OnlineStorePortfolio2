package com.shop.stat;

import com.shop.admin.service.AdminAuthorization;
import com.shop.stat.mapper.StatMapper;
import com.shop.stat.service.StatService;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** 홈 요약은 가입만 계산하며 저장/실시간 경계와 권한을 지킨다. */
class StatSummaryReadTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);
    private static final Clock CLOCK = Clock.fixed(TODAY.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    private final StatMapper mapper = mock(StatMapper.class);
    private final AdminAuthorization auth = mock(AdminAuthorization.class);
    private final StatService stats = new StatService(mapper, new StatProperties(366, 366, 92, 500), auth, null, null, CLOCK);

    @Test void aggregatedYesterdayUsesStoredJoinsAndOnlyTodayIsLive() { check(true); }
    @Test void unfinishedYesterdayRecalculatesBothDays() { check(false); }

    private void check(boolean aggregated) {
        when(auth.permissions(1)).thenReturn(List.of("SYS_STAT_MEMBER:READ"));
        when(mapper.aggregated(StatService.JOB_STAT, TODAY.minusDays(1))).thenReturn(aggregated);
        LocalDate live = aggregated ? TODAY : TODAY.minusDays(1);
        LocalDate end = live.minusDays(1);
        when(mapper.findMemberJoins(TODAY.minusDays(1), end)).thenReturn(aggregated ? List.of(row(TODAY.minusDays(1), 7)) : List.of());
        when(mapper.calcMemberJoins(live, TODAY, LocalDateTime.now(CLOCK))).thenReturn(aggregated ? List.of(row(TODAY, 5)) : List.of(row(TODAY.minusDays(1), 7), row(TODAY, 5)));
        assertThat(stats.summary(1)).containsEntry("members", Map.of("today", Map.of("joinCnt", 5L), "yesterday", Map.of("joinCnt", 7L)));
        verify(mapper).findMemberJoins(TODAY.minusDays(1), end);
        verify(mapper).calcMemberJoins(live, TODAY, LocalDateTime.now(CLOCK));
        verify(mapper, never()).calcMembers(any(), any(), any());
        verify(mapper, never()).findMembers(any(), any());
        verify(mapper).aggregated(StatService.JOB_STAT, TODAY.minusDays(1));
        verifyNoMoreInteractions(mapper);
    }

    @Test void noMemberPermissionDoesNotReadMembers() {
        when(auth.permissions(1)).thenReturn(List.of());
        assertThat(stats.summary(1)).containsOnlyKeys("today");
        verifyNoInteractions(mapper);
    }

    @Test void noJoinRowsPreservesZeroCards() {
        when(auth.permissions(1)).thenReturn(List.of("SYS_STAT_MEMBER:READ"));
        assertThat(stats.summary(1)).containsEntry("members", Map.of("today", Map.of("joinCnt", 0L), "yesterday", Map.of("joinCnt", 0L)));
    }

    private static Map<String, Object> row(LocalDate date, long count) {
        return Map.of("STAT_DT", date, "JOIN_CNT", count);
    }
}
