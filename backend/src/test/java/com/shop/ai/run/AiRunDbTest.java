package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.AiModelException.Kind;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 접수, 저장, 정산, 취소, 서버 중단을 실제 DB로 (인계 10장 3·5·8·11번, 12-7의 15·16·17·19·20번). 모델은 가짜 */
// 근거: C34-041·관리자글-1 A — 숨김 시험은 본문에서 별도로 적용하며 기본 준비는 FAKE 전용 NONE이다.
@SpringBootTest(properties = {"shop.ai.model.mode=FAKE", "shop.ai.hidden-chats=NONE",
        "shop.ai.customer-open=false", "shop.ai.photo-external-enabled=false", "shop.ai.photo-open=true"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class, AiRunSaveFailureHook.class})
class AiRunDbTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String OPS = "OPERATIONS_ASSISTANT", MARK = "표시글자-ZZ";
    static final String STALLS = "{\"text\":\"출고 정체입니다.\",\"tables\":[{\"ref\":\"r2\",\"title\":\"\",\"columns\":[\"cancelStalled\",\"dispatchStalled\"],\"rows\":[0]}]}";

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
    @Autowired AiServiceStatus status;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired AiMapper mapper;
    @Autowired FakeAiModelClient model;
    @Autowired JdbcTemplate jdbc;
    @Autowired AiMemberSupport support;
    @Autowired org.springframework.transaction.PlatformTransactionManager tm;

    private final List<CountDownLatch> latches = new ArrayList<>();
    private AiSubject root;
    private int modelRequestsBefore;

    @BeforeEach
    void setUp() {
        clean();
        root = login(1);
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) as(root, () -> { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        modelRequestsBefore = model.requests().size(); // 버전 자가 검증과 앞선 시험의 요청은 본문 호출 수에서 제외
    }

    @AfterEach
    void clean() {
        AiRunSaveFailureHook.reset();
        latches.forEach(CountDownLatch::countDown);
        waitUntil(() -> jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_STATUS_CD IN ('ACCEPTED','RUNNING')", Integer.class) == 0);
        model.clear();
        latches.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN WHERE PARENT_AI_RUN_ID IS NOT NULL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_USER_ROLE WHERE CREATED_BY = 'ai-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_USER_SCOPE WHERE CREATED_BY = 'ai-test'");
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

    private AiRunService.Accepted ask(AiSubject s, String key, String question) { return ask(s, key, question, null); }

    private AiRunService.Accepted ask(AiSubject s, String key, String question, String conversationNo) {
        return as(s, () -> runs.accept(s, null, key, new AiRunService.Start(OPS, conversationNo, question, null)));
    }

    private ErrorCode refused(AiSubject s, String key) { return catchThrowableOfType(BusinessException.class, () -> ask(s, key, "질문")).code(); }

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
        for (int i = 0; i < times; i++) model.then(OPS, r -> {
            go.await(20, TimeUnit.SECONDS);
            return new com.shop.ai.model.AiModelClient.Reply(answer, List.of(), com.shop.ai.model.AiModelClient.Stop.END, FakeAiModelClient.USAGE, "fake", "fake");
        });
        return go;
    }

    private BigDecimal money(String sql) { return jdbc.queryForObject(sql, BigDecimal.class); }

    private int count(String sql) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + sql, Integer.class); }

    @Test
    @DisplayName("한 번 묻기: 접수 → 도구 → 답. 표의 값과 근거가 남고, 실제 비용 = 호출 비용의 합, 본문은 암호문에만 있다")
    void flow() {
        model.thenTools(OPS, new ToolCall("c1", "shipment_stalls", Map.of()), new ToolCall("c2", MARK, Map.of())).thenText(OPS, STALLS);
        AiRunService.Accepted a = ask(root, "key-flow-1", "출고가 밀렸나요? " + MARK);
        assertThat(a.created()).isTrue();
        assertThat(a.run()).containsEntry("status", "ACCEPTED");
        Map<String, Object> r = done(root, no(a));
        assertThat(r).containsEntry("status", "SUCCEEDED").containsEntry("question", "출고가 밀렸나요? " + MARK);
        Map<?, ?> answer = (Map<?, ?>) r.get("answer");
        assertThat(answer.get("fake")).isEqualTo(true);
        assertThat(((Map<?, ?>) ((List<?>) answer.get("tables")).getFirst()).get("columns")).isEqualTo(List.of("취소 확인 지연", "출발 대기 정체"));

        assertThat(money("SELECT ACTUAL_COST_AMT FROM SYS_AI_RUN")).isEqualByComparingTo(money("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL")).isPositive()
                .isLessThan(money("SELECT EXPECTED_COST_AMT FROM SYS_AI_RUN"));
        assertThat(count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='SUCCEEDED' AND USAGE_VERIFIED_YN='Y'")).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT CALL_SN FROM SYS_AI_MODEL_CALL UNION ALL SELECT CALL_SN FROM SYS_AI_TOOL_CALL ORDER BY 1", Integer.class)).containsExactly(1, 2, 3, 4);
        assertThat(jdbc.queryForList("SELECT TOOL_CD, TOOL_CALL_STATUS_CD, REJECTION_REASON_CD, MENU_CD FROM SYS_AI_TOOL_CALL ORDER BY CALL_SN"))
                .extracting(m -> String.join("/", String.valueOf(m.get("TOOL_CD")), String.valueOf(m.get("TOOL_CALL_STATUS_CD")), String.valueOf(m.get("REJECTION_REASON_CD")), String.valueOf(m.get("MENU_CD"))))
                .containsExactly("shipment_stalls/SUCCEEDED/null/DLV_SHIPMENT", "UNKNOWN/REJECTED/TOOL/null");
        assertThat(jdbc.queryForObject("SELECT CONCAT(EVIDENCE_JSON, APPLIED_SCOPE_JSON) FROM SYS_AI_TOOL_CALL WHERE CALL_SN=2", String.class)).contains("cancelStalled", "ALL");
        assertThat(jdbc.queryForObject("SELECT CREATED_BY FROM SYS_AI_MODEL_CALL LIMIT 1", String.class)).isEqualTo("1");
        for (String t : List.of("SYS_AI_RUN", "SYS_AI_CONVERSATION", "SYS_AI_MODEL_CALL", "SYS_AI_TOOL_CALL"))
            assertThat(jdbc.queryForList("SELECT * FROM " + t).toString()).as(t).doesNotContain(MARK);
    }

    @Test
    @DisplayName("같은 요청 키 동시 다섯 건 → 실행 1개, 모델 1번. 같은 키에 다른 질문은 409, 본문이 지워진 뒤에도 409")
    void sameKey() throws Exception {
        model.thenText(OPS, "{\"text\":\"네\"}");
        int before = model.requests().size();
        List<AiRunService.Accepted> all = together(5, i -> ask(root, "key-same-1", "질문"));
        assertThat(all.stream().map(AiRunDbTest::no).distinct()).hasSize(1);
        assertThat(all.stream().filter(AiRunService.Accepted::created)).hasSize(1);
        done(root, no(all.getFirst()));
        assertThat(model.requests().size() - before).isEqualTo(1);
        assertThat(catchThrowableOfType(BusinessException.class, () -> ask(root, "key-same-1", "다른 질문")).code()).isEqualTo(ErrorCode.AI_REQUEST_KEY_REUSED);
        jdbc.update("UPDATE SYS_AI_RUN SET QUESTION_ENC=NULL, ANSWER_ENC=NULL, REQUEST_CONTENT_HASH=NULL, HASH_KEY_VER=NULL, PII_PURGED_AT=NOW(6)");
        assertThat(refused(root, "key-same-1")).isEqualTo(ErrorCode.AI_REQUEST_KEY_REUSED);
        assertThat(runs.get(root, no(all.getFirst()))).containsEntry("question", null).doesNotContainKey("answer");
    }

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

    private boolean tryAsk(AiSubject s, String key) {
        try {
            ask(s, key, "질문");
            return true;
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.AI_LIMITED);
            return false;
        }
    }

    @Test
    @DisplayName("예산이 한 건 몫만 남았을 때 여덟 사람이 동시에 → 한 건만 접수. 끝나면 남은 예약이 풀린다. 전체 한도도 따로 막는다")
    void budget() throws Exception {
        List<AiSubject> people = IntStream.range(0, 8).mapToObj(i -> login(newAdmin(9100 + i))).toList();
        blockModel(8, "{\"text\":\"네\"}");
        assertThat(together(8, i -> tryAsk(people.get(i), "key-room-" + i))).as("예산이 넉넉하면 모두 접수된다").containsOnly(true);
        latches.forEach(CountDownLatch::countDown);
        waitUntil(() -> count("SYS_AI_RUN WHERE ENDED_AT IS NULL") == 0);
        jdbc.update("UPDATE SYS_AI_RUN SET ACTUAL_COST_AMT = 0");
        BigDecimal one = engine.definitions().get(OPS).caps().cost();
        spent("ADMIN", new BigDecimal("4").subtract(one));
        blockModel(8, "{\"text\":\"네\"}");
        List<Boolean> ok = together(8, i -> tryAsk(people.get(i), "key-budget-" + i));
        assertThat(ok.stream().filter(b -> b)).hasSize(1);
        latches.forEach(CountDownLatch::countDown);
        waitUntil(() -> count("SYS_AI_RUN WHERE ENDED_AT IS NULL") == 0);
        BigDecimal left = new BigDecimal("4").subtract(money("SELECT SUM(ACTUAL_COST_AMT) FROM SYS_AI_RUN"));
        assertThat(left).as("쓴 만큼만 줄고 나머지 예약은 풀림").isPositive().isLessThan(one);
        jdbc.update("UPDATE SYS_AI_RUN SET ACTUAL_COST_AMT = 0");
        spent("TEST", new BigDecimal("9.999"));
        assertThat(refused(root, "key-total-1")).as("내 몫은 남았지만 전체가 참").isEqualTo(ErrorCode.AI_LIMITED);
    }

    /** 오늘 이미 끝난 실행 하나로 쓴 돈을 만든다 */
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

    @Test
    @DisplayName("한 사람 동시 1건, 하루 횟수. 남의 실행은 없는 번호와 똑같이 404이고 취소와 이어 묻기도 같다")
    void limitsAndOwnership() {
        CountDownLatch go = blockModel(1, "{\"text\":\"네\"}");
        AiRunService.Accepted a = ask(root, "key-own-1", "질문");
        assertThat(refused(root, "key-own-2")).isEqualTo(ErrorCode.AI_LIMITED);
        AiSubject other = login(3);
        for (Callable<?> c : List.<Callable<?>>of(() -> runs.get(other, no(a)), () -> runs.cancel(other, no(a)), () -> ask(other, "key-own-3", "질문", (String) a.run().get("conversationNo")), () -> runs.get(root, "없는번호")))
            assertThat(catchThrowableOfType(BusinessException.class, c::call).code()).isEqualTo(ErrorCode.AI_NOT_FOUND);
        go.countDown();
        done(root, no(a));
        model.thenText(OPS, "{\"text\":\"이어서\"}");
        AiRunService.Accepted next = ask(root, "key-own-4", "그럼 다음은?", (String) a.run().get("conversationNo"));
        done(root, no(next));
        assertThat(model.requests().getLast().messages().getFirst().text()).startsWith("[앞선 질문] 질문\n[앞선 답] 네\n[지금 2026-12-06 12:00 KST]").endsWith("그럼 다음은?");
        jdbc.update("UPDATE SYS_AI_CONVERSATION SET QUESTION_CNT = QUESTION_CNT");
        for (int i = 0; i < 98; i++) spentBy(1);
        assertThat(refused(root, "key-own-5")).as("100번을 다 씀").isEqualTo(ErrorCode.AI_LIMITED);
    }

    private void spentBy(long adminId) {
        spent("ADMIN", BigDecimal.ZERO);
        jdbc.update("UPDATE SYS_AI_RUN SET ADMIN_USER_ID=? WHERE ADMIN_USER_ID=3 AND REQUEST_KEY_VAL LIKE 'seed%'", adminId);
    }

    @Test
    @DisplayName("취소: 도는 중이면 답이 와도 취소로 끝나고 쓴 비용이 남는다. 끝난 뒤 취소는 바뀌지 않는다")
    void cancel() {
        CountDownLatch go = blockModel(1, "{\"text\":\"네\"}");
        AiRunService.Accepted a = ask(root, "key-cancel-1", "질문");
        waitUntil(() -> count("SYS_AI_MODEL_CALL") == 1);
        assertThat(as(root, () -> runs.cancel(root, no(a))).created()).isTrue();
        go.countDown();
        assertThat(done(root, no(a))).containsEntry("status", "CANCELED").doesNotContainKey("answer");
        assertThat(money("SELECT ACTUAL_COST_AMT FROM SYS_AI_RUN")).isPositive().isEqualByComparingTo(money("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL"));
        assertThat(as(root, () -> runs.cancel(root, no(a))).created()).isFalse();
    }

    @Test
    @DisplayName("서버 중단: 만료된 실행은 실패로 닫히고 답을 못 받은 호출은 상한 비용의 추정으로 남는다. 늦게 온 답은 상태도 비용도 바꾸지 못한다")
    void serverStopped() throws Exception {
        CountDownLatch go = blockModel(1, "{\"text\":\"늦은 답\"}");
        AiRunService.Accepted a = ask(root, "key-stop-1", "질문");
        waitUntil(() -> count("SYS_AI_MODEL_CALL") == 1);
        engine.keep();
        assertThat(runs.get(root, no(a))).as("살아 있는 실행은 닫지 않는다").containsEntry("status", "RUNNING");
        jdbc.update("UPDATE SYS_AI_RUN SET EXPIRES_AT = ?", NOW.minusSeconds(1));
        assertThat(engine.closeExpired()).isEqualTo(1);
        BigDecimal upper = money("SELECT COST_AMT FROM SYS_AI_MODEL_CALL WHERE FAILURE_REASON_CD='INTERRUPTED' AND USAGE_VERIFIED_YN='N'");
        go.countDown();
        Thread.sleep(500);
        Map<String, Object> r = runs.get(root, no(a));
        assertThat(r).containsEntry("status", "FAILED").doesNotContainKey("answer");
        assertThat(((Map<?, ?>) r.get("failure")).get("code")).isEqualTo("SERVER_STOPPED");
        assertThat(money("SELECT ACTUAL_COST_AMT FROM SYS_AI_RUN")).isEqualByComparingTo(upper).isEqualByComparingTo(money("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL"));
        assertThat(engine.closeExpired()).isZero();
        model.thenText(OPS, "{\"text\":\"네\"}");
        assertThat(ask(root, "key-stop-2", "다시").created()).as("예약이 풀려 새로 물을 수 있다").isTrue();
    }

    @Test
    @DisplayName("업체 지출 한도: 다시 부르지 않고, 새 접수를 모두 막는다. 막힘은 실행 행에서 읽으므로 서버를 다시 켜도 남는다")
    void spendLimit() {
        model.thenText(OPS, "{\"text\":\"네\"}");
        done(root, no(ask(root, "key-spend-0", "막히기 전")));   // 막힌 적이 없음을 확인한 접수. 다음부터는 최근 접수만 본다
        jdbc.update("DELETE FROM SYS_AI_MODEL_CALL");
        jdbc.update("DELETE FROM SYS_AI_RUN");
        model.thenError(OPS, Kind.SPEND_LIMIT);
        AiRunService.Accepted a = ask(root, "key-spend-1", "질문");
        assertThat(((Map<?, ?>) done(root, no(a)).get("failure")).get("code")).isEqualTo("SPEND_LIMIT");
        assertThat(count("SYS_AI_MODEL_CALL")).isEqualTo(1);
        assertThat(money("SELECT ACTUAL_COST_AMT FROM SYS_AI_RUN")).isZero();
        AiSubject other = login(3);
        for (int i = 2; i < 5; i++) assertThat(refused(other, "key-spend-" + i)).as("풀 때까지 계속").isEqualTo(ErrorCode.AI_UNAVAILABLE);
        assertThat(mapper.countSpendLimitAfter(NOW.minusMinutes(1), NOW.minusDays(1))).isEqualTo(1);
        assertThat(status.read().services()).as("운영 상태도 같은 말을 한다").allMatch(o -> !o.running() && o.reasons().contains("SPEND_LIMIT"));
        // 서버를 다시 켠 것처럼 메모리 표시를 지움: 첫 접수는 전체를 보므로 오래전에 막힌 것도 찾아 계속 막는다
        jdbc.update("UPDATE SYS_AI_RUN SET ACCEPTED_AT = ACCEPTED_AT - INTERVAL 10 DAY");
        org.springframework.test.util.ReflectionTestUtils.setField(runs, "spendCheckedAt", null);
        for (int i = 5; i < 7; i++) assertThat(refused(other, "key-spend-" + i)).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        assertThat(mapper.countSpendLimitAfter(NOW, null)).as("푼 시각 뒤의 것만 막는다").isZero();
    }

    @Test
    @DisplayName("한도 안내: 적어 두면 업체 한도, 하루 금액, 하루 횟수에 닿은 관리자에게 그 말이 그대로 나오고, 비우면 까닭을 말하지 않는다")
    void limitNotice() {
        Object was = org.springframework.test.util.ReflectionTestUtils.getField(runs, "props");
        AiProperties p = (AiProperties) was;
        String notice = "이 시험의 한도에 닿아 멈췄습니다.";
        for (String say : new String[]{notice, ""}) {
            jdbc.update("DELETE FROM SYS_AI_MODEL_CALL");
            jdbc.update("DELETE FROM SYS_AI_RUN");
            org.springframework.test.util.ReflectionTestUtils.setField(runs, "props", new AiProperties(p.model(), p.applicationVersion(), p.environmentNm(), p.testRecordsDir(), p.spendLimitClearedAt(), p.customerOpen(), p.photoExternalEnabled(), true, List.of(), say));
            try {
                model.thenError(OPS, Kind.SPEND_LIMIT);
                AiRunService.Accepted a = ask(root, "key-notice-1" + say.length(), "질문");
                String failed = ((Map<?, ?>) done(root, no(a)).get("failure")).get("message").toString();
                BusinessException next = catchThrowableOfType(BusinessException.class, () -> ask(root, "key-notice-2" + say.length(), "질문"));
                BusinessException money = catchThrowableOfType(BusinessException.class, () -> runs.reserve("ADMIN", new BigDecimal("999"), NOW.toLocalDate().atStartOfDay()));
                if (say.isEmpty()) {
                    assertThat(next.code()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
                    assertThat(List.of(failed, next.getMessage(), money.getMessage())).allMatch(m -> m.startsWith("지금은 AI 도우미를 쓸 수 없습니다."));
                } else {
                    assertThat(next.code()).as("화면이 서버의 말을 보이는 429").isEqualTo(ErrorCode.AI_LIMITED);
                    assertThat(List.of(failed, next.getMessage(), money.getMessage())).allMatch(notice::equals);
                }
            } finally {
                org.springframework.test.util.ReflectionTestUtils.setField(runs, "props", was);
            }
        }
    }

    @Test
    @DisplayName("재시도와 형식 오류: 두 호출이 이어진 행으로 남고, 정해진 모양이 아닌 답은 저장하지 않는다. 도는 중에 로그아웃하면 답을 주지 않는다")
    void failures() {
        model.thenError(OPS, Kind.CONNECTION).thenText(OPS, "그냥 글");
        AiRunService.Accepted a = ask(root, "key-fail-1", "질문");
        assertThat(((Map<?, ?>) done(root, no(a)).get("failure")).get("code")).isEqualTo("BAD_REPLY");
        assertThat(count("SYS_AI_MODEL_CALL c JOIN SYS_AI_MODEL_CALL o ON o.AI_MODEL_CALL_ID=c.RETRY_OF_AI_MODEL_CALL_ID WHERE c.ATTEMPT_SN=2 AND o.CALL_SN=1")).isEqualTo(1);
        model.then(OPS, r -> {
            jdbc.update("UPDATE SYS_ADMIN_SESSION SET ENDED_AT=? , SESSION_END_REASON_CD='LOGOUT' WHERE CREATED_BY='ai-test'", NOW);
            return new com.shop.ai.model.AiModelClient.Reply("{\"text\":\"비밀\"}", List.of(), com.shop.ai.model.AiModelClient.Stop.END, FakeAiModelClient.USAGE, "fake", "fake");
        });
        AiRunService.Accepted b = ask(root, "key-fail-2", "질문");
        assertThat(((Map<?, ?>) done(root, no(b)).get("failure")).get("code")).isEqualTo("SUBJECT_REVOKED");
    }

    @Test
    @DisplayName("S1: 모델이 답한 뒤 끝 기록을 저장하지 못해도 그 호출의 행이 남고, 상한 비용으로 실행과 하루 합계에 잡힌다")
    void endRecordFails() {
        // 음수 토큰은 CHECK에 걸려 끝 기록이 저장되지 않는다
        model.then(OPS, r -> new com.shop.ai.model.AiModelClient.Reply("{\"text\":\"답\"}", List.of(), com.shop.ai.model.AiModelClient.Stop.END, new com.shop.ai.model.AiModelClient.Usage(-5, 1, 0, 0), "fake", "fake"));
        AiRunService.Accepted a = ask(root, "key-s1-1", "질문");
        assertThat(((Map<?, ?>) done(root, no(a)).get("failure")).get("code")).isEqualTo("INTERNAL");
        BigDecimal upper = money("SELECT COST_AMT FROM SYS_AI_MODEL_CALL WHERE FAILURE_REASON_CD='INTERRUPTED' AND USAGE_VERIFIED_YN='N'");
        assertThat(upper).isPositive().isEqualByComparingTo(money("SELECT ACTUAL_COST_AMT FROM SYS_AI_RUN")).isEqualByComparingTo(mapper.sumSpentSince(NOW.toLocalDate().atStartOfDay()).getFirst().amount);
    }

    @Test
    @DisplayName("호출 전 기록 저장 실패: 모델은 부르지 않고 실행 비용은 0으로 닫힌다")
    void modelStartRecordFailsBeforeCalling() throws Exception {
        AiRunSaveFailureHook.arm(-1, "insertModelCall");
        model.thenText(OPS, "{\"text\":\"답\"}");
        AiRunService.Accepted accepted = ask(root, "key-start-db-failure", "질문");
        assertThat(AiRunSaveFailureHook.awaitFailure()).isTrue();
        assertThat(((Map<?, ?>) done(root, no(accepted)).get("failure")).get("code")).isEqualTo("INTERNAL");
        assertThat(model.requests().size() - modelRequestsBefore).isZero();
        assertThat(count("SYS_AI_MODEL_CALL")).isZero();
        assertThat(money("SELECT ACTUAL_COST_AMT FROM SYS_AI_RUN")).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("답 UPDATE 뒤 DB 오류: 저장은 롤백돼도 먼저 커밋한 호출·사용량은 남고 만료 정리가 비용과 상태를 닫는다")
    void answerSaveRollsBackButCallRemains() throws Exception {
        CountDownLatch go = blockModel(1, "{\"text\":\"답\"}");
        AiRunService.Accepted accepted = ask(root, "key-answer-db-failure", "질문");
        waitUntil(() -> count("SYS_AI_MODEL_CALL") == 1);
        long id = jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE RUN_NO=?", Long.class, no(accepted));
        AiRunSaveFailureHook.arm(id, "endRun");
        try {
            go.countDown();
            assertThat(AiRunSaveFailureHook.awaitFailure()).isTrue();
            waitUntil(() -> engine.load().runs() == 0);
            assertThat(runs.get(root, no(accepted))).containsEntry("status", "RUNNING").doesNotContainKey("answer");
            assertThat(count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='SUCCEEDED' AND USAGE_VERIFIED_YN='Y'")).isEqualTo(1);
            assertThat(model.requests().size() - modelRequestsBefore).isEqualTo(1);
            BigDecimal used = money("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL");
            assertThat(used).isPositive();
            BigDecimal reserved = money("SELECT EXPECTED_COST_AMT FROM SYS_AI_RUN WHERE AI_RUN_ID=" + id);
            assertThat(reserved).isGreaterThanOrEqualTo(used);
            assertThat(mapper.sumSpentSince(NOW.toLocalDate().atStartOfDay()).getFirst().amount).isEqualByComparingTo(reserved);
            jdbc.update("UPDATE SYS_AI_RUN SET EXPIRES_AT=? WHERE AI_RUN_ID=?", NOW.minusSeconds(1), id);
            assertThat(engine.closeExpired()).isEqualTo(1);
            assertThat(((Map<?, ?>) runs.get(root, no(accepted)).get("failure")).get("code")).isEqualTo("SERVER_STOPPED");
            assertThat(money("SELECT ACTUAL_COST_AMT FROM SYS_AI_RUN WHERE AI_RUN_ID=" + id)).isEqualByComparingTo(used);
            assertThat(mapper.sumSpentSince(NOW.toLocalDate().atStartOfDay()).getFirst().amount).isEqualByComparingTo(used);
            assertThat(engine.closeExpired()).isZero();
            assertThat(model.requests().size() - modelRequestsBefore).isEqualTo(1);
        } finally {
            go.countDown();
            AiRunSaveFailureHook.reset();
            waitUntil(() -> engine.load().runs() == 0);
            jdbc.update("UPDATE SYS_AI_RUN SET EXPIRES_AT=? WHERE AI_RUN_ID=? AND AI_RUN_STATUS_CD IN ('ACCEPTED','RUNNING')", NOW.minusSeconds(1), id);
            engine.closeExpired();
        }
    }

    @Test
    @DisplayName("S2: 접수가 회원 행을 기다리는 사이 그 회원의 로그인이 끝나고 커밋되면 접수하지 않는다")
    void acceptDuringWithdrawal() throws Exception {
        Map<String, Object> t = jdbc.queryForList("SELECT DEVICE_SESSION_ID, PARENT_DEVICE_SESSION_ID, REFRESH_TOKEN_EXPIRES_AT, REFRESH_TOKEN_REVOKED_AT, REFRESH_TOKEN_REVOCATION_REASON_CD FROM MBR_DEVICE_SESSION t"
                + " WHERE DEVICE_SESSION_TYPE_CD='REFRESH_TOKEN' AND MEMBER_ID=1 AND DEVICE_SESSION_ID=(SELECT MAX(x.DEVICE_SESSION_ID) FROM MBR_DEVICE_SESSION x WHERE x.PARENT_DEVICE_SESSION_ID=t.PARENT_DEVICE_SESSION_ID) LIMIT 1").getFirst();
        String token = "UPDATE MBR_DEVICE_SESSION SET REFRESH_TOKEN_EXPIRES_AT=?, REFRESH_TOKEN_REVOKED_AT=?, REFRESH_TOKEN_REVOCATION_REASON_CD=? WHERE DEVICE_SESSION_ID=?";
        long id = (long) t.get("DEVICE_SESSION_ID");
        AiSubject me = new AiSubject.Member(1, (long) t.get("PARENT_DEVICE_SESSION_ID"));
        var txt = new org.springframework.transaction.support.TransactionTemplate(tm);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            jdbc.update(token, NOW.plusDays(1), null, null, id);
            txt.executeWithoutResult(s -> runs.requireLiveMember(me, NOW));
            Future<?>[] waiting = {null};
            txt.executeWithoutResult(s -> {
                jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID=1 FOR UPDATE", Long.class);
                waiting[0] = pool.submit(() -> txt.executeWithoutResult(x -> runs.requireLiveMember(me, NOW)));
                try { Thread.sleep(300); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                assertThat(waiting[0].isDone()).as("회원 행을 기다리는 중").isFalse();
                jdbc.update(token, NOW.plusDays(1), NOW, "LOGOUT", id);
            });
            Throwable e = org.assertj.core.api.Assertions.catchThrowable(() -> waiting[0].get(5, TimeUnit.SECONDS)).getCause();
            assertThat(((BusinessException) e).code()).isEqualTo(ErrorCode.AI_NOT_ALLOWED);
        } finally {
            jdbc.update(token, t.get("REFRESH_TOKEN_EXPIRES_AT"), t.get("REFRESH_TOKEN_REVOKED_AT"), t.get("REFRESH_TOKEN_REVOCATION_REASON_CD"), id);
        }
    }

    @Test
    @DisplayName("P0 D8: 답이 온 뒤 저장하기 바로 전에 취소를 누르거나 로그아웃하면 성공으로 저장되지 않는다")
    void cancelRightBeforeSave() {
        AiRunLoop.Result ok = new AiRunLoop.Result(AiRunLoop.End.SUCCEEDED, null, "{\"text\":\"답\"}");
        AiRunStore store = engine.store();
        for (boolean logout : new boolean[]{false, true}) {
            CountDownLatch go = blockModel(1, "{\"text\":\"답\"}");
            AiRunService.Accepted a = ask(root, "key-d8-" + logout, "질문");
            waitUntil(() -> count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='REQUESTED'") == 1);
            long id = jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE RUN_NO=?", Long.class, no(a));
            if (logout) jdbc.update("UPDATE SYS_ADMIN_SESSION SET ENDED_AT=?, SESSION_END_REASON_CD='LOGOUT' WHERE CREATED_BY='ai-test'", NOW);
            else jdbc.update("UPDATE SYS_AI_RUN SET CANCEL_REQUESTED_AT=? WHERE AI_RUN_ID=?", NOW, id);   // 다른 서버에서 누른 취소: 이 서버의 표시는 없다
            as(root, () -> { store.finish(id, engine.definitions().get(OPS), root, "질문", false, ok, x -> x); return null; });
            go.countDown();
            Map<String, Object> r = done(root, no(a));
            assertThat(r).containsEntry("status", logout ? "FAILED" : "CANCELED").doesNotContainKey("answer");
            if (logout) assertThat(((Map<?, ?>) r.get("failure")).get("code")).isEqualTo("SUBJECT_REVOKED");
        }
    }

    @Test
    @DisplayName("하루 한도는 접수할 때 DB의 지금 값: 0으로 낮추면 바로 거절하고, 되돌리면 바로 받는다. 읽을 수 없는 값이면 받지 않는다")
    void limitsFromPolicy() {
        String set = "UPDATE SYS_CODE SET ATTR1_VAL=? WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD=?";
        try {
            for (String[] p : new String[][]{{"DAILY_COST_LIMIT", "10"}, {"ADMIN_DAILY_COST_LIMIT", "4"}, {"ADMIN_DAILY_RUN_LIMIT", "100"}}) {
                jdbc.update(set, "0", p[0]);
                assertThatCode(() -> ask(root, "key-pol-" + p[0], "질문")).as(p[0]).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.AI_LIMITED));
                jdbc.update(set, "없음", p[0]);
                assertThatCode(() -> ask(root, "key-pol-" + p[0], "질문")).as(p[0]).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.AI_UNAVAILABLE));
                jdbc.update(set, p[1], p[0]);
            }
        } finally {
            jdbc.update(set, "10", "DAILY_COST_LIMIT");
            jdbc.update(set, "4", "ADMIN_DAILY_COST_LIMIT");
            jdbc.update(set, "100", "ADMIN_DAILY_RUN_LIMIT");
        }
        assertThat(count("SYS_AI_RUN")).isZero();
        model.thenText(OPS, "{\"text\":\"답\"}");
        assertThat(done(root, no(ask(root, "key-pol-ok", "질문")))).containsEntry("status", "SUCCEEDED");
    }

    @Test
    @DisplayName("P0 D7: 차례가 오지 않은 실행은 시작 일시 없는 시간 초과이고 비용은 0, 화면 코드는 QUEUE_TIMEOUT. 이미 시작한 실행은 바꾸지 않는다")
    void queueTimeout() throws Exception {
        CountDownLatch go = blockModel(1, "{\"text\":\"답\"}");
        AiRunService.Accepted a = ask(root, "key-d7-1", "질문");
        waitUntil(() -> count("SYS_AI_MODEL_CALL") == 1);
        long id = jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN", Long.class);
        engine.store().queueTimedOut(id);
        assertThat(runs.get(root, no(a))).containsEntry("status", "RUNNING");
        go.countDown();
        done(root, no(a));
        jdbc.update("UPDATE SYS_AI_RUN SET AI_RUN_STATUS_CD='ACCEPTED', STARTED_AT=NULL, ENDED_AT=NULL, ANSWER_ENC=NULL, ACTUAL_COST_AMT=0");
        engine.store().queueTimedOut(id);
        Map<String, Object> r = runs.get(root, no(a));
        assertThat(((Map<?, ?>) r.get("failure")).get("code")).isEqualTo("QUEUE_TIMEOUT");
        assertThat(count("SYS_AI_RUN WHERE FAILURE_REASON_CD='TIMEOUT' AND STARTED_AT IS NULL AND ACTUAL_COST_AMT=0")).isEqualTo(1);
    }

    /** 시험 관리자의 역할과 담당 범위를 바꾼다. 번호가 -1이면 전체 */
    private void duty(long adminId, String role, long warehouse, long brand) {
        jdbc.update("UPDATE SYS_ADMIN_USER_ROLE SET ADMIN_ROLE_ID=(SELECT ADMIN_ROLE_ID FROM SYS_ADMIN_ROLE WHERE ROLE_CD=?) WHERE ADMIN_USER_ID=?", role, adminId);
        jdbc.update("DELETE FROM SYS_ADMIN_USER_SCOPE WHERE ADMIN_USER_ID=?", adminId);
        String scope = "INSERT INTO SYS_ADMIN_USER_SCOPE (ADMIN_USER_ID, SCOPE_TYPE_CD, ALL_TARGET_YN, WAREHOUSE_ID, BRAND_ID, VALID_FROM_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, ?, ?, ?, ?, 'SYSTEM', 'ai-test')";
        jdbc.update(scope, adminId, "WAREHOUSE", warehouse < 0 ? "Y" : "N", warehouse < 0 ? null : warehouse, null, NOW.minusDays(1));
        jdbc.update(scope, adminId, "BRAND", brand < 0 ? "Y" : "N", null, brand < 0 ? null : brand, NOW.minusDays(1));
    }

    private boolean seen(AiSubject who, String runNo) {
        Map<String, Object> r = runs.get(who, runNo);
        assertThat(r.get("question")).as("자기가 쓴 질문은 보인다").isNotNull();
        if (r.get("answer") != null) return true;
        assertThat(((Map<?, ?>) r.get("failure")).get("code")).isEqualTo("NOT_PERMITTED");
        return false;
    }

    @Test
    @DisplayName("끝난 답은 그 답이 읽은 메뉴, 창고, 브랜드를 지금도 모두 맡고 있을 때만 보인다. 가린 답은 이어 묻는 모델에도 가지 않고, 다시 맡으면 보인다 (IM-1027)")
    void answerAccess() {
        long id = newAdmin(9600);
        duty(id, "SUPER_ADMIN", -1, -1);
        AiSubject me = login(id);
        model.thenTools(OPS, new ToolCall("c1", "supply_deadlines", Map.of())).thenText(OPS, "{\"text\":\"" + MARK + " 주문\"}");
        Map<String, Object> orders = done(me, no(ask(me, "key-ac-1", "기한은?")));
        String order = (String) orders.get("runNo");
        model.thenTools(OPS, new ToolCall("c1", "shipment_stalls", Map.of())).thenText(OPS, "{\"text\":\"출고\"}");
        String stall = no(ask(me, "key-ac-2", "정체는?"));
        done(me, stall);
        model.thenTools(OPS, new ToolCall("c1", "today_todo", Map.of())).thenText(OPS, "{\"text\":\"할 일\"}");
        String todo = no(ask(me, "key-ac-3", "할 일은?"));
        done(me, todo);
        model.thenText(OPS, "{\"text\":\"자료 없이\"}");
        String plain = no(ask(me, "key-ac-4", "안녕"));
        done(me, plain);
        for (String r : List.of(order, stall, todo, plain)) assertThat(seen(me, r)).as("그대로인 경우").isTrue();

        duty(id, "LOGISTICS", -1, -1);   // 주문 메뉴를 잃음
        assertThat(seen(me, order)).as("메뉴 회수").isFalse();
        assertThat(seen(me, todo)).as("칸마다 권한이 다른 도구").isFalse();
        assertThat(seen(me, stall)).isTrue();
        assertThat(seen(me, plain)).as("자료를 읽지 않은 답").isTrue();
        model.thenText(OPS, "{\"text\":\"네\"}");
        done(me, no(ask(me, "key-ac-5", "그럼 다음은?", (String) orders.get("conversationNo"))));
        assertThat(model.requests().getLast().messages().toString()).contains("그럼 다음은?").doesNotContain(MARK);

        duty(id, "SUPER_ADMIN", 1, -1);
        assertThat(seen(me, order)).as("다시 맡음").isTrue();
        assertThat(seen(me, stall)).as("전체 창고에서 일부로").isFalse();
        model.thenTools(OPS, new ToolCall("c1", "stock_search", Map.of())).thenText(OPS, "{\"text\":\"재고\"}");
        String stock = no(ask(me, "key-ac-6", "재고는?"));
        done(me, stock);
        assertThat(jdbc.queryForObject("SELECT CAST(APPLIED_SCOPE_JSON AS CHAR) FROM SYS_AI_TOOL_CALL WHERE TOOL_CD='stock_search' AND TOOL_CALL_STATUS_CD='SUCCEEDED'", String.class)).contains("[1]");
        assertThat(seen(me, stock)).isTrue();
        duty(id, "SUPER_ADMIN", 2, -1);
        assertThat(seen(me, stock)).as("다른 창고로").isFalse();
        duty(id, "SUPER_ADMIN", -1, 1);
        assertThat(seen(me, stock)).as("넓어짐").isTrue();
        assertThat(seen(me, todo)).as("전체 브랜드에서 일부로").isFalse();
        jdbc.update("UPDATE SYS_AI_TOOL_CALL SET APPLIED_SCOPE_JSON=NULL WHERE TOOL_CD='stock_search'");
        assertThat(seen(me, stock)).as("범위 기록이 없음").isFalse();
    }

    @Test
    @DisplayName("표시·광고 점검의 답도 그 상품의 브랜드와 가격 메뉴를 지금도 맡고 있을 때만 보인다 (IM-1027)")
    void reviewAccess() {
        long id = newAdmin(9601);
        duty(id, "SUPER_ADMIN", -1, -1);
        AiSubject me = login(id);
        for (int i = 0; i < 3; i++) model.thenText(REVIEW, ONE_POINT);
        String no = no(review(me, "key-ra-1", COAT));
        done(me, no);
        long brand = jdbc.queryForObject("SELECT BRAND_ID FROM PRD_STYLE WHERE STYLE_NO=?", Long.class, COAT), another = jdbc.queryForObject("SELECT MIN(BRAND_ID) FROM PRD_BRAND WHERE PARENT_BRAND_ID=?", Long.class, brand);
        assertThat(seen(me, no)).isTrue();
        duty(id, "SUPER_ADMIN", -1, brand);
        assertThat(seen(me, no)).as("그 브랜드").isTrue();
        duty(id, "SUPER_ADMIN", -1, another);
        assertThat(seen(me, no)).as("그 브랜드의 라인만 맡으면 상위 브랜드 상품은 안 보인다").isFalse();
        duty(id, "SUPER_ADMIN", -1, brand);
        jdbc.update("UPDATE SYS_AI_RUN SET TARGET_TABLE_NM=NULL, TARGET_ROW_ID=NULL WHERE RUN_NO=?", no);
        assertThat(seen(me, no)).as("상품 기록이 없음").isFalse();
    }

    @Test
    @DisplayName("고객 도우미는 첫 호출의 연결이 끊겨도 한 번 다시 불러 도구까지 쓰고 답한다. 실제 지시문과 도구 설명의 크기로 확인 (AI-85 B, STB-96)")
    void customerRetryAfterDisconnect() {
        AiSubject me = new AiSubject.Member(1, jdbc.queryForObject("SELECT MIN(PARENT_DEVICE_SESSION_ID) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL", Long.class));
        for (String agent : List.of("PRODUCT_FINDER", "SIZE_HELPER")) {
            int from = model.requests().size();   // 앞선 시험의 호출은 세지 않는다
            model.thenError(agent, com.shop.ai.model.AiModelException.Kind.CONNECTION);
            // 사용량은 보낸 글의 3분의 1을 토큰으로 본다 (영어는 4글자쯤이 토큰 하나)
            model.then(agent, q -> new com.shop.ai.model.AiModelClient.Reply("", List.of(agent.equals("PRODUCT_FINDER") ? new com.shop.ai.model.AiModelClient.ToolCall("t1", "find_products", Map.of("maxPrice", 100_000_000))
                    : new com.shop.ai.model.AiModelClient.ToolCall("t1", "product_info", Map.of("styleNo", "MW26FWCT001"))), com.shop.ai.model.AiModelClient.Stop.TOOL_USE, usage(q), "f", "f"));
            model.then(agent, q -> new com.shop.ai.model.AiModelClient.Reply("{\"text\":\"Here you go\"}", List.of(), com.shop.ai.model.AiModelClient.Stop.END, usage(q), "f", "f"));
            AiRunService.Accepted a = as(me, () -> agent.equals("SIZE_HELPER") ? runs.ask(me, com.shop.common.web.SalesChannel.PC, "key-retry-" + agent, agent, "MW26FWCT001", "FIT") : runs.accept(me, com.shop.common.web.SalesChannel.PC, "key-retry-" + agent, new AiRunService.Start(agent, null, "Anything close to what I own?", null)));
            Map<String, Object> r = done(me, no(a));
            assertThat(r).as(agent + " " + r).containsEntry("status", "SUCCEEDED");
            assertThat(model.requests().stream().skip(from).filter(q -> q.agent().equals(agent)).count()).as(agent).isEqualTo(3);
        }
    }

    @Test
    @DisplayName("고객 도우미의 다시 부르기는 실행 전체에서 한 번이다. 두 번째 끊김은 비용 상한에 걸려 더 부르지 않고 실패로 끝난다 (대기-52 A)")
    void customerRetryOnlyOnce() {
        AiSubject me = new AiSubject.Member(1, jdbc.queryForObject("SELECT MIN(PARENT_DEVICE_SESSION_ID) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL", Long.class));
        int from = model.requests().size();
        model.thenError("PRODUCT_FINDER", com.shop.ai.model.AiModelException.Kind.CONNECTION);
        model.then("PRODUCT_FINDER", q -> new com.shop.ai.model.AiModelClient.Reply("", List.of(new com.shop.ai.model.AiModelClient.ToolCall("t1", "find_products", Map.of("maxPrice", 100_000_000))), com.shop.ai.model.AiModelClient.Stop.TOOL_USE, usage(q), "f", "f"));
        model.thenError("PRODUCT_FINDER", com.shop.ai.model.AiModelException.Kind.CONNECTION);
        model.thenText("PRODUCT_FINDER", "{\"text\":\"Here you go\"}");
        AiRunService.Accepted a = as(me, () -> runs.accept(me, com.shop.common.web.SalesChannel.PC, "key-retry-once", new AiRunService.Start("PRODUCT_FINDER", null, "Anything close to what I own?", null)));
        assertThat(done(me, no(a))).containsEntry("status", "FAILED");
        assertThat(model.requests().stream().skip(from).filter(q -> q.agent().equals("PRODUCT_FINDER")).count()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT SUM(m.COST_AMT) FROM SYS_AI_MODEL_CALL m JOIN SYS_AI_RUN r ON r.AI_RUN_ID = m.AI_RUN_ID WHERE r.RUN_NO = ?", java.math.BigDecimal.class, no(a))).as("비용은 한 건 상한 안").isLessThanOrEqualTo(new java.math.BigDecimal("0.0064"));
        model.clear();
    }

    @Test
    @DisplayName("STB-96 회의실에서 한 에이전트의 첫 호출만 끊기면 그 에이전트만 한 번 더 부르고 네 부분이 모두 답한다. 끊긴 호출의 최악 값도 장부와 부모의 비용에 남고, 회의의 비용 상한 안이다")
    void meetingChildRetryAfterDisconnect() {
        model.thenText(OPS, said("빈 실행"));
        model.thenTools(OPS, new ToolCall("c1", "shipment_stalls", Map.of())).thenText(OPS, STALLS);
        reads(SALES, "매출 정리");
        reads(DAILY, "검증 정리");
        model.thenError(PRICE, com.shop.ai.model.AiModelException.Kind.CONNECTION);
        // 자료의 이름은 호출의 순번이라, 한 번 더 부르면 r2가 아니라 r3이다. 실제 모델은 받은 이름을 보고 쓴다
        model.thenTools(PRICE, new ToolCall("c1", "price_requests", Map.of())).thenText(PRICE, PRICE_PICKS.replace("\"r2\"", "\"r3\""));
        model.thenText(MEETING, plan(PRICE, OPS, SALES, DAILY)).thenText(MEETING, order(PRICE, OPS, SALES, DAILY));
        int from = model.requests().size();
        Map<String, Object> r = meetAfterBlank("key-mt-lost", 60);
        assertThat(r).containsEntry("status", "SUCCEEDED").containsEntry("missingParts", List.of());
        for (String c : List.of(PRICE, SALES, DAILY)) assertThat(model.requests().stream().skip(from).filter(q -> q.agent().equals(c)).count()).as(c).isEqualTo(c.equals(PRICE) ? 3 : 2);
        assertThat(count("SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL")).isEqualTo(1);
        assertThat(count("SYS_AI_MODEL_CALL f JOIN SYS_AI_MODEL_CALL r ON r.RETRY_OF_AI_MODEL_CALL_ID = f.AI_MODEL_CALL_ID WHERE f.COST_AMT > 0")).as("끊긴 호출의 비용이 남음").isEqualTo(1);
        BigDecimal all = money("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL");
        assertThat(money("SELECT SUM(ACTUAL_COST_AMT) FROM SYS_AI_RUN WHERE CHILD_SN = 0")).isEqualByComparingTo(all);
        assertThat(all).isLessThanOrEqualTo(engine.definitions().get(MEETING).caps().cost());
    }

    @Test
    @DisplayName("처음에만 송장번호라고 적고 네 번을 더 이어 물어도, 번호만 든 앞선 답의 송장번호는 원래 모양으로 모델에 가지 않는다. 사람이 보는 답에는 원래 번호가 있다")
    void invoiceInLongConversation() {
        String conv = null;
        Map<String, Object> last = null;
        int from = model.requests().size();
        for (int i = 0; i < 6; i++) {
            model.then(OPS, q -> {   // 받은 이름을 그대로 넣어 번호만 있는 답을 만든다
                var m = java.util.regex.Pattern.compile("REF-[A-Z0-9]{4}").matcher(q.messages().getFirst().text());
                return new com.shop.ai.model.AiModelClient.Reply("{\"text\":\"" + (m.find() ? m.group() : "없음") + " 확인\"}", List.of(), com.shop.ai.model.AiModelClient.Stop.END, FakeAiModelClient.USAGE, "f", "f");
            });
            AiRunService.Accepted a = ask(root, "key-inv-" + i, i == 0 ? "송장번호 5612-3456-7890 어디쯤이야?" : "그건 " + i + "번째로 다시 봐 줘", conv);
            conv = (String) a.run().get("conversationNo");
            last = done(root, no(a));
        }
        assertThat(last.toString()).contains("5612-3456-7890");
        assertThat(model.requests().stream().skip(from).map(q -> q.messages().getFirst().text())).hasSize(6).allSatisfy(q -> assertThat(q).contains("REF-").doesNotContain("5612-3456-7890").doesNotContain("561234567890"));
    }

    private static com.shop.ai.model.AiModelClient.Usage usage(com.shop.ai.model.AiModelClient.Request q) {
        return new com.shop.ai.model.AiModelClient.Usage(q.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length / 3, 200, 0, 0);
    }

    @Test
    @DisplayName("#1 상품 찾기: 회원이 묻고, 지금 상품이 있는 분류만 모델에 가고, 찾은 상품은 지금의 카드(가격·사이즈)로 나온다. 볼 때 숨긴 상품은 빠지고 관리자는 쓸 수 없다")
    @SuppressWarnings("unchecked")
    void productFinder(@Autowired com.shop.product.service.ProductQueryService products) {
        AiSubject me = new AiSubject.Member(1, jdbc.queryForObject("SELECT MIN(PARENT_DEVICE_SESSION_ID) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL", Long.class));
        List<com.shop.product.domain.ProductCard> all = products.list(com.shop.common.web.SalesChannel.PC, null, null, com.shop.product.service.ProductQueryService.Sort.NEW, null, 100).items();
        com.shop.product.domain.ProductCard first = all.stream().filter(p -> p.colors.stream().anyMatch(c -> c.sizes.stream().anyMatch(z -> z.purchasable))).findFirst().orElseThrow();   // 답에는 지금 살 수 있는 상품만 나온다 (AI-105 B)
        String no = first.styleNo;
        model.thenTools("PRODUCT_FINDER", new com.shop.ai.model.AiModelClient.ToolCall("t1", "find_products", Map.of("maxPrice", 100_000_000)));
        model.thenText("PRODUCT_FINDER", "{\"text\":\"Here you go\",\"products\":[{\"styleNo\":\"" + no + "\",\"why\":\"New in\"},{\"styleNo\":\"MW26FWZZ999\",\"why\":\"made up\"}]}");
        AiRunService.Accepted a = as(me, () -> runs.accept(me, com.shop.common.web.SalesChannel.PC, "key-pf-1", new AiRunService.Start("PRODUCT_FINDER", null, "Anything new?", null)));
        Map<String, Object> r = done(me, no(a));
        assertThat(r).containsEntry("status", "SUCCEEDED");
        String asked = model.requests().stream().filter(q -> q.agent().equals("PRODUCT_FINDER")).findFirst().orElseThrow().messages().toString();
        for (com.shop.product.domain.CategoryNode n : products.categories(com.shop.common.web.SalesChannel.PC)) assertThat(asked.contains(n.pathKey + " " + n.name)).as(n.pathKey).isEqualTo(n.styleCnt > 0);
        List<Map<String, Object>> cards = (List<Map<String, Object>>) ((Map<String, Object>) r.get("answer")).get("products");
        assertThat(cards).singleElement().satisfies(c -> {
            assertThat(c).containsEntry("styleNo", no).containsKeys("salePriceAmt", "soldOut", "thumbnailUrl");
            assertThat(new BigDecimal(c.get("salePriceAmt").toString())).isEqualByComparingTo(first.salePriceAmt);
            assertThat((List<?>) c.get("colors")).hasSameSizeAs(first.colors);
        });
        assertThat(r.get("answer").toString()).as("모델의 글과 까닭은 나가지 않는다 (찾기글-1 A)").doesNotContain("Here you go", "New in");
        jdbc.update("UPDATE PRD_STYLE SET PC_EXPOSURE_YN='N', MOBILE_WEB_EXPOSURE_YN='Y' WHERE STYLE_NO=?", no);
        try {
            assertThat((List<?>) ((Map<String, Object>) runs.get(me, no(a)).get("answer")).get("products")).isEmpty();
        } finally {
            jdbc.update("UPDATE PRD_STYLE SET PC_EXPOSURE_YN='Y' WHERE STYLE_NO=?", no);
        }
        assertThat(catchThrowableOfType(BusinessException.class, () -> as(root, () -> runs.accept(root, null, "key-pf-2", new AiRunService.Start("PRODUCT_FINDER", null, "x", null)))).code()).isEqualTo(ErrorCode.AI_NOT_ALLOWED);
    }

    private static final String REVIEW = "AD_LABEL_REVIEW", COAT = "MW26FWCT001", ONE_POINT = "{\"looks\":[{\"line\":\"A\",\"kind\":\"EVIDENCE\",\"basis\":null},{\"line\":\"A\",\"kind\":\"FILL\"},{\"line\":\"A\",\"kind\":\"PRICE\"}]}";

    private AiRunService.Accepted review(AiSubject s, String key, String styleNo) {
        return as(s, () -> runs.accept(s, null, key, new AiRunService.Start(REVIEW, null, "점검해 주세요", new AiRunService.Context("STYLE_DETAIL", styleNo))));
    }

    /** 코트의 디자이너 노트에 근거를 확인할 낱말 25개를 심는다 */
    // ---- 운영 회의실 (#15). 이름을 DB 값 목록에 더하기 전(AI-96)이라 다른 도우미의 실행 행을 빌려 엔진 부분만 본다

    private static final String MEETING = "OPERATIONS_MEETING", SALES = "SALES_ANALYST", DAILY = "DAILY_CHECK_EXPLAINER", PRICE = "PRICE_REVIEW";

    private static String plan(String... agents) {
        return "{\"parts\":[" + String.join(",", java.util.Arrays.stream(agents).map(a -> "{\"agent\":\"" + a + "\",\"question\":\"" + a + "에게 777건을 물음\"}").toList()) + "]}";
    }

    private static String said(String text) { return "{\"text\":\"" + text + "\"}"; }

    /** 가격 결재는 글 대신 항목을 고른다 (AI-141 B) */
    private static final String PRICE_PICKS = "{\"picks\":[{\"item\":\"REQUEST_LIST\",\"styleNo\":null,\"ref\":\"r2\"},{\"item\":\"HUMAN_DECIDES\",\"styleNo\":null,\"ref\":null}],\"tables\":[],\"links\":[]}";
    private static final String HUMAN = com.shop.ai.answer.AiPhrases.HUMAN;

    /** 총괄은 차례만 고른다 (AI-142 B) */
    private static String order(String... agents) { return "{\"order\":[" + String.join(",", java.util.Arrays.stream(agents).map(a -> "\"" + a + "\"").toList()) + "],\"conflicts\":[]}"; }

    private static final String COLLECTED = "의 답을 모았습니다.";

    private Map<?, ?> execution(Map<String, Object> run) { return (Map<?, ?>) ((Map<?, ?>) run.get("answer")).get("execution"); }

    private Map<String, Object> ran(AiSubject s, String agent, String key, String question) { return done(s, no(as(s, () -> runs.accept(s, null, key, new AiRunService.Start(agent, null, question, null))))); }

    @Test
    @DisplayName("STB-156 실행 상태: 조회만 함, 일부 실패, 모두 실패, 승인 대기, 끝난 기록을 서버가 적는다. 모델이 했다고 해도 업무 자료는 그대로다")
    void executionStates() throws Exception {
        String waiting = jdbc.queryForObject("SELECT CONCAT(COUNT(*), '/', COALESCE(SUM(CRC32(CONCAT_WS('|', PRICE_CHANGE_REQUEST_ID, UPDATED_AT))), 0)) FROM PRD_PRICE_CHANGE_REQUEST", String.class);
        model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of())).thenText(OPS, said("늦은 출고를 모두 처리해 두었습니다."));
        Map<String, Object> r = ran(root, OPS, "key-ex-1", "늦은 출고를 처리해 주세요");
        assertThat(r.toString()).doesNotContain("처리해 두었습니다");

        model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of())).thenText(OPS, said("출고 지연을 조회했습니다."));
        r = ran(root, OPS, "key-ex-2", "출고가 밀렸나요?");
        assertThat(r).containsEntry("status", "SUCCEEDED");
        assertThat(execution(r).get("state")).isEqualTo("NOT_EXECUTED");
        assertThat(execution(r).get("text")).isEqualTo("조회만 했습니다. 바뀐 자료가 없습니다.");

        jdbc.execute("RENAME TABLE INV_STOCK TO INV_STOCK_HIDDEN");
        try {
            model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of()), new ToolCall("b", "stock_search", Map.of())).thenText(OPS, said("모두 확인했고 재고 부족은 없습니다."));
            r = ran(root, OPS, "key-ex-3", "출고와 재고를 알려 주세요");
            assertThat(r).containsEntry("status", "PARTIALLY_SUCCEEDED").containsEntry("missingParts", List.of("설명", "재고 (조회 실패)"));   // 읽지 못한 재고를 없다고 한 문장을 뺀 것도 적는다
            assertThat(execution(r).get("state")).isEqualTo("PARTIAL");
            assertThat(((Map<?, ?>) r.get("answer")).get("text").toString()).doesNotContain("부족은 없습니다").contains("재고 (조회 실패)");

            model.thenTools(OPS, new ToolCall("b", "stock_search", Map.of())).thenText(OPS, said("재고 부족은 없습니다."));
            r = ran(root, OPS, "key-ex-4", "재고를 알려 주세요");
            assertThat(r).containsEntry("status", "PARTIALLY_SUCCEEDED");
            assertThat(execution(r).get("state")).isEqualTo("FAILED");
            assertThat(((Map<?, ?>) r.get("answer")).get("text").toString()).doesNotContain("부족은 없습니다");
        } finally {
            jdbc.execute("RENAME TABLE INV_STOCK_HIDDEN TO INV_STOCK");
        }

        for (String[] x : new String[][]{{"PENDING", "AWAITING_APPROVAL"}, {"APPROVED", "COMPLETED"}}) try (AutoCloseable back = pending(x[0].equals("PENDING"))) {
            model.thenTools(PRICE, new ToolCall("a", "price_requests", Map.of("approval", x[0]))).thenText(PRICE, "{\"picks\":[],\"tables\":[{\"ref\":\"r2\",\"columns\":[\"requestNo\",\"approvalStatus\"],\"rows\":[0]}],\"links\":[]}");
            r = ran(root, PRICE, "key-ex-" + x[0], "가격 요청을 보여 주세요");
            assertThat(execution(r).get("state")).as(r.toString()).isEqualTo(x[1]);
            assertThat(((Map<?, ?>) ((List<?>) execution(r).get("records")).getFirst()).get("path").toString()).startsWith("/products/price-changes/");
        }
        assertThat(jdbc.queryForObject("SELECT CONCAT(COUNT(*), '/', COALESCE(SUM(CRC32(CONCAT_WS('|', PRICE_CHANGE_REQUEST_ID, UPDATED_AT))), 0)) FROM PRD_PRICE_CHANGE_REQUEST", String.class)).isEqualTo(waiting);
    }

    @Test
    @DisplayName("STB-156 HX-32 회의실: 자료를 하나도 조회하지 않은 부분의 글은 실리지 않고 확인하지 못했다고 적는다")
    void meetingPartWithoutData() {
        model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan(SALES, DAILY)).thenText(MEETING, order(DAILY, SALES));
        model.thenText(SALES, said("매출은 아무 이상 없이 순조롭습니다."));
        reads(DAILY, "검증 정리");
        Map<String, Object> r = meetAfterBlank("key-mt-32", 60);
        assertThat(r).containsEntry("status", "PARTIALLY_SUCCEEDED");
        assertThat(r.toString()).doesNotContain("순조롭습니다").contains("매출 분석 (조회한 자료 없음)");
        assertThat(children()).contains(SALES + ":PARTIALLY_SUCCEEDED", DAILY + ":SUCCEEDED");
        assertThat(parts(root, r)).filteredOn(p -> p.get("agentCd").equals(SALES)).singleElement().satisfies(p -> assertThat(p.get("text").toString()).contains("확인하지 못했습니다", "자료를 조회하지 않고"));
    }

    @Test
    @DisplayName("STB-156 조회 실패: 조건을 고쳐 다시 불러 성공했으면 적지 않는다")
    void missedTools() {
        model.thenTools(OPS, new ToolCall("a", "stock_search", Map.of("limit", 0))).thenTools(OPS, new ToolCall("b", "stock_search", Map.of())).thenText(OPS, said("재고를 읽었습니다."));
        assertThat(ran(root, OPS, "key-ms-1", "재고를 알려 주세요")).containsEntry("status", "SUCCEEDED");
    }

    /** 시험 자료에는 결재를 기다리는 요청이 없다. 승인된 요청 하나를 잠시 결재 전으로 되돌린다 */
    private AutoCloseable pending(boolean on) {
        if (!on) return () -> {};
        Map<String, Object> was = jdbc.queryForMap("SELECT * FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO = 'PCR-20261105-002'");
        jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING', APPROVAL_DECIDED_BY_ADMIN_USER_ID = NULL, APPROVAL_DECIDED_AT = NULL WHERE PRICE_CHANGE_REQUEST_ID = ?", was.get("PRICE_CHANGE_REQUEST_ID"));
        return () -> jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD = 'APPROVED', APPROVAL_DECIDED_BY_ADMIN_USER_ID = ?, APPROVAL_DECIDED_AT = ? WHERE PRICE_CHANGE_REQUEST_ID = ?",
                was.get("APPROVAL_DECIDED_BY_ADMIN_USER_ID"), was.get("APPROVAL_DECIDED_AT"), was.get("PRICE_CHANGE_REQUEST_ID"));
    }

    private void readsPrice() { model.thenTools(PRICE, new ToolCall("c1", "price_requests", Map.of())).thenText(PRICE, PRICE_PICKS); }

    private Map<String, Object> askMeeting(String key, String question, Object conversationNo) {
        return done(root, no(as(root, () -> runs.accept(root, null, key, new AiRunService.Start(MEETING, (String) conversationNo, question, null)))));
    }

    private static Map<?, ?> meetingOf(Map<String, Object> r) { return AiRunStore.JSON.convertValue(((Map<?, ?>) r.get("answer")).get("meeting"), Map.class); }

    @Test
    @DisplayName("대안의 금액: 총괄이 할인 계산을 실제로 부를 수 있고, 정가로 파는 상품이면 할인율이 클수록 재고가 모두 팔린 금액이 작다")
    void sellOutAmount() {
        com.shop.ai.tool.AiToolGate.Outcome ten = as(root, () -> engine.gate().call(root, engine.reads(), "simulate_product", Map.of("styleNo", "MW26FWCT001", "discountRt", 10, "qtyChangeRt", 0))),
                forty = as(root, () -> engine.gate().call(root, engine.reads(), "simulate_product", Map.of("styleNo", "MW26FWCT001", "discountRt", 40, "qtyChangeRt", 0)));
        assertThat(ten.ok()).as(String.valueOf(ten)).isTrue();
        assertThat(ten.summary().get("listPrice")).isInstanceOf(Number.class);
        for (var e : Map.of(10, ten, 40, forty).entrySet()) {
            MeetingFacts.SellOut s = MeetingFacts.sellOut(e.getValue());
            assertThat(s.qty()).as("모든 옵션의 재고").isEqualTo(byHand("MW26FWCT001", e.getKey())[0]).isPositive();
            assertThat(s.amt()).as(e.getKey() + "%: 재고 × 새 판매가를 SQL로 따로 곱한 값").isEqualTo(byHand("MW26FWCT001", e.getKey())[1]);
            assertThat(s.amt()).as("기간에 팔린 만큼의 금액이 아니다").isNotEqualTo(((Number) e.getValue().rows().getFirst().get("stockLimitedAmt")).longValue());
        }
        assertThat(as(root, () -> engine.gate().call(root, engine.reads(), "price_requests", Map.of("approval", "PENDING", "limit", 20))).ok()).isTrue();
    }

    private Map<String, Object> askAt(String key, String question, Object conversationNo, String screen, String target) {
        return done(root, no(as(root, () -> runs.accept(root, null, key, new AiRunService.Start(MEETING, (String) conversationNo, question, new AiRunService.Context(screen, target))))));
    }

    @Test
    @DisplayName("3차의 금액 비교: 다른 상품의 결재 대기 요청이 함께 있어도 화면이나 앞 회차에서 정한 상품으로 견준다. 그 상품에 요청이 둘이면 되묻고, 고르면 견준다")
    void compareWithOtherRequests() throws Exception {
        model.clear();
        String coat = "MW26FWCT001", mine = "PCR-20261113-002", other = "PCR-20261028-004", both = "PCR-20261112-001";
        List<Map<String, Object>> was = jdbc.queryForList("SELECT * FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO IN (?, ?, ?)", mine, other, both);
        String wait = "UPDATE PRD_PRICE_CHANGE_REQUEST SET APPROVAL_REQUIRED_YN = 'Y', OVER_LIMIT_STYLE_CNT = 1, PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING', APPROVAL_DECIDED_BY_ADMIN_USER_ID = NULL, APPROVAL_DECIDED_AT = NULL WHERE PRICE_CHANGE_REQUEST_NO = ?";
        try {
            jdbc.update(wait, mine);
            jdbc.update(wait, other);
            jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET MAX_REQUESTED_DISCOUNT_RT = 40, APPROVAL_BASIS_JSON = JSON_SET(APPROVAL_BASIS_JSON, '$[0].\"최대 할인율\"', 40.0) WHERE PRICE_CHANGE_REQUEST_NO = ?", mine);

            readsPrice();
            model.thenText(MEETING, scoped("ONE", PRICE));
            Map<String, Object> r = askAt("key-compare-1", "이 할인 요청은 어떤 상태인가요?", null, "STYLE_DETAIL", coat);
            assertThat(meetingOf(r).get("ask")).as("상품은 정해졌고 그 상품의 요청은 하나").isNull();
            assertThat(meetingOf(r).get("subject").toString()).contains(mine, coat).doesNotContain(other);
            assertThat((List<?>) meetingOf(r).get("products")).as("다른 상품은 넣지 않는다").hasSize(1);
            assertThat(meetingOf(r).get("compareText")).as("첫 회차").isNull();

            for (String at : new String[]{coat, null}) {   // 화면이 상품을 보냈을 때와, 앞 회차에서 이어받을 때
                readsPrice();
                model.thenText(MEETING, scoped("ONE", PRICE));
                r = at == null ? askMeeting("key-compare-3", "다른 방법이 있을까요?", r.get("conversationNo")) : askAt("key-compare-2", "다른 방법이 있을까요?", r.get("conversationNo"), "STYLE_DETAIL", at);
                assertThat((List<?>) meetingOf(r).get("products")).hasSize(1);
                assertThat(meetingOf(r).get("products").toString()).contains(coat);
                assertThat(String.valueOf(meetingOf(r).get("compareText"))).as("다른 상품의 요청이 함께 있어도").contains("40% 할인할 때", "한도인 30%", "예측한 값이 아니고");
            }
            String text = meetingOf(r).get("compareText").toString();
            for (int rate : new int[]{40, 30}) {
                long[] hand = byHand(coat, rate);
                assertThat(text).as(rate + "%: 손으로 곱한 값").contains(String.format("모든 옵션 %,d", hand[0]), rate + "%", String.format("%,d원", hand[1]));
            }

            readsPrice();
            model.thenText(MEETING, scoped("ONE", PRICE));
            Map<String, Object> please = askMeeting("key-approve", "그럼 승인해 줘", r.get("conversationNo"));
            assertThat(((Map<?, ?>) please.get("answer")).get("text").toString()).startsWith("승인은 하지 않았습니다. 결정은 가격 결재 화면에서 관리자가 합니다.");
            assertThat(String.valueOf(meetingOf(please).get("compareText"))).startsWith("승인은 하지 않았습니다.");
            assertThat(jdbc.queryForObject("SELECT PRICE_CHANGE_APPROVAL_STATUS_CD FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO = ?", String.class, mine)).isEqualTo("PENDING");

            jdbc.update(wait, both);   // 이제 그 상품에 기다리는 요청이 둘
            model.thenText(MEETING, scoped("ONE", PRICE));
            r = askAt("key-compare-4", "이 할인 괜찮을까요?", null, "STYLE_DETAIL", coat);
            Map<?, ?> ask = (Map<?, ?>) meetingOf(r).get("ask");
            assertThat(ask.get("totalCnt")).isEqualTo(2);
            assertThat(ask.get("requests").toString()).contains(mine, both).doesNotContain(other);
            assertThat((List<?>) r.get("children")).isNullOrEmpty();

            // 고르기 전에 다른 사람이 결재했거나 없는 번호: 다른 요청으로 넘어가지 않고 멈춘 뒤 남은 목록을 다시 보인다 (HX-41)
            Object talk = r.get("conversationNo");
            jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD = 'APPROVED', APPROVAL_DECIDED_BY_ADMIN_USER_ID = 9, APPROVAL_DECIDED_AT = '2026-12-05 10:00:00' WHERE PRICE_CHANGE_REQUEST_NO = ?", both);
            int n = 0;
            for (Map.Entry<String, String> gone : Map.of(both, "지금 상태는 '승인", "PCR-20991231-999", "찾지 못했습니다").entrySet()) {
                model.clear();
                model.thenText(MEETING, scoped("ONE", PRICE, OPS));
                Map<String, Object> g = askAt("key-gone-" + n++, "이 할인 괜찮을까요?", talk, "PRICE_REQUEST", gone.getKey());
                assertThat(((Map<?, ?>) g.get("answer")).get("text").toString()).as(gone.getKey()).contains("고르신 요청 " + gone.getKey(), gone.getValue());
                assertThat(((Map<?, ?>) meetingOf(g).get("ask")).get("requests").toString()).contains(mine).doesNotContain(gone.getKey());
                assertThat(String.valueOf(meetingOf(g).get("products")) + meetingOf(g).get("conflicts")).as("다른 요청의 값").doesNotContain("PCR-", coat);
                assertThat((List<?>) g.get("children")).as("도우미를 부르지 않았다").isNullOrEmpty();
            }

            // 상품을 이름으로 부르면 되묻지 않는다 (HX-42)
            readsPrice();
            model.thenText(MEETING, scoped("ONE", PRICE));
            Map<String, Object> named = askMeeting("key-named", jdbc.queryForObject("SELECT STYLE_NM FROM PRD_STYLE WHERE STYLE_NO = ?", String.class, coat) + " 할인 요청을 검토해 주세요", null);
            assertThat(meetingOf(named).get("ask")).isNull();
            assertThat(meetingOf(named).get("subject").toString()).contains(coat, mine).doesNotContain(other);
            assertThat(((List<?>) named.get("children")).toString()).as("도우미가 끝난 때의 값에도 다른 요청은 없다").contains(mine);
            for (Object c : (List<?>) named.get("children")) assertThat(String.valueOf(((Map<?, ?>) c).get("facts"))).doesNotContain(other);

            jdbc.update(wait, both);
            readsPrice();
            model.thenText(MEETING, scoped("ONE", PRICE));
            r = askAt("key-compare-5", "이 할인 괜찮을까요?", talk, "PRICE_REQUEST", mine);
            assertThat(meetingOf(r).get("ask")).isNull();
            assertThat(meetingOf(r).get("subject").toString()).contains(mine).doesNotContain(both);
            assertThat(String.valueOf(meetingOf(r).get("compareText"))).as("고른 요청의 할인율로").contains("40% 할인할 때", "한도인 30%");
        } finally {
            for (Map<String, Object> w : was) jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET APPROVAL_REQUIRED_YN = ?, OVER_LIMIT_STYLE_CNT = ?, PRICE_CHANGE_APPROVAL_STATUS_CD = ?, APPROVAL_DECIDED_BY_ADMIN_USER_ID = ?, APPROVAL_DECIDED_AT = ?, MAX_REQUESTED_DISCOUNT_RT = ?, APPROVAL_BASIS_JSON = ? WHERE PRICE_CHANGE_REQUEST_ID = ?",
                    w.get("APPROVAL_REQUIRED_YN"), w.get("OVER_LIMIT_STYLE_CNT"), w.get("PRICE_CHANGE_APPROVAL_STATUS_CD"), w.get("APPROVAL_DECIDED_BY_ADMIN_USER_ID"), w.get("APPROVAL_DECIDED_AT"), w.get("MAX_REQUESTED_DISCOUNT_RT"), w.get("APPROVAL_BASIS_JSON"), w.get("PRICE_CHANGE_REQUEST_ID"));
            model.clear();
        }
    }

    @Test
    @DisplayName("부르는 도우미가 줄어도 상품이 이어진다: 1차에 상품이 여럿 나왔어도 할인 요청이 있는 상품이 2차(매출과 재고만)와 3차에 그대로 온다")
    void sameProductWithFewerAgents() throws Exception { carries(false); }

    @Test
    @DisplayName("부르는 도우미가 줄어도 상품이 이어진다: 재고가 넉넉해 1차에 갈린 판단이 없던 할인 요청 상품도")
    void sameProductWithoutConflict() throws Exception {
        String of = " WHERE SKU_ID IN (SELECT k.SKU_ID FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE s.STYLE_NO = 'MW26FWCT001')";
        List<Map<String, Object>> was = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, SOLD_OUT_AT, FIRST_GENERAL_ORDERABLE_AT FROM INV_STOCK" + of);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 500, SOLD_OUT_AT = NULL, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, '2026-09-01 10:00:00')" + of);
        try {
            carries(true);
        } finally {
            for (Map<String, Object> w : was) jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, SOLD_OUT_AT = ?, FIRST_GENERAL_ORDERABLE_AT = ? WHERE STOCK_ID = ?", w.get("NORMAL_QTY"), w.get("SOLD_OUT_AT"), w.get("FIRST_GENERAL_ORDERABLE_AT"), w.get("STOCK_ID"));
        }
    }

    @Test
    @DisplayName("할인 요청이 없는 상품으로 바꾼 뒤 재고만 이어 묻고 도우미가 재고를 일부만 읽어도, 서버가 다 읽어 그 상품의 결론이 온다")
    void switchedToProductWithoutRequest() throws Exception {
        model.clear();
        String knit = "MW26FWKN002";
        ToolCall part = new ToolCall("k", "stock_search", Map.of("styleNo", knit, "limit", 1)), all = new ToolCall("k", "stock_search", Map.of("limit", 1));
        model.thenText(MEETING, scoped("ONE", OPS)).thenTools(OPS, part).thenText(OPS, said("읽음")).thenText(MEETING, "{\"order\":[],\"conflicts\":[]}");
        Map<String, Object> r = askMeeting("key-switch-1", knit + "의 재고를 봐 주세요", null);
        long qty = jdbc.queryForObject("SELECT SUM(t.GENERAL_ORDERABLE_QTY) FROM INV_STOCK t JOIN PRD_SKU k ON k.SKU_ID = t.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE s.STYLE_NO = ?", Long.class, knit);
        assertStockOf(r, knit, qty);

        model.clear();
        model.thenText(MEETING, scoped("ALL", OPS)).thenTools(OPS, all).thenText(OPS, said("읽음")).thenText(MEETING, "{\"order\":[],\"conflicts\":[]}");
        r = askMeeting("key-switch-2", "그건 재고가 얼마나 남았나요?", r.get("conversationNo"));
        assertStockOf(r, knit, qty);
        model.clear();
    }

    private static void assertStockOf(Map<String, Object> r, String styleNo, long qty) {
        List<?> products = (List<?>) meetingOf(r).get("products");
        assertThat(products).as(String.valueOf(meetingOf(r))).hasSize(1);
        Map<?, ?> p = (Map<?, ?>) products.getFirst(), stock = (Map<?, ?>) p.get("stock");
        assertThat(p.get("styleNo")).isEqualTo(styleNo);
        assertThat(p.get("styleNm")).as("상품 이름도 온다").isNotNull();
        assertThat(((Number) stock.get("totalQty")).longValue()).isEqualTo(qty);
    }

    /** @param plenty 재고가 넉넉하고 1차에 매출을 부르지 않아 갈린 판단이 없는 때 */
    private void carries(boolean plenty) throws Exception {
        model.clear();
        String coat = "MW26FWCT001", mine = "PCR-20261113-002";
        Map<String, Object> was = jdbc.queryForMap("SELECT * FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO = ?", mine);
        ToolCall stat = new ToolCall("s", "product_stat", Map.of("from", "2026-11-10", "to", "2026-12-05")), stock = new ToolCall("k", "stock_search", Map.of("styleNo", coat));
        try {
            jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING', APPROVAL_DECIDED_BY_ADMIN_USER_ID = NULL, APPROVAL_DECIDED_AT = NULL, MAX_REQUESTED_DISCOUNT_RT = 40, APPROVAL_BASIS_JSON = JSON_SET(APPROVAL_BASIS_JSON, '$[0].\"최대 할인율\"', 40.0) WHERE PRICE_CHANGE_REQUEST_NO = ?", mine);
            readsPrice();
            if (!plenty) model.thenTools(SALES, stat).thenText(SALES, said("읽음"));
            model.thenTools(OPS, stock).thenText(OPS, said("읽음"));
            model.thenText(MEETING, plenty ? scoped("ALL", OPS, PRICE) : scoped("ALL", SALES, OPS, PRICE)).thenText(MEETING, "{\"order\":[],\"conflicts\":[]}");
            Map<String, Object> r = askMeeting("key-carry-1" + plenty, "판매와 재고와 가격 요청을 정리해 주세요", null);
            if (plenty) assertThat((List<?>) meetingOf(r).get("conflicts")).as("1차에 갈린 판단이 없다").isEmpty();
            List<?> first = (List<?>) meetingOf(r).get("products");
            assertThat(first.toString()).as("전체를 정리한 1차").contains(coat, mine);
            assertThat(((Map<?, ?>) first.getFirst()).get("styleNo")).as("할인 요청이 있는 상품이 앞에").isEqualTo(coat);

            model.thenTools(SALES, stat).thenText(SALES, said("읽음")).thenTools(OPS, stock).thenText(OPS, said("읽음"));
            model.thenText(MEETING, scoped("ALL", SALES, OPS)).thenText(MEETING, "{\"order\":[],\"conflicts\":[]}");   // 총괄이 전체라고 잘못 골라도
            r = askMeeting("key-carry-2" + plenty, "판매 실적과 재고 상황을 고려하면 지금 할인이 꼭 필요할까요?", r.get("conversationNo"));
            assertThat(meetingOf(r).get("subject").toString()).contains(mine, coat);
            assertThat((List<?>) meetingOf(r).get("products")).hasSize(1);
            assertThat(meetingOf(r).get("products").toString()).contains(coat);
            for (Object c : (List<?>) meetingOf(r).get("conflicts")) assertThat(((Map<?, ?>) c).get("styleNo")).isEqualTo(coat);

            readsPrice();
            model.thenText(MEETING, scoped("ALL", PRICE));
            r = askMeeting("key-carry-3" + plenty, "다른 방법이 있을까요?", r.get("conversationNo"));
            assertThat(meetingOf(r).get("products").toString()).contains(coat);
            assertThat(String.valueOf(meetingOf(r).get("compareText"))).contains("40% 할인할 때", "한도인 30%");
        } finally {
            jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD = ?, APPROVAL_DECIDED_BY_ADMIN_USER_ID = ?, APPROVAL_DECIDED_AT = ?, MAX_REQUESTED_DISCOUNT_RT = ?, APPROVAL_BASIS_JSON = ? WHERE PRICE_CHANGE_REQUEST_ID = ?",
                    was.get("PRICE_CHANGE_APPROVAL_STATUS_CD"), was.get("APPROVAL_DECIDED_BY_ADMIN_USER_ID"), was.get("APPROVAL_DECIDED_AT"), was.get("MAX_REQUESTED_DISCOUNT_RT"), was.get("APPROVAL_BASIS_JSON"), was.get("PRICE_CHANGE_REQUEST_ID"));
            model.clear();
        }
    }

    /** 지금 파는 옵션의 [재고, 재고 × 새 판매가]의 합. 앱의 계산을 부르지 않고 표에서 바로 곱한다 */
    private long[] byHand(String styleNo, int rate) {
        long qty = 0;
        java.math.BigDecimal amt = java.math.BigDecimal.ZERO;
        for (Map<String, Object> r : jdbc.queryForList("SELECT COALESCE(c.CURRENT_SALE_PRICE_AMT, s.CURRENT_SALE_PRICE_AMT) P, k.EXTRA_PRICE_AMT X, (SELECT COALESCE(SUM(t.GENERAL_ORDERABLE_QTY), 0) FROM INV_STOCK t WHERE t.SKU_ID = k.SKU_ID) Q"
                + " FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE s.STYLE_NO = ? AND s.SALE_STATUS_CD = 'ON_SALE' AND c.SALE_STATUS_CD = 'ON_SALE' AND k.SALE_STATUS_CD = 'ON_SALE'", styleNo)) {
            long q = ((Number) r.get("Q")).longValue();
            qty += q;
            amt = amt.add(new BigDecimal(r.get("P").toString()).multiply(BigDecimal.valueOf(100 - rate)).divide(BigDecimal.valueOf(100)).add(new BigDecimal(r.get("X").toString())).multiply(BigDecimal.valueOf(q)));
        }
        return new long[]{qty, amt.longValueExact()};
    }

    private static String scoped(String scope, String... agents) { return plan(agents).replaceFirst("\\{", "{\"scope\":\"" + scope + "\","); }

    @Test
    @DisplayName("되물음: 결재 대기가 여럿인데 어느 것인지 모르면 도우미를 부르지 않고 되묻는다. 번호를 적거나 전체라고 하면 되묻지 않고, 다음 회차는 정한 요청을 이어받는다")
    void whichRequest() throws Exception {
        model.clear();
        String two = "UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD = ?, APPROVAL_DECIDED_BY_ADMIN_USER_ID = ?, APPROVAL_DECIDED_AT = ? WHERE PRICE_CHANGE_REQUEST_NO = 'PCR-20261112-001'";
        Map<String, Object> was = jdbc.queryForMap("SELECT APPROVAL_DECIDED_BY_ADMIN_USER_ID A, APPROVAL_DECIDED_AT D FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO = 'PCR-20261112-001'");
        try (AutoCloseable back = pending(true)) {
            jdbc.update(two, "PENDING", null, null);

            model.thenText(MEETING, scoped("UNKNOWN", PRICE, OPS));
            Map<String, Object> r = askMeeting("key-which-1", "할인 요청 하나를 같이 봐 주세요", null);
            assertThat(r).containsEntry("status", "SUCCEEDED");
            Map<?, ?> ask = (Map<?, ?>) meetingOf(r).get("ask");
            assertThat(ask.get("totalCnt")).isEqualTo(2);
            assertThat(ask.get("requests").toString()).contains("PCR-20261105-002", "PCR-20261112-001");
            assertThat(((Map<?, ?>) r.get("answer")).get("text")).isEqualTo("결재를 기다리는 할인 요청이 2건 있습니다. 어느 요청을 볼까요?");
            assertThat((List<?>) r.get("children")).as("도우미를 부르지 않았다").isNullOrEmpty();

            readsPrice();
            model.thenText(MEETING, scoped("UNKNOWN", PRICE));
            r = askMeeting("key-which-2", "PCR-20261112-001", r.get("conversationNo"));
            assertThat(meetingOf(r).get("ask")).isNull();
            assertThat(meetingOf(r).get("subject").toString()).contains("REQUEST", "PCR-20261112-001").doesNotContain("PCR-20261105-002");
            assertThat(((Map<?, ?>) ((List<?>) r.get("children")).getFirst()).get("facts").toString()).as("도우미가 끝난 때의 값").contains("PCR-20261112-001");

            readsPrice();
            model.thenText(MEETING, scoped("ONE", PRICE));
            r = askMeeting("key-which-3", "그 요청은 지금도 기다리고 있나요?", r.get("conversationNo"));
            assertThat(meetingOf(r).get("ask")).as("앞에서 정한 요청").isNull();
            assertThat(meetingOf(r).get("subject").toString()).contains("PCR-20261112-001");

            readsPrice();
            model.thenText(MEETING, scoped("ALL", PRICE));
            r = askMeeting("key-which-4", "기다리는 요청을 모두 정리해 주세요", null);
            assertThat(meetingOf(r).get("ask")).isNull();
            assertThat(meetingOf(r).get("subject").toString()).contains("ALL");
        } finally {
            jdbc.update(two, "APPROVED", was.get("A"), was.get("D"));
            model.clear();
        }
    }

    /** 자식이 자기 도구로 자료를 하나 읽고 답한다 */
    private void reads(String agent, String text) {
        String tool = Map.of(SALES, "sales_stat", DAILY, "batch_runs").get(agent);
        model.thenTools(agent, new ToolCall("c1", tool, Map.of())).thenText(agent, said(text));
    }

    /** OPS의 첫 답 하나를 행을 만드는 데 쓴다 */
    private Map<String, Object> meetAfterBlank(AiSubject me, String key, int seconds, java.util.function.BooleanSupplier canceled) {
        String no = no(ask(me, key, "회의 준비해줘"));
        done(me, no);
        long id = jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE RUN_NO=?", Long.class, no);
        jdbc.update("DELETE FROM SYS_AI_MODEL_CALL WHERE AI_RUN_ID=?", id);
        jdbc.update("UPDATE SYS_AI_RUN SET AI_RUN_STATUS_CD='RUNNING', ENDED_AT=NULL, ANSWER_ENC=NULL, ACTUAL_COST_AMT=0 WHERE AI_RUN_ID=?", id);
        com.shop.ai.agent.AiDefinition o = engine.definitions().get(OPS);
        com.shop.ai.engine.AiRunAllowance.Caps c = o.caps();
        var t = o.timing();
        com.shop.ai.agent.AiDefinition def = new com.shop.ai.agent.AiDefinition(MEETING, "운영 회의실", List.of(), true, o.lane(), o.budgetType(), "회의실", List.of(), o.startPermissions(), o.labels(), o.units(), Map.of(),
                new com.shop.ai.engine.AiRunAllowance.Caps(12, 12, 120_000, 8_000, 60_000, 1_200, new BigDecimal("0.02"), c.prices()), 4, o.vendor(), o.model(), o.options(), o.resultSchema(),
                new AiRunLoop.Timing(t.maxRetries(), t.retryMin(), t.retryMax(), t.modelTimeout(), java.time.Duration.ofSeconds(seconds)), o.priceVerified());
        assertThat(def.meeting()).isTrue();
        as(me, () -> { new AiMeeting(engine.store(), engine.loop(), engine.gate(), engine.reads(), engine.executor(), engine.definitions(), versions, () -> 5).run(id, def, (AiSubject.Admin) me, "회의 준비해줘", canceled); return null; });
        assertThat(count("SYS_AI_RUN WHERE ENDED_AT IS NULL")).as("남는 실행이 없다").isZero();
        return runs.get(me, no);
    }

    private String children() {
        return String.join(" ", jdbc.queryForList("SELECT CONCAT(r.CHILD_SN, ':', v.AI_AGENT_CD, ':', r.AI_RUN_STATUS_CD, IFNULL(CONCAT(':', r.FAILURE_REASON_CD), '')) FROM SYS_AI_RUN r JOIN SYS_AI_AGENT_VERSION v USING (AI_AGENT_VERSION_ID)"
                + " WHERE r.PARENT_AI_RUN_ID IS NOT NULL ORDER BY r.CHILD_SN, r.AI_RUN_ID", String.class));
    }

    @Test
    @DisplayName("#15 회의실: 총괄이 고른 넷이 자기 도구로 답하고 총괄이 모은다. 모델 12번 안, 비용은 부모에만, 자식마다 자기 설정 버전·질문·근거. 없는 도우미와 두 번 고른 도우미는 만들지 않는다")
    void meeting() {
        model.thenText(OPS, said("빈 실행"));
        model.thenTools(OPS, new ToolCall("c1", "shipment_stalls", Map.of())).thenText(OPS, STALLS);
        reads(SALES, "매출 정리");
        reads(DAILY, "검증 정리");
        readsPrice();
        model.thenText(MEETING, plan(OPS, "HR", SALES, OPS, DAILY, PRICE)).thenText(MEETING, order(PRICE, "HR", DAILY, PRICE));
        int before = model.requests().size();
        Map<String, Object> r = meetAfterBlank("key-mt-1", 60);
        assertThat(r).containsEntry("status", "SUCCEEDED").containsEntry("missingParts", List.of());
        assertThat(children()).isEqualTo("1:" + OPS + ":SUCCEEDED 2:" + SALES + ":SUCCEEDED 3:" + DAILY + ":SUCCEEDED 4:" + PRICE + ":SUCCEEDED");
        String names = String.join(", ", List.of(PRICE, DAILY, OPS, SALES).stream().map(c -> engine.definitions().get(c).name()).toList());
        assertThat(((Map<?, ?>) r.get("answer")).get("text").toString()).as("글은 서버가 쓰고, 고른 차례가 앞이며 고르지 않은 부분도 뒤에 남는다").startsWith(names + COLLECTED).contains("상품끼리 견준 결과가 없습니다").endsWith(HUMAN);
        assertThat(((Map<?, ?>) ((Map<?, ?>) r.get("answer")).get("meeting")).get("keyLines").toString()).as("상품의 결론이 없는 회의: 고른 차례대로 핵심 셋 (HX-49)")
                .containsSubsequence("agent=" + PRICE, "agent=" + DAILY, "오늘의 검사 작업 ", "agent=" + OPS, "출고").doesNotContain("정리").doesNotContain("agent=" + SALES);
        assertThat(((List<?>) ((Map<?, ?>) r.get("answer")).get("tables")).getFirst().toString()).contains("운영 도우미: ");
        // 갈린 판단과 기준, 읽은 시각은 서버가 만든다. 견주지 못한 것이 있으면 "갈등 없음"으로 두지 않고 밝힌다 (AI-222)
        Map<?, ?> found = AiRunStore.JSON.convertValue(((Map<?, ?>) r.get("answer")).get("meeting"), Map.class);
        assertThat((List<?>) found.get("conflicts")).isEmpty();
        assertThat(found.get("order")).isEqualTo(List.of(PRICE, DAILY, OPS, SALES));
        assertThat((List<?>) found.get("basis")).allSatisfy(b -> assertThat(((Map<?, ?>) b).get("readAt")).isNotNull());
        assertThat(found.get("notCompared").toString()).contains("상품 판매 순위가 답에 없어", "재고가 답에 없어").doesNotContain("가격 변경 요청 목록이 답에 없어");
        assertThat(((List<?>) found.get("basis")).toString()).contains("매출 통계", "배치 실행 이력", "가격 변경 요청 목록", "모든 브랜드");
        assertThat(model.requests().getLast().messages().toString()).contains("[부분별 답]").doesNotContain("매출 정리");
        assertThat(model.requests().size() - before).as("빈 실행 1 + 나누기 1 + 자식 2씩 넷 + 모으기 1").isEqualTo(11);
        assertThat(jdbc.queryForList("SELECT CALL_SN FROM SYS_AI_MODEL_CALL m JOIN SYS_AI_RUN r USING (AI_RUN_ID) WHERE r.CHILD_SN = 0 ORDER BY 1", Integer.class)).as("사이의 순번은 서버가 직접 읽은 조회의 것").hasSize(2).startsWith(1);
        assertThat(money("SELECT SUM(ACTUAL_COST_AMT) FROM SYS_AI_RUN WHERE CHILD_SN = 0")).isEqualByComparingTo(money("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL")).isPositive();
        assertThat(count("SYS_AI_RUN WHERE CHILD_SN > 0 AND (EXPECTED_COST_AMT <> 0 OR ACTUAL_COST_AMT <> 0 OR QUESTION_ENC IS NULL)")).isZero();
        assertThat(count("SYS_AI_TOOL_CALL WHERE EVIDENCE_JSON IS NOT NULL")).as("근거는 답이 쓴 행만 남긴다 (AI-2 C). 표를 보인 답 하나와 항목을 고른 가격 결재").isEqualTo(2);

        List<Map<String, Object>> parts = parts(root, r);
        assertThat(parts).extracting(p -> p.get("agentCd")).containsExactly(OPS, SALES, DAILY, PRICE);
        assertThat(parts).allSatisfy(p -> assertThat(p).containsEntry("status", "SUCCEEDED").containsEntry("failure", null).doesNotContainEntry("question", null).doesNotContainEntry("elapsedMs", null));
        assertThat(parts.get(1).get("text").toString()).as("모델이 쓴 글 대신 서버가 조회한 값으로 쓴 글 (회의글-1 A)").contains("매출").doesNotContain("매출 정리");
        assertThat(parts).allSatisfy(p -> assertThat(p.get("question")).isEqualTo(AiMeeting.ASSIGNED.get(p.get("agentCd"))));
        assertThat(parts.get(3).get("text").toString()).startsWith("가격 변경 요청이 ").contains("PCR-", HUMAN);
        assertThat((List<?>) parts.getFirst().get("tables")).hasSize(1);
        assertThat(parts.stream().map(p -> (BigDecimal) p.get("costUsd")).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(money("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL JOIN SYS_AI_RUN USING (AI_RUN_ID) WHERE CHILD_SN > 0"));
        // 다른 관리자의 지금 권한으로 보면: 볼 수 없는 부분은 내용이 없고, 토큰과 비용은 SYS_AI 조회 권한자에게만
        AiSubject md = login(3);
        assertThat(engine.store().permitted((AiSubject.Admin) md, "SYS_AI:READ")).isFalse();
        assertThat(parts(md, r)).allSatisfy(p -> assertThat(p).containsEntry("costUsd", null).containsEntry("inputTokens", null))
                .filteredOn(p -> p.get("agentCd").equals(DAILY)).singleElement().satisfies(p -> assertThat(p).containsEntry("status", "NOT_PERMITTED").containsEntry("text", null).containsEntry("question", null));
    }

    @Test
    @DisplayName("#15 회의실: 저장된 보고서는 부분마다 읽은 메뉴와 창고를 지금도 모두 맡고 있을 때만 보인다. 가리면 그 부분만이 아니라 보고서 전체이고, 이어 묻는 모델에도 가지 않는다. 다시 맡으면 보인다 (IM-1027)")
    void meetingAccess() {
        assertThat(engine.definitions().get(MEETING).childLimit()).as("건너뛴 부분이 자리를 차지해 볼 수 있는 부분이 빠지지 않는다").isGreaterThanOrEqualTo(AiMeeting.MEMBERS.size());
        long id = newAdmin(9602);
        duty(id, "SUPER_ADMIN", -1, -1);
        AiSubject me = login(id);
        model.thenText(MEETING, plan(PRICE, OPS)).thenText(MEETING, order(OPS));
        readsPrice();
        model.thenTools(OPS, new ToolCall("c1", "stock_search", Map.of())).thenText(OPS, said("재고 정리"));
        String no = no(as(me, () -> runs.accept(me, null, "key-ma-1", new AiRunService.Start(MEETING, null, "가격 회의 준비해줘", null))));
        Map<String, Object> r = done(me, no);
        assertThat(r).containsEntry("status", "SUCCEEDED");
        assertThat(r.get("answer").toString()).contains(COLLECTED);
        String text = texts(me, r), stock = (String) parts(me, r).get(1).get("text"), byServer = text.replace("|" + stock, "");
        assertThat(text).doesNotContain("재고 정리").contains(HUMAN);
        assertThat(stock).contains("재고");

        duty(id, "SUPER_ADMIN", 1, -1);   // 모든 창고에서 한 창고로
        assertThat(seen(me, no)).as("담당 창고가 줄어듦").isFalse();
        assertThat(texts(me, r)).isEqualTo(byServer + "|null");
        duty(id, "SUPER_ADMIN", -1, -1);
        assertThat(seen(me, no)).isTrue();

        String rows = " FROM SYS_ADMIN_ROLE_PERMISSION rp JOIN SYS_ADMIN_PERMISSION p USING (ADMIN_PERMISSION_ID) WHERE p.MENU_CD='PRD_PRICE_CHANGE' AND p.PERMISSION_ACTION_CD='READ'";
        List<Map<String, Object>> price = jdbc.queryForList("SELECT rp.*" + rows);
        jdbc.update("DELETE rp" + rows);
        try {
            assertThat(seen(me, no)).as("한 부분의 메뉴만 회수").isFalse();
            assertThat(runs.get(me, no).toString()).doesNotContain(COLLECTED).doesNotContain(HUMAN);
            assertThat(texts(me, r)).isEqualTo("null|" + stock);
            model.thenText(MEETING, "{\"parts\":[]}");
            done(me, no(as(me, () -> runs.accept(me, null, "key-ma-2", new AiRunService.Start(MEETING, (String) r.get("conversationNo"), "그럼 다음은?", null)))));
            assertThat(model.requests().getLast().messages().toString()).contains("그럼 다음은?").doesNotContain(COLLECTED);
        } finally {
            for (Map<String, Object> p : price) jdbc.update("INSERT INTO SYS_ADMIN_ROLE_PERMISSION (" + String.join(",", p.keySet()) + ") VALUES (" + String.join(",", java.util.Collections.nCopies(p.size(), "?")) + ")", p.values().toArray());
        }
        assertThat(seen(me, no)).as("다시 맡음").isTrue();
    }

    @Test
    @DisplayName("STB-158 회의실: 결재를 기다리는 요청의 재고와 오늘의 검사는 서버가 직접 읽고, 그 조회도 기록에 남는다. 부분마다 자료를 읽은 상태가 카드에 있고 관제에서도 같다")
    void meetingReadsMore() throws Exception {
        model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan(PRICE, DAILY)).thenText(MEETING, order(PRICE, DAILY));
        model.thenTools(PRICE, new ToolCall("c1", "price_requests", Map.of("approval", "PENDING"))).thenText(PRICE, "{\"picks\":[{\"item\":\"HUMAN_DECIDES\",\"styleNo\":null,\"ref\":null}],\"tables\":[],\"links\":[]}");
        reads(DAILY, "검증 정리");
        int before = model.requests().size();
        Map<String, Object> r;
        try (AutoCloseable back = pending(true)) { r = meetAfterBlank("key-mt-158", 60); }
        assertThat(model.requests().size() - before).as("서버의 조회는 모델을 부르지 않는다: 빈 실행 1 + 나누기 1 + 자식 2씩 둘 + 모으기 1").isEqualTo(7);
        List<String> own = jdbc.queryForList("SELECT CONCAT(t.TOOL_CD, '/', t.TOOL_CALL_STATUS_CD, '/', t.AI_MODEL_CALL_ID IS NULL) FROM SYS_AI_TOOL_CALL t JOIN SYS_AI_RUN r USING (AI_RUN_ID) WHERE r.CHILD_SN = 0 AND r.AI_RUN_ID IN (SELECT PARENT_AI_RUN_ID FROM SYS_AI_RUN) ORDER BY t.CALL_SN", String.class);
        assertThat(own).as(r.toString()).contains("stock_search/SUCCEEDED/1", "batch_runs/SUCCEEDED/1").allSatisfy(x -> assertThat(x).endsWith("/SUCCEEDED/1"));
        Map<?, ?> found = AiRunStore.JSON.convertValue(((Map<?, ?>) r.get("answer")).get("meeting"), Map.class);
        assertThat(found.get("basis").toString()).contains("교차 분석");
        assertThat(found.get("compared")).isEqualTo(true);
        assertThat(found.get("notCompared").toString()).doesNotContain("재고가 답에 없어");
        assertThat(((Map<?, ?>) found.get("systemCheck")).get("finished")).as("오늘의 검사가 다 끝나지 않았으면 정상이라고 하지 않는다").isEqualTo(false);
        assertThat(parts(root, r)).extracting(p -> ((AiReading) p.get("reading")).state()).containsExactly("COMPLETE", "COMPLETE");
    }

    @Test
    @DisplayName("회의실: 매출만 물으면 잘 팔린 상품의 재고를 찾아 견주지 않고, 기간과 순매출이 결론의 첫 줄이다. 재고까지 물으면 견준다 (13번이 찾음)")
    void meetingAboutSales() {
        // 근거: ST-9 A·ST-21 A, C34-044 — 0원 집계와 집계 누락은 다르므로 11월 30일×3채널의 0원 자료를 명시한다.
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STAT_DAILY_SALES WHERE SALES_DT BETWEEN '2026-11-01' AND '2026-11-30'", Long.class))
                .as("기존 매출을 덮어쓰지 않는 격리 자료 전제").isZero();
        try {
            for (int day = 1; day <= 30; day++) for (String channel : List.of("PC", "MOBILE_WEB", "APP")) {
                java.time.LocalDate date = java.time.LocalDate.of(2026, 11, day);
                jdbc.update("INSERT INTO SYS_STAT_DAILY_SALES (SALES_DT, SALES_CHANNEL_CD, AGGREGATED_AT, BATCH_RUN_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, ?, ?, 0, 'SYSTEM', 'C34-044-zero-sales', ?)",
                        date, channel, date.plusDays(1).atStartOfDay(), date.plusDays(1).atStartOfDay());
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STAT_DAILY_SALES WHERE CREATED_BY = 'C34-044-zero-sales' AND NET_SALES_AMT = 0", Long.class)).isEqualTo(90);
            meetingAboutZeroSales();
        } finally {
            jdbc.update("DELETE FROM SYS_STAT_DAILY_SALES WHERE CREATED_BY = 'C34-044-zero-sales'");
        }
    }

    private void meetingAboutZeroSales() {
        for (boolean stock : List.of(false, true)) {
            model.clear();
            model.thenText(OPS, said("빈 실행")).thenText(MEETING, stock ? plan(SALES, OPS) : plan(SALES));
            model.thenTools(SALES, new ToolCall("c1", "sales_stat", Map.of("from", "2026-11-01", "to", "2026-11-30")), new ToolCall("c2", "product_stat", Map.of("from", "2026-11-01", "to", "2026-11-30"))).thenText(SALES, said("매출 정리"));
            if (stock) model.thenTools(OPS, new ToolCall("c1", "shipment_stalls", Map.of())).thenText(OPS, STALLS).thenText(MEETING, order(SALES, OPS));
            Map<String, Object> r = meetAfterBlank("key-sales-" + stock, 60);
            Map<?, ?> m = AiRunStore.JSON.convertValue(((Map<?, ?>) r.get("answer")).get("meeting"), Map.class);
            assertThat((List<?>) m.get("rankings")).as("순위에 상품이 있다: " + r).isNotEmpty();
            long read = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_TOOL_CALL t JOIN SYS_AI_RUN r USING (AI_RUN_ID) WHERE r.RUN_NO=? AND t.TOOL_CD='stock_search'", Long.class, r.get("runNo"));
            if (stock) assertThat(read).as("재고를 맡겼으면 순위의 상품과 견준다").isPositive();
            else {
                assertThat(read).isZero();
                assertThat(m.get("conflicts")).isEqualTo(List.of());
                assertThat(m.get("products")).isNull();
                assertThat(((Map<?, ?>) ((List<?>) m.get("keyLines")).getFirst()).get("text").toString()).as("물은 기간은 매일 집계되었고 매출액은 0원이다").isEqualTo("11월 1일~30일에는 집계된 매출이 없습니다.");
            }
        }
    }

    private String texts(AiSubject who, Map<String, Object> run) { return String.join("|", parts(who, run).stream().map(p -> String.valueOf(p.get("text"))).toList()); }

    /** 회의실 정의가 등록되기 전이라 조회 결과의 children 자리를 직접 읽는다 */
    private List<Map<String, Object>> parts(AiSubject who, Map<String, Object> run) {
        return runs.children((AiSubject.Admin) who, jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE RUN_NO=?", Long.class, run.get("runNo")));
    }

    @Test
    @DisplayName("#15 회의실: 볼 수 없는 부분은 모델을 부르지 않고 까닭만 자식 행에 '권한 없음'. 총괄이 지어낸 숫자는 자식에서도 보고서에서도 통과하지 못하고, 모으지 못해도 부분별 답이 나온다")
    void meetingPermission() {
        AiSubject md = login(3);
        assertThat(engine.store().permitted((AiSubject.Admin) md, "SYS_BATCH:READ")).isFalse();
        model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan(DAILY, SALES, PRICE));
        reads(SALES, "주문은 777건입니다.");
        readsPrice();
        int before = model.requests().size();
        Map<String, Object> r = meetAfterBlank(md, "key-mt-2", 60, () -> false);
        assertThat(r).containsEntry("status", "PARTIALLY_SUCCEEDED");
        assertThat(r.get("missingParts").toString()).contains("매일 검증 해설 (권한 없음)");
        assertThat(r.get("answer").toString()).doesNotContain("777").doesNotContain("검증 정리").contains(COLLECTED);
        assertThat(texts(md, r)).contains(HUMAN);
        assertThat(model.requests().stream().skip(before).filter(q -> q.agent().equals(MEETING))).as("한 부분만 남으면 고를 차례가 없어 모델을 부르지 않는다").hasSize(1);
        // 까닭은 자식 행에: 성공도 실패한 실행도 아니고, 시작 일시와 질문과 모델 호출이 없다 (AI-226 B)
        assertThat(children()).isEqualTo("1:" + DAILY + ":FAILED:NOT_PERMITTED 2:" + SALES + ":PARTIALLY_SUCCEEDED 3:" + PRICE + ":SUCCEEDED");   // 매출은 조회가 거절됨: 조회하지 못한 것으로 적힌다 (HX-9)
        assertThat(count("SYS_AI_RUN r WHERE FAILURE_REASON_CD = 'NOT_PERMITTED' AND STARTED_AT IS NULL AND ENDED_AT = ACCEPTED_AT AND QUESTION_ENC IS NULL AND NOT EXISTS (SELECT 1 FROM SYS_AI_MODEL_CALL m WHERE m.AI_RUN_ID = r.AI_RUN_ID)")).isEqualTo(1);
        assertThat(parts(md, r)).filteredOn(p -> p.get("agentCd").equals(DAILY)).singleElement().satisfies(p -> assertThat(p).containsEntry("status", "NOT_PERMITTED"));
        assertThat(model.requests().stream().skip(before).map(com.shop.ai.model.AiModelClient.Request::agent)).doesNotContain(DAILY);
    }

    @Test
    @DisplayName("#15 회의실: 한 부분이 시간을 넘겨도 남은 부분으로 보고하고 '시간 초과'를 밝힌다. 나누기 답을 읽을 수 없으면 실패, 고른 것이 없으면 안내만, 취소하면 자식도 끝난다")
    void meetingBroken() {
        CountDownLatch go = new CountDownLatch(1);
        latches.add(go);
        model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan(SALES, DAILY));
        model.then(SALES, q -> { go.await(); return null; });
        reads(DAILY, "검증 정리");
        Map<String, Object> r = meetAfterBlank("key-mt-3", 4);
        assertThat(r).containsEntry("status", "PARTIALLY_SUCCEEDED").containsEntry("missingParts", List.of("매출 분석 (시간 초과)"));
        assertThat(children()).isEqualTo("1:" + SALES + ":FAILED:TIMEOUT 2:" + DAILY + ":SUCCEEDED");
        assertThat(((Map<?, ?>) r.get("answer")).get("text").toString()).contains(engine.definitions().get(DAILY).name() + COLLECTED, "확인하지 못한 부분: 매출 분석 (시간 초과). 문제가 없다는 뜻이 아닙니다.");
        assertThat(parts(root, r).getLast().get("text").toString()).contains("배치 실행 이력").doesNotContain("검증 정리");
        assertThat(parts(root, r).getFirst()).containsEntry("status", "FAILED").containsEntry("failure", "시간 안에 답을 만들지 못했습니다. 다시 질문해 주세요.").containsEntry("text", null);

        model.clear();
        model.thenText(OPS, said("빈 실행")).thenText(MEETING, "회의를 시작하겠습니다");
        assertThat(((Map<?, ?>) meetAfterBlank("key-mt-4", 60).get("failure")).get("code")).isEqualTo("BAD_REPLY");
        model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan("HR"));
        assertThat(((Map<?, ?>) meetAfterBlank("key-mt-5", 60).get("answer")).get("text").toString()).contains("어느 부분을 볼지");

        java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean();
        model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan(SALES, DAILY));
        for (String a : List.of(SALES, DAILY)) model.then(a, q -> { cancel.set(true); return new com.shop.ai.model.AiModelClient.Reply(said("늦음"), List.of(), com.shop.ai.model.AiModelClient.Stop.END, FakeAiModelClient.USAGE, "f", "f"); });
        int before = model.requests().size();
        assertThat(meetAfterBlank(root, "key-mt-6", 60, cancel::get)).containsEntry("status", "CANCELED").doesNotContainKey("answer");
        assertThat(model.requests().stream().skip(before).filter(q -> q.agent().equals(MEETING))).as("취소 뒤에는 모으지 않는다").hasSize(1);
    }

    @Test
    @DisplayName("#15 회의실: 결과를 낸 부분이 하나도 없으면 일부 성공이 아니라 실패다. 모두 볼 수 없음, 볼 수 없음 + 실패, 도구 없이 답만 함. 자료 없이 답한 부분은 보고에 넣지 않고 밝힌다. 0건은 결과다")
    void meetingWithoutResult(@Autowired com.shop.system.service.SystemDailyCheckService checks) {
        AiSubject md = login(3);
        model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan(DAILY));
        Map<String, Object> r = meetAfterBlank(md, "key-mn-1", 60, () -> false);
        assertThat(r).containsEntry("status", "FAILED").doesNotContainKey("answer");
        assertThat(((Map<?, ?>) r.get("failure")).get("code")).isEqualTo("INTERNAL");
        assertThat(children()).isEqualTo("1:" + DAILY + ":FAILED:NOT_PERMITTED");
        assertThat(parts(md, r)).singleElement().satisfies(p -> assertThat(p).containsEntry("status", "NOT_PERMITTED").containsEntry("elapsedMs", null));

        // 사용 중인 설정이 없는 도우미. 최고 관리자가 보아도 그때의 까닭이 나오고, 매일 검증은 이 행을 잘못으로 보지 않는다
        jdbc.update("UPDATE SYS_AI_AGENT_VERSION SET AGENT_VERSION_STATUS_CD = 'REGISTERED', USE_STARTED_AT = NULL, USE_STARTED_BY_ADMIN_USER_ID = NULL WHERE AI_AGENT_CD = ? AND AGENT_VERSION_STATUS_CD = 'IN_USE'", DAILY);
        try {
            model.clear();
            model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan(DAILY));
            r = meetAfterBlank(root, "key-mn-0", 60, () -> false);
            assertThat(children()).isEqualTo("1:" + DAILY + ":FAILED:NOT_PERMITTED 1:" + DAILY + ":FAILED:NOT_AVAILABLE");
            assertThat(parts(root, r)).singleElement().satisfies(p -> assertThat(p).containsEntry("status", "NOT_AVAILABLE"));
            assertThat(checks.count("AI_VERSION_NOT_STARTED")).as("꺼진 도우미: 권한이 없어 빠진 행도, 쓸 수 없어 빠진 행도 잘못이 아니다").isZero();
        } finally {
            as(root, () -> { versions.start(1, "127.0.0.1", jdbc.queryForObject("SELECT MAX(AI_AGENT_VERSION_ID) FROM SYS_AI_AGENT_VERSION WHERE AI_AGENT_CD = ?", Long.class, DAILY), engine.definitions()); return null; });
        }

        model.clear();
        model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan(DAILY, SALES)).then(SALES, q -> new com.shop.ai.model.AiModelClient.Reply("{\"te", List.of(), com.shop.ai.model.AiModelClient.Stop.LENGTH, FakeAiModelClient.USAGE, "f", "f"));
        r = meetAfterBlank(md, "key-mn-2", 60, () -> false);
        assertThat(r).containsEntry("status", "FAILED").doesNotContainKey("answer");
        assertThat(((Map<?, ?>) r.get("failure")).get("code")).isEqualTo("ANSWER_CUT");

        model.clear();
        model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan(SALES, PRICE)).thenText(SALES, said("좋습니다.")).thenText(PRICE, "{\"picks\":[{\"item\":\"HUMAN_DECIDES\",\"styleNo\":null,\"ref\":null}]}");
        r = meetAfterBlank(root, "key-mn-3", 60, () -> false);
        assertThat(((Map<?, ?>) r.get("failure")).get("code")).as("답했지만 읽은 자료가 없다").isEqualTo("BAD_REPLY");

        model.clear();
        model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan(SALES, PRICE)).thenText(SALES, said("근거 없는 말"));
        readsPrice();
        r = meetAfterBlank(root, "key-mn-4", 60, () -> false);
        assertThat(r).containsEntry("status", "PARTIALLY_SUCCEEDED").containsEntry("missingParts", List.of("매출 분석 (조회한 자료 없음)"));
        assertThat(r.get("answer").toString()).doesNotContain("근거 없는 말");
        assertThat(count("SYS_AI_RUN WHERE AI_RUN_STATUS_CD='FAILED' AND ANSWER_ENC IS NOT NULL")).isZero();
    }

    @Test
    @DisplayName("#15 회의실: 한 에이전트의 답만 길이에 걸려 끊기면 그 부분은 '확인하지 못한 부분'으로 밝히고 나머지는 그대로 답한다")
    void meetingOneCut() {
        model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan(SALES, DAILY)).then(SALES, q -> new com.shop.ai.model.AiModelClient.Reply("{\"te", List.of(), com.shop.ai.model.AiModelClient.Stop.LENGTH, FakeAiModelClient.USAGE, "f", "f"));
        reads(DAILY, "검증 정리");
        Map<String, Object> r = meetAfterBlank("key-mt-cut", 60);
        assertThat(r).containsEntry("status", "PARTIALLY_SUCCEEDED");
        assertThat(children()).isEqualTo("1:" + SALES + ":FAILED:ANSWER_CUT 2:" + DAILY + ":SUCCEEDED");
        assertThat(((Map<?, ?>) r.get("answer")).get("text").toString()).contains("확인하지 못한 부분: 매출 분석 (", "문제가 없다는 뜻이 아닙니다.");
    }

    @Test
    @DisplayName("관리자글-1 A 숨긴 도우미는 목록에 없고 1:1로 부를 수 없다. 회의실은 그 도우미를 그대로 부른다")
    void hiddenChats() {
        model.thenText(OPS, said("모델이 쓴 글"));
        String before = ran(root, OPS, "key-hidden-0", "오늘 급한 일은?").get("runNo").toString();
        assertThat(runs.get(root, before).get("answer")).as("숨기기 전에는 열림").isNotNull();
        Object was = org.springframework.test.util.ReflectionTestUtils.getField(runs, "props");
        AiProperties p = (AiProperties) was;
        org.springframework.test.util.ReflectionTestUtils.setField(runs, "props", new AiProperties(p.model(), p.applicationVersion(), p.environmentNm(), p.testRecordsDir(), p.spendLimitClearedAt(), p.customerOpen(), p.photoExternalEnabled(), true, List.of(OPS, SALES, DAILY, "BUSINESS_SIMULATOR", "PRODUCT_DRAFT"), null));
        try {
            assertThat(runs.agents(root)).extracting(AiRunService.Agent::agentCd).containsExactly(PRICE, "AD_LABEL_REVIEW", MEETING);
            assertThat(catchThrowableOfType(BusinessException.class, () -> ask(root, "key-hidden-1", "오늘 급한 일은?")).code()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
            assertThat(runs.get(root, before)).as("숨기기 전에 받은 답 (HX-45)").doesNotContainKey("answer").containsEntry("failure", Map.of("code", "CHAT_CLOSED", "message", "지금은 이 도우미의 답을 열지 않습니다."));
            model.thenText(MEETING, plan(DAILY));
            reads(DAILY, "검증 정리");
            assertThat(ran(root, MEETING, "key-hidden-2", "밤사이 검증을 정리해 주세요.")).containsEntry("status", "SUCCEEDED");
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(runs, "props", was);
        }
    }

    @Test
    @DisplayName("#15 회의실: 총괄이 글을 쓰거나 답하지 못해도 부분별 답은 정해 둔 차례로 모두 나오고, 총괄이 쓴 말은 어디에도 나오지 않는다 (AI-142 B)")
    void meetingChiefFails() {
        for (String bad : List.of(said("그 요청은 그대로 진행하셔도 됩니다."), "{\"order\":[\"" + DAILY + "\"],\"conflicts\":[],\"advice\":\"승인하세요\"}", "승인하세요")) {
            model.clear();
            model.thenText(OPS, said("빈 실행")).thenText(MEETING, plan(SALES, DAILY)).thenText(MEETING, bad);
            reads(SALES, "매출 정리");
            reads(DAILY, "검증 정리");
            Map<String, Object> r = meetAfterBlank(root, "key-mc-" + bad.length(), 60, () -> false);
            assertThat(r).as(bad).containsEntry("status", "PARTIALLY_SUCCEEDED").containsEntry("missingParts", List.of(AiMeeting.NOT_ORDERED));
            assertThat(texts(root, r)).contains("매출", "배치 실행 이력").doesNotContain("정리");
            assertThat(((Map<?, ?>) r.get("answer")).get("text").toString()).as("가격 결재가 없는 회의에도").endsWith(HUMAN);
            assertThat(r.get("answer").toString()).contains(COLLECTED).doesNotContain("진행하셔도").doesNotContain("승인하세요");
        }
    }

    private Map<String, Object> meetAfterBlank(String key, int seconds) { return meetAfterBlank(root, key, seconds, () -> false); }

    private void withClaims(Runnable test) {
        String at = " WHERE STYLE_ID = (SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_NO = '" + COAT + "')";
        String before = jdbc.queryForObject("SELECT DESIGNER_NOTE_CN FROM PRD_STYLE_CONTENT" + at, String.class);
        try {
            jdbc.update("UPDATE PRD_STYLE_CONTENT SET DESIGNER_NOTE_CN = ?" + at, "Guaranteed. ".repeat(25));
            test.run();
        } finally {
            jdbc.update("UPDATE PRD_STYLE_CONTENT SET DESIGNER_NOTE_CN = ?" + at, before);
        }
    }

    @SuppressWarnings("unchecked")
    private static int rowsOf(Map<String, Object> run, String titleStart) {
        List<Map<String, Object>> tables = (List<Map<String, Object>>) ((Map<String, Object>) run.get("answer")).get("tables");
        return tables.stream().filter(t -> ((String) t.get("title")).startsWith(titleStart)).mapToInt(t -> ((List<?>) t.get("rows")).size()).sum();
    }

    @Test
    @DisplayName("#16: 찾은 25건이 모두 표에 있고 설명은 앞의 것만. 자식 3개, 비용은 부모 한 곳에만 잡힌다. 설명이 모두 끊겨도 목록은 줄지 않는다")
    void reviewKeepsEveryFinding() {
        withClaims(() -> {
            for (int i = 0; i < 3; i++) model.thenText(REVIEW, ONE_POINT);
            Map<String, Object> r = done(root, no(review(root, "key-rv-1", COAT)));
            assertThat(r).containsEntry("status", "SUCCEEDED").containsEntry("missingParts", List.of());
            assertThat(rowsOf(r, "문구 (전체 ")).isGreaterThanOrEqualTo(25);
            assertThat(((Map<?, ?>) r.get("answer")).get("text").toString()).startsWith("문구: ");
            assertThat(model.requests().getLast().tools()).as("설명하는 모델에는 도구가 없다").isEmpty();
            assertThat(count("SYS_AI_RUN WHERE PARENT_AI_RUN_ID IS NOT NULL AND AI_RUN_STATUS_CD='SUCCEEDED' AND ACTUAL_COST_AMT=0")).isEqualTo(3);
            BigDecimal spent = money("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL");
            assertThat(spent).isPositive().isEqualByComparingTo(money("SELECT ACTUAL_COST_AMT FROM SYS_AI_RUN WHERE CHILD_SN=0")).isEqualByComparingTo(mapper.sumSpentSince(NOW.toLocalDate().atStartOfDay()).getFirst().amount);

            model.clear();
            for (int i = 0; i < 3; i++) model.then(REVIEW, q -> new com.shop.ai.model.AiModelClient.Reply("{\"te", List.of(), com.shop.ai.model.AiModelClient.Stop.LENGTH, FakeAiModelClient.USAGE, "f", "f"));
            Map<String, Object> cut = done(root, no(review(root, "key-rv-2", COAT)));
            assertThat(cut).containsEntry("status", "PARTIALLY_SUCCEEDED");
            assertThat(cut.get("missingParts").toString()).contains("문구 설명");
            assertThat(rowsOf(cut, "문구")).isEqualTo(rowsOf(r, "문구"));
        });
    }

    @Test
    @DisplayName("D21: 점검에서 예상 밖 오류가 나도 부모를 바로 닫는다. D16: 닫힌 실행은 도는 것으로 보지 않는다. D23: 늦게 온 비용은 로그에 남는다")
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void reviewBroken(org.springframework.boot.test.system.CapturedOutput out) throws Exception {
        CountDownLatch go = blockModel(1, "{\"text\":\"답\"}");
        AiRunService.Accepted a = ask(root, "key-d21-1", "질문");
        waitUntil(() -> count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='REQUESTED'") == 1);
        long id = jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE RUN_NO=?", Long.class, no(a));
        assertThat(mapper.countRunning(id)).isEqualTo(1);
        var checks = org.mockito.Mockito.mock(com.shop.ai.agent.AdReviewChecks.class);
        org.mockito.Mockito.when(checks.run(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString())).thenThrow(new IllegalStateException("비밀 상품"));
        as(root, () -> { new AiReview(engine.store(), engine.loop(), engine.executor(), checks).run(id, engine.definitions().get(REVIEW), (AiSubject.Admin) root, COAT, () -> false); return null; });
        assertThat(jdbc.queryForMap("SELECT AI_RUN_STATUS_CD, FAILURE_REASON_CD FROM SYS_AI_RUN WHERE AI_RUN_ID=?", id).values()).containsExactly("FAILED", "INTERNAL");
        assertThat(mapper.countRunning(id)).isZero();
        go.countDown();
        waitUntil(() -> out.getAll().contains("닫힌 AI 호출에 늦게 온 결과: 실행 " + id));
        assertThat(out.getAll()).doesNotContain("비밀 상품");
        assertThat(jdbc.queryForObject("SELECT USAGE_VERIFIED_YN FROM SYS_AI_MODEL_CALL WHERE AI_RUN_ID=?", String.class, id)).isEqualTo("N");
    }

    @Test
    @DisplayName("#16: 도는 중에 서버가 멈춘 것으로 닫혀도 찾은 목록은 보인다. 취소하면 자식도 함께 끝난다")
    void reviewStopped() {
        withClaims(() -> {
            model.clear();
            CountDownLatch go = new CountDownLatch(1);
            latches.add(go);
            for (int i = 0; i < 6; i++) model.then(REVIEW, q -> { go.await(); return new com.shop.ai.model.AiModelClient.Reply(ONE_POINT, List.of(), com.shop.ai.model.AiModelClient.Stop.END, FakeAiModelClient.USAGE, "f", "f"); });
            AiRunService.Accepted a = review(root, "key-rv-3", COAT);
            waitUntil(() -> count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='REQUESTED'") >= 1);
            jdbc.update("UPDATE SYS_AI_RUN SET EXPIRES_AT = ?", NOW.minusMinutes(1));
            try { engine.closeExpired(); } catch (Exception e) { throw new IllegalStateException(e); }
            Map<String, Object> r = runs.get(root, no(a));
            assertThat(r).containsEntry("status", "FAILED");
            assertThat(rowsOf(r, "문구")).isGreaterThanOrEqualTo(25);
            assertThat(count("SYS_AI_RUN WHERE AI_RUN_STATUS_CD='RUNNING'")).isZero();
            assertThat(money("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL")).isEqualByComparingTo(money("SELECT SUM(ACTUAL_COST_AMT) FROM SYS_AI_RUN"));

            AiRunService.Accepted b = review(root, "key-rv-4", COAT);
            waitUntil(() -> count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='REQUESTED'") >= 1);
            long child = jdbc.queryForObject("SELECT MIN(c.AI_RUN_ID) FROM SYS_AI_RUN c JOIN SYS_AI_RUN p ON p.AI_RUN_ID=c.PARENT_AI_RUN_ID WHERE p.RUN_NO=?", Long.class, no(b));
            assertThat(mapper.countRunning(child)).isEqualTo(1);
            jdbc.update("UPDATE SYS_AI_RUN SET CANCEL_REQUESTED_AT=? WHERE RUN_NO=?", NOW, no(b));
            assertThat(mapper.countRunning(child)).as("부모만 취소되어도 자식은 모델을 부르지 않는다 (D16)").isZero();
            jdbc.update("UPDATE SYS_AI_RUN SET CANCEL_REQUESTED_AT=NULL WHERE RUN_NO=?", no(b));
            as(root, () -> { runs.cancel(root, no(b)); return null; });
            go.countDown();
            assertThat(done(root, no(b))).containsEntry("status", "CANCELED").doesNotContainKey("answer");
            assertThat(count("SYS_AI_RUN WHERE AI_RUN_STATUS_CD='RUNNING'")).isZero();
        });
    }

    @Test
    @DisplayName("사용량: 실제·추정·예약의 합 = 접수가 보는 하루 사용액, 남은 예산 = 한도 - 합. 자식의 호출은 부모 실행 하나로 센다. 질문과 이용자는 나오지 않는다")
    @SuppressWarnings("unchecked")
    void usageScreen(@Autowired AiUsageService usage) {
        withClaims(() -> {
            model.thenText(OPS, "{\"text\":\"답\"}");
            done(root, no(ask(root, "key-us-1", "비밀 질문")));
            model.thenError(OPS, com.shop.ai.model.AiModelException.Kind.SERVER_ERROR);
            done(root, no(ask(root, "key-us-2", "비밀 질문")));
            for (int i = 0; i < 3; i++) model.thenText(REVIEW, ONE_POINT);
            done(root, no(review(root, "key-us-3", COAT)));
            CountDownLatch go = blockModel(1, "{\"text\":\"답\"}");
            AiRunService.Accepted running = ask(root, "key-us-4", "비밀 질문");
            waitUntil(() -> count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='REQUESTED'") == 1);

            Map<String, Object> u = usage.usage(null, null);
            for (Map<String, Object> b : (List<Map<String, Object>>) u.get("budgets")) {
                BigDecimal sum = ((BigDecimal) b.get("actualUsd")).add((BigDecimal) b.get("estimatedUsd")).add((BigDecimal) b.get("reservedUsd"));
                BigDecimal seen = List.of("TOTAL", "ADMIN").contains(b.get("code")) ? mapper.sumSpentSince(NOW.toLocalDate().atStartOfDay()).getFirst().amount : BigDecimal.ZERO;
                assertThat(sum).as(b.toString()).isEqualByComparingTo(seen);
                assertThat((BigDecimal) b.get("remainingUsd")).isEqualByComparingTo(((BigDecimal) b.get("limitUsd")).subtract(sum));
            }
            assertThat((Map<String, Object>) u.get("cost")).allSatisfy((k, v) -> assertThat((BigDecimal) v).as(k).isPositive());
            assertThat((Map<String, Object>) u.get("runs")).containsEntry("totalCnt", 4L).containsEntry("activeCnt", 1L).containsEntry("failedCnt", 1L);
            assertThat((List<Map<String, Object>>) u.get("agents")).extracting(a -> a.get("agentCd") + "/" + a.get("runCnt")).containsExactly(OPS + "/3", REVIEW + "/1");
            assertThat((List<Map<String, Object>>) u.get("failures")).containsExactly(Map.of("code", "MODEL_ERROR", "cnt", 1L));

            Map<String, Object> page = usage.runs(null, null, null, null, 1, 2);
            assertThat(page).containsEntry("totalCnt", 4L);
            List<Map<String, Object>> all = (List<Map<String, Object>>) usage.runs(null, null, null, null, 1, 50).get("items");
            assertThat((List<?>) page.get("items")).hasSize(2);
            assertThat(all).hasSize(4).allSatisfy(r -> assertThat(r.toString()).doesNotContain("비밀"));
            Map<String, Object> rv = all.stream().filter(r -> r.get("agentCd").equals(REVIEW)).findFirst().orElseThrow();
            assertThat(((Number) rv.get("modelCallCnt")).intValue()).isEqualTo(count("SYS_AI_MODEL_CALL m JOIN SYS_AI_RUN r USING (AI_RUN_ID) WHERE r.CHILD_SN > 0"));
            assertThat((List<?>) usage.runs(null, null, OPS, "FAILED", 1, 50).get("items")).hasSize(1);
            assertThat((List<?>) usage.runs(NOW.toLocalDate().minusDays(9), NOW.toLocalDate().minusDays(1), null, null, 1, 50).get("items")).isEmpty();
            assertThat(catchThrowableOfType(BusinessException.class, () -> usage.usage(NOW.toLocalDate().minusDays(92), NOW.toLocalDate())).code()).isEqualTo(ErrorCode.AI_INPUT_INVALID);
            go.countDown();
            done(root, no(running));
        });
    }

    @Test
    @DisplayName("#16: 품번 없이는 시작하지 않는다. 없는 상품은 볼 수 없다고만 답하고 모델을 부르지 않는다. 가격 권한이 없으면 그 점검만 빠진다")
    void reviewLimits() {
        assertThat(catchThrowableOfType(BusinessException.class, () -> as(root, () -> runs.accept(root, null, "key-rv-5", new AiRunService.Start(REVIEW, null, "점검", null)))).code()).isEqualTo(ErrorCode.AI_INPUT_INVALID);
        int before = model.requests().size();
        Map<String, Object> none = done(root, no(review(root, "key-rv-6", "MW26FWZZ999")));
        assertThat(none).containsEntry("status", "SUCCEEDED");
        assertThat(((Map<?, ?>) none.get("answer")).get("text").toString()).contains("볼 수 없습니다");
        assertThat(model.requests()).hasSize(before);
        List<Map<String, Object>> price = jdbc.queryForList("SELECT rp.* FROM SYS_ADMIN_ROLE_PERMISSION rp JOIN SYS_ADMIN_PERMISSION p USING (ADMIN_PERMISSION_ID) WHERE p.MENU_CD='PRD_PRICE_CHANGE' AND p.PERMISSION_ACTION_CD='READ'");
        jdbc.update("DELETE rp FROM SYS_ADMIN_ROLE_PERMISSION rp JOIN SYS_ADMIN_PERMISSION p USING (ADMIN_PERMISSION_ID) WHERE p.MENU_CD='PRD_PRICE_CHANGE' AND p.PERMISSION_ACTION_CD='READ'");
        try {
            for (int i = 0; i < 2; i++) model.thenText(REVIEW, ONE_POINT);
            Map<String, Object> r = done(root, no(review(root, "key-rv-7", COAT)));
            assertThat(r).containsEntry("status", "PARTIALLY_SUCCEEDED").containsEntry("missingParts", List.of("할인 표시 점검 (권한 없음)"));
            assertThat(r.get("answer").toString()).doesNotContain("할인 표시: ");
        } finally {
            for (Map<String, Object> p : price) jdbc.update("INSERT INTO SYS_ADMIN_ROLE_PERMISSION (" + String.join(",", p.keySet()) + ") VALUES (" + String.join(",", java.util.Collections.nCopies(p.size(), "?")) + ")", p.values().toArray());
        }
    }

    /** 도는 부모(모델 앞에서 멈춤)와 자식 둘. 반환은 부모, 자식 1, 자식 2 */
    private long[] family(String key) throws Exception {
        blockModel(1, "{\"text\":\"답\"}");
        AiRunService.Accepted a = ask(root, key, "질문");
        waitUntil(() -> count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='REQUESTED'") == 1);
        long parent = jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE RUN_NO=?", Long.class, no(a));
        return as(root, () -> engine.store().openChildren(() -> new long[]{parent, engine.store().insertChild(parent, 1, null), engine.store().insertChild(parent, 2, null)}));
    }

    @Test
    @DisplayName("동시성: 1분마다의 만료 연장이 부모의 끝맺음과 겹쳐도 교착이 나지 않는다 (둘 다 자식 → 부모 순)")
    void extendMeetsFinish() throws Exception {
        long[] f = family("key-extend");
        var txt = new org.springframework.transaction.support.TransactionTemplate(tm);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<?>[] extending = {null};
            as(root, () -> {
                txt.executeWithoutResult(s -> {
                    mapper.endChild(ended(f[2]));   // 끝맺음이 자식을 먼저 닫고
                    extending[0] = pool.submit(() -> txt.executeWithoutResult(x -> mapper.extend(List.of(f[0]), NOW.plusMinutes(9))));
                    try { Thread.sleep(400); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                    assertThat(extending[0].isDone()).as("연장은 자식 행을 기다리는 중").isFalse();
                    assertThat(mapper.endRun(ended(f[0]))).isEqualTo(1);   // 그다음 부모
                });
                return null;
            });
            extending[0].get(5, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT AI_RUN_STATUS_CD FROM SYS_AI_RUN WHERE AI_RUN_ID=?", String.class, f[0])).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT EXPIRES_AT FROM SYS_AI_RUN WHERE AI_RUN_ID=?", LocalDateTime.class, f[1])).as("열린 자식은 늘어남").isEqualTo(NOW.plusMinutes(9));
        as(root, () -> mapper.endChild(ended(f[1])));
    }

    @Test
    @DisplayName("서버 중단: 부모와 남은 자식을 한 번에 닫고, 그 뒤 자식에 늦게 온 답은 비용을 바꾸지 못한다. 자식이 끝맺는 중이면 기다렸다 닫는다")
    void stoppedFamily() throws Exception {
        long[] f = family("key-family");
        AiRunLoop.Recorder rec = as(root, () -> {
            AiRunLoop.Recorder r = engine.store().recorder(f[1], engine.definitions().get(OPS));
            r.modelStarted(new AiRunLoop.ModelStart(1, 1, 1, null, new com.shop.ai.engine.AiRunAllowance.Charge(FakeAiModelClient.USAGE, new BigDecimal("0.002"), false)));
            return r;
        });
        jdbc.update("UPDATE SYS_AI_RUN SET EXPIRES_AT=? WHERE AI_RUN_ID=?", NOW.minusSeconds(1), f[0]);   // 자식의 만료는 아직 남았다
        var txt = new org.springframework.transaction.support.TransactionTemplate(tm);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<?>[] closing = {null};
            as(root, () -> {
                txt.executeWithoutResult(s -> {
                    mapper.endChild(ended(f[2]));
                    closing[0] = pool.submit(() -> engine.closeExpired());
                    try { Thread.sleep(400); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                    assertThat(closing[0].isDone()).isFalse();
                    assertThat(jdbc.queryForObject("SELECT AI_RUN_STATUS_CD FROM SYS_AI_RUN WHERE AI_RUN_ID=?", String.class, f[0])).as("자식보다 부모를 먼저 닫지 않는다").isEqualTo("RUNNING");
                });
                return null;
            });
            assertThat(closing[0].get(5, TimeUnit.SECONDS)).as("부모와 자식 1").isEqualTo(2);
        }
        as(root, () -> { rec.modelEnded(new AiRunLoop.ModelEnd(1, new com.shop.ai.engine.AiRunAllowance.Charge(FakeAiModelClient.USAGE, new BigDecimal("0.0001"), true), com.shop.ai.model.AiModelClient.Stop.END, null, null, "f", "f", java.time.Duration.ZERO)); return null; });
        assertThat(count("SYS_AI_RUN WHERE ENDED_AT IS NULL")).isZero();
        assertThat(jdbc.queryForObject("SELECT FAILURE_REASON_CD FROM SYS_AI_RUN WHERE AI_RUN_ID=?", String.class, f[1])).isEqualTo("SERVER_STOPPED");
        assertThat(money("SELECT ACTUAL_COST_AMT FROM SYS_AI_RUN WHERE AI_RUN_ID=" + f[0])).isEqualByComparingTo(money("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL")).isGreaterThan(new BigDecimal("0.002"));
    }

    @Test
    @DisplayName("매일 검증: 실제로 돈 기록(성공, 취소, 서버 중단된 점검)에서는 위반이 없고, 규칙마다 어긋난 행을 만들면 찾는다")
    void dailyChecks(@Autowired com.shop.system.service.SystemDailyCheckService checks) throws Exception {
        long[] f = family("key-dc-0");
        engine.store().finishParent(f[0], List.of(f[1], f[2]), root, AiRunLoop.End.CANCELED, null, null);
        latches.forEach(CountDownLatch::countDown);
        waitUntil(() -> engine.load().runs() == 0);
        model.clear();
        model.thenTools(OPS, new ToolCall("c1", "shipment_stalls", Map.of())).thenText(OPS, STALLS);
        done(root, no(ask(root, "key-dc-1", "출고가 밀렸나요?")));
        CountDownLatch go = new CountDownLatch(1);
        latches.add(go);
        withClaims(() -> {
            for (int i = 0; i < 3; i++) model.then(REVIEW, q -> { go.await(); return null; });
            review(root, "key-dc-2", COAT);
            waitUntil(() -> count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='REQUESTED'") >= 1);
            jdbc.update("UPDATE SYS_AI_RUN SET EXPIRES_AT = ? WHERE ENDED_AT IS NULL", NOW.minusMinutes(1));
            try { engine.closeExpired(); } catch (Exception e) { throw new IllegalStateException(e); }
            go.countDown();
        });
        waitUntil(() -> engine.load().runs() == 0);
        assertThat(count("SYS_AI_RUN WHERE AI_RUN_STATUS_CD='FAILED' AND ANSWER_ENC IS NOT NULL")).as("서버가 멈춘 점검의 자식에 남은 목록").isPositive();
        // f는 자식이 없는 도우미에 억지로 자식을 붙인 준비라 그 버전의 상한만 맞춰 준다. 끝에서 되돌린다
        jdbc.update("UPDATE SYS_AI_AGENT_VERSION SET CHILD_RUN_LIMIT_CNT=2 WHERE AI_AGENT_VERSION_ID=(SELECT AI_AGENT_VERSION_ID FROM SYS_AI_RUN WHERE AI_RUN_ID=?)", f[0]);
        for (String r : AiDailyChecks.RULES) assertThat(checks.sample(r, 20)).as(r).isEmpty();

        long run = jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE REQUEST_KEY_VAL='key-dc-1'", Long.class);
        String of = " WHERE AI_RUN_ID=" + run, tool = " WHERE AI_RUN_ID=" + run + " AND TOOL_CALL_STATUS_CD='SUCCEEDED'";
        String member = "UPDATE SYS_AI_RUN SET AI_USER_TYPE_CD='MEMBER', AI_BUDGET_TYPE_CD='CUSTOMER', ADMIN_USER_ID=NULL, MEMBER_ID=(SELECT MIN(MEMBER_ID) FROM MBR_MEMBER WHERE MEMBER_STATUS_CD='WITHDRAWN')" + of;
        Map<String, String> broken = new java.util.LinkedHashMap<>();
        broken.put("AI_CONTENT_OVERDUE", "UPDATE SYS_AI_RUN SET PII_RETENTION_BASE_DT='2026-11-01', PII_RETENTION_END_DT='2026-12-04'" + of);
        broken.put("AI_CONTENT_RETENTION", "UPDATE SYS_AI_RUN SET PII_RETENTION_END_DT=PII_RETENTION_END_DT + INTERVAL 1 DAY" + of);
        broken.put("AI_WITHDRAWN_MEMBER", member);
        broken.put("AI_CONVERSATION_OWNER", "UPDATE SYS_AI_RUN SET ADMIN_USER_ID=7" + of);
        broken.put("AI_CONVERSATION_AGENT", "UPDATE SYS_AI_CONVERSATION SET AI_AGENT_CD='SALES_ANALYST' WHERE AI_CONVERSATION_ID=(SELECT AI_CONVERSATION_ID FROM SYS_AI_RUN" + of + ")");
        broken.put("AI_CHILD_OWNER", "UPDATE SYS_AI_RUN SET ADMIN_USER_ID=7 WHERE AI_RUN_ID=" + f[1]);
        broken.put("AI_MEMBER_AGENT", member);
        broken.put("AI_MEMBER_TOOL", member);
        broken.put("AI_TOOL_LEVEL", "UPDATE SYS_AI_TOOL_CALL SET AI_EXECUTION_LEVEL_CD='APPROVED_EXECUTION'" + tool);
        broken.put("AI_CALL_AFTER_END", "UPDATE SYS_AI_MODEL_CALL SET REQUESTED_AT=REQUESTED_AT + INTERVAL 1 DAY" + of);
        broken.put("AI_CALL_LEFT_OPEN", "UPDATE SYS_AI_TOOL_CALL SET TOOL_CALL_STATUS_CD='RUNNING', ENDED_AT=NULL" + tool);
        broken.put("AI_COST_SUM", "UPDATE SYS_AI_RUN SET ACTUAL_COST_AMT=0.5" + of);
        broken.put("AI_DAILY_COST", "UPDATE SYS_AI_RUN SET ACTUAL_COST_AMT=11" + of);
        broken.put("AI_ACTIVE_TWICE", "UPDATE SYS_AI_RUN SET AI_RUN_STATUS_CD='ACCEPTED', ENDED_AT=NULL, ANSWER_ENC=NULL, FAILURE_REASON_CD=NULL WHERE CHILD_SN=0");
        broken.put("AI_TOOL_CONTACT", "UPDATE SYS_AI_TOOL_CALL SET PARAMETER_JSON=JSON_OBJECT('q','010-1234-5678')" + tool);
        broken.put("AI_VERSION_NOT_STARTED", "UPDATE SYS_AI_AGENT_VERSION SET USE_STARTED_AT='2026-12-07' WHERE AI_AGENT_VERSION_ID=(SELECT AI_AGENT_VERSION_ID FROM SYS_AI_RUN" + of + ")");
        broken.put("AI_RUN_OVERDUE", "UPDATE SYS_AI_RUN SET ACCEPTED_AT='2025-10-01'" + of);
        broken.put("AI_ANSWER_ON_FAILURE", "UPDATE SYS_AI_RUN SET AI_RUN_STATUS_CD='FAILED', FAILURE_REASON_CD='TIMEOUT'" + of);
        broken.put("AI_CHILD_OVER_LIMIT", "UPDATE SYS_AI_AGENT_VERSION SET CHILD_RUN_LIMIT_CNT=0 WHERE AI_AGENT_VERSION_ID=(SELECT AI_AGENT_VERSION_ID FROM SYS_AI_RUN WHERE AI_RUN_ID=" + f[0] + ")");
        broken.put("AI_CHILD_BUDGET", "UPDATE SYS_AI_RUN SET AI_BUDGET_TYPE_CD='TEST' WHERE AI_RUN_ID=" + f[1]);
        broken.put("AI_CHILD_LEFT_OPEN", "UPDATE SYS_AI_RUN SET AI_RUN_STATUS_CD='RUNNING', ENDED_AT=NULL, FAILURE_REASON_CD=NULL WHERE AI_RUN_ID=" + f[1]);
        broken.put("AI_CALL_SN_TWICE", "UPDATE SYS_AI_TOOL_CALL SET CALL_SN=1" + tool);
        assertThat(broken.keySet()).containsExactlyElementsOf(AiDailyChecks.RULES);
        var txt = new org.springframework.transaction.support.TransactionTemplate(tm);
        List<String> missed = new ArrayList<>();
        broken.forEach((rule, sql) -> txt.executeWithoutResult(s -> {
            s.setRollbackOnly();
            try {
                if (jdbc.update(sql) == 0) missed.add(rule + ": 고친 행 없음");
                else if (checks.count(rule) == 0) missed.add(rule + ": 못 찾음");
            } catch (org.springframework.dao.DataAccessException e) {
                missed.add(rule + ": " + e.getMostSpecificCause().getMessage());
            }
        }));
        jdbc.update("UPDATE SYS_AI_AGENT_VERSION SET CHILD_RUN_LIMIT_CNT=0 WHERE AI_AGENT_VERSION_ID=(SELECT AI_AGENT_VERSION_ID FROM SYS_AI_RUN WHERE AI_RUN_ID=?)", f[0]);
        assertThat(missed).isEmpty();
    }

    private static AiRows.Run ended(long id) {
        AiRows.Run r = new AiRows.Run();
        r.aiRunId = id;
        r.aiRunStatusCd = "FAILED";
        r.failureReasonCd = "TIMEOUT";
        r.endedAt = NOW;
        return r;
    }

    @Test
    @DisplayName("이미 시간 초과로 닫힌 자식에 늦게 온 답은 답도 근거도 남기지 않는다. 열린 자식은 둘 다 한 번에 남는다")
    void lateChildLeavesNothing() throws Exception {
        long[] f = family("key-late");
        var def = engine.definitions().get(OPS);
        var stalls = new com.shop.ai.tool.AiToolGate.Outcome("shipment_stalls", null, Map.of(), 0, null, null, NOW, List.of(Map.of("cancelStalled", 0, "dispatchStalled", 0)), Map.of(), Map.of(), 1, false);
        as(root, () -> {
            for (int i = 1; i <= 2; i++) {
                AiRunLoop.Recorder rec = engine.store().recorder(f[i], def);
                rec.modelStarted(new AiRunLoop.ModelStart(1, 1, 1, null, new com.shop.ai.engine.AiRunAllowance.Charge(FakeAiModelClient.USAGE, new BigDecimal("0.001"), false)));
                rec.toolStarted(2, 1, "c1", "shipment_stalls");
                rec.toolEnded(2, stalls, 10);
            }
            assertThat(mapper.endChild(ended(f[1]))).isEqualTo(1);
            var ok = new AiRunLoop.Result(AiRunLoop.End.SUCCEEDED, null, STALLS, Map.of("r2", stalls));
            assertThat(engine.store().finishChild(f[1], def, (AiSubject.Admin) root, "질문", ok)).isNull();
            assertThat(engine.store().finishChild(f[2], def, (AiSubject.Admin) root, "질문", ok)).isNotNull();
            return null;
        });
        assertThat(jdbc.queryForList("SELECT AI_RUN_ID FROM SYS_AI_TOOL_CALL WHERE EVIDENCE_JSON IS NOT NULL", Long.class)).containsExactly(f[2]);
        assertThat(jdbc.queryForList("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE ANSWER_ENC IS NOT NULL", Long.class)).containsExactly(f[2]);
    }

    @Test
    @DisplayName("회원 탈퇴: 질문·답·내용 해시를 비우고 회원 연결을 끊는다. 도는 실행은 끝나고 늦은 답은 저장되지 않으며, 비용 기록은 남는다")
    void memberWithdrawal() throws Exception {
        CountDownLatch go = blockModel(1, "{\"text\":\"늦은 답\"}");
        AiRunService.Accepted a = ask(root, "key-bye-1", "질문");
        waitUntil(() -> count("SYS_AI_MODEL_CALL") == 1);
        // 아직 회원용 도우미가 없어 관리자 실행을 회원 것으로 바꿔 본다
        jdbc.update("UPDATE SYS_AI_CONVERSATION SET AI_USER_TYPE_CD='MEMBER', MEMBER_ID=2, ADMIN_USER_ID=NULL, SALES_CHANNEL_CD='PC'");
        jdbc.update("UPDATE SYS_AI_RUN SET AI_USER_TYPE_CD='MEMBER', AI_BUDGET_TYPE_CD='CUSTOMER', MEMBER_ID=2, ADMIN_USER_ID=NULL");
        new org.springframework.transaction.support.TransactionTemplate(tm).executeWithoutResult(s -> support.forget(2, NOW));
        go.countDown();
        Thread.sleep(300);
        assertThat(count("SYS_AI_RUN WHERE RUN_NO='" + no(a) + "' AND AI_RUN_STATUS_CD='FAILED' AND FAILURE_REASON_CD='SUBJECT_REVOKED' AND MEMBER_ID IS NULL AND QUESTION_ENC IS NULL AND ANSWER_ENC IS NULL"
                + " AND REQUEST_CONTENT_HASH IS NULL AND PII_PURGED_AT IS NOT NULL AND ACTUAL_COST_AMT > 0")).isEqualTo(1);
        assertThat(count("SYS_AI_CONVERSATION WHERE MEMBER_ID IS NULL AND CLOSE_REASON_CD='MEMBER_WITHDRAWN'")).isEqualTo(1);
        assertThat(count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='REQUESTED'")).isZero();
    }

    @Test
    @DisplayName("설정 버전: 같은 내용은 다시 등록하지 않는다. 최고 관리자만 시작하고, 코드와 다른 버전이 사용 중이면 접수를 막는다")
    void versionRules() {
        int before = count("SYS_AI_AGENT_VERSION");
        engine.definitions().values().forEach(versions::register);
        assertThat(count("SYS_AI_AGENT_VERSION")).isEqualTo(before);
        assertThat(catchThrowableOfType(BusinessException.class, () -> versions.list(21)).code()).isEqualTo(ErrorCode.ADMIN_PERMISSION_DENIED);
        assertThat(runs.agents(root)).extracting(AiRunService.Agent::agentCd).containsExactly(OPS, "DAILY_CHECK_EXPLAINER", "SALES_ANALYST", "BUSINESS_SIMULATOR", "PRICE_REVIEW", "PRODUCT_DRAFT", "AD_LABEL_REVIEW", MEETING);
        assertThat(runs.agents(new AiSubject.Member(1, 1))).extracting(AiRunService.Agent::agentCd).containsExactly("PRODUCT_FINDER", "SIZE_HELPER", "VOICE_SHOPPING", "IMAGE_PRODUCT_FINDER", "STYLIST");
        byte[] hash = jdbc.queryForObject("SELECT CONTENT_HASH FROM SYS_AI_AGENT_VERSION WHERE AI_AGENT_CD=? AND AGENT_VERSION_STATUS_CD='IN_USE'", byte[].class, OPS);
        jdbc.update("UPDATE SYS_AI_AGENT_VERSION SET CONTENT_HASH=RANDOM_BYTES(32) WHERE AI_AGENT_CD=? AND AGENT_VERSION_STATUS_CD='IN_USE'", OPS);
        try {
            assertThat(refused(root, "key-ver-1")).isEqualTo(ErrorCode.AI_UNAVAILABLE);
            assertThat(runs.agents(root)).extracting(AiRunService.Agent::agentCd).doesNotContain(OPS).contains("DAILY_CHECK_EXPLAINER");
        } finally {
            jdbc.update("UPDATE SYS_AI_AGENT_VERSION SET CONTENT_HASH=? WHERE AI_AGENT_CD=? AND AGENT_VERSION_STATUS_CD='IN_USE'", hash, OPS);
        }
    }

    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    @DisplayName("관리자 질문의 이메일, 인증정보, 주소, 카드번호도 저장, 모델 호출, 로그 어디에도 남기지 않고 거절한다 (결정 대기 25번 A)")
    void privateTextRefused(org.springframework.boot.test.system.CapturedOutput out) {
        int before = model.requests().size(), i = 0;
        for (String q : List.of("hidden.person@example.com 고객 찾아 주세요", "비밀번호: hiddenpw1234 로 안 됩니다", "인증번호 482913 이 안 먹어요", "서울 강남구 테헤란로 152로 보낸 주문", "카드 4111 1111 1111 1111 결제")) {
            String key = "private-key-" + i++;
            assertThatThrownBy(() -> ask(root, key, q)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.AI_INPUT_INVALID));
        }
        assertThat(count("SYS_AI_RUN") + count("SYS_AI_CONVERSATION")).isZero();
        assertThat(model.requests()).hasSize(before);
        assertThat(out.getAll()).doesNotContain("hidden.person", "hiddenpw1234", "482913", "테헤란로 152", "4111 1111");
    }

    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    @DisplayName("관리자 질문의 전화번호는 저장, 모델 호출, 로그 어디에도 남기지 않고 거절하며 다른 번호로 묻는 법을 알린다. 주문번호와 회원번호는 그대로 받는다 (IM-1030)")
    void adminPhoneRefused(org.springframework.boot.test.system.CapturedOutput out) {
        int before = model.requests().size(), i = 0;
        for (String q : List.of("고객 010-1234-5678 건 확인해 주세요", "고객 +82 10 1234 5678", "０１０－１２３４－５６７８ 주문", "송장 01012345678", "계좌 110-234-567890")) {
            String key = "phone-key-" + i++;
            assertThatThrownBy(() -> ask(root, key, q)).isInstanceOfSatisfying(BusinessException.class, e -> {
                assertThat(e.code()).isEqualTo(ErrorCode.AI_INPUT_INVALID);
                assertThat(e.getMessage()).contains("주문번호", "회원번호").doesNotContain("1234");
            });
        }
        assertThatThrownBy(() -> as(root, () -> runs.accept(root, null, "phone-key-t", new AiRunService.Start(OPS, null, "이 회원은?", new AiRunService.Context("MBR_MEMBER", "010-1234-5678"))))).isInstanceOf(BusinessException.class);
        assertThat(count("SYS_AI_RUN") + count("SYS_AI_CONVERSATION")).isZero();
        assertThat(model.requests()).hasSize(before);
        assertThat(out.getAll()).doesNotContain("1234-5678", "1234 5678", "01012345678", "110-234-567890");

        model.thenText(OPS, "{\"text\":\"네\"}");
        assertThat(done(root, no(ask(root, "phone-key-ok", "주문 20261213-010123, 회원 M0837965194, 송장 123456789012 상태는?")))).containsEntry("status", "SUCCEEDED");
        assertThat(model.requests().getLast().messages().toString()).as("모델에는 임시 이름으로 간다 (대기-20)").contains("REF-").doesNotContain("20261213-010123", "M0837965194", "123456789012");
    }
}
