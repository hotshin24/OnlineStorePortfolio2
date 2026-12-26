package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.assertThat;

/** 실제 매퍼 SQL을 읽되 CTE 자료로 한정: 회원·동의 원장은 수정하지 않는다. */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class DashboardConsentStateDbTest {
    @Autowired JdbcTemplate jdbc;

    @Test
    void repeatedChoicesNoPriorChoiceTieAndExcludedMembers() throws Exception {
        String members = "SELECT 1 MEMBER_ID, 'ACTIVE' MEMBER_STATUS_CD, 'N' TEST_ACCOUNT_YN"
                + " UNION ALL SELECT 2, 'ACTIVE', 'N' UNION ALL SELECT 3, 'ACTIVE', 'N'"
                + " UNION ALL SELECT 4, 'ACTIVE', 'N' UNION ALL SELECT 5, 'ACTIVE', 'Y'"
                + " UNION ALL SELECT 6, 'WITHDRAWN', 'N' UNION ALL SELECT 7, 'DORMANT', 'N'";
        // 1: Y→N→Y (순증0), 2: N→Y→N (순증0), 3: 최초N (감소0),
        // 4: 같은 시각은 ID가 큰 Y, 5·6: 제외, 7: Y→N (감소1).
        String[][] choices = {{"1","Y","25 12:00:00"},{"1","N","26 10:00:00"},{"1","Y","26 11:00:00"},
                {"2","N","25 12:00:00"},{"2","Y","26 10:00:00"},{"2","N","26 11:00:00"},
                {"3","N","26 10:00:00"},{"4","N","26 00:00:00"},{"4","Y","26 00:00:00"},
                {"5","Y","26 10:00:00"},{"6","Y","26 10:00:00"},
                {"7","Y","25 12:00:00"},{"7","N","26 10:00:00"},
                {"1","N","27 00:00:00"}};
        StringBuilder history = new StringBuilder();
        for (int i=0; i<choices.length; i++) {
            if (i>0) history.append(" UNION ALL ");
            history.append("SELECT ").append(i+1).append(" CONSENT_ID, ").append(choices[i][0])
                    .append(" MEMBER_ID, 'ADVERTISING_SMS' CONSENT_ITEM_CD, '").append(choices[i][1])
                    .append("' AGREED_YN, '").append(java.util.Set.of(5, 6, 8, 9, 10, 12, 13).contains(i) ? "Y" : "N")
                    .append("' CURRENT_YN, CAST('2026-12-").append(choices[i][2]).append("' AS DATETIME) CONSENT_CHANGED_AT");
        }
        String query = DashboardConsentStateTest.sql();
        assertThat(query).startsWith("WITH ");
        query = "WITH MBR_MEMBER AS (" + members + "), MBR_CONSENT AS (" + history + "), " + query.substring(5);
        var rows = jdbc.queryForList(query, "2026-12-27 00:00:00", "2026-12-26 00:00:00");
        assertThat(rows).hasSize(3);
        var sms = rows.stream().filter(r -> "ADVERTISING_SMS".equals(r.get("itemCd"))).findFirst().orElseThrow();
        assertThat(((Number)sms.get("agreedCnt")).longValue()).isEqualTo(2);
        assertThat(((Number)sms.get("todayAgreedCnt")).longValue()).isEqualTo(1);
        assertThat(((Number)sms.get("todayRevokedCnt")).longValue()).isEqualTo(1);
        rows.stream().filter(r -> !"ADVERTISING_SMS".equals(r.get("itemCd"))).forEach(r -> {
            assertThat(((Number)r.get("agreedCnt")).longValue()).isZero();
            assertThat(((Number)r.get("todayAgreedCnt")).longValue()).isZero();
            assertThat(((Number)r.get("todayRevokedCnt")).longValue()).isZero();
        });
    }

    @Test
    void withdrawalRemainsVisibleWhenNoMemberCurrentlyAgrees() throws Exception {
        String query = DashboardConsentStateTest.sql();
        query = "WITH MBR_MEMBER AS (SELECT 1 MEMBER_ID, 'ACTIVE' MEMBER_STATUS_CD, 'N' TEST_ACCOUNT_YN), "
                + "MBR_CONSENT AS (SELECT 1 CONSENT_ID, 1 MEMBER_ID, 'ADVERTISING_SMS' CONSENT_ITEM_CD, "
                + "'Y' AGREED_YN, 'N' CURRENT_YN, CAST('2026-12-25 12:00:00' AS DATETIME) CONSENT_CHANGED_AT "
                + "UNION ALL SELECT 2, 1, 'ADVERTISING_SMS', 'N', 'Y', CAST('2026-12-26 00:00:00' AS DATETIME)), "
                + query.substring(5);
        var rows = jdbc.queryForList(query, "2026-12-27 00:00:00", "2026-12-26 00:00:00");
        assertThat(rows).hasSize(3);
        var sms = rows.stream().filter(r -> "ADVERTISING_SMS".equals(r.get("itemCd"))).findFirst().orElseThrow();
        assertThat(((Number)sms.get("agreedCnt")).longValue()).isZero();
        assertThat(((Number)sms.get("todayAgreedCnt")).longValue()).isZero();
        assertThat(((Number)sms.get("todayRevokedCnt")).longValue()).isEqualTo(1);
    }

}
