package com.shop.common.env;

import org.springframework.core.env.Environment;

import java.util.Locale;

/** 이 서버가 무엇인지 (STB-48). 환경 변수 SHOP_ENVIRONMENT로만 정하고, 정하지 않으면 PRODUCTION으로 본다: 빠뜨린 설정이 가짜 결제로 이어지지 않게 한다 */
public enum ShopEnvironment {
    LOCAL, TEST, DEMO, PRODUCTION;

    static final String PROPERTY = "shop.environment";

    public static ShopEnvironment of(Environment env) {
        String v = env.getProperty(PROPERTY, "").trim();
        if (v.isEmpty()) return PRODUCTION;
        for (ShopEnvironment e : values()) if (e.name().equals(v.toUpperCase(Locale.ROOT))) return e;
        throw new IllegalStateException("환경 이름을 알 수 없습니다: SHOP_ENVIRONMENT는 local, test, demo, production 가운데 하나여야 합니다");
    }
}
