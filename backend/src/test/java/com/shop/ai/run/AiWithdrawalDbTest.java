package com.shop.ai.run;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.Reply;
import com.shop.ai.model.AiModelClient.Stop;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.member.service.MemberAccountService;
import com.shop.member.service.MemberWithdrawalBatchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 실제 탈퇴 신청·확정 배치와 AI 접수·실행·저장이 겹칠 때 (AI-80 A). 회원은 새로 가입시키고 모델은 가짜 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiWithdrawalDbTest.Config.class})
class AiWithdrawalDbTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final String AGENT = "PRODUCT_FINDER", PW = "Shop!2026pw";

    /** 하루 한 번인 배치를 여러 번 돌리려고 회차마다 하루씩 옮긴다 */
    static class DayClock extends Clock {
        volatile Instant now = LocalDateTime.of(2026, 12, 10, 12, 0).atZone(KST).toInstant();
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary
        DayClock dayClock() { return new DayClock(); }

        @Bean
        FakeAiModelClient model() { return new FakeAiModelClient(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired MemberAccountService accounts;
    @Autowired MemberWithdrawalBatchService batch;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired DayClock clock;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    @BeforeEach
    void setUp() {
        clock.now = clock.now.plusSeconds(86_400);
        as(Actor.admin(1), () -> {
            for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions());
            return null;
        });
    }

    private static <T> T as(Actor who, Callable<T> work) {
        try (ActorContext.Scope ignored = ActorContext.open(who)) {
            return work.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private LocalDateTime now() { return LocalDateTime.now(clock); }

    /** 새로 가입하고 로그인한 회원 */
    private AiSubject.Member member() throws Exception {
        String ci = "CI-" + UUID.randomUUID(), email = "ai" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String txn = JsonPath.read(ok(mvc.perform(post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"MOBILE_PHONE\"}")).andReturn()), "$.transactionNo");
        idv.prepare(txn, new IdentityResult(true, null, "이서연", LocalDate.of(1993, 7, 2), "FEMALE", false, "010-55" + String.format("%02d-%04d", Math.floorMod(ci.hashCode(), 100), Math.floorMod(ci.hashCode() / 100, 10_000)), "KT", ci));
        var join = mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andReturn().getResponse().getCookie("SHOP_JOIN");
        String no = JsonPath.read(ok(mvc.perform(post("/api/members/signup").header("X-Sales-Channel", "PC").cookie(join).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + email + "\",\"password\":\"" + PW
                + "\",\"consents\":[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true},{\"item\":\"PRIVACY_NOTICE\",\"agreed\":true}]}")).andReturn()), "$.memberNo");
        ok(mvc.perform(post("/api/members/login").header("X-Sales-Channel", "APP").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PW + "\",\"deviceIdentifier\":\"dev-ai\"}")).andReturn());
        long id = jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO=?", Long.class, no);
        return new AiSubject.Member(id, jdbc.queryForObject("SELECT PARENT_DEVICE_SESSION_ID FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=? AND DEVICE_SESSION_TYPE_CD='REFRESH_TOKEN'", Long.class, id));
    }

    private static String ok(MvcResult r) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isBetween(200, 299);
        return r.getResponse().getContentAsString();
    }

    private String ask(AiSubject.Member me, String key) {
        return as(me.actor(), () -> (String) runs.accept(me, SalesChannel.PC, key, new AiRunService.Start(AGENT, null, "Anything warm?", null)).run().get("runNo"));
    }

    private void withdraw(AiSubject.Member me) { as(me.actor(), () -> accounts.requestWithdrawal(me.memberId(), me.deviceId(), PW, "LOW_USAGE", null)); }

    /** 유예 7일이 지난 것으로 */
    private void graceOver(AiSubject.Member me) {
        assertThat(jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_REQUESTED_AT=?, WITHDRAWAL_SCHEDULED_AT=? WHERE MEMBER_ID=? AND MEMBER_STATUS_CD='WITHDRAWAL_PENDING'",
                now().minusDays(7).minusMinutes(1), now().minusMinutes(1), me.memberId())).isEqualTo(1);
    }

    private CountDownLatch blockModel() {
        CountDownLatch go = new CountDownLatch(1);
        model.then(AGENT, r -> {
            go.await(20, TimeUnit.SECONDS);
            return new Reply("{\"text\":\"Late answer\"}", List.of(), Stop.END, FakeAiModelClient.USAGE, "fake", "fake");
        });
        return go;
    }

    private int count(String sql, Object... args) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + sql, Integer.class, args); }

    private static void waitUntil(BooleanSupplier ok) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("10초 안에 끝나지 않음");
            Thread.sleep(20);
        }
    }

    private void confirmed(BatchRunRow run, AiSubject.Member me) {
        assertThat(run.batchRunStatusCd).as(run.errorSummaryCn).isEqualTo("SUCCEEDED");
        assertThat(run.failureCnt).isZero();
        assertThat(count("MBR_MEMBER WHERE MEMBER_ID=? AND MEMBER_STATUS_CD='WITHDRAWN'", me.memberId())).isEqualTo(1);
        assertThat(count("SYS_AI_RUN WHERE MEMBER_ID=?", me.memberId())).isZero();
        assertThat(count("SYS_AI_CONVERSATION WHERE MEMBER_ID=?", me.memberId())).isZero();
    }

    /** 질문·답·해시가 없고, 닫혔고, 쓴 돈은 남은 실행 */
    private void forgotten(String runNo) {
        assertThat(jdbc.queryForMap("SELECT AI_RUN_STATUS_CD, FAILURE_REASON_CD, QUESTION_ENC, ANSWER_ENC, REQUEST_CONTENT_HASH FROM SYS_AI_RUN WHERE RUN_NO=?", runNo))
                .containsEntry("AI_RUN_STATUS_CD", "FAILED").containsEntry("FAILURE_REASON_CD", "SUBJECT_REVOKED")
                .containsEntry("QUESTION_ENC", null).containsEntry("ANSWER_ENC", null).containsEntry("REQUEST_CONTENT_HASH", null);
        assertThat(count("SYS_AI_RUN WHERE RUN_NO=? AND ACTUAL_COST_AMT>0 AND PII_PURGED_AT IS NOT NULL", runNo)).isEqualTo(1);
        assertThat(count("SYS_AI_MODEL_CALL c JOIN SYS_AI_RUN r ON r.AI_RUN_ID=c.AI_RUN_ID WHERE r.RUN_NO=? AND c.MODEL_CALL_STATUS_CD='REQUESTED'", runNo)).isZero();
    }

    @Test
    @DisplayName("동시성: 모델 답이 돌아와 저장하는 순간과 탈퇴 확정 배치가 겹쳐도 배치는 실패하지 않고, 질문과 답은 남지 않고, 쓴 비용은 남는다")
    void answerMeetsConfirmation() throws Exception {
        for (int i = 0; i < 6; i++) {
            AiSubject.Member me = member();
            CountDownLatch go = blockModel();
            String no = ask(me, "key-wd-a-" + i);
            waitUntil(() -> count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='REQUESTED'") == 1);
            withdraw(me);
            graceOver(me);
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                CyclicBarrier line = new CyclicBarrier(2);
                var confirm = pool.submit(() -> { line.await(); return batch.confirmWithdrawals(); });
                line.await();
                Thread.sleep(i * 8L);   // 배치의 앞, 가운데, 뒤에서 만나게
                go.countDown();
                confirmed(confirm.get(30, TimeUnit.SECONDS), me);
            }
            waitUntil(() -> engine.load().runs() == 0);
            forgotten(no);
            clock.now = clock.now.plusSeconds(86_400);
        }
    }

    @Test
    @DisplayName("동시성: 접수와 탈퇴 신청이 겹치면 접수되거나 다시 로그인하라고 답할 뿐이고, 접수된 질문도 탈퇴가 확정되면 남지 않는다")
    void acceptMeetsRequest() throws Exception {
        for (int i = 0; i < 6; i++) {
            AiSubject.Member me = member();
            model.clear();
            CountDownLatch go = blockModel();
            String key = "key-wd-b-" + i;
            String no;
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                CyclicBarrier line = new CyclicBarrier(2);
                var asked = pool.submit(() -> {
                    line.await();
                    try {
                        return ask(me, key);
                    } catch (BusinessException e) {
                        assertThat(e.code()).isEqualTo(ErrorCode.AI_NOT_ALLOWED);
                        return null;
                    }
                });
                line.await();
                withdraw(me);
                no = asked.get(20, TimeUnit.SECONDS);
            }
            assertThat(count("SYS_AI_RUN WHERE MEMBER_ID=?", me.memberId())).isEqualTo(no == null ? 0 : 1);
            go.countDown();
            waitUntil(() -> engine.load().runs() == 0);
            if (no != null) assertThat(count("SYS_AI_RUN WHERE RUN_NO=? AND ANSWER_ENC IS NOT NULL", no)).as("신청 뒤에 온 답은 저장하지 않음").isZero();
            graceOver(me);
            confirmed(batch.confirmWithdrawals(), me);
            if (no != null) assertThat(count("SYS_AI_RUN WHERE RUN_NO=? AND QUESTION_ENC IS NULL AND REQUEST_CONTENT_HASH IS NULL", no)).isEqualTo(1);
            clock.now = clock.now.plusSeconds(86_400);
        }
    }
}
