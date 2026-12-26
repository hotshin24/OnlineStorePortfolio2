package com.shop.product;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 가격 시험의 준비 (STB-123): 스타일의 할인 한도를 99%로 올려 둔다. 원래 한도는 기준 한도로 남아, 그것을 넘는 할인은 전처럼 결재를 기다린다.
 * 한도를 올린 두 사람은 1번과 12번이라 7번(요청), 9번과 3번(결재)과 겹치지 않는다.
 */
final class LimitSeed {

    static final String BY = "TEST-LIMIT";

    private LimitSeed() {}

    static void raise(JdbcTemplate jdbc, long... styleIds) {
        for (long s : styleIds) {
            Integer before = jdbc.queryForObject("SELECT DISCOUNT_LIMIT_RT FROM PRD_STYLE WHERE STYLE_ID = ?", Integer.class, s);
            int effective = before == null ? 40 : before;
            jdbc.update("INSERT INTO PRD_DISCOUNT_LIMIT_CHANGE_REQUEST (STYLE_ID, CHANGE_REQUEST_SN, LIMIT_CHANGE_DIRECTION_CD, LIMIT_CHANGE_STATUS_CD, BEFORE_DISCOUNT_LIMIT_RT, BEFORE_EFFECTIVE_LIMIT_RT,"
                    + " AFTER_DISCOUNT_LIMIT_RT, AFTER_EFFECTIVE_LIMIT_RT, COMPANY_DEFAULT_LIMIT_RT, SPECIAL_DISCOUNT_BASIS_LIMIT_RT, LIMIT_CHANGE_REASON_CD, LIMIT_CHANGE_REASON_CN, REQUESTED_BY_ADMIN_USER_ID,"
                    + " REQUESTED_AT, DECIDED_BY_ADMIN_USER_ID, DECIDED_AT, APPLIED_AT, RUNNING_OVER_LIMIT_CNT, RESERVED_OVER_LIMIT_CNT, IMPACT_CHECKED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                    + " VALUES (?, 900, 'EXPAND', 'APPLIED', ?, ?, 99, 99, 40, ?, 'OTHER', '시험 준비', 1, '2026-12-01', 12, '2026-12-01', '2026-12-01', 0, 0, '2026-12-01', 'SYSTEM', ?)",
                    s, before, effective, effective, BY);
            jdbc.update("UPDATE PRD_STYLE SET DISCOUNT_LIMIT_RT = 99 WHERE STYLE_ID = ?", s);
        }
    }

    static void restore(JdbcTemplate jdbc) {
        jdbc.update("UPDATE PRD_STYLE s JOIN PRD_DISCOUNT_LIMIT_CHANGE_REQUEST r ON r.STYLE_ID = s.STYLE_ID AND r.CREATED_BY = ? SET s.DISCOUNT_LIMIT_RT = r.BEFORE_DISCOUNT_LIMIT_RT", BY);
        jdbc.update("DELETE FROM PRD_DISCOUNT_LIMIT_CHANGE_REQUEST WHERE CREATED_BY = ?", BY);
    }
}
