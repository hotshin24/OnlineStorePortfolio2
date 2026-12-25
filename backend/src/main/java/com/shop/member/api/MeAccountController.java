package com.shop.member.api;

import com.shop.common.security.JwtService;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.member.service.AuthTokens;
import com.shop.member.service.JoinTicketCodec;
import com.shop.member.service.MemberAccountService;
import com.shop.member.service.MemberAccountService.EmailChangeResult;
import com.shop.member.service.MemberAccountService.WithdrawalView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 회원 탈퇴·내 정보 변경 API 8개 (구현 IM-246 A). 판매 채널 헤더는 다른 회원 API처럼 필수.
 * 회원은 토큰의 회원 ID로만 찾고(법률 L7-3), 기기는 토큰의 기기 행 ID(dsid)로 안다 (IM-240 A·IM-244 A).
 */
@RestController
@RequestMapping("/api/members/me")
public class MeAccountController {

    private final MemberAccountService service;
    private final JoinTicketCodec codec;

    private final com.shop.member.social.SocialLoginService social;
    private final com.shop.member.MemberPolicy policy;

    public MeAccountController(MemberAccountService service, JoinTicketCodec codec, com.shop.member.social.SocialLoginService social, com.shop.member.MemberPolicy policy) {
        this.policy = policy;
        this.service = service;
        this.codec = codec;
        this.social = social;
    }

    /** password: 탈퇴 신청 전 비밀번호 다시 확인 (C-298 A, 구현 IM-375 A) */
    /** password: 이메일 로그인이 있는 회원은 필수. 소셜만 쓰는 회원은 비우고 제공자 재확인 쿠키(SHOP_REAUTH)로 (C-298 A, 구현 IM-925 A) */
    public record WithdrawalRequest(@Size(max = 64) String password, @Size(max = 30) String reasonCd, @Size(max = 500) String reasonDesc) {}

    public record NicknameRequest(@Size(max = 20) String nickname) {}

    public record PasswordRequest(@NotBlank String currentPassword, @NotBlank @Size(min = 8, max = 64) String newPassword) {}

    public record NoticeResponse(LocalDate nextNoticeDt) {}

    public record EmailChangeRequest(@NotBlank @jakarta.validation.constraints.Email @Size(max = 254) String email) {}

    public record EmailConfirmRequest(@NotBlank @Size(max = 10) String code) {}

    @PostMapping("/withdrawal")
    public WithdrawalView requestWithdrawal(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                            @Valid @RequestBody WithdrawalRequest body, HttpServletRequest req) {
        long id = memberId(jwt);
        boolean reauth = social.reauthenticated(id, AuthCookies.read(req, AuthCookies.SOCIAL_REAUTH));
        return service.requestWithdrawal(id, deviceId(jwt), body.password(), reauth, body.reasonCd(), body.reasonDesc());
    }

    /**
     * 본인 정보 갱신 (휴대폰 변경·개명·생년월일 정정, C-14·C-18, 구현 IM-377 A): 목적 UPDATE_IDENTITY_INFO 본인인증 결과 쿠키 SHOP_IDV를 소비한다.
     * 휴대폰 재할당 회원(C-15)도 이 경로로 재인증한다(가드가 연다).
     */
    @PostMapping("/identity-update")
    public ResponseEntity<Void> updateIdentity(@AuthenticationPrincipal Jwt jwt, HttpServletRequest req) {
        service.updateIdentity(memberId(jwt), codec.decodeIdentity(AuthCookies.read(req, AuthCookies.IDV)));
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, AuthCookies.clear(AuthCookies.IDV, AuthCookies.IDV_PATH).toString()).build();
    }

    @GetMapping("/withdrawal")
    public WithdrawalView withdrawal(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt) {
        return service.withdrawal(memberId(jwt));
    }

    @PostMapping("/withdrawal/revoke")
    public ResponseEntity<Void> revoke(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt) {
        service.revokeWithdrawal(memberId(jwt));
        return ResponseEntity.noContent().build();
    }

    @PatchMapping
    public ResponseEntity<Void> changeNickname(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                               @Valid @RequestBody NicknameRequest body) {
        service.changeNickname(memberId(jwt), body.nickname());
        return ResponseEntity.noContent().build();
    }

    /** 모든 기기에서 로그아웃되고, 이 기기는 답에 든 새 토큰(웹은 쿠키도)으로 이어 쓴다. 전에 받은 토큰은 이 기기 것도 바로 막힌다 */
    @PostMapping("/password")
    public ResponseEntity<MemberAuthController.TokenResponse> changePassword(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                               @Valid @RequestBody PasswordRequest body, HttpServletRequest req) {
        AuthTokens t = service.changePassword(memberId(jwt), deviceId(jwt), jwt.getClaimAsString(JwtService.SESSION), body.currentPassword(), body.newPassword(), req.getRemoteAddr());
        return t == null ? ResponseEntity.noContent().build() : MemberAuthController.tokens(t, channel == SalesChannel.APP, policy);
    }

    @PostMapping("/password/notice-later")
    public NoticeResponse noticeLater(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt) {
        return new NoticeResponse(service.postponePasswordNotice(memberId(jwt)));
    }

    @PostMapping("/email-change")
    public ResponseEntity<Void> requestEmailChange(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                                   @Valid @RequestBody EmailChangeRequest body) {
        service.requestEmailChange(memberId(jwt), body.email());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/email-change/confirm")
    public ResponseEntity<Void> confirmEmailChange(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                                   @Valid @RequestBody EmailConfirmRequest body) {
        EmailChangeResult r = service.confirmEmailChange(memberId(jwt), body.code());
        if (r == EmailChangeResult.INVALID) throw new BusinessException(ErrorCode.EMAIL_CHANGE_CODE_INVALID, "인증번호가 맞지 않습니다.");
        if (r == EmailChangeResult.EXPIRED)
            throw new BusinessException(ErrorCode.EMAIL_CHANGE_CODE_EXPIRED, "인증번호가 없거나 만료됐습니다. 다시 받아 주세요.");
        return ResponseEntity.noContent().build();
    }

    private static long memberId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }

    /** 액세스 토큰의 기기 행 ID. 이 기능 전에 발급된 토큰에는 없어 NULL (그러면 모든 기기 계열을 폐기) */
    private static Long deviceId(Jwt jwt) {
        Object v = jwt.getClaim(JwtService.DEVICE);
        return v instanceof Number n ? n.longValue() : null;
    }
}
