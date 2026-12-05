package com.shop.common.crypto;

import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 검색용 해시 (공통 결정 5번): HMAC-SHA256 32바이트(BINARY(32)). 정규화는 호출하는 쪽이 한다(이메일 소문자 등).
 * 행의 HASH_KEY_VER와 같은 버전 키로 계산한다. CI 해시는 CI 전용 키(C-25). 무작위 토큰(리프레시 토큰 등)은 SHA-256.
 */
@Component
public class Hasher {

    private final KeyProvider keys;

    public Hasher(KeyProvider keys) {
        this.keys = keys;
    }

    public String currentVersion() {
        return keys.currentHmacVersion();
    }

    public byte[] hmac(String version, String normalized) {
        return normalized == null ? null : mac(keys.hmacKey(version), normalized);
    }

    /** 키 교체 기간 조회용: 버전마다 계산한 해시 (C-25). */
    public java.util.List<byte[]> hmacAllVersions(String normalized) {
        return keys.hmacVersions().stream().map(v -> hmac(v, normalized)).toList();
    }

    public byte[] ci(String ci) {
        return mac(keys.ciHmacKey(), ci);
    }

    public static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] mac(SecretKey key, String value) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(key);
            return m.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC 실패", e);
        }
    }
}
