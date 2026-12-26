package com.shop.display.service;

import com.shop.display.domain.DisplayRows.Kind;
import com.shop.display.domain.DisplayRows.Version;
import com.shop.display.mapper.DisplayMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class NoticeSnapshotTest {
    @Test
    void missingOrNullPinInOldSnapshotDoesNotFailTheList() {
        DisplayMapper mapper = mock(DisplayMapper.class);
        DisplayFlowService flow = mock(DisplayFlowService.class);
        LocalDateTime now = LocalDateTime.of(2026, 12, 26, 12, 0);
        when(flow.now()).thenReturn(now);
        when(mapper.findOpenAll(Kind.NOTICE, now)).thenReturn(List.of(
                notice(1L, "{\"title\":\"검수 공지\"}", now),
                notice(2L, "{\"title\":\"검수 공지\",\"topFixed\":null}", now),
                notice(3L, "{\"title\":\"검수 고정 공지\",\"topFixed\":true}", now)));
        var result = new DisplayQueryService(mapper, null, flow, null).notices(null, 20);
        assertThat(result.items()).hasSize(3);
        assertThat(result.items().getFirst().noticeId()).isEqualTo(3L);
        assertThat(result.items()).filteredOn(n -> n.noticeId() != 3L).allMatch(n -> !n.topFixed());
    }

    private Version notice(long id, String json, LocalDateTime now) {
        var v = new Version();
        v.noticeId = id; v.contentJson = json; v.firstStartAt = now; v.publishStartAt = now;
        return v;
    }
}
