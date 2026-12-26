package com.shop;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.mysql.MySQLContainer;

import javax.sql.DataSource;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 서버를 운영과 같은 제한된 앱 계정으로 돌리는 시험 (STB-117). 테이블은 컨테이너의 기본 계정(소유 계정 몫)이 만들고, 서버의 연결은 db/callback이 권한을 준 계정만 쓴다.
 * 정리·집계 프로시저의 주인도 운영처럼 작업 계정이다(DbAccounts). 운영 조회 계정도 함께 만든다.
 * 업그레이드 시험(shop.test.upgraded=1)은 이미 쓰던 DB에서 시작한다: V41까지, 앞의 콜백이 준 옛 권한, 자료까지 든 DB를 먼저 만들고({@link #USED_VERSION}), 서버가 켜지면서 그 위에 새 V 파일과 새 콜백을 올린다.
 * 나머지 제한 계정 시험은 일반 시험과 같은 최신 testdata를 빈 DB에 넣는다. V41 자료와 겹쳐 넣지 않는다.
 * 시험이 자료를 준비하고 지우는 JdbcTemplate만 문장마다 역할을 켰다 끈다. 같은 연결과 트랜잭션을 쓰므로 원래 시험과 순서가 달라지지 않는다.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Import(AppAccount.Config.class)
@TestPropertySource(properties = {
        "spring.flyway.placeholders.appUser=" + AppAccount.USER, "shop.db.job.user=" + AppAccount.JOB, "shop.db.job.password=" + AppAccount.PASSWORD, "shop.db.reader.user=" + AppAccount.READER,
        "spring.flyway.locations=${shop.test.app-account.locations:classpath:db/migration,classpath:db/callback,classpath:db/testdata}"})
public @interface AppAccount {

    String USER = "app_flow_test";
    String JOB = "job_flow_test";
    String READER = "reader_flow_test";
    String PASSWORD = "App-flow-1!";
    /** 12-25에 main에 올라 있던 마지막 V 파일 */
    String USED_VERSION = "41";

    @TestConfiguration(proxyBeanMethods = false)
    class Config {

        @Bean
        static BeanPostProcessor appAccountPool(ObjectProvider<MySQLContainer> mysql, Environment environment) {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessBeforeInitialization(Object bean, String name) {
                    if (bean instanceof HikariDataSource pool) {
                        root(mysql.getObject(), "CREATE USER IF NOT EXISTS '" + USER + "'@'%' IDENTIFIED BY '" + PASSWORD + "'; CREATE USER IF NOT EXISTS '" + JOB + "'@'%' IDENTIFIED BY '" + PASSWORD + "';"
                                + " CREATE USER IF NOT EXISTS '" + READER + "'@'%' IDENTIFIED BY '" + PASSWORD + "'; CREATE ROLE IF NOT EXISTS shop_test_owner;"
                                + " GRANT ALL PRIVILEGES ON shop.* TO shop_test_owner; GRANT shop_test_owner TO '" + USER + "'@'%';"
                                // 컨테이너의 기본 계정이 소유 계정 몫을 한다. 권한은 db/init/01-accounts.sh와 같게
                                + " GRANT ALL PRIVILEGES ON shop.* TO '" + mysql.getObject().getUsername() + "'@'%' WITH GRANT OPTION;");
                        if ("1".equals(environment.getProperty("shop.test.upgraded"))) used(mysql.getObject());
                        pool.setUsername(USER);
                        pool.setPassword(PASSWORD);
                    }
                    return bean;
                }
            };
        }

        /** 올리기 전의 앱 계정 권한과 표마다 행 수. 올린 뒤와 견준다 (UpgradedDbTest) */
        public static volatile String grantsBefore;
        public static volatile java.util.Map<String, Long> rowsBefore;

        private static void used(MySQLContainer mysql) {
            org.flywaydb.core.Flyway.configure().dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword()).target(USED_VERSION)
                    .locations("classpath:db/migration", "classpath:db/callback_before", "classpath:db/testdata_v41").placeholders(java.util.Map.of("appUser", USER)).load().migrate();
            try (var c = java.sql.DriverManager.getConnection(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())) {
                rowsBefore = rows(c);
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
            try (var c = java.sql.DriverManager.getConnection(mysql.getJdbcUrl(), USER, PASSWORD)) {
                grantsBefore = grants(c);
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
        }

        public static java.util.Map<String, Long> rows(java.sql.Connection c) throws SQLException {
            java.util.Map<String, Long> m = new java.util.TreeMap<>();
            try (Statement s = c.createStatement(); Statement n = c.createStatement(); var t = s.executeQuery("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'")) {
                while (t.next()) try (var r = n.executeQuery("SELECT COUNT(*) FROM " + t.getString(1))) {
                    r.next();
                    m.put(t.getString(1), r.getLong(1));
                }
            }
            return m;
        }

        public static String grants(java.sql.Connection c) throws SQLException {
            try (Statement s = c.createStatement(); var r = s.executeQuery("SHOW GRANTS")) {
                StringBuilder b = new StringBuilder();
                while (r.next()) b.append(r.getString(1)).append('\n');
                return b.toString();
            }
        }

        /** 시험의 준비와 정리만 역할을 켠다. 서버의 SQL은 MyBatis로 나가 역할이 꺼진 채 돈다 */
        @Bean
        @Primary
        JdbcTemplate testOwnerJdbc(DataSource dataSource) {
            return new JdbcTemplate(dataSource) {
                @Override
                protected void applyStatementSettings(Statement stmt) throws SQLException {
                    super.applyStatementSettings(stmt);
                    role(stmt, "shop_test_owner");
                }

                @Override
                protected void handleWarnings(Statement stmt) throws SQLException {
                    super.handleWarnings(stmt);
                    role(stmt, "NONE");
                }

                @Override
                protected void handleWarnings(Statement stmt, SQLException ex) {
                    super.handleWarnings(stmt, ex);
                    try {
                        role(stmt, "NONE");
                    } catch (SQLException e) {
                        ex.addSuppressed(e);
                    }
                }
            };
        }

        private static void role(Statement stmt, String role) throws SQLException {
            try (Statement s = stmt.getConnection().createStatement()) {
                s.execute("SET ROLE " + role);
            }
        }

        private static void root(MySQLContainer mysql, String sql) {
            try {
                var r = mysql.execInContainer("mysql", "-uroot", "-p" + mysql.getPassword(), "-e", sql);
                if (r.getExitCode() != 0) throw new IllegalStateException(r.getStderr());
            } catch (Exception e) {
                throw new DataAccessResourceFailureException("앱 계정을 만들지 못함", e);
            }
        }
    }
}
