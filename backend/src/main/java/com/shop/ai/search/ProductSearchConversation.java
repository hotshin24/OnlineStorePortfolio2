package com.shop.ai.search;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.run.AiConversationState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.tool.AiSubject;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 상품 찾기 대화의 상태를 열고 이어 간다 (AI-108 B, AI-110 A). DB와 모델을 부르지 않는다 */
@Component
public class ProductSearchConversation implements AiConversationState {

    private static final JsonMapper JSON = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    private static final java.util.Set<String> AGENTS = java.util.Set.of("PRODUCT_FINDER", "VOICE_SHOPPING", "IMAGE_PRODUCT_FINDER");

    private final SearchTokens tokens;

    public ProductSearchConversation(SearchTokens tokens) { this.tokens = tokens; }

    @Override public boolean supports(String agentCd) { return AGENTS.contains(agentCd); }

    @Override
    public SearchState open(Opening o) {
        SearchState s = saved(o.lastAnswer());
        if (o.stateToken() != null) {
            SearchTokens.Opened t;
            try {
                t = tokens.open(new SearchTokens.Owner(o.member().memberId(), o.member().deviceId()), o.stateToken(), o.now());
            } catch (SearchTokens.Rejected e) {
                throw new Refused("토큰");
            }
            // 다른 탭에서 새로 물었으면 거절한다: 고객이 바꾼 필수 조건이 조용히 사라지지 않게
            if (!t.conversationNo().equals(o.conversationNo()) || !t.runNo().equals(o.lastRunNo())) throw new Refused("바탕 답");
            s = t.state();
        }
        return o.choice() == null ? s : choose(s, o.lastAnswer(), o.choice());
    }

    /** 고객이 누른 단추. 만들 때의 조건과 지금 조건이 같아야 한다. TEXT는 뜻을 새로 읽어야 해서 상태를 바꾸지 않는다 */
    public static SearchState choose(SearchState s, JsonNode lastAnswer, JsonNode option) {
        if (!s.conditionHash().equals(lastAnswer.path("choices").path("conditionHash").asString(""))) throw new Refused("조건");
        String kind = option.path("kind").asString("");
        if (kind.equals("TEXT")) return s;
        return apply(s, option.path("op").asString(""), kind, option.path("value").isNull() ? null : option.path("value").asString(null));
    }

    /** 고객이 직접 바꾼 조건. 새 값은 필수다 */
    public static SearchState apply(SearchState s, String op, String kind, String value) {
        try {
            Kind k = Kind.valueOf(kind);
            return switch (op) {
                case "SET" -> s.set(k, List.of(value), true, SearchState.Source.CHOICE);
                case "REMOVE" -> s.remove(k, value).has(k) ? s.remove(k, value) : s.remove(k, value).waive(k);
                default -> throw new Refused("하는 일");
            };
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new Refused("조건 값");
        }
    }

    public static SearchState saved(JsonNode answer) {
        if (answer == null || !answer.path("search").isObject()) return SearchState.EMPTY;
        try {
            SearchState s = JSON.treeToValue(answer.path("search"), SearchAnswer.Search.class).state();
            return answer.path("imageFeatures").isObject() ? s.fromPhoto() : s;
        } catch (JacksonException | IllegalArgumentException e) {
            return SearchState.EMPTY;   // 옛 모양의 답
        }
    }

    /** 새로 찾지 않은 답("두 번째 거 소재가 뭐야?")에도 조건, 본 상품, 뺀 상품을 이어 적는다 */
    @Override
    public AiAnswer keep(Object state, AiAnswer a) {
        if (a.search() != null || !(state instanceof SearchState s)) return a;
        return new AiAnswer(a.text(), a.tables(), a.links(), a.checkPoints(), a.drafts(), a.products(), a.sources(), a.missingParts(), SearchAnswer.carried(s, a.products().stream().map(AiAnswer.Product::styleNo).toList()),
                a.choices() == null ? null : new SearchAnswer.Choices(a.choices().question(), a.choices().options(), s.conditionHash()), a.actions(), a.pending(), a.imageFeatures(), a.outfit(), a.meeting(), a.picks());
    }

    @Override public String note(Object state) { return state instanceof SearchState s ? s.describe() : ""; }

    @Override public boolean shown(Object state, String styleNo) { return state instanceof SearchState s && s.shown().contains(styleNo); }

    @Override
    public void present(AiSubject.Member member, String conversationNo, String runNo, LocalDateTime expiresAt, Map<String, Object> answer) {
        if (!(answer.get("search") instanceof Map<?, ?> m)) return;
        @SuppressWarnings("unchecked")
        Map<String, Object> search = (Map<String, Object>) m;
        SearchState now = saved(JSON.valueToTree(answer));
        if (search.get("conditions") instanceof List<?> shown && shown.size() == now.conditions().size()) for (int i = 0; i < shown.size(); i++) if (shown.get(i) instanceof Map<?, ?> c) {   // 화면에도 같은 출처를
            @SuppressWarnings("unchecked")
            Map<String, Object> cond = (Map<String, Object>) c;
            SearchState.Source from = now.conditions().get(i).source();
            cond.put("source", from == null ? null : from.name());
        }
        search.put("stateToken", tokens.seal(new SearchTokens.Owner(member.memberId(), member.deviceId()), new SearchTokens.Opened(conversationNo, runNo, expiresAt, now)));
    }
}
