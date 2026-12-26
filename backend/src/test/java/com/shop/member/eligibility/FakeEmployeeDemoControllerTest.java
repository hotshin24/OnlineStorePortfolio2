package com.shop.member.eligibility;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.member.domain.AccountRows.EmailCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FakeEmployeeDemoControllerTest {
    private final EmployeeMapper mapper = mock(EmployeeMapper.class);
    private final Hasher hasher = mock(Hasher.class);
    private final FieldCipher cipher = mock(FieldCipher.class);
    private final FakeNotificationVendorClient vendor = mock(FakeNotificationVendorClient.class);

    static Jwt jwt(long memberId) {
        return Jwt.withTokenValue("test").header("alg", "none").subject(Long.toString(memberId)).build();
    }

    @Test
    void readsOnlyAuthenticatedMembersRecipient() {
        EmailCode row = new EmailCode();
        row.recipientEnc = new byte[] {1};
        row.hashKeyVer = "v1";
        row.verificationCodeHash = new byte[] {2};
        when(hasher.hmac("v1", "123456")).thenReturn(new byte[] {2});
        when(mapper.findLastCode(11)).thenReturn(row);
        when(cipher.decryptToString(row.recipientEnc)).thenReturn("first@company.test");
        when(vendor.lastCode("first@company.test")).thenReturn("123456");
        FakeEmployeeDemoController controller = new FakeEmployeeDemoController(vendor, mapper, cipher, hasher);
        assertThat(controller.code(jwt(11)).getBody().code()).isEqualTo("123456");
        assertThat(controller.code(jwt(12)).getBody().code()).isNull();
        verify(mapper).findLastCode(11);
        verify(mapper).findLastCode(12);
        verify(vendor, times(1)).lastCode(anyString());
        when(vendor.lastCode("first@company.test")).thenReturn("654321");
        when(hasher.hmac("v1", "654321")).thenReturn(new byte[] {3});
        assertThat(controller.code(jwt(11)).getBody().code()).isNull();
    }

    @Test
    void realVendorHasNoBeanAndReturns404() {
        for (String setting : new String[] {"real", ""}) {
            context(setting, "test").run(c -> {
                assertThat(c).doesNotHaveBean(FakeEmployeeDemoController.class);
                MockMvcBuilders.webAppContextSetup(c.getSourceApplicationContext()).build()
                        .perform(get("/api/members/me/employee/verification-code/demo"))
                        .andExpect(status().isNotFound());
            });
        }
    }

    @Test
    void fakeVendorIsAvailableOnlyOutsideProduction() {
        context("fake", "test").run(c -> assertThat(c).hasSingleBean(FakeEmployeeDemoController.class));
        context("fake", "production").run(c -> assertThat(c).doesNotHaveBean(FakeEmployeeDemoController.class));
    }

    @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
    @org.springframework.web.servlet.config.annotation.EnableWebMvc
    static class WebOnly {}

    private WebApplicationContextRunner context(String vendorSetting, String environment) {
        return new WebApplicationContextRunner().withUserConfiguration(WebOnly.class, FakeEmployeeDemoController.class)
                .withPropertyValues("shop.environment=" + environment, "shop.notification.vendor.client=" + vendorSetting)
                .withBean(Hasher.class, () -> hasher).withBean(EmployeeMapper.class, () -> mapper).withBean(FieldCipher.class, () -> cipher)
                .withBean(FakeNotificationVendorClient.class, () -> vendor);
    }
}
