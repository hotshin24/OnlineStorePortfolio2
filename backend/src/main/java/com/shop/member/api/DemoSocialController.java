package com.shop.member.api;

import com.shop.common.env.NotInProduction;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.social.DemoSocialProviderClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 데모 소셜 제공자의 동의 쪽 (구현 IM-928 A, 데모 제공자일 때만). 실제 카카오·애플 동의 화면 자리를 흉내 낸다:
 * 고르면 인가 코드·state를 들고 고객 앱 /auth/callback으로 돌아간다. 돌아갈 주소는 사이트 안 /auth/callback만 받는다.
 * 실제 제공자처럼 이 브라우저가 마지막으로 고른 사람을 쿠키(제공자마다 30일)로 기억해 "다시 그 사람으로"를 보인다.
 */
@RestController
@NotInProduction
@ConditionalOnProperty(name = "shop.member.social.client", havingValue = "demo")
public class DemoSocialController {

    private static final Map<String, String[]> LOOK = Map.of(
            "KAKAO", new String[] {"Kakao", "#FEE500", "rgba(0,0,0,.85)"},
            "NAVER", new String[] {"Naver", "#03C75A", "#000"},
            "GOOGLE", new String[] {"Google", "#fff", "#1f1f1f"},
            "APPLE", new String[] {"Apple", "#000", "#fff"});

    private final DemoSocialProviderClient demo;

    public DemoSocialController(DemoSocialProviderClient demo) {
        this.demo = demo;
    }

    @GetMapping("/api/members/social/demo/authorize")
    public ResponseEntity<String> authorize(@RequestParam String provider, @RequestParam String state,
                                            @RequestParam("redirect_uri") String redirectUri, @RequestParam(required = false) String subject,
                                            @CookieValue(name = "SHOP_DEMO_SOCIAL", required = false) String remembered) {
        String[] look = LOOK.get(provider);
        if (look == null || !redirectUri.startsWith("/auth/callback"))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "데모 동의 요청이 잘못됐습니다.");
        String back = redirectUri + (redirectUri.contains("?") ? "&" : "?") + "provider=" + provider + "&state=" + enc(state);
        if ("cancel".equals(subject))
            return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, back + "&error=access_denied").build();
        String last = lastFor(remembered, provider);
        if ("demo".equals(subject) || "new".equals(subject) || ("last".equals(subject) && last != null)) {
            String id = "new".equals(subject) ? java.util.UUID.randomUUID().toString() : "demo".equals(subject) ? "demo-user-1" : last;
            return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, back + "&code=" + enc(demo.issueCode(provider, id)))
                    .header(HttpHeaders.SET_COOKIE, org.springframework.http.ResponseCookie.from("SHOP_DEMO_SOCIAL", remember(remembered, provider, id))
                            .path("/api/members/social/demo").httpOnly(true).sameSite("Lax").maxAge(java.time.Duration.ofDays(30)).build().toString())
                    .build();
        }
        String self = "/api/members/social/demo/authorize?provider=" + provider + "&state=" + enc(state) + "&redirect_uri=" + enc(redirectUri) + "&subject=";
        String name = look[0];
        String html = """
                <!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                <title>Continue with %1$s (demo)</title><style>
                body{margin:0;font-family:Roboto,"Noto Sans KR",sans-serif;background:#f3ede3;color:#333;display:flex;min-height:100vh;align-items:center;justify-content:center}
                main{background:#fff;max-width:420px;width:calc(100%% - 40px);padding:40px 30px;box-sizing:border-box}
                h1{font-size:21px;margin:0 0 10px} p{font-size:14px;line-height:20px;color:#666;margin:0 0 25px}
                a{display:block;text-align:center;text-decoration:none;font-size:15px;font-weight:500;line-height:50px;margin-bottom:10px}
                .p{background:%2$s;color:%3$s;border:1px solid %4$s} .s{border:1px solid #333;color:#333} .c{color:#666;text-decoration:underline;line-height:30px}
                .tag{display:inline-block;font-size:11px;letter-spacing:.04em;text-transform:uppercase;background:#a64b00;color:#f3ede3;padding:2px 10px;margin-bottom:15px}
                </style></head><body><main aria-labelledby="t"><span class="tag">Demo provider</span>
                <h1 id="t">Continue with %1$s</h1>
                <p>This is a stand-in for the %1$s consent screen. MONOWAVE asks %1$s for your email address, nickname and profile picture only.</p>
                %6$s
                <a class="p" href="%5$sdemo">Continue as the demo %1$s user</a>
                <a class="s" href="%5$snew">Continue as a new %1$s user</a>
                <a class="c" href="%5$scancel">Cancel</a>
                </main></body></html>
                """.formatted(HtmlUtils.htmlEscape(name), look[1], look[2], "#fff".equals(look[1]) ? "#747775" : look[1], HtmlUtils.htmlEscape(self),
                last == null ? "" : "<a class=\"p\" href=\"" + HtmlUtils.htmlEscape(self) + "last\">Continue as the %1$s user you used last time</a>"
                        .replace("%1$s", HtmlUtils.htmlEscape(name)));
        return ResponseEntity.ok().contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8)).body(html);
    }

    /** 쿠키 값: "KAKAO=id|GOOGLE=id". id는 데모가 만든 UUID나 demo-user-1이라 구분 글자가 없다 */
    private static String lastFor(String cookie, String provider) {
        if (cookie == null) return null;
        for (String part : cookie.split("\\|")) {
            int i = part.indexOf('=');
            if (i > 0 && part.substring(0, i).equals(provider) && part.substring(i + 1).matches("[A-Za-z0-9-]{1,64}")) return part.substring(i + 1);
        }
        return null;
    }

    private static String remember(String cookie, String provider, String id) {
        StringBuilder b = new StringBuilder(provider).append('=').append(id);
        if (cookie != null)
            for (String part : cookie.split("\\|"))
                if (!part.startsWith(provider + "=") && part.matches("[A-Z]+=[A-Za-z0-9-]{1,64}")) b.append('|').append(part);
        return b.toString();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
