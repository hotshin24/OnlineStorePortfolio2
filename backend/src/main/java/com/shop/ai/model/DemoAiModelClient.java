package com.shop.ai.model;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 비용 없이 화면과 흐름을 볼 때 쓰는 가짜 모델. 인자 없이 부를 수 있는 도구를 셋까지 부른 뒤, 받은 자료를 표로 가리키는 답을 준다. 값은 모두 실제 조회 결과다.
 * 가상 고객이면 목록의 첫 행동을 고르고 세 번째 단계에서 끝낸다.
 * <p>대본 파일을 주면 맞는 첫 줄대로 답한다. 파일은 서버 설정으로만 정하고 부를 때마다 다시 읽는다. 모양은 JSON 배열:
 * {@code {"agent", "contains"(마지막 질문에 든 글), "tools"[{"name","args"}](첫 차례에 부를 도구), "reply"(마지막 답 객체나 글), "delayMs"(늦게 답함), "silent"(답하지 않음)}}
 */
public class DemoAiModelClient implements AiModelClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final String script;

    public DemoAiModelClient(String script) { this.script = script == null || script.isBlank() ? null : script; }

    @Override
    public Reply call(Request r) throws InterruptedException {
        Thread.sleep(400);
        Usage usage = new Usage(900, 120, 0, 0);
        if (r.agent().equals("VOICE_SHOPPING")) return DemoVoiceShopping.call(r, usage);
        JsonNode line = line(r);
        if (line != null) {
            if (line.path("silent").asBoolean(false)) {
                Thread.sleep(r.timeout());
                throw new AiModelException(AiModelException.Kind.TIMEOUT);
            }
            Thread.sleep(Math.min(line.path("delayMs").asLong(0), r.timeout().toMillis()));
            if (r.messages().size() == 1 && !line.path("tools").isEmpty()) {
                List<ToolCall> calls = new ArrayList<>();
                for (JsonNode t : line.path("tools")) {
                    @SuppressWarnings("unchecked") Map<String, Object> args = t.has("args") ? JSON.convertValue(t.path("args"), Map.class) : Map.of();
                    calls.add(new ToolCall("script-" + calls.size(), t.path("name").asString(), args));
                }
                return new Reply(null, calls, Stop.TOOL_USE, usage, "demo", "demo");
            }
            if (line.has("reply")) return new Reply(line.path("reply").isString() ? line.path("reply").asString() : line.path("reply").toString(), List.of(), Stop.END, usage, "demo", "demo");
        }
        if (r.agent().equals("VIRTUAL_CUSTOMER")) return new Reply(JSON.writeValueAsString(action(r.messages().getFirst().text())), List.of(), Stop.END, usage, "demo", "demo");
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
        if (has(r, "looks")) {
            JsonNode row = JSON.readTree(r.messages().getFirst().text()).path("rows").path(0);
            return new Reply(JSON.writeValueAsString(Map.of("looks", List.of(Map.of("line", "A", "kind", row.has("word") ? "EVIDENCE" : row.has("item") ? "FILL" : "PRICE")))), List.of(), Stop.END, usage, "demo", "demo");
        }
        if (has(r, "picks")) return new Reply(JSON.writeValueAsString(Map.of("picks", List.of(), "tables", tables.stream().map(t -> Map.of("ref", t.get("ref"), "columns", t.get("columns"), "rows", t.get("rows"))).toList())), List.of(), Stop.END, usage, "demo", "demo");
        String text = tables.isEmpty() ? "테스트 모델의 답입니다. 보여 줄 자료가 없습니다." : "테스트 모델의 답입니다. 아래 표는 실제로 조회한 자료입니다.";
        return new Reply(JSON.writeValueAsString(Map.of("text", text, "tables", tables)), List.of(), Stop.END, usage, "demo", "demo");
    }

    /** 글을 쓰지 않는 도우미 (AI-141 B). 무엇을 고를지는 대본으로 정하고, 대본이 없으면 표만 준다 */
    private static boolean has(Request r, String key) { return r.resultSchema() != null && r.resultSchema().get("properties") instanceof Map<?, ?> m && m.containsKey(key); }

    private JsonNode line(Request r) {
        if (script == null) return null;
        for (JsonNode l : JSON.readTree(Path.of(script).toFile()))
            if ((!l.has("agent") || l.path("agent").asString().equals(r.agent())) && question(r.messages().getFirst().text()).contains(l.path("contains").asString(""))) return l;
        return null;
    }

    /** 앞선 질문과 답, 붙인 자료를 뺀 이번 질문 */
    private static String question(String prompt) {
        int at = prompt.lastIndexOf("[지금 ");
        return at < 0 ? prompt : prompt.substring(prompt.indexOf('\n', at) + 1);
    }

    private static Map<String, Object> action(String input) {
        List<String> ids = input.lines().filter(l -> l.startsWith("- ") && l.contains(": ")).map(l -> l.substring(2, l.indexOf(": "))).toList();
        return Map.of("action", input.startsWith("Step 1 ") || input.startsWith("Step 2 ") ? ids.isEmpty() ? "done" : ids.getFirst() : "done", "reason", "테스트 모델");
    }
}
