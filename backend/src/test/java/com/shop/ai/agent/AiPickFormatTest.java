package com.shop.ai.agent;

import com.shop.ai.answer.AiPhrases;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AiPickFormatTest {

    @Test
    @DisplayName("답의 모양에 글을 쓸 칸이 없고, 고를 코드는 목록의 것뿐이다. 지시문에 코드마다의 때가 있다")
    void format() {
        AiPhrases p = new AiPhrases() {
            @Override public List<Item> items() { return List.of(new Item("STATE", "지금 상태", "상태를 물을 때", true), new Item("HUMAN", "결정", "승인해도 되는지 물을 때", false)); }
            @Override public String write(Pick x, Outcome o) { return null; }
            @Override public List<String> checkPoints(Map<String, Outcome> e) { return List.of(); }
        };
        var shape = JsonMapper.builder().build().valueToTree(AiCatalog.pickResult(p));
        assertThat(shape.path("properties").propertyNames()).containsExactlyInAnyOrder("picks", "tables", "links");
        assertThat(shape.path("properties").path("picks").path("items").path("properties").path("item").path("enum").toString()).isEqualTo("[\"STATE\",\"HUMAN\"]");
        assertThat(shape.toString()).doesNotContain("title", "text", "checkPoints");
        assertThat(AiCatalog.pickFormat(p)).contains("- STATE: 상태를 물을 때\n", "- HUMAN: 승인해도 되는지 물을 때 (ref는 null)");
    }
}
