package com.shop.common;

import com.shop.AppAccount;
import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.mysql.MySQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V41까지 쓰던 DB(옛 권한과 자료가 든 것)에 이 판을 올린 결과 (STB-117). 최신 자료에서 제한 계정의 주문부터 정리까지 흐름은 *AppAccountTest가 본다 */
@SpringBootTest(properties = {"shop.test.upgraded=1",
        "shop.test.app-account.locations=classpath:db/migration,classpath:db/callback"})   // 다른 시험이 자료를 바꾸지 않은 DB
@Import(TestcontainersConfiguration.class)
@AppAccount
@DirtiesContext
class UpgradedDbTest {

    @Autowired MySQLContainer mysql;

    @Test
    @DisplayName("올리기 전에는 앱 계정이 재고 원장과 로그를 고칠 수 있었고, 올린 뒤에는 추가만 된다")
    void oldRightsAreGone() throws SQLException {
        String after;
        try (Connection c = as(AppAccount.USER, AppAccount.PASSWORD)) {
            after = AppAccount.Config.grants(c);
        }
        for (String t : new String[]{"INV_STOCK_LEDGER"}) assertThat(AppAccount.Config.grantsBefore).contains("GRANT INSERT, UPDATE, DELETE ON `shop`.`" + t + "`");
        for (String t : new String[]{"INV_STOCK_LEDGER", "SYS_PII_ACCESS_LOG", "SYS_PII_ACCESS_LOG_SUBJECT", "SYS_ADMIN_ACTION_LOG", "SYS_DATA_CHANGE_LOG"}) {
            assertThat(after).contains("GRANT INSERT ON `shop`.`" + t + "`");
            denied("UPDATE " + t + " SET CREATED_BY = CREATED_BY WHERE 1 = 0");
            denied("DELETE FROM " + t + " WHERE 1 = 0");
        }
        assertThat(after).contains("GRANT INSERT, UPDATE, DELETE ON `shop`.`INV_STOCK`").contains("GRANT INSERT, UPDATE, DELETE ON `shop`.`ORD_ORDER`");
    }

    @Test
    @DisplayName("쓰던 자료의 행 수가 하나도 줄지 않는다")
    void rowsAreKept() throws SQLException {
        Map<String, Long> before = AppAccount.Config.rowsBefore, less = new TreeMap<>();
        try (Connection c = as(mysql.getUsername(), mysql.getPassword())) {
            Map<String, Long> now = AppAccount.Config.rows(c);
            before.forEach((t, n) -> {
                if (now.getOrDefault(t, -1L) < n) less.put(t, n - now.getOrDefault(t, 0L));
            });
        }
        assertThat(before.get("ORD_ORDER")).isPositive();
        assertThat(before.get("INV_STOCK_LEDGER")).isPositive();
        assertThat(less).isEmpty();
    }

    private void denied(String sql) {
        assertThatThrownBy(() -> {
            try (Connection c = as(AppAccount.USER, AppAccount.PASSWORD); Statement s = c.createStatement()) {
                s.execute(sql);
            }
        }).as(sql).isInstanceOf(SQLException.class).hasMessageContaining("denied");
    }

    private Connection as(String user, String password) throws SQLException {
        return DriverManager.getConnection(mysql.getJdbcUrl(), user, password);
    }
}
