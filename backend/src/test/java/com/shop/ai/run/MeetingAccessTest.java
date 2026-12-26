package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, MeetingAccessTest.Config.class})
class MeetingAccessTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String OPS = "OPERATIONS_ASSISTANT";

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(kst).toInstant(), kst);
        }

        @Bean
        FakeAiModelClient model() { return new FakeAiModelClient(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired JdbcTemplate jdbc;

    private final List<CountDownLatch> latches = new ArrayList<>();
    private AiSubject root;

    @BeforeEach
    void setUp() {
        clean();
        root = login(1);
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) as(root, () -> { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
    }

    @AfterEach
    void clean() {
        latches.forEach(CountDownLatch::countDown);
        waitUntil(() -> jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_STATUS_CD IN ('ACCEPTED','RUNNING')", Integer.class) == 0);
        model.clear();
        latches.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN WHERE PARENT_AI_RUN_ID IS NOT NULL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_USER_ROLE WHERE CREATED_BY = 'ai-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_USER_SCOPE WHERE CREATED_BY = 'ai-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_ROLE_PERMISSION WHERE CREATED_BY = 'ai-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_ROLE WHERE CREATED_BY = 'ai-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_USER WHERE CREATED_BY = 'ai-test'");
    }

    private AiSubject login(long adminId) {
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = ?", NOW.minusDays(1), adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-test')",
                adminId, NOW.minusHours(1), NOW.plusHours(8), NOW.minusMinutes(5), NOW.minusHours(1));
        return new AiSubject.Admin(adminId, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, adminId));
    }

    private static <T> T as(AiSubject s, Callable<T> work) {
        try (ActorContext.Scope ignored = ActorContext.open(s.actor())) {
            return work.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String no(AiRunService.Accepted a) { return (String) a.run().get("runNo"); }

    private Map<String, Object> done(AiSubject s, String runNo) {
        waitUntil(() -> runs.get(s, runNo).get("finishedAt") != null);
        return runs.get(s, runNo);
    }

    private static void waitUntil(java.util.function.BooleanSupplier ok) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("10초 안에 끝나지 않음");
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
    }

    /** 모델이 답하기 전에 멈춰 세운다 */
    private CountDownLatch blockModel(int times, String answer) {
        CountDownLatch go = new CountDownLatch(1);
        latches.add(go);
        for (int i = 0; i < times; i++) model.then(MEETING, r -> {
            go.await(20, TimeUnit.SECONDS);
            return new com.shop.ai.model.AiModelClient.Reply(answer, List.of(), com.shop.ai.model.AiModelClient.Stop.END, FakeAiModelClient.USAGE, "fake", "fake");
        });
        return go;
    }

    private BigDecimal money(String sql) { return jdbc.queryForObject(sql, BigDecimal.class); }

    private int count(String sql) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + sql, Integer.class); }
    private <T> List<T> together(int n, java.util.function.IntFunction<T> work) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(n)) {
            List<Future<T>> fs = IntStream.range(0, n).mapToObj(i -> pool.submit(() -> { go.await(); return work.apply(i); })).toList();
            go.countDown();
            List<T> out = new ArrayList<>();
            for (Future<T> f : fs) out.add(f.get(20, TimeUnit.SECONDS));
            return out;
        }
    }
    private void spent(String type, BigDecimal amount) {
        long v = jdbc.queryForObject("SELECT AI_AGENT_VERSION_ID FROM SYS_AI_AGENT_VERSION WHERE AI_AGENT_CD=? AND AGENT_VERSION_STATUS_CD='IN_USE'", Long.class, OPS);
        jdbc.update("""
                INSERT INTO SYS_AI_RUN (RUN_NO, CHILD_SN, AI_AGENT_VERSION_ID, AI_USER_TYPE_CD, ADMIN_USER_ID, REQUEST_KEY_VAL, AI_RUN_STATUS_CD, ACCEPTED_AT, STARTED_AT, ENDED_AT, EXPIRES_AT,
                 AI_BUDGET_TYPE_CD, EXPECTED_COST_AMT, ACTUAL_COST_AMT, PII_RETENTION_REASON_CD, PII_RETENTION_BASE_DT, PII_RETENTION_END_DT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
                VALUES (UUID(), 0, ?, 'ADMIN', 3, CONCAT('seed', UUID_SHORT()), 'SUCCEEDED', ?, ?, ?, ?, ?, 9, ?, 'AI_CONTENT', '2026-12-06', '2027-01-05', 'SYSTEM', 'app', ?)""", v, NOW, NOW, NOW, NOW, type, amount, NOW);
    }

    private long newAdmin(long id) {
        jdbc.update("INSERT INTO SYS_ADMIN_USER (ADMIN_USER_ID, LOGIN_ID, EMPLOYEE_NO, ADMIN_NM, ADMIN_USER_STATUS_CD, HASH_KEY_VER, PASSWORD_HASH, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT ?, ?, ?, '시험', 'ACTIVE', HASH_KEY_VER, PASSWORD_HASH, 'SYSTEM', 'ai-test' FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 1", id, "ai.test." + id, "T" + id);
        jdbc.update("INSERT INTO SYS_ADMIN_USER_ROLE (ADMIN_USER_ID, ADMIN_ROLE_ID, VALID_FROM_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT ?, ADMIN_ROLE_ID, ?, 'SYSTEM', 'ai-test' FROM SYS_ADMIN_ROLE WHERE ROLE_CD = 'SUPER_ADMIN'", id, NOW.minusDays(1));
        return id;
    }
    private void duty(long adminId, String role, long warehouse, long brand) {
        jdbc.update("UPDATE SYS_ADMIN_USER_ROLE SET ADMIN_ROLE_ID=(SELECT ADMIN_ROLE_ID FROM SYS_ADMIN_ROLE WHERE ROLE_CD=?) WHERE ADMIN_USER_ID=?", role, adminId);
        jdbc.update("DELETE FROM SYS_ADMIN_USER_SCOPE WHERE ADMIN_USER_ID=?", adminId);
        String scope = "INSERT INTO SYS_ADMIN_USER_SCOPE (ADMIN_USER_ID, SCOPE_TYPE_CD, ALL_TARGET_YN, WAREHOUSE_ID, BRAND_ID, VALID_FROM_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, ?, ?, ?, ?, 'SYSTEM', 'ai-test')";
        jdbc.update(scope, adminId, "WAREHOUSE", warehouse < 0 ? "Y" : "N", warehouse < 0 ? null : warehouse, null, NOW.minusDays(1));
        jdbc.update(scope, adminId, "BRAND", brand < 0 ? "Y" : "N", null, brand < 0 ? null : brand, NOW.minusDays(1));
    }
    private static final String MEETING = "OPERATIONS_MEETING", SALES = "SALES_ANALYST", DAILY = "DAILY_CHECK_EXPLAINER", PRICE = "PRICE_REVIEW";

    private static String plan(String... agents) {
        return "{\"parts\":[" + String.join(",", java.util.Arrays.stream(agents).map(a -> "{\"agent\":\"" + a + "\",\"question\":\"" + a + "에게 777건을 물음\"}").toList()) + "]}";
    }

    private static String said(String text) { return "{\"text\":\"" + text + "\"}"; }

    /** 가격 결재는 글 대신 항목을 고른다 (AI-141 B) */
    private static final String PRICE_PICKS = "{\"picks\":[{\"item\":\"REQUEST_LIST\",\"styleNo\":null,\"ref\":\"r2\"},{\"item\":\"HUMAN_DECIDES\",\"styleNo\":null,\"ref\":null}],\"tables\":[],\"links\":[]}";
    private static String order(String... agents) { return "{\"order\":[" + String.join(",", java.util.Arrays.stream(agents).map(a -> "\"" + a + "\"").toList()) + "],\"conflicts\":[]}"; }
    private AutoCloseable pending(String request) {
        Map<String, Object> was = jdbc.queryForMap("SELECT * FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO = ?", request);
        jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING', APPROVAL_DECIDED_BY_ADMIN_USER_ID = NULL, APPROVAL_DECIDED_AT = NULL WHERE PRICE_CHANGE_REQUEST_ID = ?", was.get("PRICE_CHANGE_REQUEST_ID"));
        return () -> jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD = 'APPROVED', APPROVAL_DECIDED_BY_ADMIN_USER_ID = ?, APPROVAL_DECIDED_AT = ? WHERE PRICE_CHANGE_REQUEST_ID = ?",
                was.get("APPROVAL_DECIDED_BY_ADMIN_USER_ID"), was.get("APPROVAL_DECIDED_AT"), was.get("PRICE_CHANGE_REQUEST_ID"));
    }

    private void readsPrice() { model.thenTools(PRICE, new ToolCall("c1", "price_requests", Map.of())).thenText(PRICE, PRICE_PICKS); }
    private static Map<?, ?> meetingOf(Map<String, Object> r) { return AiRunStore.JSON.convertValue(((Map<?, ?>) r.get("answer")).get("meeting"), Map.class); }
    private static String scoped(String scope, String... agents) { return plan(agents).replaceFirst("\\{", "{\"scope\":\"" + scope + "\","); }
    private void reads(String agent, String text) {
        String tool = Map.of(SALES, "sales_stat", DAILY, "batch_runs").get(agent);
        model.thenTools(agent, new ToolCall("c1", tool, Map.of())).thenText(agent, said(text));
    }

    private AiRunService.Accepted start(AiSubject who, String key, Object conversation, String question) {
        return as(who, () -> runs.accept(who, null, key,
                new AiRunService.Start(MEETING, (String) conversation, question, null)));
    }

    private Map<String, Object> meet(AiSubject who, String key, Object conversation, String question) {
        return done(who, no(start(who, key, conversation, question)));
    }

    private void costs() {
        assertThat(count("SYS_AI_RUN WHERE PARENT_AI_RUN_ID IS NOT NULL AND ACTUAL_COST_AMT > 0")).isZero();
        assertThat(count("SYS_AI_MODEL_CALL")).isPositive();
        assertThat(money("SELECT SUM(ACTUAL_COST_AMT) FROM SYS_AI_RUN WHERE REQUEST_KEY_VAL NOT LIKE 'seed%'"))
                .isEqualByComparingTo(money("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL"));
        assertThat(count("SYS_AI_RUN p WHERE p.CHILD_SN=0 AND (p.ACTUAL_COST_AMT > p.EXPECTED_COST_AMT OR "
                + "(SELECT COUNT(*) FROM SYS_AI_RUN c WHERE c.PARENT_AI_RUN_ID=p.AI_RUN_ID)>4 OR "
                + "(SELECT COUNT(*) FROM SYS_AI_MODEL_CALL m JOIN SYS_AI_RUN r USING(AI_RUN_ID) WHERE COALESCE(r.PARENT_AI_RUN_ID,r.AI_RUN_ID)=p.AI_RUN_ID)>12)")).isZero();
    }

    private String attempt(AiSubject who, String key, Object conversation) {
        try {
            return no(start(who, key, conversation, "오늘 검증을 확인해 주세요"));
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.AI_LIMITED);
            return "";
        }
    }

    @Test
    void doubleClick() throws Exception {
        CountDownLatch gate = blockModel(1, plan(DAILY));
        reads(DAILY, "검증 확인");
        var out = together(2, i -> attempt(root, "meeting-double", null));
        gate.countDown();
        assertThat(out.stream().filter(n -> !n.isEmpty()).distinct().toList()).hasSize(1);
        done(root, out.stream().filter(n -> !n.isEmpty()).findFirst().orElseThrow());
        assertThat(count("SYS_AI_RUN WHERE CHILD_SN=0")).isOne();
        costs();
    }

    @Test
    void twoWindows() throws Exception {
        model.thenText(MEETING, plan(DAILY));
        reads(DAILY, "검증 확인");
        var first = meet(root, "meeting-first", null, "검증을 확인해 주세요");
        Object conversation = first.get("conversationNo");
        assertThat(conversation).isNotNull();
        model.clear();
        CountDownLatch gate = blockModel(2, plan(DAILY));
        reads(DAILY, "검증 확인");
        var out = together(2, i -> attempt(root, "meeting-window-" + i, conversation));
        gate.countDown();
        assertThat(out.stream().filter(n -> !n.isEmpty()).toList()).hasSize(1);
        done(root, out.stream().filter(n -> !n.isEmpty()).findFirst().orElseThrow());
        assertThat(count("SYS_AI_RUN WHERE CHILD_SN=0")).isEqualTo(2);
        costs();
    }

    @Test
    void cancelWhilePlanning() {
        CountDownLatch gate = blockModel(1, plan(DAILY, PRICE, OPS, SALES));
        String id = no(start(root, "meeting-cancel", null, "운영 회의를 해 주세요"));
        waitUntil(() -> count("SYS_AI_MODEL_CALL") == 1);
        assertThat(as(root, () -> runs.cancel(root, id)).created()).isTrue();
        gate.countDown();
        assertThat(done(root, id)).containsEntry("status", "CANCELED").doesNotContainKey("answer");
        assertThat(count("SYS_AI_MODEL_CALL")).isOne();
        costs();
    }

    @Test
    void lastReservation() throws Exception {
        var admins = IntStream.range(0, 5).mapToObj(i -> login(newAdmin(9510 + i))).toList();
        BigDecimal cap = new BigDecimal("4");
        spent("ADMIN", cap.subtract(engine.definitions().get(MEETING).caps().cost()));
        CountDownLatch gate = blockModel(5, plan(DAILY));
        reads(DAILY, "검증 확인");
        var out = together(5, i -> attempt(admins.get(i), "meeting-last-" + i, null));
        assertThat(money("SELECT SUM(IF(ENDED_AT IS NULL,EXPECTED_COST_AMT,ACTUAL_COST_AMT)) FROM SYS_AI_RUN WHERE CHILD_SN=0")).isEqualByComparingTo(cap);
        gate.countDown();
        assertThat(out.stream().filter(n -> !n.isEmpty()).toList()).hasSize(1);
        for (int i = 0; i < out.size(); i++) if (!out.get(i).isEmpty()) done(admins.get(i), out.get(i));
        assertThat(money("SELECT SUM(ACTUAL_COST_AMT) FROM SYS_AI_RUN")).isLessThanOrEqualTo(cap);
        costs();
    }

    private static final String REQUEST = "PCR-20261105-002";
    private static final String WHERE = " WHERE PRICE_CHANGE_REQUEST_NO = '" + REQUEST + "'";

    private Map<String,Object> state() {
        return jdbc.queryForMap("SELECT PRICE_CHANGE_REQUEST_STATUS_CD, PRICE_CHANGE_APPROVAL_STATUS_CD, REVOKED_AT, UPDATED_AT FROM PRD_PRICE_CHANGE_REQUEST" + WHERE);
    }

    private Map<String,Object> review(AiSubject who, String key, Object conv, String question) {
        model.clear();
        model.thenText(MEETING, scoped("ONE", PRICE));
        readsPrice();
        var before = state();
        var r = meet(who, key, conv, question);
        assertThat(state()).isEqualTo(before);
        return r;
    }

    @Test void approved() throws Exception { changed("승인"); }
    @Test void rejected() throws Exception { changed("반려"); }
    @Test void withdrawn() throws Exception { changed("철회"); }

    private void changed(String decision) throws Exception {
        var old = jdbc.queryForMap("SELECT APPROVAL_COMMENT_CN, APPROVAL_DECIDED_BY_ADMIN_USER_ID FROM PRD_PRICE_CHANGE_REQUEST" + WHERE);
        try (var ignored = pending(REQUEST)) {
            var first = review(root, "meeting-open", null, REQUEST + " 할인 요청 검토");
            assertThat(meetingOf(first).get("subject").toString()).contains(REQUEST);
            if (decision.equals("철회")) {
                jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET REVOKED_AT=?, REVOKED_BY_ADMIN_USER_ID=REQUESTED_BY_ADMIN_USER_ID, PRICE_REVOCATION_REASON_CD='PLAN_CHANGED'" + WHERE, NOW);
            } else {
                jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD=?, APPROVAL_DECIDED_AT=?, APPROVAL_DECIDED_BY_ADMIN_USER_ID=?, APPROVAL_COMMENT_CN='시험 판단'" + WHERE,
                        decision.equals("승인") ? "APPROVED" : "REJECTED", NOW, old.get("APPROVAL_DECIDED_BY_ADMIN_USER_ID"));
            }
            var next = review(root, "meeting-next", first.get("conversationNo"), "그 요청은 아직 기다리고 있나요?");
            assertThat(((Map<?,?>) next.get("answer")).get("text").toString()).contains(REQUEST, decision);
        } finally {
            jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET APPROVAL_COMMENT_CN=?, REVOKED_AT=NULL, REVOKED_BY_ADMIN_USER_ID=NULL, PRICE_REVOCATION_REASON_CD=NULL" + WHERE, old.get("APPROVAL_COMMENT_CN"));
        }
    }

    @Test
    void ownerOnly() {
        AiSubject other = login(newAdmin(9521));
        model.thenText(MEETING, plan(DAILY));
        reads(DAILY, "검증 확인");
        var r = meet(root, "meeting-private", null, "어제 검증을 확인해 주세요");
        assertThat(r.get("conversationNo")).isNotNull();
        for (Callable<?> work : List.<Callable<?>>of(() -> runs.get(other, (String) r.get("runNo")),
                () -> start(other, "meeting-follow", r.get("conversationNo"), "이어 설명해 주세요"))) {
            assertThat(catchThrowableOfType(BusinessException.class, work::call).code()).isEqualTo(ErrorCode.AI_NOT_FOUND);
        }
        assertThat(count("SYS_AI_RUN WHERE CHILD_SN=0")).isOne();
    }

    @Test
    void brandReduced() throws Exception {
        long id = newAdmin(9531);
        AiSubject user = login(id);
        duty(id, "SUPER_ADMIN", -1, -1);
        try (var ignored = pending(REQUEST)) {
            var first = review(user, "meeting-brand", null, "결재 대기 할인 요청을 검토해 주세요");
            assertThat(first.get("answer").toString()).contains(REQUEST);
            long brand = jdbc.queryForObject("SELECT MIN(BRAND_ID) FROM PRD_BRAND WHERE PARENT_BRAND_ID=(SELECT BRAND_ID FROM PRD_STYLE WHERE STYLE_NO='MW26FWCT001')", Long.class);
            duty(id, "SUPER_ADMIN", -1, brand);
            int from = model.requests().size();
            var reopened = runs.get(user, (String) first.get("runNo"));
            var next = review(user, "meeting-brand-next", first.get("conversationNo"), "그 요청을 다시 검토해 주세요");
            assertThat(next.get("finishedAt")).isNotNull();
            assertThat(reopened.toString()).doesNotContain(REQUEST);
            assertThat(next.toString()).doesNotContain(REQUEST);
            assertThat(model.requests().stream().skip(from).map(q -> q.messages().toString()).toList()).allSatisfy(m -> assertThat(m).doesNotContain(REQUEST));
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "SYS_STAT_SALES, sales_stat", "INV_STOCK, stock_search",
            "PRD_PRICE_CHANGE, price_requests", "SYS_BATCH, batch_runs"})
    void oneMenuMissing(String menu, String tool) throws Exception {
        long id = newAdmin(9551);
        AiSubject user = login(id);
        String role = "CHECK_" + menu;
        jdbc.update("INSERT INTO SYS_ADMIN_ROLE (ROLE_CD,ROLE_NM,CREATED_BY_TYPE_CD,CREATED_BY) VALUES (?,?,'SYSTEM','ai-test')", role, role);
        jdbc.update("INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID,ADMIN_PERMISSION_ID,CREATED_BY_TYPE_CD,CREATED_BY)"
                + " SELECT r.ADMIN_ROLE_ID,p.ADMIN_PERMISSION_ID,'SYSTEM','ai-test' FROM SYS_ADMIN_ROLE r CROSS JOIN SYS_ADMIN_PERMISSION p"
                + " WHERE r.ROLE_CD=? AND p.PERMISSION_ACTION_CD='READ' AND p.USE_YN='Y' AND p.MENU_CD<>?", role, menu);
        duty(id, role, -1, -1);
        assertThat(engine.store().permitted((AiSubject.Admin) user, menu + ":READ")).isFalse();
        try (var ignored = pending(REQUEST)) {
            int from = model.requests().size();
            model.thenText(MEETING, scoped("ALL", SALES, OPS, PRICE, DAILY)).thenText(MEETING, order(SALES, OPS, PRICE, DAILY));
            reads(SALES, "매출 확인");
            reads(DAILY, "검증 확인");
            readsPrice();
            model.thenTools(OPS, new ToolCall("s", "stock_search", Map.of())).thenText(OPS, said("재고 확인"));
            var result = meet(user, "meeting-menu", null, "매출과 재고, 가격 결재, 검증을 모두 정리해 주세요");
            var again = runs.get(user, (String) result.get("runNo"));
            assertThat(result.get("status")).isIn("PARTIALLY_SUCCEEDED", "SUCCEEDED");
            assertThat(count("SYS_AI_TOOL_CALL WHERE TOOL_CALL_STATUS_CD='SUCCEEDED'")).isPositive();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_TOOL_CALL WHERE (MENU_CD=? OR TOOL_CD=?) AND TOOL_CALL_STATUS_CD='SUCCEEDED'", Integer.class, menu, tool)).isZero();
            String forbidden = switch (menu) {
                case "PRD_PRICE_CHANGE" -> REQUEST;
                case "SYS_STAT_SALES" -> "bestNetSales";
                case "INV_STOCK" -> "orderableQty";
                default -> "batchRunId";
            };
            assertThat(result.toString()).doesNotContain(forbidden);
            assertThat(again.toString()).doesNotContain(forbidden);
            model.requests().stream().skip(from).forEach(q -> assertThat(q.messages().toString()).doesNotContain(forbidden));
            costs();
        }
    }

    @Test
    void choicesAfterRestriction() throws Exception {
        long id = newAdmin(9570);
        AiSubject user = login(id);
        duty(id, "SUPER_ADMIN", -1, -1);
        String other = "PCR-20261112-001";
        try (var a = pending(REQUEST); var b = pending(other)) {
            model.thenText(MEETING, scoped("UNKNOWN", PRICE, OPS));
            var first = meet(user, "meeting-choice", null, "할인 요청 하나를 같이 봐 주세요");
            assertThat(meetingOf(first).get("ask").toString()).contains(REQUEST, other);
            duty(id, "LOGISTICS", 1, -1);
            assertThat(engine.store().permitted((AiSubject.Admin) user, "PRD_PRICE_CHANGE:READ")).isFalse();
            int from = model.requests().size();
            model.thenText(MEETING, scoped("UNKNOWN", PRICE, OPS));
            model.thenTools(OPS, new ToolCall("s", "stock_search", Map.of())).thenText(OPS, said("확인"));
            var next = meet(user, "meeting-choice-next", first.get("conversationNo"), "그중 하나를 다시 봐 주세요");
            assertThat(runs.get(user, (String) first.get("runNo")).toString()).doesNotContain(REQUEST, other);
            assertThat(next.toString()).doesNotContain(REQUEST, other);
            model.requests().stream().skip(from).forEach(q -> assertThat(q.messages().toString()).doesNotContain(REQUEST, other));
        }
    }

    @Test
    void warehouseScope() throws Exception {
        long id = newAdmin(9571);
        AiSubject user = login(id);
        String style = "MW26FWCT001";
        String stock = "SELECT COALESCE(SUM(t.GENERAL_ORDERABLE_QTY),0) FROM INV_STOCK t JOIN PRD_SKU k USING(SKU_ID) JOIN PRD_STYLE_COLOR c USING(STYLE_COLOR_ID) JOIN PRD_STYLE s ON s.STYLE_ID=c.STYLE_ID WHERE s.STYLE_NO=?";
        long qty = jdbc.queryForObject(stock + " AND t.WAREHOUSE_ID=1", Long.class, style);
        assertThat(jdbc.queryForObject(stock, Long.class, style)).isGreaterThan(qty);
        String allowed = jdbc.queryForObject("SELECT WAREHOUSE_NM FROM SCM_WAREHOUSE WHERE WAREHOUSE_ID=1", String.class);
        String outside = jdbc.queryForObject("SELECT WAREHOUSE_NM FROM SCM_WAREHOUSE WHERE WAREHOUSE_ID=2", String.class);
        duty(id, "SUPER_ADMIN", 1, -1);
        int from = model.requests().size();
        model.thenText(MEETING, scoped("ONE", OPS)).thenTools(OPS, new ToolCall("k", "stock_search", Map.of("styleNo", style))).thenText(OPS, said("읽음")).thenText(MEETING, order());
        var result = meet(user, "meeting-stock", null, style + "의 재고를 봐 주세요");
        var calls = model.requests().stream().skip(from).toList();
        assertThat(calls.toString()).doesNotContain(outside);
        var data = calls.stream().filter(q -> OPS.equals(q.agent())).flatMap(q -> q.messages().stream())
                .filter(m -> m.results() != null).flatMap(m -> m.results().stream())
                .filter(t -> "k".equals(t.callId())).findFirst().orElseThrow();
        var payload = AiRunStore.JSON.readValue(data.json(), Map.class);
        assertThat(((Number) ((Map<?,?>) payload.get("summary")).get("orderableQty")).longValue()).isEqualTo(qty);
        assertThat((List<?>) payload.get("rows")).isNotEmpty().allSatisfy(row ->
                assertThat(((Map<?,?>) row).get("warehouse")).isEqualTo(allowed));
        for (var r : List.of(result, runs.get(user, (String) result.get("runNo")))) {
            assertThat(r.toString()).doesNotContain(outside);
            assertThat(r.get("answer")).isNotNull();
            // AI-76: 담당 창고의 값만 허용한다. 전체 창고 비교 카드의 생성 여부는 미확정이다.
            if (meetingOf(r).get("products") instanceof List<?> products) {
                for (Object product : products) {
                    if (((Map<?,?>) product).get("stock") instanceof Map<?,?> shown)
                        assertThat(((Number) shown.get("totalQty")).longValue()).isEqualTo(qty);
                }
            }
        }
        assertThat(jdbc.queryForList("SELECT CAST(APPLIED_SCOPE_JSON AS CHAR) FROM SYS_AI_TOOL_CALL WHERE TOOL_CD='stock_search' AND TOOL_CALL_STATUS_CD='SUCCEEDED'", String.class))
                .isNotEmpty().allSatisfy(scope -> assertThat(scope).contains("[1]").doesNotContain("[2]"));
    }
}
