package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.query.AdminAuditService;
import com.shop.admin.service.ActionLogWriter;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.history.DataChangeLog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 실제 MyBatis INSERT와 커밋 직전 기록, 감사 상세의 양방향 연결을 함께 확인한다. */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class AdminChangeTransactionTest {
    @Autowired DataChangeLog changes;
    @Autowired ActionLogWriter actions;
    @Autowired AdminAuditService audit;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tm;
    @Autowired Clock clock;

    @Test void commitLinksBothAuditDetailsAndRollbackLeavesNeitherLog() {
        String ref = UUID.randomUUID().toString();
        LocalDateTime at = LocalDateTime.now(clock);
        TransactionTemplate tx = new TransactionTemplate(tm);
        try (var ignored = ActorContext.open(Actor.admin(1))) {
            try {
                tx.executeWithoutResult(s -> {
                    changes.record("PRD_STYLE", 1, Map.of("STYLE_NM", new Object[]{"이전", "이후"}), "SCREEN", null, ref, at);
                    actions.write(1, "UPDATE", "PRD_STYLE", "127.0.0.1", "{\"검증\":\"" + ref + "\"}", at, "PRD_STYLE", 1);
                });
                long actionId = jdbc.queryForObject("SELECT ADMIN_ACTION_LOG_ID FROM SYS_DATA_CHANGE_LOG WHERE CHANGE_REASON_CN = ?", Long.class, ref);
                long changeId = jdbc.queryForObject("SELECT DATA_CHANGE_LOG_ID FROM SYS_DATA_CHANGE_LOG WHERE CHANGE_REASON_CN = ?", Long.class, ref);
                assertThat((List<?>) audit.actionLog(actionId).row().get("dataChanges")).hasSize(1);
                assertThat(audit.dataChange(changeId).row().get("adminAction")).isNotNull();
                tx.executeWithoutResult(s -> {
                    changes.record("PRD_STYLE", 1, Map.of("STYLE_NM", new Object[]{"이후", "되돌림"}), "SCREEN", null, ref + "-rollback", at);
                    actions.write(1, "UPDATE", "PRD_STYLE", "127.0.0.1", "{\"검증\":\"" + ref + "-rollback\"}", at, "PRD_STYLE", 1);
                    s.setRollbackOnly();
                });
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE CHANGE_REASON_CN = ?", Long.class, ref + "-rollback")).isZero();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE REFERENCE_JSON ->> '$.검증' = ?", Long.class, ref + "-rollback")).isZero();
            } finally {
                jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE CHANGE_REASON_CN IN (?, ?)", ref, ref + "-rollback");
                jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE REFERENCE_JSON ->> '$.검증' IN (?, ?)", ref, ref + "-rollback");
            }
        }
    }
}
