package com.shop.common.history;

import com.shop.admin.domain.ActionLogRow;
import com.shop.admin.mapper.AdminMapper;
import com.shop.admin.service.ActionLogWriter;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** DB 없이 커밋 경계를 직접 진행한다. 실제 Spring/MyBatis 트랜잭션 검증은 서버 시험에서 한다. */
class AdminChangeLinkTest {
    private final DataChangeLogMapper changes = mock(DataChangeLogMapper.class);
    private final AdminMapper actions = mock(AdminMapper.class);
    private final DataChangeLog log = new DataChangeLog(changes);
    private final ActionLogWriter writer = new ActionLogWriter(actions);
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 26, 18, 0);
    private final List<Long> inserted = new ArrayList<>();

    AdminChangeLinkTest() {
        when(changes.insert(any())).thenAnswer(i -> { inserted.add(i.<DataChangeLog.Row>getArgument(0).adminActionLogId); return 1; });
        when(actions.insertActionLog(any())).thenAnswer(i -> { i.<ActionLogRow>getArgument(0).adminActionLogId = 209L; return 1; });
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach void clear() {
        for (var s : TransactionSynchronizationManager.getSynchronizations()) s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test void linksChangesWrittenBeforeAction() {
        try (var ignored = ActorContext.open(Actor.admin(1))) {
            record("PRD_STYLE", 1153, "STYLE_NM");
            action("PRD_STYLE", 1153);
            commit();
        }
        assertThat(inserted).containsExactly(209L);
    }

    @Test void linksChildTableAndSeveralChangedRowsToOneAction() {
        try (var ignored = ActorContext.open(Actor.admin(1))) {
            record("PRM_DISCOUNT_POLICY", 7, "USE_YN");
            record("PRM_DISCOUNT_POLICY_RULE", 7, "MAX_ISSUE_QTY");
            action("PRM_DISCOUNT_POLICY", 7);
            commit();
        }
        assertThat(inserted).containsExactly(209L, 209L);
    }

    @Test void rollbackDoesNotInsertChanges() {
        try (var ignored = ActorContext.open(Actor.admin(1))) {
            record("PRD_STYLE", 1153, "STYLE_NM");
        }
        assertThat(inserted).isEmpty();
    }

    @Test void explicitActionIdAndMemberChangesKeepTheirMeaning() {
        log.record("PRD_STYLE", 1153, Map.of("STYLE_NM", new Object[]{"전", "후"}), "API", 88L, null, now);
        try (var ignored = ActorContext.open(Actor.member(1))) {
            record("MBR_MEMBER_DETAIL", 1, "NICKNAME_NM");
        }
        assertThat(inserted).containsExactly(88L, null);
    }

    @Test void actionsAreMatchedByTargetInBulkOperation() {
        try (var ignored = ActorContext.open(Actor.admin(1))) {
            record("PRD_STYLE", 1, "STYLE_NM");
            record("PRD_STYLE", 2, "STYLE_NM");
            action("PRD_STYLE", 1);
            when(actions.insertActionLog(any())).thenAnswer(i -> { i.<ActionLogRow>getArgument(0).adminActionLogId = 210L; return 1; });
            action("PRD_STYLE", 2);
            commit();
        }
        assertThat(inserted).containsExactly(209L, 210L);
    }

    @Test void linksActionWrittenBeforeChange() {
        try (var ignored = ActorContext.open(Actor.admin(1))) {
            action("PRD_STYLE", 1153);
            record("PRD_STYLE", 1153, "STYLE_NM");
            commit();
        }
        assertThat(inserted).containsExactly(209L);
    }

    @Test void missingActionStillInsertsUnlinkedChange() {
        try (var ignored = ActorContext.open(Actor.admin(1))) {
            record("PRD_STYLE", 1153, "STYLE_NM");
            commit();
        }
        assertThat(inserted).containsExactly((Long) null);
    }

    @Test void ambiguousActionsStillInsertUnlinkedChange() {
        try (var ignored = ActorContext.open(Actor.admin(1))) {
            record("PRD_STYLE", 1153, "STYLE_NM");
            action("PRD_STYLE", 1153);
            action("PRD_STYLE", 1153);
            commit();
        }
        assertThat(inserted).containsExactly((Long) null);
    }

    @Test void uniqueExactTargetWinsAmongSeveralActions() {
        try (var ignored = ActorContext.open(Actor.admin(1))) {
            record("PRD_STYLE", 1153, "STYLE_NM");
            action("PRD_STYLE", 1153);
            when(actions.insertActionLog(any())).thenAnswer(i -> { i.<ActionLogRow>getArgument(0).adminActionLogId = 210L; return 1; });
            action("PRD_STYLE", 1154);
            commit();
        }
        assertThat(inserted).containsExactly(209L);
    }

    private void record(String table, long id, String column) {
        log.record(table, id, Map.of(column, new Object[]{"전", "후"}), "SCREEN", null, null, now);
    }
    private void action(String table, long id) {
        writer.write(1, "UPDATE", "PRD_STYLE", "127.0.0.1", "{}", now, table, id);
    }
    private void commit() {
        for (var s : TransactionSynchronizationManager.getSynchronizations()) s.beforeCommit(false);
    }
}
