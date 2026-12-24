package com.shop.demo;

import com.shop.ShopApplication;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.service.AdminSessionService;
import com.shop.ai.agent.AiCatalog;
import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.ProductSearchConversation;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchState;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiSubjects;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate;
import com.shop.common.actor.ActorContext;
import com.shop.member.service.MemberGuard;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 상품 찾기의 도구와 단추 계산을 실제 DB로 (4번 세션, 격리 DB 전용). 조건을 바르게 알아듣는 모델이 있다고 보고 그 인자를 넣는다.
 * 그래서 여기서 맞아도 "질문을 알아듣는지"와 답의 글은 확인되지 않는다. HTTP와 상태 토큰도 거치지 않는다. 인자: 걸음 JSON, 결과 JSON Lines
 */
public class VcFinder {
    public static void main(String[] a) throws Exception {
        if (!System.getenv("SHOP_AI_MODEL_MODE").equals("FAKE") || System.getenv("SHOP_AI_ANTHROPIC_API_KEY") != null) throw new IllegalStateException("가짜 모델 환경에서만");
        JsonMapper json = JsonMapper.builder().build();
        try (var ctx = new SpringApplicationBuilder(ShopApplication.class)
                .properties("spring.config.location=classpath:/application.yml", "shop.batch.scheduling.enabled=false", "spring.main.banner-mode=off", "server.port=0")
                .initializers(c -> c.getBeanFactory().registerSingleton("demoTestClassExclude", new DemoOrders.TestClassExclude())).run()) {
            Clock clock = ctx.getBean(Clock.class);
            AiToolGate gate = new AiToolGate(new AiCallPermits(AiEngineLimits.initial(), ctx.getBean(PlatformTransactionManager.class)), ctx.getBean(AdminAuthorization.class),
                    new AiSubjects(ctx.getBean(AdminSessionService.class), ctx.getBean(MemberGuard.class), clock), clock);
            Map<String, AiTool> tools = AiToolGate.index(ctx.getBean(AiCatalog.class).definitions("FAKE").get("PRODUCT_FINDER").tools());
            ProductSearch search = ctx.getBean(ProductSearch.class);
            AiSubject me = VcToolDump.login(ctx.getBean(JdbcTemplate.class), "admin.root");
            List<String> out = new ArrayList<>();
            for (JsonNode flow : json.readTree(Files.readString(Path.of(a[0])))) {
                SearchState state = SearchState.EMPTY;
                String first = "";
                List<Map<String, Object>> steps = new ArrayList<>();
                for (JsonNode x : flow.path("steps")) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    Result r;
                    int candidates = 0;
                    if (x.has("said")) {
                        @SuppressWarnings("unchecked") Map<String, Object> args = json.convertValue(x.path("args"), LinkedHashMap.class);
                        String f = first;
                        args.replaceAll((k, v) -> "$FIRST".equals(v) ? f : v);
                        AiTool.Talk talk = new AiTool.Talk(x.path("said").asString(), state);
                        AiToolGate.Outcome o = ActorContext.callAs(me.actor(), () -> {
                            try { return gate.call(me, tools, "find_products", args, talk); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                        });
                        m.put("summary", o.summary());
                        m.put("rows", o.rows());
                        if (o.denial() != null) {
                            m.put("denial", o.denial().name());
                            steps.add(m);
                            break;
                        }
                        r = ((SearchAnswer.Turn) o.state()).result();
                        candidates = r.hits().size();
                    } else {
                        String act = x.path("act").asString();
                        SearchState s = switch (act) {
                            case "MORE" -> state;
                            case "SORT" -> state.sort(SearchState.Sort.valueOf(x.path("sort").asString()));
                            default -> ProductSearchConversation.apply(state, act, x.path("kind").asString(), x.path("value").isNull() || x.path("value").isMissingNode() ? null : x.path("value").asString());
                        };
                        r = search.search(s, act.equals("MORE"), false, ProductSearch.SHOWN);
                    }
                    List<ProductSearch.Hit> four = r.hits().stream().limit(ProductSearch.SHOWN).toList();
                    SearchAnswer.Search shown = SearchAnswer.search(r, four.stream().map(ProductSearch.Hit::styleNo).toList(), candidates);
                    state = shown.state();
                    if (first.isEmpty() && !four.isEmpty()) first = four.getFirst().styleNo();
                    m.put("hits", four);
                    m.put("search", shown);
                    m.put("choices", SearchAnswer.offered(r));
                    steps.add(m);
                }
                out.add(json.writeValueAsString(Map.of("id", flow.path("id").asString(), "steps", steps)));
            }
            Files.write(Path.of(a[1]), out);
        }
    }
}
