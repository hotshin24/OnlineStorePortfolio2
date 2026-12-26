package com.shop;

import com.shop.common.persistence.DbAccounts;
import org.flywaydb.core.Flyway;

import java.util.Map;

/**
 * 마이그레이션만 하고 끝나는 실행 (STB-117). 배포할 때 서버보다 먼저 한 번 돌린다. 소유 계정의 비밀번호는 이 실행에만 주고,
 * 서버는 SPRING_FLYWAY_ENABLED=false로 켜서 그 비밀번호를 갖지 않는다. 그러면 서버가 뚫려도 표를 지우거나 권한을 바꾸는 계정은 새지 않는다.
 * 로컬: ./gradlew dbMigrate. 배포한 jar: java -Dloader.main=com.shop.DbMigrate -cp backend.jar org.springframework.boot.loader.launch.PropertiesLauncher
 */
public final class DbMigrate {

    private DbMigrate() {
    }

    public static void main(String[] args) {
        String url = env("SHOP_DB_URL", "jdbc:mysql://" + env("MYSQL_HOST", "127.0.0.1") + ":" + env("MYSQL_PORT", "3306") + "/" + env("MYSQL_DATABASE", "shop")
                + "?characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul&forceConnectionTimeZoneToSession=false&allowPublicKeyRetrieval=true&useSSL=false");
        var result = Flyway.configure()
                .dataSource(url, env("MYSQL_OWNER_USER", "shop_owner"), env("MYSQL_OWNER_PASSWORD", null))
                .locations("classpath:db/migration", "classpath:db/callback")
                .placeholders(Map.of("appUser", env("MYSQL_USER", "shop_app")))
                .callbacks(new DbAccounts(new DbAccounts.Account(env("MYSQL_JOB_USER", ""), env("MYSQL_JOB_PASSWORD", "")), new DbAccounts.Account(env("MYSQL_READER_USER", ""), null)))
                .load().migrate();
        System.out.println("마이그레이션 " + result.migrationsExecuted + "개 적용, 지금 판 " + (result.targetSchemaVersion == null ? result.initialSchemaVersion : result.targetSchemaVersion));
    }

    private static String env(String name, String otherwise) {
        String v = System.getenv(name);
        if (v != null && !v.isBlank()) return v;
        if (otherwise == null) throw new IllegalStateException("환경 변수 " + name + "가 없음");
        return otherwise;
    }
}
