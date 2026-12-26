package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.dashboard.AdminDashboardMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class DashboardMemberScopeTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired AdminDashboardMapper mapper;

    @Test void testMembersAreExcludedFromEveryMemberCount() {
        LocalDateTime from = LocalDateTime.of(2026, 12, 26, 0, 0), to = from.plusDays(1);
        // 기존 자료의 상태별 인원과 무관하게, 테스트 표시만 바꾸면 각 집계의 차이가 일치해야 한다.
        Long id = jdbc.queryForObject("SELECT MIN(m.MEMBER_ID) FROM MBR_MEMBER m JOIN MBR_MEMBER_DETAIL d ON d.MEMBER_ID = m.MEMBER_ID "
                + "WHERE m.MEMBER_STATUS_CD = 'ACTIVE' AND m.TEST_ACCOUNT_YN = 'N'", Long.class);
        assertThat(id).isNotNull();
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET LAST_LOGIN_AT = ? WHERE MEMBER_ID = ?", from.plusHours(12), id);
        Map<String, Object> before = mapper.memberCounts(from, to);
        jdbc.update("UPDATE MBR_MEMBER SET TEST_ACCOUNT_YN = 'Y' WHERE MEMBER_ID = ?", id);
        Map<String, Object> excluded = mapper.memberCounts(from, to);
        assertThat(count(excluded, "loginCnt")).isEqualTo(count(before, "loginCnt") - 1);
        assertThat(count(excluded, "totalCnt")).isEqualTo(count(before, "totalCnt") - 1);
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', WITHDRAWAL_REQUESTED_AT = ?, "
                + "WITHDRAWAL_SCHEDULED_AT = ?, WITHDRAWAL_TYPE_CD = 'SELF', WITHDRAWAL_REASON_CD = 'OTHER', WITHDRAWAL_REASON_CN = '시험' WHERE MEMBER_ID = ?",
                from, from.plusDays(7), id);
        assertThat(count(mapper.memberCounts(from, to), "withdrawalPendingCnt")).isEqualTo(count(before, "withdrawalPendingCnt"));
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'DORMANT', DORMANT_CONVERTED_AT = ?, LAST_ACTIVITY_AT = ?, DORMANT_NOTICE_PROCESSED_AT = ?, DORMANT_RELEASED_AT = NULL, WITHDRAWAL_TYPE_CD = NULL, WITHDRAWAL_REQUESTED_AT = NULL, "
                + "WITHDRAWAL_SCHEDULED_AT = NULL, WITHDRAWAL_REASON_CD = NULL, WITHDRAWAL_REASON_CN = NULL WHERE MEMBER_ID = ?", from, from.minusDays(366), from.minusDays(30), id);
        assertThat(count(mapper.memberCounts(from, to), "dormantCnt")).isEqualTo(count(before, "dormantCnt"));
    }

    private long count(Map<String, Object> row, String key) { return ((Number) row.get(key)).longValue(); }
}
