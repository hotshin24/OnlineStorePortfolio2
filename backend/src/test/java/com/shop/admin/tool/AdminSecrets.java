package com.shop.admin.tool;

import com.shop.common.crypto.CryptoProperties;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.crypto.PropertiesKeyProvider;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;

import java.util.HexFormat;
import java.util.Map;

/**
 * 로컬 DB에 첫 관리자를 손 SQL로 넣을 때 쓰는 값 계산 (IM-120 A: 관리자 계정은 시드하지 않음).
 * .env의 암호화·HMAC 키로 휴대폰 암호문·해시와 Argon2id 비밀번호 해시를 만들어 INSERT 문을 찍는다. DB에는 쓰지 않는다.
 * 실행: backend 폴더에서 set -a; . ../.env; set +a; ./gradlew -q adminSecrets --args="로그인ID 휴대폰번호 임시비밀번호"
 */
public final class AdminSecrets {

    public static void main(String[] args) {
        if (args.length != 3) throw new IllegalArgumentException("인자: 로그인ID 휴대폰번호 임시비밀번호");
        CryptoProperties p = new CryptoProperties(Map.of(1, env("SHOP_CRYPTO_ENC_KEY_1")), 1, Map.of("1", env("SHOP_CRYPTO_HMAC_KEY_1")), "1",
                env("SHOP_CRYPTO_CI_HMAC_KEY"));
        sql(args[0], args[1], args[2], p).forEach(System.out::println);
    }

    /** 문장 4개 (관리자, 변수, 최고 관리자 역할, 창고 전체 범위). AdminAuthTest가 같은 문장으로 로그인까지 확인한다 */
    public static java.util.List<String> sql(String loginId, String phoneRaw, String pw, CryptoProperties p) {
        String phone = phoneRaw.replaceAll("[^0-9]", "");
        PropertiesKeyProvider keys = new PropertiesKeyProvider(p);
        HexFormat hex = HexFormat.of().withUpperCase();
        String enc = hex.formatHex(new FieldCipher(keys).encrypt(phone));
        String ver = p.hmacVersion();
        String hash = hex.formatHex(new Hasher(keys).hmac(ver, phone));
        String pwHash = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode(pw);
        return java.util.List.of(
                "INSERT INTO SYS_ADMIN_USER (LOGIN_ID, EMPLOYEE_NO, ADMIN_NM, ADMIN_USER_STATUS_CD, STATUS_CHANGED_AT, MOBILE_PHONE_NUMBER_ENC,"
                        + " MOBILE_PHONE_NUMBER_HASH, HASH_KEY_VER, PASSWORD_HASH, PASSWORD_CHANGED_AT, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, CREATED_BY_TYPE_CD, CREATED_BY)\n  VALUES ('"
                        + loginId + "', 'E00000001', '최고관리자', 'PENDING', NOW(6), X'" + enc + "', X'" + hash + "', '" + ver + "', '" + pwHash
                        + "', NOW(6), 0, 'SYSTEM', 'MANUAL');",
                "SET @a = LAST_INSERT_ID();",
                "INSERT INTO SYS_ADMIN_USER_ROLE (ADMIN_USER_ID, ADMIN_ROLE_ID, VALID_FROM_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                        + " SELECT @a, ADMIN_ROLE_ID, NOW(6), 'SYSTEM', 'MANUAL' FROM SYS_ADMIN_ROLE WHERE ROLE_CD = 'SUPER_ADMIN';",
                "INSERT INTO SYS_ADMIN_USER_SCOPE (ADMIN_USER_ID, SCOPE_TYPE_CD, ALL_TARGET_YN, VALID_FROM_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                        + " VALUES (@a, 'WAREHOUSE', 'Y', NOW(6), 'SYSTEM', 'MANUAL');");
    }

    private static String env(String k) {
        String v = System.getenv(k);
        if (v == null || v.isBlank()) throw new IllegalStateException(k + " 환경 변수가 없습니다 (.env)");
        return v;
    }
}
