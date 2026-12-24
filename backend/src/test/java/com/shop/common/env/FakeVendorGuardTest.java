package com.shop.common.env;

import com.shop.ShopApplication;
import com.shop.admin.api.FakeAdminMfaDemoController;
import com.shop.member.api.DemoSocialController;
import com.shop.member.idv.FakeIdentityDemoController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.AnnotatedBeanDefinitionReader;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 운영에서 가짜 외부 업체로 뜨지 않는다 (STB-48). DB 없이 돈다 */
class FakeVendorGuardTest {

    private static final List<Class<?>> DEMO_ONLY = List.of(FakeAdminMfaDemoController.class, FakeIdentityDemoController.class, DemoSocialController.class);

    /** 업체가 모두 실제인 환경 */
    private static MockEnvironment env(String name) {
        MockEnvironment e = new MockEnvironment();
        if (name != null) e.setProperty(ShopEnvironment.PROPERTY, name);
        FakeVendorGuard.VENDORS.keySet().forEach(k -> e.setProperty(k, "real"));
        return e;
    }

    @Test
    @DisplayName("실제 설정 파일로 띄우면: 환경 이름이 없거나 운영이면 가짜 업체 다섯을 모두 적고 시작을 거부한다")
    void applicationRefuses() {
        for (String environment : new String[] {"", "production"}) {
            assertThatThrownBy(() -> new SpringApplicationBuilder(ShopApplication.class).run(
                    "--spring.config.location=classpath:/application.yml", "--shop.environment=" + environment, "--server.port=0",
                    "--spring.datasource.url=jdbc:mysql://127.0.0.1:1/none", "--shop.batch.scheduling.enabled=false").close())
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("PRODUCTION")
                    .hasMessageContainingAll("결제 업체가 가짜", "본인인증 업체가 가짜", "문자·알림 업체가 가짜", "택배 업체가 가짜", "소셜 로그인 업체가 가짜", "SHOP_ENVIRONMENT");
        }
    }

    @Test
    @DisplayName("운영: 업체 다섯 가운데 하나만 가짜여도, AI만 가짜여도 거부하고 모두 실제면 통과한다")
    void eachVendor() {
        assertThat(FakeVendorGuard.problems(env("production"))).isEmpty();
        assertThat(FakeVendorGuard.problems(env(null))).isEmpty();
        for (String key : FakeVendorGuard.VENDORS.keySet()) for (String v : List.of("fake", "demo", "FAKE", " Demo "))
            assertThat(FakeVendorGuard.problems(env("production").withProperty(key, v))).as(key + "=" + v).singleElement().asString().contains(key);
        assertThat(FakeVendorGuard.problems(env("production").withProperty("shop.ai.model.mode", "FAKE"))).hasSize(1);
    }

    @Test
    @DisplayName("로컬·시험·데모: 가짜 업체를 받는다. 업체 설정이 빈 것과 모르는 환경 이름은 받지 않는다")
    void otherEnvironments() {
        for (String name : List.of("local", "test", "demo", "LOCAL")) {
            MockEnvironment e = env(name).withProperty("shop.ai.model.mode", "FAKE");
            FakeVendorGuard.VENDORS.keySet().forEach(k -> e.setProperty(k, "fake"));
            assertThat(FakeVendorGuard.problems(e)).as(name).isEmpty();
            FakeVendorGuard.VENDORS.keySet().forEach(k -> assertThat(FakeVendorGuard.problems(env(name).withProperty(k, " "))).as(name + " " + k).hasSize(1));
        }
        assertThatThrownBy(() -> ShopEnvironment.of(env("prod"))).hasMessageContaining("SHOP_ENVIRONMENT");
    }

    @Test
    @DisplayName("데모 전용 주소 3곳: 운영이면 업체 설정이 가짜여도 만들어지지 않고, 시험 환경에서는 만들어진다")
    void demoAddresses() {
        for (String name : new String[] {null, "production", "test"}) {
            MockEnvironment e = env(name);
            FakeVendorGuard.VENDORS.keySet().forEach(k -> e.setProperty(k, k.contains("social") ? "demo" : "fake"));
            DefaultListableBeanFactory f = new DefaultListableBeanFactory();
            new AnnotatedBeanDefinitionReader(f, e).register(DEMO_ONLY.toArray(Class[]::new));
            for (Class<?> c : DEMO_ONLY) assertThat(f.getBeanNamesForType(c)).as(name + " " + c.getSimpleName()).hasSize("test".equals(name) ? 1 : 0);
        }
    }

    /** 웹 서버와 주소 연결만 켠 앱. 로그인 확인과 DB는 없다 */
    @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
    @org.springframework.boot.autoconfigure.ImportAutoConfiguration({org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration.class,
            org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration.class, org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration.class})
    @org.springframework.context.annotation.Import({FakeAdminMfaDemoController.class, FakeIdentityDemoController.class, DemoSocialController.class})
    static class WebOnly {}

    @Test
    @DisplayName("데모 전용 주소 3곳에 실제로 요청하면: 운영은 모두 404, 시험 환경은 404가 아니다")
    void demoAddressesOverHttp() throws Exception {
        for (String name : List.of("production", "test")) {
            var app = new SpringApplicationBuilder(WebOnly.class).initializers(c -> {
                var g = (org.springframework.context.support.GenericApplicationContext) c;
                for (Class<?> dep : List.of(com.shop.notification.vendor.FakeNotificationVendorClient.class, com.shop.admin.mapper.AdminMapper.class, com.shop.common.crypto.FieldCipher.class,
                        com.shop.member.idv.FakeIdentityVerificationClient.class, com.shop.member.social.DemoSocialProviderClient.class)) register(g, dep);
            }).run("--spring.config.location=optional:classpath:/none.yml", "--server.port=0", "--shop.environment=" + name, "--shop.notification.vendor.client=fake",
                    "--shop.member.social.client=demo", "--shop.member.identity-verification.client=fake");
            try (app) {
                String base = "http://127.0.0.1:" + app.getEnvironment().getProperty("local.server.port");
                for (String[] r : new String[][] {{"GET", "/api/admin/auth/mfa/demo-code"}, {"GET", "/api/members/social/demo/authorize"}, {"POST", "/api/members/identity-verifications/T1/demo-subject"}}) {
                    int status = java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + r[1]))
                            .method(r[0], java.net.http.HttpRequest.BodyPublishers.noBody()).build(), java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode();
                    if (name.equals("production")) assertThat(status).as(r[1]).isEqualTo(404);
                    else assertThat(status).as(r[1]).isNotEqualTo(404);
                }
            }
        }
    }

    private static <T> void register(org.springframework.context.support.GenericApplicationContext g, Class<T> type) {
        g.registerBean(type, () -> org.mockito.Mockito.mock(type));
    }
}
