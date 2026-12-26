package com.shop.payment.pg;

import com.shop.payment.PaymentPolicy;
import com.shop.payment.domain.WebhookInboxRow;
import com.shop.payment.mapper.PaymentMapper;
import com.shop.payment.service.PgWebhookService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import java.time.*;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TossWebhookReceiptTest {
    @Test void recordsVerifiedReceiptWithoutChangingPayment() {
        PaymentMapper mapper = mock(PaymentMapper.class);
        PaymentPolicy policy = mock(PaymentPolicy.class);
        when(policy.webhookDedupRuleVer()).thenReturn("TOSS_HASH_V1");
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        Clock clock = Clock.fixed(Instant.parse("2026-12-26T10:00:00Z"), ZoneOffset.UTC);
        var service = new PgWebhookService(mapper, null, null, null, policy, tm, clock);
        service.receive("TOSS_PAYMENTS", Map.of("eventType", "PAYMENT_STATUS_CHANGED", "data", Map.of("paymentKey", "key", "status", "DONE")),
                new PgWebhookService.Transmission("transmission", 0, "127.0.0.1", true));
        var row = ArgumentCaptor.forClass(WebhookInboxRow.class);
        verify(mapper).insertWebhook(row.capture());
        assertEquals("HEADER_SIGNATURE", row.getValue().webhookVerificationMethodCd);
        assertEquals("VALID", row.getValue().signatureVerificationResultCd);
        assertEquals(LocalDateTime.now(clock), row.getValue().verifiedAt);
        assertEquals("RECEIVED", row.getValue().webhookProcessingStatusCd);
        verifyNoMoreInteractions(mapper);
    }
}
