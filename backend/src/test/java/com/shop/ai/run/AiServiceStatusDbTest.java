package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.run.AiRunService.Context;
import com.shop.ai.run.AiRunService.Start;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** AI 서비스의 운영 상태가 실제 접수와 같은 말을 하는지. 모델은 가짜, DB는 실제 */
@SpringBootTest(properties = {"shop.ai.model.mode=FAKE", "shop.ai.hidden-chats=SALES_ANALYST,STYLIST", "shop.ai.photo-open=false"})
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class AiServiceStatusDbTest {

    @Autowired AiServiceStatus status;
    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void clean() throws Exception {
        for (long end = System.nanoTime() + 15_000_000_000L; engine.load().runs() > 0; Thread.sleep(20)) assertThat(System.nanoTime()).isLessThan(end);
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        jdbc.update("UPDATE SYS_AI_AGENT_VERSION SET CONTENT_HASH = REVERSE(CONTENT_HASH) WHERE AI_AGENT_CD = 'PRICE_REVIEW' AND APPLICATION_VER = 'changed'");
    }

    private Map<String, AiServiceStatus.One> read() { return status.read().services().stream().collect(Collectors.toMap(AiServiceStatus.One::agentCd, Function.identity())); }

    private void start(String... except) {
        try (ActorContext.Scope ignored = ActorContext.open(new AiSubject.Admin(1, 1).actor())) {
            for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED") && !List.of(except).contains(v.aiAgentCd)) versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions());
        }
    }

    /** 실제로 접수해 본다. 서버가 받지 않는다는 거절(AI_UNAVAILABLE)만 "받지 않음"이고, 다른 까닭의 거절은 그 문을 지난 것이다 */
    private boolean accepts(AiDefinition d) {
        Long device = jdbc.queryForObject("SELECT MAX(PARENT_DEVICE_SESSION_ID) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = 1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL AND REFRESH_TOKEN_REVOKED_AT IS NULL", Long.class);
        AiSubject s = d.forAdmin() ? new AiSubject.Admin(1, 1) : new AiSubject.Member(1, device);
        String key = "status-" + java.util.UUID.randomUUID(), styleNo = jdbc.queryForObject("SELECT MIN(STYLE_NO) FROM PRD_STYLE WHERE FIRST_DISPLAYED_AT IS NOT NULL", String.class);
        try (ActorContext.Scope ignored = ActorContext.open(s.actor())) {
            if (d.noFreeText()) runs.ask(s, SalesChannel.PC, key, d.code(), styleNo, "FIT");
            else runs.accept(s, d.forAdmin() ? null : SalesChannel.PC, key, new Start(d.code(), null, d.forAdmin() ? "정리해 주세요." : "A black coat, please.", d.review() ? new Context(null, styleNo) : null));
            return true;
        } catch (BusinessException e) {
            return e.code() != ErrorCode.AI_UNAVAILABLE;
        }
    }

    @Test
    @DisplayName("시작 전, 시작한 뒤, 설정이 바뀐 뒤: 까닭이 저마다 나오고 운영 중 여부는 실제 접수와 같다")
    void sameAsAccept() {
        Map<String, AiServiceStatus.One> before = read();
        assertThat(before).hasSize(15);
        assertThat(before.values()).noneMatch(AiServiceStatus.One::running);
        assertThat(before.get("PRICE_REVIEW").reasons()).containsExactly("VERSION_NOT_STARTED");
        assertThat(before.get("PRICE_REVIEW").agentVer()).isNull();
        assertThat(before.get("IMAGE_PRODUCT_FINDER").reasons()).containsExactly("VERSION_NOT_STARTED", "PHOTO_CLOSED");
        assertThat(before.get("DESIGN_DOC").reasons()).containsExactly("NOT_REGISTERED");
        assertThat(before.get("DESIGN_DOC").fake()).isNull();

        start("PRODUCT_DRAFT");
        Map<String, AiServiceStatus.One> now = read();
        AiServiceStatus.One price = now.get("PRICE_REVIEW"), sales = now.get("SALES_ANALYST");
        assertThat(price.running()).isTrue();
        assertThat(price.reasons()).isEmpty();
        assertThat(price.fake()).isTrue();
        assertThat(price.agentVer()).isPositive();
        assertThat(price.useStartedAt()).isNotNull();
        assertThat(sales.running()).isFalse();
        assertThat(sales.reasons()).containsExactly("HIDDEN");
        assertThat(sales.worksInMeeting()).as("숨겨도 회의실 안에서는 일한다").isTrue();
        assertThat(now.get("STYLIST").worksInMeeting()).as("회의실의 도우미가 아님").isNull();
        assertThat(now.get("PRODUCT_DRAFT").reasons()).containsExactly("VERSION_NOT_STARTED");
        for (AiDefinition d : engine.definitions().values()) assertThat(now.get(d.code()).running()).as(d.code()).isEqualTo(accepts(d));

        jdbc.update("UPDATE SYS_AI_AGENT_VERSION SET CONTENT_HASH = REVERSE(CONTENT_HASH), APPLICATION_VER = 'changed' WHERE AI_AGENT_CD = 'PRICE_REVIEW' AND AGENT_VERSION_STATUS_CD = 'IN_USE'");
        AiServiceStatus.One changed = read().get("PRICE_REVIEW");
        assertThat(changed.reasons()).containsExactly("VERSION_CHANGED");
        assertThat(changed.worksInMeeting()).isFalse();
        assertThat(accepts(engine.definitions().get("PRICE_REVIEW"))).isFalse();

        AiServiceStatus.All all = status.read();
        assertThat(all.modelMode()).isEqualTo("FAKE");
        assertThat(all.customerOpen()).isFalse();
        assertThat(all.readAt()).isNotNull();
    }
}
