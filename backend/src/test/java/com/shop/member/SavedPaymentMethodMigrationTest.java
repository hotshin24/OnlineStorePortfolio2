package com.shop.member;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 저장 결제수단을 34칸으로 바꾸는 마이그레이션 (회원 C-329 A, 사용자 승인 2026-12-25): 표에 자료가 있으면 구조를 바꾸지 않고 멈춘다.
 * 다른 시험이 함께 쓰는 DB를 건드리지 않게 자기 컨테이너를 쓴다.
 */
class SavedPaymentMethodMigrationTest {

    @Test
    @DisplayName("저장 결제수단에 한 행이라도 있으면 V201에서 멈추고 저장 결제수단과 동의 표는 그대로다. 행을 비우면 이어서 끝까지 적용된다")
    void stopsWhenRowsExist() {
        try (MySQLContainer db = new MySQLContainer("mysql:8.4").withDatabaseName("shop").withConfigurationOverride("mysql-conf").withEnv("TZ", "Asia/Seoul")
                .withUrlParam("characterEncoding", "UTF-8").withUrlParam("connectionTimeZone", "Asia/Seoul")) {
            db.start();
            DriverManagerDataSource ds = new DriverManagerDataSource(db.getJdbcUrl(), "root", db.getPassword());
            JdbcTemplate jdbc = new JdbcTemplate(ds);
            Flyway.configure().dataSource(ds).locations("classpath:db/migration").target("200").load().migrate();
            // 이 시험은 "행이 있다"만 만든다: 다른 규칙과 부모 행은 이 시험 DB에서만 보지 않는다
            jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) c -> {
                try (var s = c.createStatement()) {
                    for (String ck : checks(jdbc)) s.execute("ALTER TABLE MBR_SAVED_PAYMENT_METHOD ALTER CHECK " + ck + " NOT ENFORCED");
                    s.execute("SET SESSION sql_mode = ''");
                    s.execute("SET SESSION foreign_key_checks = 0");
                    s.execute("INSERT INTO MBR_SAVED_PAYMENT_METHOD (MEMBER_ID, CREATED_BY) VALUES (1, 'test')");
                }
                return null;
            });
            List<String> before = shape(jdbc);
            Flyway all = Flyway.configure().dataSource(ds).locations("classpath:db/migration").load();
            assertThatThrownBy(all::migrate).isInstanceOf(FlywayException.class).hasMessageContaining("MBR_SAVED_PAYMENT_METHOD has rows");
            assertThat(shape(jdbc)).isEqualTo(before);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_SAVED_PAYMENT_METHOD", Integer.class)).isEqualTo(1);

            jdbc.update("DELETE FROM MBR_SAVED_PAYMENT_METHOD");
            for (String ck : checks(jdbc)) jdbc.execute("ALTER TABLE MBR_SAVED_PAYMENT_METHOD ALTER CHECK " + ck + " ENFORCED");
            all.repair();
            all.migrate();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'MBR_SAVED_PAYMENT_METHOD'", Integer.class)).isEqualTo(34);
        }
    }

    private static List<String> checks(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'MBR_SAVED_PAYMENT_METHOD' AND CONSTRAINT_TYPE = 'CHECK'",
                String.class);
    }

    private static List<String> shape(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT CONCAT(TABLE_NAME, '.', COLUMN_NAME, ' ', COLUMN_TYPE, ' ', IS_NULLABLE) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()"
                + " AND TABLE_NAME IN ('MBR_SAVED_PAYMENT_METHOD', 'MBR_CONSENT') UNION ALL SELECT CONCAT(CONSTRAINT_NAME, ' ', CHECK_CLAUSE) FROM information_schema.CHECK_CONSTRAINTS"
                + " WHERE CONSTRAINT_SCHEMA = DATABASE() AND (CONSTRAINT_NAME LIKE 'CK_MBR_CONSENT%' OR CONSTRAINT_NAME LIKE 'CK_MBR_SAVED_PAYMENT_METHOD%') ORDER BY 1", String.class);
    }
}
