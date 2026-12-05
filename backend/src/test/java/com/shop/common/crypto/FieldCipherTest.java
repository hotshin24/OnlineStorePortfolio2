package com.shop.common.crypto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 컬럼 암호화 형식과 키 교체 (공통 결정 5번, C-25, IM-23 A). DB 없이 돈다. */
class FieldCipherTest {

    private static String key(int b) {
        byte[] k = new byte[32];
        java.util.Arrays.fill(k, (byte) b);
        return Base64.getEncoder().encodeToString(k);
    }

    private static PropertiesKeyProvider provider(int encVersion, Map<Integer, String> enc) {
        return new PropertiesKeyProvider(new CryptoProperties(enc, encVersion, Map.of("1", key(9)), "1", key(8)));
    }

    @Test
    @DisplayName("암호문은 평문보다 29바이트 길고 첫 바이트가 키 버전")
    void formatHasVersionIvAndTag() {
        FieldCipher c = new FieldCipher(provider(1, Map.of(1, key(1))));
        byte[] enc = c.encrypt("kim@example.com");
        assertThat(enc).hasSize("kim@example.com".length() + 29);
        assertThat(enc[0]).isEqualTo((byte) 1);
        assertThat(c.decryptToString(enc)).isEqualTo("kim@example.com");
        assertThat(c.encrypt("kim@example.com")).isNotEqualTo(enc); // IV가 매번 다름
    }

    @Test
    @DisplayName("키 교체 뒤에도 옛 버전 암호문을 읽는다")
    void oldVersionStillDecrypts() {
        byte[] old = new FieldCipher(provider(1, Map.of(1, key(1)))).encrypt("010-1234-5678");
        FieldCipher rotated = new FieldCipher(provider(2, Map.of(1, key(1), 2, key(2))));
        assertThat(rotated.decryptToString(old)).isEqualTo("010-1234-5678");
        assertThat(rotated.needsReencrypt(old)).isTrue();
        assertThat(rotated.encrypt("x")[0]).isEqualTo((byte) 2);
    }

    @Test
    @DisplayName("다른 키나 바뀐 데이터는 복호화 실패")
    void tamperFails() {
        byte[] enc = new FieldCipher(provider(1, Map.of(1, key(1)))).encrypt("secret");
        assertThatThrownBy(() -> new FieldCipher(provider(1, Map.of(1, key(3)))).decrypt(enc)).isInstanceOf(IllegalArgumentException.class);
        enc[enc.length - 1] ^= 1;
        assertThatThrownBy(() -> new FieldCipher(provider(1, Map.of(1, key(1)))).decrypt(enc)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("HMAC은 같은 값이면 같은 32바이트, CI는 전용 키")
    void hmac() {
        Hasher h = new Hasher(provider(1, Map.of(1, key(1))));
        assertThat(h.hmac("1", "kim@example.com")).hasSize(32).isEqualTo(h.hmac("1", "kim@example.com"));
        assertThat(h.ci("CI-1")).isNotEqualTo(h.hmac("1", "CI-1"));
    }
}
