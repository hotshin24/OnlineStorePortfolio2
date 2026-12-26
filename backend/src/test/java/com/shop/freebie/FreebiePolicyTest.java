package com.shop.freebie;

import com.shop.promotion.service.DiscountPolicyService;
import com.shop.promotion.PromotionPolicy;
import org.junit.jupiter.api.Test;
import java.util.OptionalLong;
import java.math.BigDecimal;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class FreebiePolicyTest {
    @Test void giftPolicyHasNoCouponIssueLimitAndUsesExistingApprovalBudget() {
        var items = mock(FreebieMapper.class);
        var item = new FreebieRows.Item(); item.useYn = "Y"; item.freebieValueAmt = 5000;
        when(items.shareItem(7)).thenReturn(item);
        var limits = mock(PromotionPolicy.class);
        when(limits.approvalDiscountRtLimit()).thenReturn(java.util.Optional.of(new BigDecimal("30")));
        when(limits.approvalBudgetAmtLimit()).thenReturn(java.util.Optional.of(100000L));
        var service = new DiscountPolicyService(null, null, limits, null, null, null, null, null, null,
                java.time.Clock.fixed(java.time.Instant.parse("2026-12-26T00:00:00Z"), java.time.ZoneOffset.UTC), false, items);
        var in = new DiscountPolicyService.PolicyInput("FREEBIE", "겨울 사은품", "에코백", "10만원 이상 구매, 소진 시 종료", null, null, null, null,
                100000, java.time.LocalDateTime.of(2026,12,27,0,0), java.time.LocalDateTime.of(2026,12,30,0,0), true, true,
                null, false, false, false, null, null, null, null, null, null, null, null, 200000L, java.util.List.of(), "행사 승인",
                null, null, null, 7L, null, 2);
        assertThat(service.check(in).approvalRequired()).isTrue();
        verify(items).shareItem(7);
    }
}
