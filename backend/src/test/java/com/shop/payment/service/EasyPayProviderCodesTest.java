package com.shop.payment.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EasyPayProviderCodesTest {
    @Test void resolvesKnownTossProvidersWithoutSettings() {
        String[] names = {"카카오페이", "네이버페이", "토스페이", "페이코", "삼성페이", "애플페이"};
        String[] codes = {"KAKAO_PAY", "NAVER_PAY", "TOSS_PAY", "PAYCO", "SAMSUNG_PAY", "APPLE_PAY"};
        for (int i = 0; i < names.length; i++)
            assertEquals(codes[i], EasyPayProviderCodes.resolve("TOSS_PAYMENTS", names[i], null));
    }
    @Test void configuredMappingTakesPrecedence() {
        assertEquals("NAVER_PAY", EasyPayProviderCodes.resolve("TOSS_PAYMENTS", "카카오페이", "NAVER_PAY"));
    }
    @Test void unknownProviderAndOtherPgRemainUnmapped() {
        assertNull(EasyPayProviderCodes.resolve("TOSS_PAYMENTS", "unknown", null));
        assertNull(EasyPayProviderCodes.resolve("NICEPAY", "카카오페이", null));
        assertNull(EasyPayProviderCodes.resolve("TOSS_PAYMENTS", null, null));
    }
}
