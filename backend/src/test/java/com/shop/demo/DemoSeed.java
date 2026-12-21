package com.shop.demo;

import com.shop.common.crypto.CryptoProperties;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.crypto.PropertiesKeyProvider;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

/**
 * 로컬 화면용 데모 데이터 넣기 (구현 결정 IM-337 A, IM-338 A, IM-344 A). 로컬 DB에만 쓰고 운영 jar에는 들어가지 않는다(테스트 소스).
 * <ol>
 *   <li>빈 DB(bootRun으로 Flyway V1~V16만 적용, 테스트 데이터를 넣지 않은 상태)인지 확인한다.</li>
 *   <li>db/demo/demo.sql(생성기 tools/pdfgen/ddl/demo_sql.py)을 넣는다.</li>
 *   <li>db/demo/demo_images.tsv의 시안 이미지를 SHOP_DEMO_IMAGE_SOURCE에서, 카드 썸네일(thumbs/…)은 db/demo/thumbs에서 SHOP_MEDIA_ROOT/demo/로 복사한다 (이미지는 저장소에 올리지 않음, IM-338 A, IM-364 A). 썸네일은 데모 생성기를 먼저 돌려 만든다.</li>
 *   <li>데모 회원·관리자의 이메일·휴대폰 암호문과 해시, 비밀번호 해시를 .env 키로 다시 쓴다 (테스트 데이터 값은 테스트 키 기준이라 로그인이 안 됨).</li>
 * </ol>
 * 실행: backend 폴더에서 set -a; . ../.env; set +a; ./gradlew -q demoSeed
 */
public final class DemoSeed {

    static final String MEMBER_EMAIL = "demo@monowave.test";
    static final String MEMBER_PASSWORD = "Demo1234!";
    static final String ADMIN_PASSWORD = "Admin1234!";
    /** 데모로 로그인할 회원 (테스트 데이터 회원 1, 이메일 로그인 계정) */
    static final long MEMBER_ID = 1;

    public static void main(String[] args) throws Exception {
        Path repo = Path.of("..").toAbsolutePath().normalize();
        Path sqlFile = repo.resolve("db/demo/demo.sql");
        Path imageList = repo.resolve("db/demo/demo_images.tsv");
        // 화면 테스트·CI(frontend/e2e, 구현 IM-841 A)에는 시안 이미지가 없어 SHOP_DEMO_IMAGE_PLACEHOLDER=true면 없는 이미지를 회색 1px PNG로 채운다
        boolean placeholder = "true".equals(System.getenv("SHOP_DEMO_IMAGE_PLACEHOLDER"));
        Path imageSource = Path.of(placeholder ? System.getenv().getOrDefault("SHOP_DEMO_IMAGE_SOURCE", "/nonexistent") : env("SHOP_DEMO_IMAGE_SOURCE"));
        Path mediaRoot = Path.of(System.getenv().getOrDefault("SHOP_MEDIA_ROOT", "./build/media")).toAbsolutePath().normalize();
        CryptoProperties p = new CryptoProperties(Map.of(1, env("SHOP_CRYPTO_ENC_KEY_1")), 1, Map.of("1", env("SHOP_CRYPTO_HMAC_KEY_1")), "1",
                env("SHOP_CRYPTO_CI_HMAC_KEY"));
        String url = "jdbc:mysql://" + System.getenv().getOrDefault("MYSQL_HOST", "127.0.0.1") + ":" + System.getenv().getOrDefault("MYSQL_PORT", "3306")
                + "/" + System.getenv().getOrDefault("MYSQL_DATABASE", "shop") + "?characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul&allowPublicKeyRetrieval=true&useSSL=false";
        try (Connection c = DriverManager.getConnection(url, env("MYSQL_USER"), env("MYSQL_PASSWORD"))) {
            checkEmpty(c);
            int n = runSql(c, Files.readString(sqlFile, StandardCharsets.UTF_8));
            int images = copyImages(imageList, imageSource, repo.resolve("db/demo"), mediaRoot, placeholder);
            secrets(c, p);
            System.out.printf("데모 데이터: SQL %d문, 이미지 %d개 → %s%n", n, images, mediaRoot);
            System.out.printf("회원 로그인: %s / %s%n", MEMBER_EMAIL, MEMBER_PASSWORD);
            System.out.printf("관리자 로그인: admin.root(최고 관리자) 등 사용 중 관리자 / %s (2차 인증 번호는 백엔드 로그)%n", ADMIN_PASSWORD);
        }
    }

    private static void checkEmpty(Connection c) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT (SELECT COUNT(*) FROM PRD_STYLE) + (SELECT COUNT(*) FROM MBR_MEMBER)")) {
            r.next();
            if (r.getLong(1) > 0) {
                throw new IllegalStateException("빈 DB가 아닙니다. docker compose down -v → docker compose up -d → bootRun(Flyway만 적용) 뒤 다시 실행하세요");
            }
        }
    }

    /** 생성기 출력은 한 줄에 한 문장이라 줄 끝 ;로 나눈다 */
    private static int runSql(Connection c, String sql) throws SQLException {
        int n = 0;
        try (Statement s = c.createStatement()) {
            for (String line : sql.split("\n")) {
                String t = line.strip();
                if (t.isEmpty() || t.startsWith("--")) continue;
                s.execute(t.endsWith(";") ? t.substring(0, t.length() - 1) : t);
                n++;
            }
        }
        return n;
    }

    /** 회색 1×1 PNG (대체 이미지) */
    private static final byte[] PLACEHOLDER = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAAAAAA6fptVAAAACklEQVR4nGO4fwgAAuMBuMjlKgEAAAAASUVORK5CYII=");

    private static int copyImages(Path list, Path source, Path demoDir, Path mediaRoot, boolean placeholder) throws IOException {
        int n = 0;
        for (String line : Files.readAllLines(list, StandardCharsets.UTF_8)) {
            if (line.isBlank()) continue;
            String[] f = line.split("\t");
            Path target = mediaRoot.resolve(f[1]).normalize();
            if (!target.startsWith(mediaRoot)) throw new IllegalArgumentException("미디어 경로가 저장소 밖입니다: " + f[1]);
            Files.createDirectories(target.getParent());
            // thumbs/…는 데모 생성기가 잘라 만든 카드 썸네일 (db/demo/thumbs, IM-364 A), 나머지는 시안 images 폴더
            // generated/…는 생성 요청으로 받은 핏 가이드·원단 사진 (db/demo/generated, 구현 IM-441 A)
            Path from = f[0].startsWith("thumbs/") || f[0].startsWith("generated/") ? demoDir.resolve(f[0]) : source.resolve(f[0]);
            if (placeholder && !Files.exists(from)) Files.write(target, PLACEHOLDER);
            else Files.copy(from, target, StandardCopyOption.REPLACE_EXISTING);
            n++;
        }
        return n;
    }

    private static void secrets(Connection c, CryptoProperties p) throws SQLException {
        PropertiesKeyProvider keys = new PropertiesKeyProvider(p);
        FieldCipher cipher = new FieldCipher(keys);
        Hasher hasher = new Hasher(keys);
        String ver = p.hmacVersion();
        Argon2PasswordEncoder encoder = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();

        // 회원: 상세 행이 있는 회원 모두 이메일·휴대폰을 데모 값으로 (관리자 조회 화면이 복호화할 수 있게). 로그인은 회원 1(이메일 계정)만
        record M(long id, String name, String birth) {}
        List<M> members = new java.util.ArrayList<>();
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT m.MEMBER_ID, m.MEMBER_NM, DATE_FORMAT(m.BIRTH_DT, '%Y%m%d')"
                + " FROM MBR_MEMBER m JOIN MBR_MEMBER_DETAIL d ON d.MEMBER_ID = m.MEMBER_ID ORDER BY m.MEMBER_ID")) {
            while (r.next()) members.add(new M(r.getLong(1), r.getString(2), r.getString(3)));
        }
        for (M m : members) {
            String email = m.id() == MEMBER_ID ? MEMBER_EMAIL : "member" + m.id() + "@monowave.test";
            String phone = String.format("0101234%04d", m.id());
            update(c, "UPDATE MBR_MEMBER SET CI_HASH = ? WHERE MEMBER_ID = ?", hasher.ci("DEMO-CI-" + m.id()), m.id());
            update(c, "UPDATE MBR_MEMBER_DETAIL SET EMAIL_ENC = ?, EMAIL_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, MOBILE_PHONE_NUMBER_HASH = ?,"
                            + " MEMBER_NAME_BIRTH_DATE_HASH = ?, MEMBER_NAME_MOBILE_PHONE_NUMBER_LAST_FOUR_DIGITS_HASH = ?, HASH_KEY_VER = ? WHERE MEMBER_ID = ?",
                    cipher.encrypt(email), hasher.hmac(ver, email), cipher.encrypt(phone), hasher.hmac(ver, phone),
                    m.name() == null || m.birth() == null ? null : hasher.hmac(ver, m.name() + "|" + m.birth()),
                    m.name() == null ? null : hasher.hmac(ver, m.name() + "|" + phone.substring(phone.length() - 4)), ver, m.id());
        }
        update(c, "UPDATE MBR_LOGIN_ACCOUNT SET PASSWORD_HASH = ?, PREVIOUS_PASSWORD_HASH = NULL, PASSWORD_CHANGED_AT = NOW(6),"
                        + " NEXT_PASSWORD_CHANGE_NOTICE_DT = DATE_ADD(CURDATE(), INTERVAL 90 DAY), CONSECUTIVE_LOGIN_FAILURE_CNT = 0"
                        + " WHERE MEMBER_ID = ? AND LOGIN_TYPE_CD = 'EMAIL'",
                encoder.encode(MEMBER_PASSWORD), MEMBER_ID);

        // 관리자: 모든 계정의 휴대폰·이메일을 데모 값으로, 사용 중(ACTIVE) 계정은 같은 데모 비밀번호
        String adminHash = encoder.encode(ADMIN_PASSWORD);
        record A(long id, String loginId, String status) {}
        List<A> admins = new java.util.ArrayList<>();
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT ADMIN_USER_ID, LOGIN_ID, ADMIN_USER_STATUS_CD FROM SYS_ADMIN_USER")) {
            while (r.next()) admins.add(new A(r.getLong(1), r.getString(2), r.getString(3)));
        }
        for (A a : admins) {
            String ph = String.format("0109000%04d", a.id());
            String email = a.loginId() + "@monowave.test";
            updateAny(c, "UPDATE SYS_ADMIN_USER SET MOBILE_PHONE_NUMBER_ENC = ?, MOBILE_PHONE_NUMBER_HASH = ?, EMAIL_ENC = ?, EMAIL_HASH = ?, HASH_KEY_VER = ?"
                            + " WHERE ADMIN_USER_ID = ? AND MOBILE_PHONE_NUMBER_ENC IS NOT NULL",
                    cipher.encrypt(ph), hasher.hmac(ver, ph), cipher.encrypt(email), hasher.hmac(ver, email), ver, a.id());
            if ("ACTIVE".equals(a.status())) {
                update(c, "UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, PASSWORD_CHANGED_AT = NOW(6), CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", adminHash, a.id());
            }
        }
    }

    private static void update(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement q = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) q.setObject(i + 1, args[i]);
            if (q.executeUpdate() != 1) throw new IllegalStateException("1행이 아닙니다: " + sql);
        }
    }

    /** 퇴사 뒤 연락처를 파기한 관리자(AD-27 A)는 건너뛴다 */
    private static void updateAny(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement q = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) q.setObject(i + 1, args[i]);
            q.executeUpdate();
        }
    }

    private static String env(String k) {
        String v = System.getenv(k);
        if (v == null || v.isBlank()) throw new IllegalStateException(k + " 환경 변수가 없습니다 (.env)");
        return v;
    }
}
