package com.shop.member.social;

import com.shop.common.crypto.FieldCipher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 데모 소셜 제공자 (구현 IM-928 A, 로컬·데모 전용). 실제 OAuth와 같은 순서로 흉내 낸다:
 * 인가 주소 = 백엔드의 데모 동의 쪽(/api/members/social/demo/authorize) → 사용자가 고르면 코드·state를 들고 redirectUri로 돌아온다.
 * 코드는 (제공자, 데모 사용자)를 서버 키로 암호화한 값이라 위조할 수 없다. "Demo user"는 제공자마다 고정 ID라 두 번째부터는 같은 계정으로 로그인된다.
 * 테스트는 {@link #failNextRevoke}로 폐기 실패를 만든다.
 */
@Component
@ConditionalOnProperty(name = "shop.member.social.client", havingValue = "demo", matchIfMissing = true)
public class DemoSocialProviderClient implements SocialProviderClient {

    static final Set<String> PROVIDERS = Set.of("KAKAO", "NAVER", "GOOGLE", "APPLE");
    private static final String SEP = "\u001f";

    private final FieldCipher cipher;
    private final Map<String, Boolean> failRevoke = new ConcurrentHashMap<>();

    public DemoSocialProviderClient(FieldCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public String authorizeUrl(String provider, String state, String redirectUri) {
        return "/api/members/social/demo/authorize?provider=" + provider + "&state=" + enc(state) + "&redirect_uri=" + enc(redirectUri);
    }

    /** 데모 동의 쪽이 고른 사람으로 코드를 만든다. subject: "demo"(고정 데모 사용자), "new"(새 사람), 그 밖은 그 값이 사용자 ID(테스트) */
    public String issueCode(String provider, String subject) {
        String id = "new".equals(subject) ? UUID.randomUUID().toString() : "demo".equals(subject) ? "demo-user-1" : subject;
        String plain = provider + SEP + id + SEP + System.currentTimeMillis();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(cipher.encrypt(plain));
    }

    @Override
    public Profile exchange(String provider, String code, String redirectUri) {
        String[] p;
        try {
            p = cipher.decryptToString(Base64.getUrlDecoder().decode(code)).split(SEP, -1);
        } catch (RuntimeException e) {
            throw new SocialProviderException("invalid_grant", "인가 코드가 맞지 않습니다.");
        }
        if (p.length != 3 || !p[0].equals(provider)) throw new SocialProviderException("invalid_grant", "인가 코드가 맞지 않습니다.");
        if (System.currentTimeMillis() - Long.parseLong(p[2]) > 10 * 60_000L) throw new SocialProviderException("invalid_grant", "인가 코드가 만료됐습니다.");
        String lower = provider.toLowerCase();
        String externalId = lower + "-" + p[1];
        String short8 = p[1].replace("-", "").substring(0, Math.min(8, p[1].replace("-", "").length()));
        String email = lower + "." + short8 + "@" + lower + ".demo";
        String nick = Character.toUpperCase(lower.charAt(0)) + lower.substring(1) + " user " + short8.substring(0, 4);
        String json = "{\"id\":\"" + externalId + "\",\"email\":\"" + email + "\",\"nickname\":\"" + nick + "\",\"demo\":true}";
        return new Profile(externalId, email, true, nick, json, "demo-refresh-" + UUID.randomUUID());
    }

    @Override
    public void revoke(String provider, String externalId, String refreshToken) {
        if (failRevoke.remove(externalId) != null) throw new SocialProviderException("server_error", "데모 제공자 폐기 실패(테스트가 정함)");
    }

    /** 테스트용: 다음 폐기를 한 번 실패시킨다 */
    public void failNextRevoke(String externalId) {
        failRevoke.put(externalId, true);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
