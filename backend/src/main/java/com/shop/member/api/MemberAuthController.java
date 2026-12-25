package com.shop.member.api;

import com.shop.common.web.SalesChannel;
import com.shop.member.MemberPolicy;
import com.shop.member.service.AuthService;
import com.shop.member.service.AuthTokens;
import com.shop.member.service.JoinTicketCodec;
import com.shop.member.service.SignupCommand;
import com.shop.member.service.SignupService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/** 가입·로그인·토큰 재발급·로그아웃 (IM-26 A). 리프레시 토큰은 웹이면 쿠키, 앱이면 본문 (IM-25 A). 판매 채널은 헤더 X-Sales-Channel (IM-36 A). */
@RestController
@RequestMapping("/api/members")
public class MemberAuthController {

    private final SignupService signup;
    private final AuthService auth;
    private final JoinTicketCodec codec;
    private final MemberPolicy props;

    public MemberAuthController(SignupService signup, AuthService auth, JoinTicketCodec codec, MemberPolicy props) {
        this.signup = signup;
        this.auth = auth;
        this.codec = codec;
        this.props = props;
    }

    /** termsVer는 받아도 쓰지 않는다: 동의 행 문서 버전은 서버 설정값 (C-299 A, 구현 IM-378 A) */
    public record ConsentRequest(@NotBlank String item, boolean agreed, @Size(max = 20) String termsVer) {}

    /**
     * attribution: 가입 유입 경로 (구현 IM-758 A). 고객 앱이 첫 방문 UTM(브라우저 저장소)과 이번 방문 UTM·유입 주소·OS를 보낸다. 없어도 된다.
     * 값은 서버가 다듬고 잘못되거나 긴 값은 그 칸만 비우거나 자른다(가입을 막지 않음, IM-759 A)
     */
    public record SignupRequest(@NotBlank @Email @Size(max = 254) String email,
                                @NotBlank @Size(min = 8, max = 64) String password,
                                @Size(max = 20) String nickname,
                                @NotEmpty List<@Valid ConsentRequest> consents,
                                @Valid AttributionRequest attribution) {}

    public record AttributionRequest(String firstVisitUtmSource, String firstVisitUtmMedium,
                                     String firstVisitUtmCampaign, String joinUtmSource,
                                     String joinUtmMedium, String joinUtmCampaign,
                                     String referrer, String osCd) {
        com.shop.member.service.JoinAttributions.Input input() {
            return new com.shop.member.service.JoinAttributions.Input(firstVisitUtmSource, firstVisitUtmMedium, firstVisitUtmCampaign,
                    joinUtmSource, joinUtmMedium, joinUtmCampaign, referrer, osCd);
        }
    }

    public record SignupResponse(String memberNo) {}

    public record LoginRequest(@NotBlank String email, @NotBlank String password,
                               @NotBlank @Size(max = 100) String deviceIdentifier) {}

    /** refreshToken은 앱(APP)일 때만 본문에 있다. identityReverificationRequired: 휴대폰 본인인증이 필요한 회원 (C-15, 구현 IM-379 B) */
    public record TokenResponse(String accessToken, Instant accessTokenExpiresAt, String refreshToken, Instant refreshTokenExpiresAt,
                                boolean identityReverificationRequired) {}

    /** 앱(채널 APP)은 본문에 리프레시 토큰을 넣고, 웹은 쿠키를 쓴다. */
    public record RefreshRequest(String refreshToken) {}

    @PostMapping("/signup")
    public ResponseEntity<SignupResponse> signup(@RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                                 @Valid @RequestBody SignupRequest body, HttpServletRequest req) {
        String memberNo = signup.signup(codec.decode(AuthCookies.read(req, AuthCookies.JOIN)), new SignupCommand(body.email(), body.password(),
                body.nickname(), channel.name(), body.consents().stream()
                .map(c -> new SignupCommand.ConsentItem(c.item(), c.agreed(), c.termsVer())).toList(), req.getRemoteAddr(),
                body.attribution() == null ? null : body.attribution().input()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.SET_COOKIE, AuthCookies.clear(AuthCookies.JOIN, AuthCookies.JOIN_PATH).toString())
                .body(new SignupResponse(memberNo));
    }

    /** 가입 진행 쿠키(SHOP_JOIN)의 본인인증 결과: 가린 이름·생년월일·휴대폰, 14세 미만, 이미 가입한 회원과 가린 이메일 (구현 IM-463 A) */
    @GetMapping("/signup/identity")
    public SignupService.JoinPreview signupIdentity(HttpServletRequest req) {
        return signup.preview(codec.decode(AuthCookies.read(req, AuthCookies.JOIN)));
    }

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                               @Valid @RequestBody LoginRequest body, HttpServletRequest req) {
        AuthTokens t = auth.login(body.email(), body.password(), channel.name(), body.deviceIdentifier(), req.getRemoteAddr());
        return tokens(t, channel == SalesChannel.APP);
    }

    @PostMapping("/token/refresh")
    public ResponseEntity<TokenResponse> refresh(@RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                                 @RequestBody(required = false) RefreshRequest body, HttpServletRequest req) {
        boolean app = channel == SalesChannel.APP;
        String token = app ? (body == null ? null : body.refreshToken()) : AuthCookies.read(req, AuthCookies.REFRESH);
        return tokens(auth.refresh(token, req.getRemoteAddr()), app);
    }

    @PostMapping("/token/logout")
    public ResponseEntity<Void> logout(@RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                       @RequestBody(required = false) RefreshRequest body, HttpServletRequest req) {
        String token = channel == SalesChannel.APP ? (body == null ? null : body.refreshToken()) : AuthCookies.read(req, AuthCookies.REFRESH);
        auth.logout(token);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, AuthCookies.clear(AuthCookies.REFRESH, AuthCookies.REFRESH_PATH).toString()).build();
    }

    private ResponseEntity<TokenResponse> tokens(AuthTokens t, boolean app) { return tokens(t, app, props); }

    static ResponseEntity<TokenResponse> tokens(AuthTokens t, boolean app, MemberPolicy props) {
        if (app) return ResponseEntity.ok(new TokenResponse(t.accessToken(), t.accessTokenExpiresAt(), t.refreshToken(), t.refreshTokenExpiresAt(), t.identityReverificationRequired()));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE,
                        AuthCookies.set(AuthCookies.REFRESH, AuthCookies.REFRESH_PATH, t.refreshToken(), props.refreshTokenTtl()).toString())
                .body(new TokenResponse(t.accessToken(), t.accessTokenExpiresAt(), null, t.refreshTokenExpiresAt(), t.identityReverificationRequired()));
    }

}
