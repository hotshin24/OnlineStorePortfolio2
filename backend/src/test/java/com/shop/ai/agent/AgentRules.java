package com.shop.ai.agent;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 도구 안의 규칙을 시험에서 부르는 창구 */
public final class AgentRules {

    private AgentRules() {}

    public static List<com.shop.ai.tool.AiTool> styleFacts() { return List.of(new StyleFactTools(null, null).facts()); }

    public static List<Map<String, Object>> urgent(Map<String, Long> counts) { return OperationsTools.urgent(counts); }

    public static List<String> checks(List<Map<String, Object>> rows, Map<String, Object> request, LocalDateTime now) { return PriceTools.checks(rows, request, now); }
}
