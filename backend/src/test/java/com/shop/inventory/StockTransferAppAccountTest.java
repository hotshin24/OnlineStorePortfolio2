package com.shop.inventory;

import com.shop.AppAccount;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import javax.sql.DataSource;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 창고 이동: StockTransferTest를 운영과 같은 제한된 앱 계정으로 다시 돌린다 (STB-117) */
@AppAccount
@DisplayName("창고 이동 (제한된 앱 계정)")
class StockTransferAppAccountTest extends StockTransferTest {

    @Autowired
    DataSource pool;

    @Test
    @DisplayName("이 시험의 서버 연결은 앱 계정이고, 재고 원장을 고치거나 지울 수 없다")
    void serverUsesAppAccount() throws SQLException {
        try (var c = pool.getConnection(); var s = c.createStatement()) {
            try (var r = s.executeQuery("SELECT CURRENT_USER(), CURRENT_ROLE()")) {
                assertThat(r.next()).isTrue();
                assertThat(r.getString(1)).startsWith(AppAccount.USER + "@");
                assertThat(r.getString(2)).isEqualTo("NONE");
            }
            for (String sql : new String[]{"UPDATE INV_STOCK_LEDGER SET NORMAL_DELTA_QTY = 0 WHERE 1 = 0", "DELETE FROM INV_STOCK_LEDGER WHERE 1 = 0"})
                assertThatThrownBy(() -> s.execute(sql)).as(sql).isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getErrorCode()).isEqualTo(1142));
        }
    }
}
