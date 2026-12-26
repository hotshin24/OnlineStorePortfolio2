package com.shop.member.eligibility;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.env.NotInProduction;
import com.shop.member.domain.AccountRows.EmailCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.MessageDigest;

/** 가짜 알림 업체의 임직원 인증번호. 수신처는 로그인한 회원의 인증 기록에서만 읽는다. */
@RestController
@NotInProduction
@ConditionalOnProperty(name = "shop.notification.vendor.client", havingValue = "fake")
public class FakeEmployeeDemoController {
    private final FakeNotificationVendorClient vendor;
    private final EmployeeMapper mapper;
    private final FieldCipher cipher;
    private final Hasher hasher;

    public FakeEmployeeDemoController(FakeNotificationVendorClient vendor, EmployeeMapper mapper, FieldCipher cipher, Hasher hasher) {
        this.vendor = vendor;
        this.mapper = mapper;
        this.cipher = cipher;
        this.hasher = hasher;
    }

    public record DemoCode(String code) {}

    @GetMapping("/api/members/me/employee/verification-code/demo")
    public ResponseEntity<DemoCode> code(@AuthenticationPrincipal Jwt jwt) {
        EmailCode row = mapper.findLastCode(Long.parseLong(jwt.getSubject()));
        String code = row == null || row.recipientEnc == null ? null
                : vendor.lastCode(cipher.decryptToString(row.recipientEnc));
        // 같은 수신처에 보낸 다른 용도·다른 회원의 번호와 구별한다.
        if (code != null && (row.verificationCodeHash == null
                || !MessageDigest.isEqual(hasher.hmac(row.hashKeyVer, code), row.verificationCodeHash))) code = null;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new DemoCode(code));
    }
}
