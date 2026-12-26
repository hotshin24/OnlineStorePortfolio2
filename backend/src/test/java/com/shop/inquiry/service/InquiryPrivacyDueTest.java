package com.shop.inquiry.service;

import com.shop.inquiry.InquiryPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDateTime;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class InquiryPrivacyDueTest {
    @Test void privacyDeadlineUsesTenCalendarDaysInsteadOfTypeBusinessDays() {
        var service = mock(InquiryService.class, CALLS_REAL_METHODS);
        var policy = mock(InquiryPolicy.class);
        var calendar = mock(com.shop.common.time.BusinessCalendar.class);
        ReflectionTestUtils.setField(service, "calendar", calendar);
        when(policy.privacyLegalDays()).thenReturn(10);
        ReflectionTestUtils.setField(service, "policy", policy);
        var type = new InquiryPolicy.Type("PRIVACY_REQUEST", "개인정보 요구", "Privacy", "PRIVACY_RIGHTS", 1, null, true);
        var received = LocalDateTime.of(2026, 12, 26, 14, 30);
        when(calendar.plus(received.toLocalDate(), 1, com.shop.common.time.BusinessCalendar.Kind.BUSINESS))
                .thenReturn(received.toLocalDate().plusDays(2));
        assertThat(service.due(type, received)).isEqualTo(received.plusDays(10));
        verifyNoInteractions(calendar);
    }
}
