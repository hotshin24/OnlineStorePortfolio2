package com.shop.common.crypto;

import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 설정값(환경 변수)에서 키를 읽는 구현 (IM-23 A, 로컬·테스트). */
@Component
public class PropertiesKeyProvider implements KeyProvider {

    private final Map<Integer, SecretKey> enc = new HashMap<>();
    private final Map<String, SecretKey> hmac = new HashMap<>();
    private final int encVersion;
    private final String hmacVersion;
    private final SecretKey ci;

    public PropertiesKeyProvider(CryptoProperties p) {
        p.encryptionKeys().forEach((v, k) -> {
            if (v < 1 || v > 255) throw new IllegalStateException("암호화 키 버전은 1~255: " + v);
            enc.put(v, key(k, "AES"));
        });
        p.hmacKeys().forEach((v, k) -> hmac.put(v, key(k, "HmacSHA256")));
        encVersion = p.encryptionVersion();
        hmacVersion = p.hmacVersion();
        ci = key(p.ciHmacKey(), "HmacSHA256");
        if (!enc.containsKey(encVersion)) throw new IllegalStateException("지금 암호화 키 버전이 없음: " + encVersion);
        if (!hmac.containsKey(hmacVersion)) throw new IllegalStateException("지금 HMAC 키 버전이 없음: " + hmacVersion);
    }

    private static SecretKey key(String b64, String alg) {
        if (b64 == null || b64.isBlank()) throw new IllegalStateException("키 설정이 비어 있음 (shop.crypto, .env 확인)");
        byte[] raw = Base64.getDecoder().decode(b64.trim());
        if (raw.length != 32) throw new IllegalStateException("키는 32바이트여야 함: " + raw.length);
        return new SecretKeySpec(raw, alg);
    }

    @Override public int currentEncryptionVersion() { return encVersion; }

    @Override public SecretKey encryptionKey(int version) {
        SecretKey k = enc.get(version);
        if (k == null) throw new IllegalStateException("암호화 키 버전 없음: " + version);
        return k;
    }

    @Override public String currentHmacVersion() { return hmacVersion; }

    @Override public SecretKey hmacKey(String version) {
        SecretKey k = hmac.get(version);
        if (k == null) throw new IllegalStateException("HMAC 키 버전 없음: " + version);
        return k;
    }

    @Override public List<String> hmacVersions() {
        List<String> out = new ArrayList<>();
        out.add(hmacVersion);
        hmac.keySet().stream().filter(v -> !v.equals(hmacVersion)).sorted().forEach(out::add);
        return out;
    }

    @Override public SecretKey ciHmacKey() { return ci; }
}
