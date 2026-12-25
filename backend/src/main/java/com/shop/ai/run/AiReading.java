package com.shop.ai.run;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.tool.AiSeen;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 도우미가 자료를 읽었는지 (STB-158 HX-32). 저장된 실행 상태와 도구 호출 기록으로만 정한다: 모델의 말도, 답의 글도 보지 않는다. 그래서 끝난 직후에도, 다시 열어도, AI 관제에서도 같다.
 * 답의 글을 만들었는지(writing)는 다른 상태다.
 *
 * @param state   NOT_READ 조회 도구를 부르지 않음, FAILED 부른 조회가 모두 실패, EMPTY 조회는 끝났고 0건, PARTIAL 일부만 조회, COMPLETE 부른 조회가 모두 성공. 끝나지 않은 실행이면 null
 * @param writing DONE 글이 나옴, FAILED 글을 만들지 못함
 * @param reasons 조회하지 못한 자료와 까닭
 */
public record AiReading(String state, String writing, List<String> reasons) {

    /** 도구 호출 하나. rejection과 failure는 저장된 까닭 코드 */
    public record Call(int sn, String tool, String status, String rejection, String failure, Integer resultCnt, String scopeJson) {
        /** 자료를 보았는가. 번호를 찾지 못한 것은 성공으로 저장되어 있어도 본 것이 아니다 */
        boolean ok() { return "SUCCEEDED".equals(status) && notFound() == null; }

        private String notFound() { return AiSeen.notFound(tool, Objects.requireNonNullElse(resultCnt, 0)); }

        /** 성공했지만 다 보지 못한 까닭 */
        String gap() {
            if (!"SUCCEEDED".equals(status)) return null;
            if (notFound() != null) return notFound();
            if (scopeJson == null || !AiSeen.OWN.containsKey(tool)) return null;
            tools.jackson.databind.JsonNode s = AiRunStore.JSON.readTree(scopeJson);
            return AiSeen.partly(tool, s.path("menus").valueStream().map(tools.jackson.databind.JsonNode::asString).toList(), "ALL".equals(s.path("warehouses").asString("")));
        }
    }

    /** @param runStatus 저장된 실행 상태. 글이 나온 실행은 조회하지 못한 것이 있으면 PARTIALLY_SUCCEEDED로 저장되어 있다 */
    public static AiReading of(String runStatus, List<Call> all) {
        if (runStatus == null || List.of("ACCEPTED", "RUNNING").contains(runStatus)) return null;
        List<Call> calls = all.stream().filter(c -> !"TOOL".equals(c.rejection())).toList();   // 없는 도구를 부른 것은 조회가 아니다
        boolean wrote = runStatus.endsWith("SUCCEEDED");
        // 뒤에 같은 도구로 읽은 것이 있으면 다시 불러 성공한 것으로 본다. 글이 나온 실행은 조건까지 견준 결과가 실행 상태에 있다
        List<Call> missed = calls.stream().filter(c -> !c.ok() && calls.stream().noneMatch(x -> x.ok() && x.sn() > c.sn() && x.tool().equals(c.tool()))).toList();
        if (missed.isEmpty() && runStatus.equals("PARTIALLY_SUCCEEDED")) missed = calls.stream().filter(c -> !c.ok()).toList();
        missed = java.util.stream.Stream.concat(missed.stream(), calls.stream().filter(c -> c.gap() != null)).distinct().sorted(java.util.Comparator.comparingInt(Call::sn)).toList();
        String state = calls.isEmpty() ? "NOT_READ" : calls.stream().noneMatch(Call::ok) ? "FAILED" : runStatus.equals("PARTIALLY_SUCCEEDED") || !wrote && !missed.isEmpty() ? "PARTIAL"
                : calls.stream().filter(Call::ok).allMatch(c -> Objects.requireNonNullElse(c.resultCnt(), 0) == 0) ? "EMPTY" : "COMPLETE";
        return new AiReading(state, wrote ? "DONE" : "FAILED", List.of("FAILED", "PARTIAL").contains(state) ? missed.stream().map(AiReading::why).distinct().toList() : List.of());
    }

    private static final Map<String, String> WHY = Map.of("PERMISSION", "볼 권한 없음", "SCOPE", "담당 범위 밖", "ARGUMENT", "조회 조건이 맞지 않음", "SUBJECT", "로그인이 끝남", "INTERRUPTED", "시간 초과", "BUSY", "차례를 기다리다 넘김");

    private static String why(Call c) { return AiCatalog.TOOL_NAMES.getOrDefault(c.tool(), c.tool()) + " (" + (c.gap() != null ? c.gap() : WHY.getOrDefault(Objects.requireNonNullElse(c.rejection(), Objects.toString(c.failure(), "")), "조회 실패")) + ")"; }
}
