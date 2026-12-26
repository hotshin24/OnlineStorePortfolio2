package com.shop.admin;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class DashboardConsentStateTest {
    static String sql() throws Exception {
        var config = new Configuration();
        String resource = "mapper/admin/AdminDashboardMapper.xml";
        try (var in = DashboardConsentStateTest.class.getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, config, resource, config.getSqlFragments()).parse();
        }
        return config.getMappedStatement("com.shop.admin.dashboard.AdminDashboardMapper.consents")
                .getBoundSql(Map.of("from", LocalDateTime.of(2026, 12, 26, 0, 0),
                        "to", LocalDateTime.of(2026, 12, 27, 0, 0))).getSql().trim();
    }

    @Test
    void sqlLineCommentEndsBeforeChangedKeysSelect() throws Exception {
        assertThat(sql()).containsPattern("--[^\\r\\n]*\\R\\s*SELECT DISTINCT c\\.MEMBER_ID");
    }

    @Test
    void comparesLastMemberChoicesAtBothBoundaries() throws Exception {
        assertThat(sql()).contains("ORDER BY c.CONSENT_CHANGED_AT DESC, c.CONSENT_ID DESC", "previousChoice", "latestChoice",
                "m.TEST_ACCOUNT_YN = 'N'", "COALESCE(p.previousAgreedYn, 'N')");
    }
    @Test
    void currentChoicesAndChangedKeysAvoidSortingTheWholeHistory() throws Exception {
        assertThat(sql()).contains("changedKeys AS", "c.CURRENT_YN = 'Y'",
                "c.CONSENT_CHANGED_AT >= (SELECT fromAt FROM bounds)",
                "c.CONSENT_CHANGED_AT < (SELECT toAt FROM bounds)",
                "LIMIT 1", "UNION ALL");
        assertThat(sql()).doesNotContain("ROW_NUMBER()", "SELECT c.*");
    }
}
