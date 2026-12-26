package com.shop.payment.pg;

import com.shop.payment.api.PgEnvironmentController;
import com.shop.payment.mapper.PaymentMapper;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PgEnvironmentControllerTest {
    @Test void reportsConfiguredProviderAndStoredCounts() {
        PaymentMapper mapper = mock(PaymentMapper.class);
        when(mapper.pgEnvironmentCounts()).thenReturn(List.of(Map.of("pg", "FAKE", "approvalCount", 2L)));
        var controller = new PgEnvironmentController(mapper, List.of(new FakePgClient(Clock.systemUTC())), "fake");
        var result = controller.environment();
        assertEquals("FAKE", result.get("pg"));
        assertEquals(List.of(Map.of("pg", "FAKE", "approvalCount", 2L)), result.get("counts"));
        assertEquals("PERSISTED_PAYMENT_ROWS", result.get("countSource"));
    }
}
