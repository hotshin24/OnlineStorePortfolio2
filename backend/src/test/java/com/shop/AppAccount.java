package com.shop;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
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
 * 시험이 자료를 준비하고 지우는 JdbcTemplate만 문장마다 역할을 켰다 끈다. 같은 연결과 트랜잭션을 쓰므로 원래 시험과 순서가 달라지지 않는다.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Import(AppAccount.Config.class)
@TestPropertySource(properties = {
        "spring.flyway.placeholders.appUser=" + AppAccount.USER, "shop.db.job.user=" + AppAccount.JOB, "shop.db.job.password=" + AppAccount.PASSWORD, "shop.db.reader.user=" + AppAccount.READER,
        "spring.flyway.locations=classpath:db/migration,classpath:db/testdata,classpath:db/callback"})
public @interface AppAccount {

    String USER = "app_flow_test";
    String JOB = "job_flow_test";
    String READER = "reader_flow_test";
    String PASSWORD = "App-flow-1!";

    @TestConfiguration(proxyBeanMethods = false)
    class Config {

        @Bean
        static BeanPostProcessor appAccountPool(ObjectProvider<MySQLContainer> mysql) {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessBeforeInitialization(Object bean, String name) {
                    if (bean instanceof HikariDataSource pool) {
                        root(mysql.getObject(), "CREATE USER IF NOT EXISTS '" + USER + "'@'%' IDENTIFIED BY '" + PASSWORD + "'; CREATE USER IF NOT EXISTS '" + JOB + "'@'%' IDENTIFIED BY '" + PASSWORD + "';"
                                + " CREATE USER IF NOT EXISTS '" + READER + "'@'%' IDENTIFIED BY '" + PASSWORD + "'; CREATE ROLE IF NOT EXISTS shop_test_owner;"
                                + " GRANT ALL PRIVILEGES ON shop.* TO shop_test_owner; GRANT shop_test_owner TO '" + USER + "'@'%';"
                                // 컨테이너의 기본 계정이 소유 계정 몫을 한다. 권한은 db/init/01-accounts.sh와 같게
                                + " GRANT ALL PRIVILEGES ON shop.* TO '" + mysql.getObject().getUsername() + "'@'%' WITH GRANT OPTION;");
                        pool.setUsername(USER);
                        pool.setPassword(PASSWORD);
                    }
                    return bean;
                }
            };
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
