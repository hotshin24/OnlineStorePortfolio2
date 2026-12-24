package com.shop.ai.model;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 비용 없이 화면과 흐름을 볼 때 쓰는 가짜 모델. 인자 없이 부를 수 있는 도구를 셋까지 부른 뒤, 받은 자료를 표로 가리키는 답을 준다. 값은 모두 실제 조회 결과다 */
public class DemoAiModelClient implements AiModelClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Override
    public Reply call(Request r) throws InterruptedException {
        Thread.sleep(400);
        Usage usage = new Usage(900, 120, 0, 0);
        if (r.messages().size() == 1) {
            List<ToolCall> calls = r.tools().stream().filter(t -> t.required().isEmpty()).limit(3).map(t -> new ToolCall("demo-" + t.name(), t.name(), Map.of())).toList();
            if (!calls.isEmpty()) return new Reply(null, calls, Stop.TOOL_USE, usage, "demo", "demo");
        }
        List<Map<String, Object>> tables = new ArrayList<>();
        Message last = r.messages().getLast();
        if (last.results() != null) for (ToolResult t : last.results()) {
            JsonNode n = JSON.readTree(t.json()), rows = n.path("rows");
            if (rows.isEmpty()) continue;
            List<String> columns = rows.get(0).propertyNames().stream().filter(c -> !c.equals("i")).limit(5).toList();
            tables.add(Map.of("ref", n.path("ref").asString(), "title", "", "columns", columns, "rows", rows.valueStream().limit(5).map(x -> x.path("i").asInt()).toList()));
        }
        String text = tables.isEmpty() ? "가짜 모델의 답입니다. 보여 줄 자료가 없습니다." : "가짜 모델의 답입니다. 아래 표는 실제로 조회한 자료입니다.";
        return new Reply(JSON.writeValueAsString(Map.of("text", text, "tables", tables)), List.of(), Stop.END, usage, "demo", "demo");
    }
}
