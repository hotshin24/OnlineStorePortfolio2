package com.shop.member.idv;

import com.shop.common.env.NotInProduction;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 데모 본인인증 창의 "누구로 인증할지" (구현 IM-521 A). 가짜 업체(IM-24 A)가 켜져 있을 때만 생긴다: 실제 업체 창에서 사람이 자기 정보를 넣는 자리를
 * 데모 창이 대신하므로, 완료 API 전에 이 거래의 결과를 데모 회원(설정값 demo-member-id, CI DEMO-CI-{회원 ID}, IM-513 A와 같은 규칙)으로 정한다.
 * 새 사람(NEW_PERSON)은 아무것도 하지 않아 지금처럼 거래번호로 만든 새 사람이 된다. 실제 업체로 바꾸면 이 컨트롤러는 뜨지 않는다.
 */
@RestController
@NotInProduction
@ConditionalOnProperty(name = "shop.member.identity-verification.client", havingValue = "fake")
public class FakeIdentityDemoController {

    private final FakeIdentityVerificationClient client;
    private final long demoMemberId;

    public FakeIdentityDemoController(FakeIdentityVerificationClient client,
                                      @Value("${shop.member.identity-verification.demo-member-id:1}") long demoMemberId) {
        this.client = client;
        this.demoMemberId = demoMemberId;
    }

    public record SubjectRequest(@NotBlank @Pattern(regexp = "DEMO_MEMBER|NEW_PERSON") String subject) {}

    @PostMapping("/api/members/identity-verifications/{transactionNo}/demo-subject")
    public ResponseEntity<Void> subject(@PathVariable String transactionNo, @Valid @RequestBody SubjectRequest body) {
        if ("DEMO_MEMBER".equals(body.subject())) client.actAs(transactionNo, demoMemberId);
        return ResponseEntity.noContent().build();
    }
}
