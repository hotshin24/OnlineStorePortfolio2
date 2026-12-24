package com.shop.ai.run;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/** AI 기록의 매일 검증 규칙. 시스템 매일 검증(SYS_DAILY_CHECK)이 함께 돌린다. DB 제약이 막지 못해 앱이 지키는 것들이고, 데이터는 고치지 않는다 */
@Component
public class AiDailyChecks {

    public static final List<String> RULES = List.of("AI_CONTENT_OVERDUE", "AI_CONTENT_RETENTION", "AI_WITHDRAWN_MEMBER", "AI_CONVERSATION_OWNER", "AI_CONVERSATION_AGENT", "AI_CHILD_OWNER", "AI_MEMBER_AGENT", "AI_MEMBER_TOOL", "AI_TOOL_LEVEL", "AI_CALL_AFTER_END", "AI_CALL_LEFT_OPEN", "AI_COST_SUM", "AI_DAILY_COST", "AI_ACTIVE_TWICE", "AI_TOOL_CONTACT", "AI_VERSION_NOT_STARTED", "AI_RUN_OVERDUE", "AI_ANSWER_ON_FAILURE",
            "AI_CHILD_OVER_LIMIT", "AI_CHILD_BUDGET", "AI_CHILD_LEFT_OPEN", "AI_CALL_SN_TWICE");

    private final AiCheckMapper mapper;

    AiDailyChecks(AiCheckMapper mapper) { this.mapper = mapper; }

    /** 위반한 실행 번호(대화는 C를 붙임, 하루 비용은 날짜) */
    public List<String> sample(String rule, LocalDate today, int days, int max) { return mapper.find(rule, today.minusDays(days).atStartOfDay(), today, max); }
}
