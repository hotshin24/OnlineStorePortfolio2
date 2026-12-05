package com.shop.member.api;

import com.shop.member.MemberProperties;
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
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/** 가입·로그인·토큰 재발급·로그아웃 (IM-26 A). 리프레시 토큰은 웹이면 쿠키, 앱이면 본문 (IM-25 A). */
@RestController
@RequestMapping("/api/members")
public class MemberAuthController {

    private static final String CHANNEL = "PC|MOBILE_WEB|APP";
    private final SignupService signup;
    private final AuthService auth;
    private final JoinTicketCodec codec;
    private final MemberProperties props;

    public MemberAuthController(SignupService signup, AuthService auth, JoinTicketCodec codec, MemberProperties props) {
        this.signup = signup;
        this.auth = auth;
        this.codec = codec;
        this.props = props;
    }

    public record ConsentRequest(@NotBlank String item, boolean agreed, @Size(max = 20) String termsVer) {}

    public record SignupRequest(@NotBlank @Email @Size(max = 254) String email,
                                @NotBlank @Size(min = 8, max = 64) String password,
                                @Size(max = 20) String nickname,
                                @NotBlank @Pattern(regexp = CHANNEL) String channel,
                                @NotEmpty List<@Valid ConsentRequest> consents) {}

    public record SignupResponse(String memberNo) {}

    public record LoginRequest(@NotBlank String email, @NotBlank String password,
                               @NotBlank @Pattern(regexp = CHANNEL) String channel,
                               @NotBlank @Size(max = 100) String deviceIdentifier) {}

    /** refreshToken은 앱(APP)일 때만 본문에 있다. */
    public record TokenResponse(String accessToken, Instant accessTokenExpiresAt, String refreshToken, Instant refreshTokenExpiresAt) {}

    /** 앱은 본문에 리프레시 토큰을 넣고, 웹은 비워 두면 쿠키를 쓴다. */
    public record RefreshRequest(String refreshToken, @Pattern(regexp = CHANNEL) String channel) {}

    @PostMapping("/signup")
    public ResponseEntity<SignupResponse> signup(@Valid @RequestBody SignupRequest body, HttpServletRequest req) {
        String memberNo = signup.signup(codec.decode(AuthCookies.read(req, AuthCookies.JOIN)), new SignupCommand(body.email(), body.password(),
                body.nickname(), body.channel(), body.consents().stream()
                .map(c -> new SignupCommand.ConsentItem(c.item(), c.agreed(), c.termsVer())).toList(), req.getRemoteAddr()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.SET_COOKIE, AuthCookies.clear(AuthCookies.JOIN, AuthCookies.JOIN_PATH).toString())
                .body(new SignupResponse(memberNo));
    }

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest body, HttpServletRequest req) {
        AuthTokens t = auth.login(body.email(), body.password(), body.channel(), body.deviceIdentifier(), req.getRemoteAddr());
        return tokens(t, AuthCookies.isApp(body.channel()));
    }

    @PostMapping("/token/refresh")
    public ResponseEntity<TokenResponse> refresh(@Valid @RequestBody(required = false) RefreshRequest body, HttpServletRequest req) {
        boolean app = body != null && body.refreshToken() != null && !body.refreshToken().isBlank();
        String token = app ? body.refreshToken() : AuthCookies.read(req, AuthCookies.REFRESH);
        return tokens(auth.refresh(token, req.getRemoteAddr()), app);
    }

    @PostMapping("/token/logout")
    public ResponseEntity<Void> logout(@RequestBody(required = false) RefreshRequest body, HttpServletRequest req) {
        String token = body != null && body.refreshToken() != null ? body.refreshToken() : AuthCookies.read(req, AuthCookies.REFRESH);
        auth.logout(token);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, AuthCookies.clear(AuthCookies.REFRESH, AuthCookies.REFRESH_PATH).toString()).build();
    }

    private ResponseEntity<TokenResponse> tokens(AuthTokens t, boolean app) {
        if (app) return ResponseEntity.ok(new TokenResponse(t.accessToken(), t.accessTokenExpiresAt(), t.refreshToken(), t.refreshTokenExpiresAt()));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE,
                        AuthCookies.set(AuthCookies.REFRESH, AuthCookies.REFRESH_PATH, t.refreshToken(), props.refreshTokenTtl()).toString())
                .body(new TokenResponse(t.accessToken(), t.accessTokenExpiresAt(), null, t.refreshTokenExpiresAt()));
    }

}
