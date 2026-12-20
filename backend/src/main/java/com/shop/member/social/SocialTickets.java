package com.shop.member.social;

import com.shop.common.crypto.FieldCipher;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Base64;

/**
 * 소셜 로그인 쿠키·state 값 (구현 IM-928 A). 서버 키로 AES-GCM 암호화해 위조하면 열리지 않는다(가입 진행 쿠키와 같은 방식, C-183).
 * - state: 제공자, 목적(LOGIN·LINK·REAUTH), 돌아갈 쪽, 회원 ID(연결·재확인), nonce, 만료. 브라우저 쿠키의 nonce와 같아야 한다(CSRF).
 * - 가입: 제공자 사용자 ID·이메일·닉네임·응답 원문·리프레시 토큰 (30분, 본인인증과 약관 동의를 기다림).
 * - 재확인: 소셜만 쓰는 회원이 탈퇴 전에 제공자로 다시 로그인했음 (5분, C-298 A).
 */
@Component
public class SocialTickets {

    private static final String SEP = "\u001f";
    private final FieldCipher cipher;

    public SocialTickets(FieldCipher cipher) {
        this.cipher = cipher;
    }

    public record State(String provider, String intent, String next, Long memberId, String nonce, Instant expiresAt) {}

    public record Signup(String provider, String externalId, String email, boolean emailVerified, String nickname, String profileJson,
                         String refreshToken, Instant expiresAt) {}

    public record Reauth(long memberId, String provider, Instant expiresAt) {}

    public String encode(State s) {
        return seal("S", s.provider(), s.intent(), nz(s.next()), s.memberId() == null ? "" : s.memberId().toString(), s.nonce(), s.expiresAt().toString());
    }

    public State decodeState(String v) {
        String[] p = open(v, "S", 7);
        if (p == null) return null;
        return new State(p[1], p[2], en(p[3]), p[4].isEmpty() ? null : Long.valueOf(p[4]), p[5], Instant.parse(p[6]));
    }

    public String encode(Signup s) {
        return seal("J", s.provider(), s.externalId(), nz(s.email()), s.emailVerified() ? "Y" : "N", nz(s.nickname()), s.profileJson(),
                nz(s.refreshToken()), s.expiresAt().toString());
    }

    public Signup decodeSignup(String v) {
        String[] p = open(v, "J", 9);
        if (p == null) return null;
        return new Signup(p[1], p[2], en(p[3]), "Y".equals(p[4]), en(p[5]), p[6], en(p[7]), Instant.parse(p[8]));
    }

    public String encode(Reauth r) {
        return seal("R", Long.toString(r.memberId()), r.provider(), r.expiresAt().toString());
    }

    public Reauth decodeReauth(String v) {
        String[] p = open(v, "R", 4);
        if (p == null) return null;
        return new Reauth(Long.parseLong(p[1]), p[2], Instant.parse(p[3]));
    }

    private String seal(String... parts) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(cipher.encrypt(String.join(SEP, parts)));
    }

    private String[] open(String value, String kind, int n) {
        if (value == null || value.isBlank()) return null;
        try {
            String[] p = cipher.decryptToString(Base64.getUrlDecoder().decode(value)).split(SEP, -1);
            return p.length == n && kind.equals(p[0]) ? p : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String nz(String s) { return s == null ? "" : s; }

    private static String en(String s) { return s.isEmpty() ? null : s; }
}
