package com.shop.ai.search;

import com.shop.ai.run.AiConversationState.Refused;
import com.shop.ai.run.AiRunService;
import com.shop.ai.run.AiRunService.LastAnswer;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.SearchState.Sort;
import com.shop.ai.tool.AiSubject;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 고객이 누르는 더 보기, 정렬, 조건 바꾸기 (AI-108 B). 모델을 부르지 않고 아무것도 저장하지 않는다.
 * 상품, 가격, 재고, 노출은 누를 때마다 다시 읽는다.
 */
@Service
public class ProductSearchDesk {

    /** 화면에 더 보기와 조건 줄이 있는 도우미 */
    private static final java.util.Set<String> AGENTS = java.util.Set.of("PRODUCT_FINDER", "IMAGE_PRODUCT_FINDER");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** 회원마다 1분에. ponytail: 서버 메모리에서 센다. 서버가 둘이면 합쳐 두 배까지 된다 */
    static final int PER_MINUTE = 60;

    /**
     * @param stateToken 마지막으로 받은 상태
     * @param choice     마지막 답의 단추를 눌렀을 때. 아니면 action
     * @param action     MORE, SORT, SET, REMOVE
     * @param agentCd    어느 도우미의 답인지. 비우면 상품 찾기
     */
    public record Request(String stateToken, AiRunService.Choice choice, String action, String kind, String value, String sort, String agentCd) {
        public Request(String stateToken, AiRunService.Choice choice, String action, String kind, String value, String sort) { this(stateToken, choice, action, kind, value, sort, null); }
    }

    public record Response(List<Map<String, Object>> products, Map<String, Object> search, SearchAnswer.Choices choices) {}

    private record Minute(long minute, int count) {}

    private final AiRunService runs;
    private final SearchTokens tokens;
    private final ProductSearch search;
    private final ProductQueryService products;
    private final Clock clock;
    private final Map<Long, Minute> counts = new ConcurrentHashMap<>();

    public ProductSearchDesk(AiRunService runs, SearchTokens tokens, ProductSearch search, ProductQueryService products, Clock clock) {
        this.runs = runs;
        this.tokens = tokens;
        this.search = search;
        this.products = products;
        this.clock = clock;
    }

    public Response search(AiSubject.Member me, SalesChannel channel, Request q) {
        String agent = q.agentCd() == null ? "PRODUCT_FINDER" : q.agentCd();
        if (!AGENTS.contains(agent)) throw invalid();
        runs.requireSignedIn(me, agent);
        limit(me.memberId());
        SearchTokens.Owner owner = new SearchTokens.Owner(me.memberId(), me.deviceId());
        SearchTokens.Opened t;
        SearchState s;
        boolean more = q.choice() == null && "MORE".equals(q.action());
        try {
            t = tokens.open(owner, q.stateToken(), LocalDateTime.now(clock));
            LastAnswer last = runs.lastAnswer(me, agent, t.conversationNo());
            if (!last.runNo().equals(t.runNo())) throw new Refused("바탕 답");   // 다른 탭에서 새로 물었다
            s = q.choice() != null ? choose(t.state(), last, q.choice()) : change(t.state(), q);
        } catch (SearchTokens.Rejected | Refused e) {
            throw new BusinessException(ErrorCode.AI_STATE_CHANGED, "Your results have changed. Please check the latest answer and try again.");
        }
        Result r = search.search(s, more, false, ProductSearch.SHOWN);
        Map<String, Hit> hits = new LinkedHashMap<>();
        r.hits().forEach(h -> hits.put(h.styleNo(), h));
        List<Map<String, Object>> cards = products.cards(channel, List.copyOf(hits.keySet())).stream().map(c -> card(c, hits.get(c.styleNo))).toList();
        SearchAnswer.Search shown = SearchAnswer.search(r, cards.stream().map(c -> (String) c.get("styleNo")).toList(), 0);
        @SuppressWarnings("unchecked")
        Map<String, Object> m = JSON.convertValue(shown, LinkedHashMap.class);
        m.put("stateToken", tokens.seal(owner, new SearchTokens.Opened(t.conversationNo(), t.runNo(), t.expiresAt(), shown.state())));
        return new Response(cards, m, SearchAnswer.offered(r));
    }

    private static SearchState choose(SearchState s, LastAnswer last, AiRunService.Choice c) {
        if (!last.runNo().equals(c.runNo())) throw new Refused("단추");
        for (JsonNode o : last.answer().path("choices").path("options")) if (o.path("optionNo").asInt(0) == c.optionNo()) {
            if (o.path("kind").asString("").equals("TEXT")) throw invalid();   // 뜻을 새로 읽어야 하는 단추는 질문 접수로 온다
            return ProductSearchConversation.choose(s, last.answer(), o);
        }
        throw new Refused("단추");
    }

    private static SearchState change(SearchState s, Request q) {
        try {
            return switch (q.action() == null ? "" : q.action()) {
                case "MORE" -> s;
                case "SORT" -> s.sort(Sort.valueOf(q.sort()));
                case "SET", "REMOVE" -> ProductSearchConversation.apply(s, q.action(), q.kind(), q.value());
                default -> throw invalid();
            };
        } catch (IllegalArgumentException | NullPointerException | Refused e) {   // 고객 화면이 만들 수 없는 값
            throw invalid();
        }
    }

    private static Map<String, Object> card(ProductCard c, Hit h) {
        @SuppressWarnings("unchecked")
        Map<String, Object> m = JSON.convertValue(c, LinkedHashMap.class);
        m.put("colorCd", h.colorCd());
        m.put("liningOnly", h.liningOnly());
        return m;
    }

    private void limit(long memberId) {
        long now = clock.instant().getEpochSecond() / 60;
        if (counts.size() > 10_000) counts.values().removeIf(x -> x.minute < now);
        if (counts.merge(memberId, new Minute(now, 1), (a, b) -> a.minute == now ? new Minute(now, a.count + 1) : b).count > PER_MINUTE)
            throw new BusinessException(ErrorCode.AI_LIMITED, "Too many requests. Please try again in a minute.");
    }

    private static BusinessException invalid() { return new BusinessException(ErrorCode.AI_INPUT_INVALID, "Please check the filter and try again."); }
}
