package com.shop.admin.api;

import com.shop.common.env.NotInProduction;
import com.shop.admin.domain.AdminUserRow;
import com.shop.admin.mapper.AdminMapper;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.crypto.FieldCipher;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 데모 2차 인증번호 (구현 IM-542 B). 가짜 문자 업체(shop.notification.vendor.client = fake)일 때만 생긴다:
 * 실제 문자를 보내지 않으므로, 2차 인증 단계(MFA_PENDING) 세션의 관리자 휴대폰으로 방금 보낸 번호를 돌려준다.
 * 고객 데모 본인인증 창(IM-521 A)과 같은 생각이고, 실제 업체로 바꾸면 이 컨트롤러는 뜨지 않는다(경로는 404).
 */
@RestController
@NotInProduction
@ConditionalOnProperty(name = "shop.notification.vendor.client", havingValue = "fake")
public class FakeAdminMfaDemoController {

    private final FakeNotificationVendorClient vendor;
    private final AdminMapper mapper;
    private final FieldCipher cipher;

    public FakeAdminMfaDemoController(FakeNotificationVendorClient vendor, AdminMapper mapper, FieldCipher cipher) {
        this.vendor = vendor;
        this.mapper = mapper;
        this.cipher = cipher;
    }

    public record DemoCode(String code) {}

    @GetMapping("/api/admin/auth/mfa/demo-code")
    public DemoCode code(@AuthenticationPrincipal AdminPrincipal p) {
        AdminUserRow u = mapper.findUser(p.adminUserId());
        if (u == null || u.mobilePhoneNumberEnc == null) return new DemoCode(null);
        String phone = cipher.decryptToString(u.mobilePhoneNumberEnc).replaceAll("[^0-9]", "");
        return new DemoCode(vendor.lastCode(phone));
    }
}
