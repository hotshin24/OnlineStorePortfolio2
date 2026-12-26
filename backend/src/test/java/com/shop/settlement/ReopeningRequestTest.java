package com.shop.settlement;

import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 화면에서 다시 열기 요청을 만들 때 상태·버전·중복을 지킨다. DB 없이 실행. */
class ReopeningRequestTest {
    final SettlementClosingMapper mapper = mock(SettlementClosingMapper.class);
    final SettlementClosingMapper.Month month = new SettlementClosingMapper.Month();
    final YearMonth ym = YearMonth.of(2026, 11);
    final SettlementClosingService service = new SettlementClosingService(mapper, null, null, null, null, null,
            null, Clock.fixed(Instant.parse("2026-12-26T03:00:00Z"), ZoneId.of("Asia/Seoul")), null);

    ReopeningRequestTest() {
        month.settlementClosingId = 7; month.closingYm = "202611";
        month.settlementClosingStatusCd = "PRE_CLOSED"; month.rowVer = 3; month.closingVersionNo = 1;
        when(mapper.lockMonths()).thenReturn(List.of(month));
        when(mapper.requestReopening(any())).thenReturn(1);
    }

    @Test void requestUsesLockedMonthAndAuthenticatedRequester() {
        service.requestReopening(ym, 42, " 누락 확인 ", 3);
        verify(mapper).requestReopening(argThat(c -> c.settlementClosingId == 7 && c.adminUserId == 42
                && c.rowVer == 3 && c.noteCn.equals("누락 확인")));
        verify(mapper, never()).reopen(any());
    }
    @Test void refusesStaleVersionAndBlankReason() {
        assertThatThrownBy(() -> service.requestReopening(ym, 42, "누락", 2)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.requestReopening(ym, 42, " ", 3)).isInstanceOf(RuntimeException.class);
        verify(mapper, never()).requestReopening(any());
    }
    @Test void refusesOpenHandedOverAndDuplicateRequests() {
        month.settlementClosingStatusCd = "OPEN";
        assertThatThrownBy(() -> service.requestReopening(ym, 42, "누락", 3)).isInstanceOf(RuntimeException.class);
        month.settlementClosingStatusCd = "CLOSED"; month.handedOverAt = LocalDateTime.now();
        assertThatThrownBy(() -> service.requestReopening(ym, 42, "누락", 3)).isInstanceOf(RuntimeException.class);
        month.handedOverAt = null;
        when(mapper.lockReopening(7)).thenReturn(new SettlementClosingMapper.Reopening());
        assertThatThrownBy(() -> service.requestReopening(ym, 42, "누락", 3)).isInstanceOf(RuntimeException.class);
        verify(mapper, never()).requestReopening(any());
    }
    @Test void refusesWhenLaterMonthIsNotOpen() {
        var later = new SettlementClosingMapper.Month();
        later.closingYm = "202612"; later.settlementClosingStatusCd = "PRE_CLOSED";
        when(mapper.lockMonths()).thenReturn(List.of(month, later));
        assertThatThrownBy(() -> service.requestReopening(ym, 42, "누락", 3)).isInstanceOf(RuntimeException.class);
        verify(mapper, never()).requestReopening(any());
    }
    @Test void withdrawIsOnlyForRequesterAndRejectOnlyForAnotherAdmin() {
        var request = new SettlementClosingMapper.Reopening();
        request.closingReopeningId = 8; request.rowVer = 2; request.requestedByAdminUserId = 42;
        request.closingReopeningStatusCd = "REQUESTED";
        when(mapper.lockReopening(7)).thenReturn(request);
        when(mapper.decideReopening(any())).thenReturn(1);
        assertThatThrownBy(() -> service.decideReopening(ym, 8, 43, 2, "거둠", true)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.decideReopening(ym, 8, 42, 2, "반려", false)).isInstanceOf(RuntimeException.class);
        service.decideReopening(ym, 8, 42, 2, "거둠", true);
        verify(mapper).decideReopening(argThat(c -> c.decisionCd.equals("WITHDRAWN") && c.reopeningId == 8 && c.reopeningVer == 2));
        service.decideReopening(ym, 8, 43, 2, "반려", false);
        verify(mapper).decideReopening(argThat(c -> c.decisionCd.equals("REJECTED") && c.adminUserId == 43));
        verify(mapper, never()).reopen(any());
    }
}
