package com.shop.common.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

/** 회원 액세스 토큰 발급·검증 (IM-21 A: Nimbus JOSE, HS256). 관리자는 DB 세션 (IM-115 A). */
@Component
public class JwtService {

    public static final String TYP = "typ";
    /** 회원 토큰의 기기 행 ID (탈퇴 신청·비밀번호 변경 때 이 기기 말고 다른 기기 계열을 폐기, 구현 IM-240 A·IM-244 A) */
    public static final String DEVICE = "dsid";
    /** 이 토큰을 만든 로그인(리프레시 토큰 계열). 로그아웃하면 그 로그인의 액세스 토큰만 바로 막는다 (STB-118). 이 값으로 토큰을 만들거나 로그인할 수는 없다 */
    public static final String SESSION = "sid";
    private final JwtProperties props;
    private final Clock clock;
    private final SecretKey memberKey;

    public JwtService(JwtProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
        this.memberKey = key(props.memberKey());
    }

    private static SecretKey key(String b64) {
        if (b64 == null || b64.isBlank()) throw new IllegalStateException("JWT 키 설정이 비어 있음 (shop.jwt, .env 확인)");
        byte[] raw = Base64.getDecoder().decode(b64.trim());
        if (raw.length < 32) throw new IllegalStateException("HS256 키는 32바이트 이상: " + raw.length);
        return new SecretKeySpec(raw, "HmacSHA256");
    }

    private SecretKey keyOf(TokenAudience aud) {
        return memberKey;
    }

    public IssuedToken issue(TokenAudience aud, long subjectId) {
        return issue(aud, subjectId, null, null);
    }

    public IssuedToken issue(TokenAudience aud, long subjectId, Long deviceSessionId, String session) {
        Instant now = clock.instant();
        Instant exp = now.plus(props.accessTokenTtl());
        JWTClaimsSet.Builder b = new JWTClaimsSet.Builder()
                .issuer(props.issuer()).subject(Long.toString(subjectId)).claim(TYP, aud.name())
                .issueTime(Date.from(now)).expirationTime(Date.from(exp)).jwtID(UUID.randomUUID().toString());
        if (deviceSessionId != null) b.claim(DEVICE, deviceSessionId);
        if (session != null) b.claim(SESSION, session);
        JWTClaimsSet claims = b.build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        try {
            jwt.sign(new MACSigner(keyOf(aud)));
        } catch (JOSEException e) {
            throw new IllegalStateException("JWT 서명 실패", e);
        }
        return new IssuedToken(jwt.serialize(), exp);
    }

    /** 이 종류의 키로 서명됐고, 발급자·만료·typ가 맞는 토큰만 통과시키는 검증기. */
    public JwtDecoder decoder(TokenAudience aud) {
        NimbusJwtDecoder d = NimbusJwtDecoder.withSecretKey(keyOf(aud)).macAlgorithm(MacAlgorithm.HS256).build();
        JwtTimestampValidator expiry = new JwtTimestampValidator();
        expiry.setClock(clock);   // 발급(issue)과 같은 시계로 만료를 본다
        d.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithValidators(java.util.List.of(expiry, new JwtIssuerValidator(props.issuer()))),
                jwt -> aud.name().equals(jwt.getClaimAsString(TYP)) ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "토큰 종류가 다름", null))));
        return d;
    }

    public record IssuedToken(String value, Instant expiresAt) {}
}
