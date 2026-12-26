package com.shop.payment.service;

/** 설정에 등록한 대응을 우선하고 토스의 기본 간편결제사 이름을 보완한다. */
final class EasyPayProviderCodes {
    private EasyPayProviderCodes() {}

    static String resolve(String pgCd, String provider, String configuredCode) {
        if (configuredCode != null) return configuredCode;
        if (!"TOSS_PAYMENTS".equals(pgCd) || provider == null) return null;
        return switch (provider) {
            case "카카오페이" -> "KAKAO_PAY";
            case "네이버페이" -> "NAVER_PAY";
            case "토스페이" -> "TOSS_PAY";
            case "페이코" -> "PAYCO";
            case "삼성페이" -> "SAMSUNG_PAY";
            case "애플페이" -> "APPLE_PAY";
            default -> null;
        };
    }
}
