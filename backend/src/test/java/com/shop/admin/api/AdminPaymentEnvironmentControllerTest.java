package com.shop.admin.api;

import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermissionInterceptor;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.security.WebhookRateLimitFilter;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.GlobalExceptionHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AdminPaymentEnvironmentControllerTest {
    @Test void readPermissionAndSecretBoundary() throws Exception {
        var auth = mock(AdminAuthorization.class);
        var filter = new WebhookRateLimitFilter(300, 60, 100, new SimpleMeterRegistry());
        var controller = new AdminPaymentEnvironmentController("toss-test", "test_sk_private_marker",
                "test_ck_public_marker", "webhook_private_marker", filter);
        var mvc = MockMvcBuilders.standaloneSetup(controller)
                .addInterceptors(new AdminPermissionInterceptor(auth, mock(PiiAccessLogger.class)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        try (var ignored = ActorContext.open(Actor.admin(7))) {
            doThrow(new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "권한 없음"))
                    .when(auth).requirePermission(7, "PAY_PAYMENT", "READ");
            mvc.perform(get("/api/admin/payments/environment")).andExpect(status().isForbidden());
            doNothing().when(auth).requirePermission(7, "PAY_PAYMENT", "READ");
            String body = mvc.perform(get("/api/admin/payments/environment"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.pg").value("TOSS_TEST"))
                    .andExpect(jsonPath("$.keys.secretKeyConfigured").value(true))
                    .andExpect(jsonPath("$.keys.clientKeyConfigured").value(true))
                    .andExpect(jsonPath("$.keys.webhookSecurityKeyConfigured").value(true))
                    .andExpect(jsonPath("$.webhook.limitPerMinute").value(300))
                    .andExpect(jsonPath("$.webhook.rejectedSinceStartup").value(0))
                    .andReturn().getResponse().getContentAsString();
            for (String secret : new String[]{"test_sk_", "test_ck_", "private_marker", "public_marker"})
                assertFalse(body.contains(secret));
        }
    }

    @Test void fakeAndUnknownMinuteRateRemainHonest() {
        var filter = new WebhookRateLimitFilter(10, 30, 100, new SimpleMeterRegistry());
        var result = new AdminPaymentEnvironmentController("fake", "", " ", "", filter).environment();
        assertEquals("FAKE", result.pg());
        assertFalse(result.keys().secretKeyConfigured());
        assertFalse(result.keys().clientKeyConfigured());
        assertFalse(result.keys().webhookSecurityKeyConfigured());
        assertNull(result.webhook().limitPerMinute());
        assertNull(result.webhook().rejectedLastHour());
        assertTrue(result.providers().isEmpty());
    }
}
