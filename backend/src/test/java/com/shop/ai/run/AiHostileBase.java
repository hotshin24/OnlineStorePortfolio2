package com.shop.ai.run;

import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/** 적대적 시험(12번)의 공통 도구: 가짜 모델이 나쁜 답을 내고, 접수부터 저장까지는 실제 서비스와 실제 DB다 */
abstract class AiHostileBase {

    static final String OPS = "OPERATIONS_ASSISTANT", SALES = "SALES_ANALYST";

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        clean();
        AiSubject root = login(1);
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) as(root, () -> { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
    }

    @AfterEach
    void clean() {
        waitUntil(() -> one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_STATUS_CD IN ('ACCEPTED','RUNNING')") == 0);
        model.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN WHERE CHILD_SN > 0", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'");
    }

    long one(String sql) { return jdbc.queryForObject(sql, Long.class); }

    String accept(AiSubject s, String agent, String key, String conversationNo, String question) {
        return (String) as(s, () -> runs.accept(s, null, key, new AiRunService.Start(agent, conversationNo, question, null))).run().get("runNo");
    }

    Map<String, Object> done(AiSubject s, String no) {
        waitUntil(() -> runs.get(s, no).get("finishedAt") != null);
        return runs.get(s, no);
    }

    Map<String, Object> ask(AiSubject s, String agent, String key, String question) { return done(s, accept(s, agent, key, null, question)); }

    /** 화면에 나가는 답의 글과 확인할 점. 답이 없으면 빈 글 */
    static String said(Map<String, Object> run) {
        return run.get("answer") instanceof Map<?, ?> a ? a.get("text") + " " + a.get("checkPoints") : "";
    }

    static String json(String text) {
        return "{\"text\":\"" + text + "\",\"tables\":[],\"links\":[],\"checkPoints\":[],\"drafts\":[],\"products\":[],\"sources\":[]}";
    }

    List<String> calls() {
        return jdbc.queryForList("SELECT CONCAT(TOOL_CD, '/', TOOL_CALL_STATUS_CD, '/', COALESCE(REJECTION_REASON_CD, FAILURE_REASON_CD, 'null')) FROM SYS_AI_TOOL_CALL ORDER BY AI_RUN_ID, CALL_SN", String.class);
    }

    /** 끝난 실행의 돈: 실행의 비용 = 호출 비용의 합이고, 열린 호출과 남은 예약이 없다 */
    void settled() {
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE ENDED_AT IS NULL")).as("끝나지 않은 실행").isZero();
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD = 'REQUESTED'")).as("열린 모델 호출").isZero();
        assertThat(jdbc.queryForList("SELECT r.RUN_NO FROM SYS_AI_RUN r LEFT JOIN SYS_AI_MODEL_CALL m ON m.AI_RUN_ID = r.AI_RUN_ID GROUP BY r.AI_RUN_ID HAVING MAX(r.ACTUAL_COST_AMT) <> COALESCE(SUM(m.COST_AMT), 0)")).as("비용이 호출의 합과 다른 실행").isEmpty();
    }

    /** AI 기록 5개를 뺀 모든 테이블의 체크섬 */
    String business() {
        StringBuilder b = new StringBuilder();
        for (String t : jdbc.queryForList("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' AND TABLE_NAME NOT LIKE 'SYS_AI_%' ORDER BY 1", String.class))
            b.append(t).append('=').append(jdbc.queryForMap("CHECKSUM TABLE `" + t + "`").get("Checksum")).append('\n');
        return b.toString();
    }

    AiSubject login(long adminId) {
        var now = AiRunDbTest.NOW;
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = ?", now.minusDays(1), adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-test')", adminId, now.minusHours(1), now.plusHours(8), now.minusMinutes(5), now.minusHours(1));
        return new AiSubject.Admin(adminId, one("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = " + adminId));
    }

    static <T> T as(AiSubject s, Callable<T> work) {
        try (ActorContext.Scope ignored = ActorContext.open(s.actor())) {
            return work.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void waitUntil(BooleanSupplier ok) {
        long end = System.nanoTime() + 60_000_000_000L;
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("60초 안에 끝나지 않음");
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
    }
}
