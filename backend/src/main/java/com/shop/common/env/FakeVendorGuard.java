package com.shop.common.env;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 운영에서 가짜 외부 업체나 가짜 AI로 뜨는 것을 막는다 (STB-48). 다른 빈을 만들기 전에 보므로 잘못된 서버는 DB에 손대지 않고 멈춘다.
 * 업체 설정이 빈 것은 어느 환경에서도 받지 않는다.
 */
@Component
class FakeVendorGuard implements BeanFactoryPostProcessor, EnvironmentAware {

    static final Map<String, String> VENDORS = new LinkedHashMap<>();
    static {
        VENDORS.put("shop.payment.pg.client", "결제");
        VENDORS.put("shop.member.identity-verification.client", "본인인증");
        VENDORS.put("shop.notification.vendor.client", "문자·알림");
        VENDORS.put("shop.delivery.courier.client", "택배");
        VENDORS.put("shop.member.social.client", "소셜 로그인");
    }

    private Environment env;

    @Override
    public void setEnvironment(Environment environment) { env = environment; }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory factory) {
        List<String> why = problems(env);
        if (!why.isEmpty()) throw new IllegalStateException("서버를 시작하지 않습니다 (환경 " + ShopEnvironment.of(env) + "): " + String.join(", ", why)
                + ". 로컬·시험·데모 서버라면 SHOP_ENVIRONMENT를 local, test, demo 가운데 하나로 정하세요");
    }

    static List<String> problems(Environment env) {
        boolean production = ShopEnvironment.of(env) == ShopEnvironment.PRODUCTION;
        List<String> why = new ArrayList<>();
        VENDORS.forEach((key, name) -> {
            String v = env.getProperty(key, "").trim();
            if (v.isEmpty()) why.add(name + " 업체 설정이 없음 (" + key + ")");
            else if (production && (v.equalsIgnoreCase("fake") || v.equalsIgnoreCase("demo"))) why.add(name + " 업체가 가짜임 (" + key + ")");
        });
        if (production && env.getProperty("shop.ai.model.mode", "").trim().equalsIgnoreCase("FAKE")) why.add("AI 모델이 가짜임 (shop.ai.model.mode)");
        return why;
    }
}
