package com.shop.display.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.display.mapper.DisplayMapper;
import com.shop.system.service.PiiBreachService;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class NoticeIncidentValidationTest {
    @Test
    void unknownIncidentIsAnInvalidNoticeInput() {
        var breaches = mock(PiiBreachService.class);
        var mapper = mock(DisplayMapper.class);
        when(breaches.detail("PIB20261205-01")).thenThrow(new BusinessException(ErrorCode.AUDIT_LOG_NOT_FOUND, "없는 사고 번호"));
        var service = new NoticeService(mapper, null, breaches);
        assertThatThrownBy(() -> service.create(input(), 7L)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.DISPLAY_INPUT_INVALID));
        verifyNoInteractions(mapper);
    }

    @Test
    void otherIncidentErrorsArePreserved() {
        var breaches = mock(PiiBreachService.class);
        var failure = new BusinessException(ErrorCode.DISPLAY_STATE_CONFLICT, "처리 중");
        when(breaches.detail("PIB20261205-01")).thenThrow(failure);
        assertThatThrownBy(() -> new NoticeService(null, null, breaches).create(input(), 7L)).isSameAs(failure);
    }

    private NoticeService.Input input() {
        var start = LocalDateTime.of(2026, 12, 26, 0, 0);
        return new NoticeService.Input(null, "PII_BREACH", "검수 공지", "검수 본문", true, start, start.plusDays(40), "PIB20261205-01");
    }
}
