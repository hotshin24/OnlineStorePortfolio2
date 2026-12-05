package com.shop.common.crypto;

import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;

/**
 * 컬럼 암호화 (공통 결정 5번): AES-256-GCM, 저장 형식은 키 버전 1바이트 + IV 12바이트 + 암호문 + 태그 16바이트(평문보다 29바이트 김).
 * 키 버전을 첫 바이트에서 읽어 옛 키로 만든 행도 복호화한다.
 */
@Component
public class FieldCipher {

    private static final int IV = 12, TAG_BITS = 128;
    private final KeyProvider keys;
    private final SecureRandom random = new SecureRandom();

    public FieldCipher(KeyProvider keys) {
        this.keys = keys;
    }

    public byte[] encrypt(String plain) {
        return plain == null ? null : encrypt(plain.getBytes(StandardCharsets.UTF_8));
    }

    public byte[] encrypt(byte[] plain) {
        if (plain == null) return null;
        int ver = keys.currentEncryptionVersion();
        byte[] iv = new byte[IV];
        random.nextBytes(iv);
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, keys.encryptionKey(ver), new GCMParameterSpec(TAG_BITS, iv));
            c.updateAAD(new byte[]{(byte) ver});
            byte[] ct = c.doFinal(plain);
            byte[] out = new byte[1 + IV + ct.length];
            out[0] = (byte) ver;
            System.arraycopy(iv, 0, out, 1, IV);
            System.arraycopy(ct, 0, out, 1 + IV, ct.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("암호화 실패", e);
        }
    }

    public String decryptToString(byte[] data) {
        byte[] p = decrypt(data);
        return p == null ? null : new String(p, StandardCharsets.UTF_8);
    }

    public byte[] decrypt(byte[] data) {
        if (data == null) return null;
        if (data.length < 1 + IV + 16) throw new IllegalArgumentException("암호문이 너무 짧음");
        int ver = data[0] & 0xff;
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, keys.encryptionKey(ver), new GCMParameterSpec(TAG_BITS, data, 1, IV));
            c.updateAAD(new byte[]{(byte) ver});
            return c.doFinal(data, 1 + IV, data.length - 1 - IV);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("복호화 실패(키 또는 데이터가 맞지 않음)", e);
        }
    }

    /** 이 키 버전이 지금 버전이 아니면 다시 암호화할 대상이다(키 교체 배치). */
    public boolean needsReencrypt(byte[] data) {
        return data != null && (data[0] & 0xff) != keys.currentEncryptionVersion();
    }
}
