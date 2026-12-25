package com.shop.member.api;

import com.shop.common.web.SalesChannel;
import com.shop.member.service.GuardianConsentService;
import com.shop.member.service.JoinTicketCodec;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/**
 * 만 19세 미만 회원의 법정대리인 동의 (C-84~C-96, C-321 A). 로그인한 회원의 화면에서 법정대리인이 본인인증을 한다.
 * 본인인증은 목적 LEGAL_GUARDIAN_CONSENT로 시작하고 결과는 쿠키 SHOP_IDV로만 받는다. 대리인의 이름과 생년월일을 요청 본문으로 받지 않는다.
 */
@RestController
@RequestMapping("/api/members/me/guardian-consent")
public class MeGuardianConsentController {

    private final GuardianConsentService service;
    private final JoinTicketCodec codec;

    public MeGuardianConsentController(GuardianConsentService service, JoinTicketCodec codec) {
        this.service = service;
        this.codec = codec;
    }

    /** @param monthlyLimitAmt 월 구매 한도(원). 비우면 한도 없음 @param noticeConfirmed 미성년자 취소권 안내가 든 동의 안내문을 확인함 */
    public record ConsentRequest(@NotNull @Pattern(regexp = "FATHER|MOTHER|GUARDIAN") String relationCd, @Min(1) @Max(1_000_000_000) Long monthlyLimitAmt,
                                 @NotNull Boolean noticeConfirmed) {}

    @GetMapping
    public GuardianConsentService.View get(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt) {
        return service.view(memberId(jwt));
    }

    /** 동의하거나, 같은 대리인이 한도를 바꿔 다시 동의 */
    @PostMapping
    public ResponseEntity<GuardianConsentService.View> consent(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                                               HttpServletRequest req, @Valid @RequestBody ConsentRequest b) {
        var v = service.consent(memberId(jwt), codec.decodeIdentity(AuthCookies.read(req, AuthCookies.IDV)), b.relationCd(), b.monthlyLimitAmt(),
                b.noticeConfirmed(), req.getRemoteAddr());
        return ResponseEntity.status(201).header(HttpHeaders.SET_COOKIE, AuthCookies.clear(AuthCookies.IDV, AuthCookies.IDV_PATH).toString()).body(v);
    }

    /** 거두기. 결제하지 않은 주문은 만료되고, 결제 결과를 기다리는 주문은 남는다 */
    @PostMapping("/revoke")
    public ResponseEntity<GuardianConsentService.Revoked> revoke(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                                                 HttpServletRequest req) {
        var r = service.revoke(memberId(jwt), codec.decodeIdentity(AuthCookies.read(req, AuthCookies.IDV)));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, AuthCookies.clear(AuthCookies.IDV, AuthCookies.IDV_PATH).toString()).body(r);
    }

    private static long memberId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
