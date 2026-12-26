package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * 27일 판에서 닫아 둔 고객 도우미 셋 (STB-165). 목록에 없고, 직접 불러도 거절되고, 아무것도 저장하거나 부르지 않는다. 배포 설정이 비었거나 잘못 적혔을 때도 같다.
 * 닫혀 있다는 것만 본다: 셋이 검증되었다는 뜻이 아니다. 켜기 전의 필수 조건은 12번의 AiNoModelTextTest다
 */
@SpringBootTest(properties = "shop.ai.hidden-chats=")
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiNotReadyClosedTest {

    private static final String STYLIST = "STYLIST", VOICE = "VOICE_SHOPPING", SIZE = "SIZE_HELPER", FINDER = "PRODUCT_FINDER";
    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired com.shop.ai.run.AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired JdbcTemplate jdbc;
    @Autowired AiServiceStatus status;

    @BeforeEach
    void start() throws Exception {
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) try (ActorContext.Scope ignored = ActorContext.open(new AiSubject.Admin(1, 1).actor())) { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); }
    }

    @Test
    @DisplayName("숨김 설정이 빈 서버: 셋이 목록에 없고 직접 불러도 거절된다. 상품 찾기는 그대로 있다")
    void blankSetting() { closed("켤 때의 설정"); }

    @Test
    @DisplayName("같은 서버의 서비스 상태 조회도 여덟을 숨김으로 보인다: 닫힌 것을 운영 중이라고 하지 않는다")
    void statusSaysHidden() {
        for (var x : status.read().services()) if (AiProperties.HIDDEN.contains(x.agentCd())) assertThat(x.running()).as(x.agentCd() + " " + x.reasons()).isFalse();
        assertThat(status.read().services().stream().filter(x -> x.reasons().contains("HIDDEN")).map(x -> x.agentCd()).toList()).containsAll(AiProperties.HIDDEN);
    }

    @Test
    @DisplayName("배포 설정의 값마다: 없음, 빈 값, 모르는 이름")
    void anySetting() throws Exception {
        List<Map<String, Object>> given = new ArrayList<>(List.of(Map.of()));
        for (String v : List.of("", " ", "none", "NONE,STYLIST", "X")) given.add(Map.of("SHOP_AI_HIDDEN_CHATS", v));
        Object was = ReflectionTestUtils.getField(runs, "props");
        try {
            for (Map<String, Object> g : given) {
                ReflectionTestUtils.setField(runs, "props", AiClosedByDefaultTest.read(g).closed(engine.definitions().keySet()));
                closed(g.toString());
            }
        } finally {
            ReflectionTestUtils.setField(runs, "props", was);
        }
    }

    @Test
    @DisplayName("선택한 도우미만 목록과 접수에 열린다")
    void selectedAgent() throws Exception {
        Object was = ReflectionTestUtils.getField(runs, "props");
        String hidden = String.join(",", AiProperties.HIDDEN.stream().filter(a -> !a.equals(VOICE)).toList());
        ReflectionTestUtils.setField(runs, "props", AiClosedByDefaultTest.read(Map.of("SHOP_AI_HIDDEN_CHATS", hidden)).closed(engine.definitions().keySet()));
        try {
            assertThat(names()).contains(FINDER, VOICE).doesNotContain(STYLIST, SIZE);
            try (ActorContext.Scope ignored = ActorContext.open(me().actor())) {
                assertThat(runs.accept(me(), SalesChannel.PC, "key-selected-voice", new AiRunService.Start(VOICE, null, "Show me coats.", null))).isNotNull();
            }
            assertThat(refused(me(), () -> runs.accept(me(), SalesChannel.PC, "key-selected-stylist", new AiRunService.Start(STYLIST, null, "Show me coats.", null)))).isEqualTo(ErrorCode.AI_UNAVAILABLE);
            for (String topic : engine.definitions().get(SIZE).topics().keySet()) assertThat(refused(me(), () -> runs.ask(me(), SalesChannel.PC, "key-selected-size", SIZE, "MW26FWCT001", topic))).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        } finally {
            ReflectionTestUtils.setField(runs, "props", was);
        }
    }

    @Test
    @DisplayName("이 시험이 닫힘을 가려낸다: 모두 연 시험 자리(NONE)에서는 셋이 목록에 있다")
    void opened() throws Exception {
        Object was = ReflectionTestUtils.getField(runs, "props");
        ReflectionTestUtils.setField(runs, "props", AiClosedByDefaultTest.read(Map.of("SHOP_AI_HIDDEN_CHATS", "NONE", "SHOP_AI_MODEL_MODE", "FAKE")).closed(engine.definitions().keySet()));
        try {
            assertThat(names()).contains(FINDER, STYLIST, VOICE, SIZE);
        } finally {
            ReflectionTestUtils.setField(runs, "props", was);
        }
    }

    @Test
    @DisplayName("관리자 도우미 다섯: 빈 값, 철자가 틀린 값, none은 기본값을 모두 숨긴다. 바르게 적은 일부는 적은 대로다")
    void misspelled() throws Exception {
        java.util.Set<String> known = engine.definitions().keySet();
        for (String v : List.of("", " ", "none", "NONE,", "None", "NONE,STYLIST", "OPERATIONS_ASISTANT", "SALES_ANALYST,X", "operations_assistant")) {
            List<String> hide = AiClosedByDefaultTest.read(Map.of("SHOP_AI_HIDDEN_CHATS", v)).closed(known).hiddenChats();
            assertThat(hide).as("\"" + v + "\"").containsAll(AiProperties.HIDDEN);
        }
        assertThat(AiClosedByDefaultTest.read(Map.of("SHOP_AI_HIDDEN_CHATS", "SALES_ANALYST")).closed(known).hiddenChats()).containsExactly("SALES_ANALYST");
    }

    private AiSubject me() { return new AiSubject.Member(1, jdbc.queryForObject("SELECT MIN(PARENT_DEVICE_SESSION_ID) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL", Long.class)); }

    private List<String> names() { return runs.agents(me()).stream().map(AiRunService.Agent::agentCd).toList(); }

    private void closed(String how) {
        AiSubject me = me();
        int saved = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN", Integer.class), asked = model.requests().size();
        assertThat(names()).as(how).contains(FINDER).doesNotContain(STYLIST, VOICE, SIZE);
        for (String a : List.of(STYLIST, VOICE)) assertThat(refused(me, () -> runs.accept(me, SalesChannel.PC, "key-closed-" + a, new AiRunService.Start(a, null, "Show me coats.", null)))).as(how + " " + a).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        for (String topic : engine.definitions().get(SIZE).topics().keySet()) assertThat(refused(me, () -> runs.ask(me, SalesChannel.PC, "key-closed-" + SIZE, SIZE, "MW26FWCT001", topic))).as(how + " " + SIZE + " " + topic).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN", Integer.class)).as(how + " 저장하지 않음").isEqualTo(saved);
        assertThat(model.requests()).as(how + " 모델을 부르지 않음").hasSize(asked);
    }

    private static ErrorCode refused(AiSubject me, org.assertj.core.api.ThrowableAssert.ThrowingCallable work) {
        try (ActorContext.Scope ignored = ActorContext.open(me.actor())) {
            BusinessException e = catchThrowableOfType(BusinessException.class, work);
            return e == null ? null : e.code();
        }
    }
}
