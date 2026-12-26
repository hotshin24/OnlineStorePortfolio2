package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.run.AiVirtualCustomers.Action;
import com.shop.ai.run.AiVirtualCustomers.Customer;
import com.shop.ai.run.AiVirtualCustomers.Step;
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
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 가상 고객의 고객별 실행 (#11-A)을 실제 DB로. 모델은 가짜 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiVirtualCustomerTest.Config.class})
class AiVirtualCustomerTest {

    static final String VC = "VIRTUAL_CUSTOMER";

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean FakeAiModelClient model() { return new FakeAiModelClient(); }

        @Bean @Primary AiTestEnvironment open(Environment env) {
            return new AiTestEnvironment(env, null) { @Override boolean open() { return true; } };
        }
    }

    @Autowired AiRunService runs;
    @Autowired AiVirtualCustomers customers;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired AiUsageService usage;
    @Autowired JdbcTemplate jdbc;
    private AiSubject.Admin root;

    @BeforeEach
    void setUp() {
        clean();
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (1, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-test')", now, now.plusHours(8), now, now);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = 1", now);
        root = new AiSubject.Admin(1, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION", Long.class));
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED") && v.aiAgentCd.equals(VC)) as(() -> { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
    }

    @AfterEach
    void clean() {
        model.clear();
        if (root != null) for (String no : jdbc.queryForList("SELECT RUN_NO FROM SYS_AI_RUN WHERE CHILD_SN > 0", String.class)) as(() -> customers.cancel(root, no));
        until(() -> count("SYS_AI_RUN WHERE CHILD_SN > 0 AND ENDED_AT IS NULL") == 0);
        for (String t : List.of("SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN WHERE CHILD_SN > 0", "SYS_AI_RUN", "SYS_AI_CONVERSATION", "SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'")) jdbc.update("DELETE FROM " + t);
    }

    private <T> T as(Callable<T> work) {
        try (ActorContext.Scope ignored = ActorContext.open(new AiSubject.Admin(1, 0).actor())) {
            return work.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private int count(String from) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + from, Integer.class); }

    private static void until(java.util.function.BooleanSupplier ok) {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("10초 안에 끝나지 않음");
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
    }

    private String open(String key) { return (String) as(() -> runs.accept(root, null, key, new AiRunService.Start(VC, null, "시험", null))).run().get("runNo"); }

    private String start(String parent) { return (String) as(() -> customers.start(root, parent, new Customer("P1", "S01", false))).get("runNo"); }

    private AiVirtualCustomers.Asked step(String no, int n) { return as(() -> customers.step(root, no, new Step(n, "비밀 화면 글", List.of(new Action("a1", "Add to Bag"), new Action("done", "finish")), null))); }

    private Map<String, Object> answered(String no, int n) {
        until(() -> { Map<String, Object> v = customers.get(root, no); return !"RUNNING".equals(v.get("status")) || v.get("next") instanceof Map<?, ?> x && x.get("stepNo").equals(n); });
        return customers.get(root, no);
    }

    private static String act(String id) { return "{\"action\":\"" + id + "\",\"value\":null,\"reason\":\"because\"}"; }

    private ErrorCode refused(Callable<?> c) { return catchThrowableOfType(BusinessException.class, () -> as(c)).code(); }

    @Test
    @DisplayName("한 단계씩: 새 단계는 모델 1번, 같은 단계를 다시 보내면 부르지 않음, 건너뛴 단계는 409. done이면 성공으로 닫히고 비용은 고객에게, 부모는 0. 화면 글은 어디에도 남지 않는다")
    void steps() {
        String parent = open("vc-parent-1"), no = start(parent);
        model.thenText(VC, act("a1")).thenError(VC, com.shop.ai.model.AiModelException.Kind.OVERLOADED).thenText(VC, act("done"));
        int before = model.requests().size();
        assertThat(refused(() -> step(no, 2))).isEqualTo(ErrorCode.AI_REQUEST_KEY_REUSED);
        assertThat(step(no, 1).created()).isTrue();
        assertThat(answered(no, 1).get("next")).isEqualTo(nextOf(1, "a1"));
        assertThat(step(no, 1).created()).isFalse();
        assertThat(model.requests()).hasSize(before + 1);
        assertThat(model.requests().getLast().messages().getFirst().text()).contains("비밀 화면 글").contains("- a1: Add to Bag");
        step(no, 2);
        Map<String, Object> end = answered(no, 2);
        assertThat(end).containsEntry("status", "SUCCEEDED").doesNotContainKey("failure");
        assertThat(used(end)).containsEntry("modelCalls", 3).containsEntry("retries", 1).containsEntry("steps", 2).containsEntry("reservedUsd", BigDecimal.ZERO);
        assertThat(refused(() -> step(no, 3))).isEqualTo(ErrorCode.AI_REQUEST_KEY_REUSED);
        assertThat(jdbc.queryForList("SELECT CALL_SN FROM SYS_AI_MODEL_CALL ORDER BY CALL_SN", Integer.class)).containsExactly(1, 2, 3);
        assertThat(jdbc.queryForObject("SELECT ACTUAL_COST_AMT FROM SYS_AI_RUN WHERE RUN_NO=?", BigDecimal.class, no)).isPositive()
                .isEqualByComparingTo(jdbc.queryForObject("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL", BigDecimal.class));
        assertThat(count("SYS_AI_RUN WHERE CHILD_SN = 0 AND (EXPECTED_COST_AMT <> 0 OR ACTUAL_COST_AMT <> 0)")).isZero();
        assertThat(count("SYS_AI_RUN WHERE CHILD_SN > 0 AND (QUESTION_ENC IS NOT NULL OR ANSWER_ENC IS NOT NULL)")).isZero();
        jdbc.update("UPDATE SYS_AI_RUN SET STARTED_AT = STARTED_AT - INTERVAL 2 MINUTE WHERE CHILD_SN = 0");
        customers.tidy();
        assertThat(runs.get(root, parent)).containsEntry("status", "SUCCEEDED");
    }

    private static Map<String, Object> nextOf(int step, String id) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("stepNo", step);
        m.put("action", id);
        m.put("value", null);
        m.put("reason", "because");
        return m;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> used(Map<String, Object> v) { return (Map<String, Object>) v.get("used"); }

    @Test
    @DisplayName("두 차례를 함께 열고 여섯 명을 동시에 시작해도 4명까지. 거절된 고객은 행이 없고 부모에 적힌다. 한 명을 취소해도 나머지는 계속한다")
    void fourAtOnce() throws Exception {
        String a = open("vc-parent-2"), b = open("vc-parent-3");
        List<String> ok = together(6, i -> start(i % 2 == 0 ? a : b));
        assertThat(ok.stream().filter(x -> x != null)).hasSize(4);
        assertThat(count("SYS_AI_RUN WHERE CHILD_SN > 0")).isEqualTo(4);
        List<String> live = ok.stream().filter(x -> x != null).toList();
        assertThat(as(() -> customers.cancel(root, live.getFirst())).run()).containsEntry("status", "CANCELED");
        model.thenText(VC, act("a1"));
        step(live.get(1), 1);
        assertThat(answered(live.get(1), 1)).containsEntry("status", "RUNNING");
        assertThat(start(a)).as("자리가 나면 다시 받는다").isNotNull();
        live.forEach(no -> as(() -> customers.cancel(root, no)));
        jdbc.queryForList("SELECT RUN_NO FROM SYS_AI_RUN WHERE CHILD_SN > 0", String.class).forEach(no -> as(() -> customers.cancel(root, no)));
        jdbc.update("UPDATE SYS_AI_RUN SET STARTED_AT = STARTED_AT - INTERVAL 2 MINUTE WHERE CHILD_SN = 0");
        assertThat(refused(() -> start(a))).as("1분이 지나면 새 고객을 받지 않는다").isEqualTo(ErrorCode.AI_LIMITED);
        customers.tidy();
        assertThat(List.of(runs.get(root, a), runs.get(root, b)).toString()).as("성공한 고객이 없으면 부모도 성공이 아니다").contains("CANCELED").doesNotContain("SUCCEEDED");
        assertThat(List.of(customers.refused(id(a)), customers.refused(id(b))).toString()).contains("P1 S01 CUSTOMER_LIMIT");
    }

    private long id(String no) { return jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE RUN_NO=?", Long.class, no); }

    @Test
    @DisplayName("부모의 상태는 고객들의 끝을 따른다: 모두 성공 = 성공, 일부 = 일부 성공, 없음 = 실패(가장 많은 까닭, 같은 수면 앞 순번), 사람이 모두 멈춤 = 취소. 집계는 고객만 센다")
    void parentFollowsCustomers() {
        assertThat(parentOf("vc-end-1", "SUCCEEDED", "SUCCEEDED")).isEqualTo("SUCCEEDED/null/true");
        assertThat(parentOf("vc-end-2", "SUCCEEDED", "SERVER_STOPPED")).isEqualTo("PARTIALLY_SUCCEEDED/null/true");
        assertThat(parentOf("vc-end-3", "SUCCEEDED", "CANCELED")).isEqualTo("PARTIALLY_SUCCEEDED/null/true");
        assertThat(parentOf("vc-end-4", "SERVER_STOPPED", "SERVER_STOPPED")).isEqualTo("FAILED/SERVER_STOPPED/false");
        assertThat(parentOf("vc-end-5", "TIMEOUT", "CALL_LIMIT")).isEqualTo("FAILED/TIMEOUT/false");
        assertThat(parentOf("vc-end-9", "TIMEOUT", "CALL_LIMIT", "CALL_LIMIT", "INTERNAL")).isEqualTo("FAILED/CALL_LIMIT/false");
        assertThat(parentOf("vc-end-6", "BAD_REPLY", "CANCELED")).isEqualTo("FAILED/BAD_REPLY/false");
        assertThat(parentOf("vc-end-7", "CANCELED", "CANCELED")).isEqualTo("CANCELED/null/false");
        assertThat(parentOf("vc-end-8")).isEqualTo("FAILED/INTERNAL/false");
        assertThat(((Map<?, ?>) usage.runs(null, null, null, null, 1, 50)).get("totalCnt")).as("부모 9행은 빼고 고객 18행만").isEqualTo(18L);
    }

    /** 고객들을 이 끝으로 닫은 뒤 정리를 돌리고 부모의 상태/까닭/답이 있는지를 돌려준다 */
    private String parentOf(String key, String... ends) {
        String p = open(key);
        for (String e : ends) {
            String no = start(p);
            as(() -> customers.cancel(root, no));
            boolean failed = !List.of("SUCCEEDED", "CANCELED").contains(e);
            jdbc.update("UPDATE SYS_AI_RUN SET AI_RUN_STATUS_CD = ?, FAILURE_REASON_CD = ?, CANCEL_REQUESTED_AT = IF(? = 'CANCELED', CANCEL_REQUESTED_AT, NULL) WHERE RUN_NO = ?", failed ? "FAILED" : e, failed ? e : null, e, no);
        }
        jdbc.update("UPDATE SYS_AI_RUN SET STARTED_AT = STARTED_AT - INTERVAL 2 MINUTE WHERE CHILD_SN = 0 AND ENDED_AT IS NULL");
        customers.tidy();
        return jdbc.queryForObject("SELECT CONCAT(AI_RUN_STATUS_CD, '/', COALESCE(FAILURE_REASON_CD, 'null'), '/', IF(ANSWER_ENC IS NULL, 'false', 'true')) FROM SYS_AI_RUN WHERE RUN_NO=?", String.class, p);
    }

    @Test
    @DisplayName("예산이 한 명분만 남았을 때 네 명을 함께 시작하면 한 명만 시작한다")
    void budgetForOne() throws Exception {
        assertThat(engine.definitions().get(VC).caps().cost()).isBetween(new BigDecimal("0.016"), new BigDecimal("0.03"));
        String at = " WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD='TEST_DAILY_COST_LIMIT'", before = jdbc.queryForObject("SELECT ATTR1_VAL FROM SYS_CODE" + at, String.class);
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL=?" + at, "0.03");
        try {
            String p = open("vc-parent-4");
            assertThat(together(4, i -> start(p)).stream().filter(x -> x != null)).hasSize(1);
            assertThat(count("SYS_AI_RUN WHERE CHILD_SN > 0")).isEqualTo(1);
        } finally {
            jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL=?" + at, before);
        }
    }

    /** 거절되면 null */
    private List<String> together(int n, java.util.function.IntFunction<String> work) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(n)) {
            List<Future<String>> f = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int k = i;
                f.add(pool.submit(() -> {
                    go.await();
                    try {
                        return work.apply(k);
                    } catch (BusinessException e) {
                        assertThat(e.code()).isEqualTo(ErrorCode.AI_LIMITED);
                        return null;
                    }
                }));
            }
            go.countDown();
            List<String> out = new ArrayList<>();
            for (Future<String> x : f) out.add(x.get());
            return out;
        }
    }

    @Test
    @DisplayName("41번째 단계로 가지 않는다. 모델이 형식을 어기면 그 고객만 실패. 답을 기다리는 중에 취소하면 정산하고 취소로 끝난다")
    void limits() {
        String p = open("vc-parent-5"), no = start(p), bad = start(p), slow = start(p);
        for (int i = 1; i <= 40; i++) {
            model.thenText(VC, act("a1"));
            step(no, i);
            assertThat(answered(no, i)).containsEntry("status", "RUNNING");
        }
        int calls = model.requests().size();
        step(no, 41);
        assertThat(answered(no, 41)).containsEntry("status", "FAILED").containsEntry("failure", Map.of("code", "CALL_LIMIT"));
        assertThat(model.requests()).hasSize(calls);
        model.thenText(VC, "I will click the button");
        step(bad, 1);
        assertThat(answered(bad, 1)).containsEntry("failure", Map.of("code", "BAD_REPLY"));
        CountDownLatch hold = new CountDownLatch(1);
        model.then(VC, r -> { hold.await(); return new AiModelClient.Reply(act("a1"), List.of(), AiModelClient.Stop.END, FakeAiModelClient.USAGE, "f", "f"); });
        step(slow, 1);
        until(() -> count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='REQUESTED'") == 1);
        as(() -> customers.cancel(root, slow));
        hold.countDown();
        until(() -> "CANCELED".equals(customers.get(root, slow).get("status")));
        assertThat(count("SYS_AI_MODEL_CALL WHERE USAGE_VERIFIED_YN='N'")).isZero();
        assertThat(count("SYS_AI_RUN WHERE CHILD_SN > 0 AND ENDED_AT IS NULL")).isZero();
    }

    @Test
    @DisplayName("시험 결과 화면: 상태와 쓴 양은 DB, 판정과 행동은 기록 파일. 기록이 없어도 보이고, 이름이 다른 폴더와 바로 가기는 읽지 않는다. 남의 차례 고객은 404")
    void results(@Autowired AiUsageMapper usage, @Autowired com.shop.common.crypto.FieldCipher cipher, @org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        String p = open("vc-parent-6"), no = start(p), other = start(p);
        model.thenText(VC, act("done"));
        step(no, 1);
        answered(no, 1);
        java.nio.file.Path rec = java.nio.file.Files.createDirectories(dir.resolve("r01-P1-S01-1")), bad = java.nio.file.Files.createDirectories(dir.resolve("etc"));
        String view = "{\"customer\":{\"runNo\":\"" + no + "\",\"personaCd\":\"P1\",\"verdictCd\":\"PASSED\",\"status\":\"RUNNING\"},\"steps\":[{\"stepNo\":1,\"action\":\"done\"}]}";
        java.nio.file.Files.writeString(rec.resolve("view.json"), view);
        java.nio.file.Files.writeString(bad.resolve("view.json"), view.replace(no, other));
        java.nio.file.Files.createSymbolicLink(dir.resolve("r02-P1-S01-1"), bad);
        AiTestRunService tests = new AiTestRunService(usage, customers, cipher, new AiProperties(null, "t", "시험", dir.toString(), null, null, false));
        Map<String, Object> r = tests.get(p);
        assertThat(r).containsEntry("customerCnt", 2).containsEntry("activeCnt", 1L).containsEntry("passedCnt", 1L).containsEntry("fake", true).containsEntry("environmentNm", "시험");
        assertThat((List<?>) r.get("customers")).extracting(c -> ((Map<?, ?>) c).get("status") + "/" + ((Map<?, ?>) c).get("verdictCd")).containsExactly("SUCCEEDED/PASSED", "RUNNING/null");
        assertThat(tests.steps(p, no)).hasSize(1);
        assertThat(tests.steps(p, other)).isEmpty();
        assertThat(catchThrowableOfType(BusinessException.class, () -> tests.steps(open("vc-parent-7"), no)).code()).isEqualTo(ErrorCode.AI_NOT_FOUND);
        assertThat((List<?>) tests.list(1, 20).get("items")).hasSize(2);
    }

    @Test
    @DisplayName("환경 셋을 하나씩 어긋나게 하면 켜지지 않는다: 운영 프로필, 다른 DB, 실제 외부 업체")
    void environment() {
        String db = "127.0.0.1:3337", url = "jdbc:mysql://127.0.0.1:3337/shop?x=1";
        assertThat(AiTestEnvironment.problem(false, db, url, List.of("fake", "demo"))).isNull();
        assertThat(AiTestEnvironment.problem(true, db, url, List.of("fake"))).isNotNull();
        assertThat(AiTestEnvironment.problem(false, db, "jdbc:mysql://127.0.0.1:33370/shop", List.of("fake"))).isNotNull();
        assertThat(AiTestEnvironment.problem(false, db, url, List.of("fake", "toss"))).isNotNull();
        assertThat(AiTestEnvironment.problem(false, db, url, java.util.Arrays.asList("fake", null))).isNotNull();
    }
    @Test
    @DisplayName("시험 결과의 비용: 사용량을 못 받은 호출은 추정이고, 화면이 '그중 추정'이라고 적으므로 고객 비용과 차례 합계에 들어 있다. 30일 뒤 본문이 비어도 보인다 (2번 세션 검토)")
    void resultCost(@Autowired AiUsageMapper usage, @Autowired com.shop.common.crypto.FieldCipher cipher) {
        String p = open("vc-parent-8"), no = start(p);
        model.thenText(VC, act("a1")).thenText(VC, act("done"));
        step(no, 1);
        answered(no, 1);
        step(no, 2);
        answered(no, 2);
        jdbc.update("UPDATE SYS_AI_MODEL_CALL SET MODEL_CALL_STATUS_CD = 'FAILED', FAILURE_REASON_CD = 'TIMEOUT', STOP_REASON_CD = NULL, USAGE_VERIFIED_YN = 'N', COST_AMT = 0.003 WHERE CALL_SN = 2");
        BigDecimal all = jdbc.queryForObject("SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL", BigDecimal.class);
        AiTestRunService tests = new AiTestRunService(usage, customers, cipher, new AiProperties(null, "t", "시험", null, null, null, false));
        Map<String, Object> r = tests.get(p);
        Map<?, ?> c = (Map<?, ?>) ((List<?>) r.get("customers")).getFirst();
        assertThat((BigDecimal) c.get("estimatedUsd")).isEqualByComparingTo("0.003");
        assertThat((BigDecimal) ((Map<?, ?>) c.get("used")).get("costUsd")).isEqualByComparingTo(all);
        assertThat((BigDecimal) r.get("costUsd")).isEqualByComparingTo(all);
        assertThat(((Map<?, ?>) c.get("used")).get("steps")).as("기록 파일이 없어도 물은 단계 수는 DB에 있다").isEqualTo(2L);
        jdbc.update("UPDATE SYS_AI_RUN SET STARTED_AT = STARTED_AT - INTERVAL 2 MINUTE WHERE CHILD_SN = 0");
        customers.tidy();
        jdbc.update("UPDATE SYS_AI_RUN SET QUESTION_ENC = NULL, ANSWER_ENC = NULL, REQUEST_CONTENT_HASH = NULL, HASH_KEY_VER = NULL, PII_PURGED_AT = NOW(6) WHERE CHILD_SN = 0");
        assertThat(tests.get(p)).containsEntry("customerCnt", 1).containsEntry("notStartedCnt", 0);
        assertThat(((Map<?, ?>) tests.list(1, 20)).get("totalCnt")).isEqualTo(1L);
        assertThat((List<?>) tests.list(2, 20).get("items")).isEmpty();
    }

}
