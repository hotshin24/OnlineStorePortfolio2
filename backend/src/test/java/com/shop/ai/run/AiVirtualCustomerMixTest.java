package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.common.web.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 가상 고객끼리 섞이는지, 되풀이와 상한 (12번 적대적 시험). 가짜 모델, 실제 DB */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiVirtualCustomerTest.Config.class})
class AiVirtualCustomerMixTest extends AiHostileBase {

    private static final String VC = "VIRTUAL_CUSTOMER";
    @Autowired AiVirtualCustomers customers;

    private AiSubject.Admin now() {
        LocalDateTime t = LocalDateTime.now();
        jdbc.update("UPDATE SYS_ADMIN_SESSION SET ISSUED_AT = ?, ABSOLUTE_EXPIRES_AT = ?, LAST_ACTIVITY_AT = ?, SECOND_FACTOR_VERIFIED_AT = ? WHERE CREATED_BY = 'ai-test'", t, t.plusHours(8), t, t);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = 1", t);
        return new AiSubject.Admin(1, one("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = 1"));
    }

    private String open(AiSubject.Admin me, String key) { return (String) as(me, () -> runs.accept(me, null, key, new AiRunService.Start(VC, null, "시험", null))).run().get("runNo"); }

    private String start(AiSubject.Admin me, String parent, String persona) { return (String) as(me, () -> customers.start(me, parent, new AiVirtualCustomers.Customer(persona, "S01", false))).get("runNo"); }

    private AiVirtualCustomers.Asked step(AiSubject.Admin me, String no, int n, String screen) {
        return as(me, () -> customers.step(me, no, new AiVirtualCustomers.Step(n, screen, List.of(new AiVirtualCustomers.Action("a1", "Add to Bag")), null)));
    }

    private void answered(AiSubject.Admin me, String no, int n) {
        waitUntil(() -> { Map<String, Object> v = customers.get(me, no); return !"RUNNING".equals(v.get("status")) || v.get("next") instanceof Map<?, ?> x && x.get("stepNo").equals(n); });
    }

    private void act(String id) { model.thenText(VC, "{\"action\":\"" + id + "\",\"value\":null,\"reason\":\"r\"}"); }

    private void close(AiSubject.Admin me, String parent, List<String> nos) {
        nos.forEach(no -> as(me, () -> customers.cancel(me, no)));
        as(me, () -> runs.cancel(me, parent));
        waitUntil(() -> one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE ENDED_AT IS NULL") == 0 || one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE CHILD_SN > 0 AND ENDED_AT IS NULL") == 0);
        jdbc.update("DELETE FROM SYS_AI_MODEL_CALL");
        jdbc.update("DELETE FROM SYS_AI_RUN WHERE CHILD_SN > 0");
        jdbc.update("DELETE FROM SYS_AI_RUN");
    }

    @Test
    @DisplayName("네 고객이 번갈아 세 단계씩: 한 고객의 화면 글은 다른 고객의 모델 요청에도, 자기 다음 단계에도 남지 않고, 쓴 양은 저마다의 것이다")
    void noMixing() {
        AiSubject.Admin me = now();
        String parent = open(me, "vc-mix-key-1");
        List<String> nos = List.of("P1", "P4", "P5", "P7").stream().map(p -> start(me, parent, p)).toList();
        try {
            for (int n = 1; n <= 3; n++) for (int c = 0; c < 4; c++) {
                act("a1");
                int from = model.requests().size();
                step(me, nos.get(c), n, "SECRET-" + c + "-" + n + " cart of customer " + c);
                answered(me, nos.get(c), n);
                List<AiModelClient.Request> sent = model.requests().subList(from, model.requests().size());
                assertThat(sent).hasSize(1);
                assertThat(sent.getFirst().messages().toString()).contains("SECRET-" + c + "-" + n);
                assertThat(java.util.regex.Pattern.compile("SECRET-\\d-\\d").matcher(sent.getFirst().messages().toString()).results().map(java.util.regex.MatchResult::group).distinct()).containsExactly("SECRET-" + c + "-" + n);
            }
            assertThat(jdbc.queryForList("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL m JOIN SYS_AI_RUN r USING (AI_RUN_ID) WHERE r.CHILD_SN > 0 GROUP BY r.AI_RUN_ID", Long.class)).containsExactly(3L, 3L, 3L, 3L);
            assertThat(nos).allSatisfy(no -> assertThat(((Map<?, ?>) customers.get(me, no).get("used")).get("steps")).isEqualTo(3));
        } finally {
            close(me, parent, nos);
        }
    }

    @Test
    @DisplayName("같은 단계를 동시에 여섯 번 보내면 모델은 한 번만 부르고 여섯이 같은 단계를 받는다")
    void sameStepAtOnce() throws Exception {
        AiSubject.Admin me = now();
        String parent = open(me, "vc-mix-key-2"), no = start(me, parent, "P1");
        try {
            act("a1");
            int from = model.requests().size();
            List<Object> seen = Collections.synchronizedList(new ArrayList<>());
            List<Thread> ts = IntStream.range(0, 6).mapToObj(i -> Thread.ofPlatform().start(() -> {
                try { seen.add(step(me, no, 1, "same").created()); } catch (BusinessException e) { seen.add(e.code()); }
            })).toList();
            for (Thread t : ts) t.join();
            answered(me, no, 1);
            assertThat(seen).hasSize(6).containsOnly(true, false);
            assertThat(Collections.frequency(seen, true)).isEqualTo(1);
            assertThat(model.requests()).hasSize(from + 1);
        } finally {
            close(me, parent, List.of(no));
        }
    }

    @Test
    @DisplayName("끝없이 같은 행동만 하는 고객은 40단계에서 멈추고, 옆 고객은 그 뒤에도 이어진다. 끝난 고객의 다음 단계는 받지 않는다")
    void loopStops() {
        AiSubject.Admin me = now();
        String parent = open(me, "vc-mix-key-3"), loop = start(me, parent, "P1"), other = start(me, parent, "P4");
        try {
            for (int n = 1; n <= 40; n++) {
                act("a1");
                step(me, loop, n, "again");
                answered(me, loop, n);
            }
            step(me, loop, 41, "again");
            assertThat(customers.get(me, loop)).containsEntry("status", "FAILED");
            assertThat(catchThrowableOfType(BusinessException.class, () -> step(me, loop, 42, "again"))).isNotNull();
            assertThat(one("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL")).isEqualTo(40);
            act("a1");
            step(me, other, 1, "mine");
            answered(me, other, 1);
            assertThat(customers.get(me, other)).containsEntry("status", "RUNNING");
        } finally {
            close(me, parent, List.of(loop, other));
        }
    }
}
