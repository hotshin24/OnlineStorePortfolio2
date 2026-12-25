package com.shop.common.crypto;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** 값의 목록에 비밀키로 확인 값을 만든다. 키는 이 서버의 환경 변수에만 있어 DB만 바꿀 수 있는 사람은 맞는 값을 만들지 못한다 (WC-457 A) */
@Component
public class ProofSigner {

    private static final Logger log = LoggerFactory.getLogger(ProofSigner.class);

    private final Map<String, SecretKeySpec> keys = new HashMap<>();
    private final String version;

    public ProofSigner(ProofProperties p, CryptoProperties others) {
        this.version = p.version();
        if (p.keys() != null) p.keys().forEach((v, k) -> {
            if (k == null || k.isBlank()) return;
            byte[] raw = Base64.getDecoder().decode(k.trim());
            if (raw.length != 32) throw new IllegalStateException("확인 값의 키는 32바이트여야 함: 버전 " + v);
            if (others.hmacKeys().containsValue(k.trim()) || others.encryptionKeys().containsValue(k.trim()) || k.trim().equals(others.ciHmacKey())) throw new IllegalStateException("확인 값의 키를 다른 키와 같게 쓸 수 없음: 버전 " + v);
            keys.put(v, new SecretKeySpec(raw, "HmacSHA256"));
        });
        if (!ready()) log.warn("SHOP_CRYPTO_PROOF_KEY가 없어 협력사 계좌 승인과 지급 요청, 승인, 송금 시작을 막습니다");
    }

    public boolean ready() { return version != null && keys.containsKey(version); }

    public String version() { return version; }

    public void requireReady() {
        if (!ready()) throw new BusinessException(ErrorCode.PROOF_KEY_MISSING, "계좌와 지급이 바뀌지 않았는지 확인하는 키가 서버에 없어 처리할 수 없습니다. 관리자에게 알려 주세요.");
    }

    public boolean knows(String version) { return version != null && keys.containsKey(version); }

    /** 칸마다 길이를 앞에 붙여 잇는다. 그냥 이으면 "12"+"3"과 "1"+"23"이 같아진다. NULL과 빈 글도 다르다 */
    public String sign(String version, List<?> fields) {
        StringBuilder b = new StringBuilder();
        for (Object f : fields) {
            if (f == null) b.append("-;");
            else b.append(f.toString().length()).append(':').append(f).append(';');
        }
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(keys.get(version));
            return HexFormat.of().formatHex(m.doFinal(b.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("확인 값을 만들지 못함", e);
        }
    }

    public static boolean same(String a, String b) {
        return a != null && b != null && MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
