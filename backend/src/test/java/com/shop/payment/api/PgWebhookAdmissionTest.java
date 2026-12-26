package com.shop.payment.api;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.mapper.PgSettingMapper;
import com.shop.payment.service.PgWebhookService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PgWebhookAdmissionTest {
    private final PgSettingMapper vendors = mock(PgSettingMapper.class);
    private final PgWebhookService service = mock(PgWebhookService.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);

    @Test
    void providerAdmission() {
        PgWebhookController controller = new PgWebhookController(service, vendors);
        assertThatThrownBy(() -> controller.receive("UNLISTED", "{}", null, null, null, null, request))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.PG_WEBHOOK_INVALID));
        verifyNoInteractions(service);
    }

    @Test
    void registeredProviderAdmission() {
        when(vendors.existsPgVendor("TOSS_PAYMENTS")).thenReturn(true);
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        PgWebhookController controller = new PgWebhookController(service, vendors);
        Map<String, Object> body = Map.of("eventType", "PAYMENT_STATUS_CHANGED");
        assertThat(controller.receive("TOSS_PAYMENTS", "{\"eventType\":\"PAYMENT_STATUS_CHANGED\"}", null, null, "delivery", 0, request).getStatusCode().value())
                .isEqualTo(200);
        verify(service).receive(eq("TOSS_PAYMENTS"), eq(body), any());
    }
}
