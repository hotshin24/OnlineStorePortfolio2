package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 관리자가 정책 화면 API로 바꾼 접수 대기 한도가 실제 대기 시간에 적용되는지 (AI-95 B, 허용 5~30초). 대기를 실제 시계로 잰다. 모델은 가짜 */
// 근거: C34-041·관리자글-1 A — 숨김 시험은 본문에서 별도로 적용하며 기본 준비는 FAKE 전용 NONE이다.
@SpringBootTest(properties = {"shop.ai.model.mode=FAKE", "shop.ai.hidden-chats=NONE",
        "shop.ai.customer-open=false", "shop.ai.photo-external-enabled=false", "shop.ai.photo-open=true"})
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiQueueWaitPolicyTest.Config.class})
class AiQueueWaitPolicyTest {

    static final String OPS = "OPERATIONS_ASSISTANT", PW = "Shop!Pass2026", PHONE = "01090000001";
    static final int SEATS = 6;   // 실시간 자리 (AiEngineLimits)

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        FakeAiModelClient model() { return new FakeAiModelClient(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired Hasher hasher;
    @Autowired CodeCache cache;

    private final CountDownLatch go = new CountDownLatch(1);
    private Cookie session, csrf;

    @AfterEach
    void clean() {
        go.countDown();
        waitUntil(() -> count("SYS_AI_RUN WHERE ENDED_AT IS NULL") == 0, 20);
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = '30' WHERE CODE_GROUP_CD = 'AI_POLICY' AND CODE_CD = 'RUN_QUEUE_WAIT_LIMIT'");
        cache.reload();
    }

    @Test
    @DisplayName("정책 화면에서 5초로 바꾸면 그 뒤 접수는 약 5초, 8초로 바꾸면 약 8초에 끝난다. 먼저 기다리던 실행은 접수할 때의 값을 쓴다. 4초와 31초는 거절")
    void changedLimitIsApplied() throws Exception {
        signIn();
        assertThat(jdbc.queryForMap("SELECT ATTR1_VAL, ATTR4_VAL, ATTR5_VAL FROM SYS_CODE WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD='RUN_QUEUE_WAIT_LIMIT'"))
                .containsEntry("ATTR1_VAL", "30").containsEntry("ATTR4_VAL", "5").containsEntry("ATTR5_VAL", "30");
        change("31", 400);
        change("4", 400);

        // 자리 여섯 개를 답하지 않는 모델로 채운다
        List<AiSubject> people = java.util.stream.LongStream.range(0, SEATS + 3).mapToObj(i -> person(9200 + i)).toList();
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED"))
            as(people.getFirst(), () -> { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        for (int i = 0; i < SEATS; i++) {
            model.then(OPS, r -> { go.await(60, TimeUnit.SECONDS); return new AiModelClient.Reply("{\"text\":\"네\"}", List.of(), AiModelClient.Stop.END, FakeAiModelClient.USAGE, "fake", "fake"); });
            ask(people.get(i), i);
        }
        waitUntil(() -> model.requests().size() == SEATS, 10);

        change("5", 200);
        long t5 = System.nanoTime();
        String five = ask(people.get(SEATS), SEATS);
        change("8", 200);
        long t8 = System.nanoTime();
        String eight = ask(people.get(SEATS + 1), SEATS + 1);
        double s5 = waited(people.get(SEATS), five, t5), s8 = waited(people.get(SEATS + 1), eight, t8);
        System.out.printf("QUEUE_WAIT 5초로 바꿈 → %.2f초, 8초로 바꿈 → %.2f초%n", s5, s8);
        assertThat(s5).isBetween(5.0, 6.5);
        assertThat(s8).isBetween(8.0, 9.5);

        for (String no : List.of(five, eight)) {
            Map<String, Object> r = jdbc.queryForMap("SELECT * FROM SYS_AI_RUN WHERE RUN_NO = ?", no);
            assertThat(r).containsEntry("AI_RUN_STATUS_CD", "FAILED").containsEntry("FAILURE_REASON_CD", "TIMEOUT").containsEntry("STARTED_AT", null);
            assertThat((java.math.BigDecimal) r.get("ACTUAL_COST_AMT")).as("예약한 비용을 돌려줌").isZero();
        }
        assertThat(model.requests()).as("기다리다 끝난 실행은 모델을 부르지 않음").hasSize(SEATS);
    }

    private double waited(AiSubject s, String runNo, long from) {
        waitUntil(() -> runs.get(s, runNo).get("finishedAt") != null, 20);
        return (System.nanoTime() - from) / 1e9;
    }

    private void change(String value, int expected) throws Exception {
        Map<String, Object> v = jdbc.queryForMap("SELECT CODE_ID, ROW_VER FROM SYS_CODE WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD='RUN_QUEUE_WAIT_LIMIT'");
        var r = mvc.perform(with(put("/api/admin/codes/policies/" + v.get("CODE_ID"))).contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\": \"" + value + "\", \"reason\": \"시험\", \"rowVer\": " + v.get("ROW_VER") + "}")).andExpect(status().is(expected));
        if (expected == 400) r.andExpect(jsonPath("$.code").value("POLICY_VALUE_INVALID"));
    }

    private MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) { return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue()); }

    private void signIn() throws Exception {
        String ver = hasher.currentVersion();
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH=?, MOBILE_PHONE_NUMBER_ENC=?, MOBILE_PHONE_NUMBER_HASH=?, HASH_KEY_VER=?, PASSWORD_CHANGED_AT=NOW(6) WHERE ADMIN_USER_ID=1",
                passwords.encode(PW), cipher.encrypt(PHONE), hasher.hmac(ver, PHONE), ver);
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"loginId\":\"admin.root\",\"password\":\"" + PW + "\"}")).andExpect(status().isOk()).andReturn();
        session = r.getResponse().getCookie("SHOP_ADMIN_SESSION");
        csrf = r.getResponse().getCookie("SHOP_ADMIN_CSRF");
        mvc.perform(with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + sms.lastCode(PHONE) + "\"}")).andExpect(status().isNoContent());
    }

    private AiSubject person(long id) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("INSERT INTO SYS_ADMIN_USER (ADMIN_USER_ID, LOGIN_ID, EMPLOYEE_NO, ADMIN_NM, ADMIN_USER_STATUS_CD, HASH_KEY_VER, PASSWORD_HASH, PASSWORD_CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT ?, ?, ?, '시험', 'ACTIVE', HASH_KEY_VER, PASSWORD_HASH, ?, 'SYSTEM', 'ai-wait' FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 1", id, "ai.wait." + id, "W" + id, now.minusDays(1));
        jdbc.update("INSERT INTO SYS_ADMIN_USER_ROLE (ADMIN_USER_ID, ADMIN_ROLE_ID, VALID_FROM_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT ?, ADMIN_ROLE_ID, ?, 'SYSTEM', 'ai-wait' FROM SYS_ADMIN_ROLE WHERE ROLE_CD = 'SUPER_ADMIN'", id, now.minusDays(1));
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-wait')", id, now.minusMinutes(5), now.plusHours(8), now, now.minusMinutes(5));
        return new AiSubject.Admin(id, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, id));
    }

    private String ask(AiSubject s, int i) throws Exception {
        return (String) as(s, () -> runs.accept(s, null, "key-wait-" + i, new AiRunService.Start(OPS, null, "질문", null))).run().get("runNo");
    }

    private static <T> T as(AiSubject s, java.util.concurrent.Callable<T> work) throws Exception {
        try (ActorContext.Scope ignored = ActorContext.open(s.actor())) { return work.call(); }
    }

    private int count(String sql) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + sql, Integer.class); }

    private static void waitUntil(java.util.function.BooleanSupplier ok, int seconds) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError(seconds + "초 안에 끝나지 않음");
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
    }
}
