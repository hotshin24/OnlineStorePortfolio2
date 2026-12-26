package com.shop.ai.model;

import com.shop.ai.model.AiModelClient.Message;
import com.shop.ai.model.AiModelClient.Options;
import com.shop.ai.model.AiModelClient.Reply;
import com.shop.ai.model.AiModelClient.Request;
import com.shop.ai.model.AiModelClient.Stop;
import com.shop.ai.model.AiModelClient.ToolResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class DemoAiModelClientTest {

    private static Request ask(String agent, Message... m) { return new Request(agent, "fake", "", List.of(m), List.of(), 100, Duration.ofMillis(300), Options.DEFAULT, null); }

    @Test
    @DisplayName("대본: 이번 질문에 든 글로 고르고, 첫 차례는 도구, 다음은 정한 답. 늦은 답과 답하지 않음도 된다. 앞선 질문에 든 글로는 고르지 않고, 맞는 줄이 없으면 기본 답")
    void script(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("script.json");
        Files.writeString(f, """
                [{"agent": "PRODUCT_FINDER", "contains": "coat", "tools": [{"name": "find_products", "args": {"maxPrice": 1000}}], "reply": {"text": "ok"}, "delayMs": 50},
                 {"contains": "hang", "silent": true}]""");
        DemoAiModelClient m = new DemoAiModelClient(f.toString());
        long t = System.nanoTime();
        Reply first = m.call(ask("PRODUCT_FINDER", Message.user("[지금 2026-12-24 10:00 KST]\ncoat please")));
        assertThat(System.nanoTime() - t).isGreaterThan(Duration.ofMillis(440).toNanos());
        assertThat(first.calls()).singleElement().satisfies(c -> assertThat(c.args()).isEqualTo(Map.of("maxPrice", 1000)));
        assertThat(m.call(ask("PRODUCT_FINDER", Message.user("coat"), Message.model(first), Message.tools(List.of(new ToolResult("script-0", false, "{}"))))).text()).isEqualTo("{\"text\":\"ok\"}");
        assertThat(m.call(ask("SIZE_HELPER", Message.user("coat"))).text()).contains("테스트 모델");
        assertThat(m.call(ask("PRODUCT_FINDER", Message.user("[앞선 질문] coat\n[지금 2026-12-24 10:00 KST]\nhat"))).calls()).isEmpty();
        assertThat(catchThrowableOfType(AiModelException.class, () -> m.call(ask("X", Message.user("hang")))).kind()).isEqualTo(AiModelException.Kind.TIMEOUT);
    }

    @Test
    @DisplayName("가상 고객: 목록의 첫 행동을 고르고 세 번째 단계에서 끝낸다")
    void customer() throws Exception {
        DemoAiModelClient m = new DemoAiModelClient("");
        assertThat(m.call(ask("VIRTUAL_CUSTOMER", Message.user("Step 1 of 40\n화면\n- a7: Coat\n- a8: Hat"))).text()).contains("a7");
        Reply last = m.call(ask("VIRTUAL_CUSTOMER", Message.user("Step 3 of 40\n- a7: Coat")));
        assertThat(last.text()).contains("done");
        assertThat(last.stop()).isEqualTo(Stop.END);
    }
}
