package com.shop.ai.model;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** 모델 업체 호출 자리. 업체가 정해지기 전에는 가짜 구현만 있다. 재시도는 여기서 하지 않고 실행 쪽 한 곳에서만 한다 (5번 R7) */
public interface AiModelClient {

    /** 도구 설명. params는 이름 → JSON 스키마 조각 */
    record ToolSpec(String name, String description, Map<String, Object> params, List<String> required) {}

    record ToolCall(String id, String name, Map<String, Object> args) {}

    record ToolResult(String callId, boolean error, String json) {}

    /** 대화 한 토막: 사람의 질문(text), 모델의 답(text + calls), 도구 결과(results) 가운데 하나 */
    record Message(Role role, String text, List<ToolCall> calls, List<ToolResult> results, @JsonIgnore Turn turn, @JsonIgnore AiImage image) {
        public static Message user(String text) { return user(text, null); }
        /** @param image 붙인 사진, 없으면 null */
        public static Message user(String text, AiImage image) { return new Message(Role.USER, text, List.of(), List.of(), null, image); }
        public static Message model(Reply r) { return new Message(Role.MODEL, r.text(), r.calls(), List.of(), r.turn(), null); }
        public static Message tools(List<ToolResult> results) { return new Message(Role.TOOL, null, List.of(), results, null, null); }
    }

    /**
     * 업체가 준 답의 원래 모양. 생각 블록까지 다음 요청에 그대로 돌려줘야 해서 들고 다닌다. 메모리에만 있고 저장하거나 기록하지 않는다
     * @param tokensUpper 돌려줄 때 입력으로 셀 토큰의 상한
     */
    record Turn(Object vendorValue, long tokensUpper) {
        @Override public String toString() { return "Turn[" + tokensUpper + "]"; }
    }

    /** 설정 버전의 모델 설정. effort가 null이면 모델 기본값. thinkingOff는 끌 수 있는 모델만 */
    record Options(String effort, boolean thinkingOff) {
        public static final Options DEFAULT = new Options(null, false);
    }

    enum Role { USER, MODEL, TOOL }

    /** resultSchema = 마지막 답의 JSON 스키마, 정하지 않으면 null */
    record Request(String agent, String model, String system, List<Message> messages, List<ToolSpec> tools, int maxOutputTokens, Duration timeout, Options options, Map<String, Object> resultSchema) {}

    record Usage(long input, long output, long cacheRead, long cacheWrite) {}

    /** 답이 끝난 까닭. LENGTH는 출력 상한에 걸려 중간에 끊긴 것이라 글이 있어도 답으로 쓰지 않는다 */
    enum Stop { END, TOOL_USE, LENGTH, REFUSED }

    /** requestId·model = 업체가 돌려준 요청 번호와 답한 모델 이름 */
    record Reply(String text, List<ToolCall> calls, Stop stop, Usage usage, String requestId, String model, @JsonIgnore Turn turn) {
        public Reply(String text, List<ToolCall> calls, Stop stop, Usage usage, String requestId, String model) { this(text, calls, stop, usage, requestId, model, null); }
    }

    /** 모델을 한 번 부른다. 호출 스레드가 끊기면 InterruptedException으로 끝나야 한다 */
    Reply call(Request request) throws InterruptedException;
}
