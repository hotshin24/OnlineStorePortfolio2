package com.shop.member.api;

import com.shop.common.web.SalesChannel;
import com.shop.member.MemberPolicy;
import com.shop.member.service.AuthTokens;
import com.shop.member.service.JoinTicketCodec;
import com.shop.member.service.SignupCommand;
import com.shop.member.social.SocialLoginService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 소셜 로그인 (회원 C-309, 구현 IM-925 A~IM-930 A). 제공자: KAKAO, NAVER, GOOGLE, APPLE.
 * 시작 → 제공자 동의(데모는 백엔드 데모 쪽) → 고객 앱 /auth/callback → 돌아옴 API. 리프레시 토큰은 이메일 로그인과 같이 웹은 쿠키, 앱은 본문.
 */
@RestController
public class SocialAuthController {

    private final SocialLoginService social;
    private final JoinTicketCodec codec;
    private final MemberPolicy props;

    public SocialAuthController(SocialLoginService social, JoinTicketCodec codec, MemberPolicy props) {
        this.social = social;
        this.codec = codec;
        this.props = props;
    }

    public record StartRequest(@Size(max = 300) String next) {}

    public record MeStartRequest(@NotBlank @Pattern(regexp = "LINK|REAUTH") String intent, @Size(max = 300) String next) {}

    public record StartResponse(String authorizeUrl) {}

    public record CallbackRequest(@NotBlank @Size(max = 2000) String code, @NotBlank @Size(max = 2000) String state,
                                  @NotBlank @Size(max = 100) String deviceIdentifier) {}

    /** result: SIGNED_IN(토큰 있음) · SIGNUP_REQUIRED(가입 창 소셜 갈래로) · LINKED · REAUTHED */
    public record CallbackResponse(String result, String provider, String next, String accessToken, Instant accessTokenExpiresAt,
                                   String refreshToken, boolean identityReverificationRequired) {}

    public record SocialSignupRequest(@Email @Size(max = 254) String email, @Size(max = 20) String nickname,
                                      @NotEmpty List<MemberAuthController.@Valid ConsentRequest> consents,
                                      @Valid MemberAuthController.AttributionRequest attribution,
                                      @NotBlank @Size(max = 100) String deviceIdentifier) {}

    public record TokenResponse(String accessToken, Instant accessTokenExpiresAt, String refreshToken, boolean identityReverificationRequired) {}

    @PostMapping("/api/members/social/{provider}/start")
    public ResponseEntity<StartResponse> start(@PathVariable String provider, @RequestBody(required = false) StartRequest body) {
        return started(social.start(provider, SocialLoginService.Intent.LOGIN, body == null ? null : body.next(), null));
    }

    /** 내 계정에서 연결(LINK)·탈퇴 전 재확인(REAUTH) */
    @PostMapping("/api/members/me/social/{provider}/start")
    public ResponseEntity<StartResponse> startForMe(@PathVariable String provider, @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody MeStartRequest body) {
        return started(social.start(provider, SocialLoginService.Intent.valueOf(body.intent()), body.next(), Long.parseLong(jwt.getSubject())));
    }

    @PostMapping("/api/members/social/{provider}/callback")
    public ResponseEntity<CallbackResponse> callback(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String provider,
                                                     @Valid @RequestBody CallbackRequest body, HttpServletRequest req) {
        SocialLoginService.CallbackResult r = social.callback(provider, body.code(), body.state(), AuthCookies.read(req, AuthCookies.SOCIAL_STATE),
                channel.name(), body.deviceIdentifier(), req.getRemoteAddr());
        boolean app = channel == SalesChannel.APP;
        ResponseEntity.BodyBuilder b = ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, AuthCookies.clear(AuthCookies.SOCIAL_STATE, AuthCookies.IDV_PATH).toString());
        AuthTokens t = r.tokens();
        if (t != null && !app)
            b.header(HttpHeaders.SET_COOKIE, AuthCookies.set(AuthCookies.REFRESH, AuthCookies.REFRESH_PATH, t.refreshToken(), props.refreshTokenTtl()).toString());
        if (r.signupTicket() != null)
            b.header(HttpHeaders.SET_COOKIE, AuthCookies.set(AuthCookies.SOCIAL_JOIN, AuthCookies.JOIN_PATH, r.signupTicket(), Duration.ofMinutes(30)).toString());
        if (r.reauthTicket() != null)
            b.header(HttpHeaders.SET_COOKIE, AuthCookies.set(AuthCookies.SOCIAL_REAUTH, AuthCookies.SOCIAL_REAUTH_PATH, r.reauthTicket(), Duration.ofMinutes(5)).toString());
        return b.body(new CallbackResponse(r.outcome().name(), r.provider(), r.next(), t == null ? null : t.accessToken(),
                t == null ? null : t.accessTokenExpiresAt(), t != null && app ? t.refreshToken() : null, t != null && t.identityReverificationRequired()));
    }

    /** 소셜 가입 진행 쿠키의 제공자·가린 이메일 (가입 창 소셜 갈래 머리) */
    @GetMapping("/api/members/signup/social")
    public SocialLoginService.SignupPreview signupSocialPreview(HttpServletRequest req) {
        return social.signupPreview(AuthCookies.read(req, AuthCookies.SOCIAL_JOIN));
    }

    @PostMapping("/api/members/signup/social")
    public ResponseEntity<TokenResponse> signupSocial(@RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                                      @Valid @RequestBody SocialSignupRequest body, HttpServletRequest req) {
        SignupCommand cmd = new SignupCommand(body.email(), null, body.nickname(), channel.name(), body.consents().stream()
                .map(c -> new SignupCommand.ConsentItem(c.item(), c.agreed(), c.termsVer())).toList(), req.getRemoteAddr(),
                body.attribution() == null ? null : body.attribution().input());
        AuthTokens t = social.signup(codec.decode(AuthCookies.read(req, AuthCookies.JOIN)), AuthCookies.read(req, AuthCookies.SOCIAL_JOIN), cmd,
                body.deviceIdentifier(), req.getRemoteAddr());
        boolean app = channel == SalesChannel.APP;
        ResponseEntity.BodyBuilder b = ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, AuthCookies.clear(AuthCookies.JOIN, AuthCookies.JOIN_PATH).toString())
                .header(HttpHeaders.SET_COOKIE, AuthCookies.clear(AuthCookies.SOCIAL_JOIN, AuthCookies.JOIN_PATH).toString());
        if (!app) b.header(HttpHeaders.SET_COOKIE, AuthCookies.set(AuthCookies.REFRESH, AuthCookies.REFRESH_PATH, t.refreshToken(), props.refreshTokenTtl()).toString());
        return b.body(new TokenResponse(t.accessToken(), t.accessTokenExpiresAt(), app ? t.refreshToken() : null, t.identityReverificationRequired()));
    }

    @GetMapping("/api/members/me/login-methods")
    public List<SocialLoginService.LoginMethod> methods(@AuthenticationPrincipal Jwt jwt) {
        return social.methods(Long.parseLong(jwt.getSubject()));
    }

    @DeleteMapping("/api/members/me/login-methods/{provider}")
    public List<SocialLoginService.LoginMethod> unlink(@AuthenticationPrincipal Jwt jwt, @PathVariable String provider, HttpServletRequest req) {
        return social.unlink(Long.parseLong(jwt.getSubject()), provider, req.getRemoteAddr());
    }

    private static ResponseEntity<StartResponse> started(SocialLoginService.Started s) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, AuthCookies.set(AuthCookies.SOCIAL_STATE, AuthCookies.IDV_PATH, s.nonce(), Duration.ofMinutes(10)).toString())
                .body(new StartResponse(s.authorizeUrl()));
    }
}
