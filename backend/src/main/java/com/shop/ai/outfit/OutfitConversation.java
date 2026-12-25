package com.shop.ai.outfit;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.run.AiConversationState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.tool.AiSubject;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 코디 대화의 상태를 열고 이어 간다. 상태는 마지막 답에 저장한 것만 쓰고 화면이 보낸 토큰은 받지 않는다 */
@Component
public class OutfitConversation implements AiConversationState {

    public static final String AGENT = "STYLIST";

    private final Outfits outfits;

    public OutfitConversation(Outfits outfits) { this.outfits = outfits; }

    @Override public boolean supports(String agentCd) { return AGENT.equals(agentCd); }

    @Override
    public OutfitState open(Opening o) {
        if (o.stateToken() != null) throw new Refused("토큰을 쓰지 않는다");
        OutfitState s = saved(o.lastAnswer()).notApplied(List.of());
        if (o.choice() == null) return s;
        String kind = o.choice().path("kind").asString(""), op = o.choice().path("op").asString(""), value = o.choice().path("value").asString("");
        try {
            return switch (op + " " + kind) {
                case "SET GENDER" -> {
                    if (!Kind.GENDER.accepts(value)) throw new Refused("단추");
                    yield s.gender(value);
                }
                case "SET MAX_PRICE" -> s.budget(Long.valueOf(value), false);
                case "SET ANY_GENDER" -> {
                    if (!OutfitState.PARTS.containsKey(value)) throw new Refused("단추");
                    yield s.anyGender(value);
                }
                case "REMOVE PART" -> s.parts(s.parts().stream().filter(p -> !p.equals(value)).toList());
                case "SET PRICE_BELOW" -> s.budget(Long.parseLong(value) - 1, true);
                default -> s;   // 나머지는 단추의 글이 질문으로 가고 모델이 도구에 준다
            };
        } catch (IllegalArgumentException e) {
            throw new Refused("단추");
        }
    }

    static OutfitState saved(JsonNode answer) {
        if (answer == null || !answer.path("outfit").isObject()) return OutfitState.EMPTY;
        try {
            return Outfits.JSON.treeToValue(answer.path("outfit"), OutfitState.class).carried();
        } catch (JacksonException | IllegalArgumentException e) {
            return OutfitState.EMPTY;
        }
    }

    /** 이번에 코디를 새로 만들지 않은 답에도 이어 적는다 */
    @Override public AiAnswer keep(Object state, AiAnswer a) { return a.outfit() != null || !(state instanceof OutfitState s) || s.equals(OutfitState.EMPTY) ? a : a.withOutfit(s.carried()); }

    @Override public String note(Object state) { return state instanceof OutfitState s ? s.describe() : ""; }

    @Override public boolean shown(Object state, String styleNo) { return state instanceof OutfitState s && s.now().stream().anyMatch(i -> i.styleNo().equals(styleNo)); }

    /** 볼 때마다 지금의 가격과 재고로 채운다. 이 답에서 고른 코디가 아니면 보이지 않는다 */
    @Override
    public void present(AiSubject.Member member, String conversationNo, String runNo, LocalDateTime expiresAt, Map<String, Object> answer) {
        OutfitState s = saved(Outfits.JSON.valueToTree(answer));
        boolean current = answer.remove("outfit") instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get("current"));
        if (current && !s.now().isEmpty()) answer.put("outfit", outfits.view(s));
        if (!s.notApplied().isEmpty()) answer.put("notApplied", s.notApplied());   // 코디가 없는 답(성별을 묻거나 예산을 넘음)에도 보인다
    }
}
