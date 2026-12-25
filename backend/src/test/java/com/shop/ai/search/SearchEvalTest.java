package com.shop.ai.search;

import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.SearchState.Kind;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 평가의 입구 (STB-131): 데모 상품이 든 실제 MySQL에서 방법마다 앞의 20개를 build/test-results/test/search_eval_*.json에 적는다. 점수는 tools/search_eval/metrics.py가 셈한다.
 * 질문은 조율용 24개뿐이다. 여기서는 품질을 판정하지 않고, 차례만 바뀌고 상품이 바뀌지 않는지만 본다.
 */
@SpringBootTest
@DirtiesContext
@Import({com.shop.TestcontainersConfiguration.class, SearchEvalTest.Config.class})
class SearchEvalTest {

    private static final int K = 20, REPEAT = 30;

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary Clock evalClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(LocalDateTime.of(2026, 12, 25, 12, 0).atZone(kst).toInstant(), kst);
        }
    }

    @Autowired ProductQueryService products;
    @Autowired DataSource db;

    @Test
    @DisplayName("조율용 질문 24개를 데모 상품에서 찾아 방법마다의 차례를 적는다. 방법이 달라도 찾은 상품과 수는 같다")
    void write() throws Exception {
        demo();
        ProductSearch search = new ProductSearch(products);
        Map<String, HitOrder> methods = new LinkedHashMap<>();
        methods.put("newest", (w, d) -> new double[d.size()]);
        methods.put("words", new WordOrder());
        Map<String, Map<String, List<String>>> out = new LinkedHashMap<>();
        Map<String, double[]> took = new LinkedHashMap<>();
        methods.keySet().forEach(m -> { out.put(m, new LinkedHashMap<>()); took.put(m, new double[0]); });
        double[] read = {};
        JsonMapper json = JsonMapper.builder().build();
        for (JsonNode q : json.readTree(Files.readString(Path.of("../tools/search_eval/tune.json")))) {
            SearchState s = state(q.path("cond"));
            List<Hit> hits = null;
            for (int i = 0; i < REPEAT; i++) {
                long t = System.nanoTime();
                hits = search.search(s, false, false, Integer.MAX_VALUE).hits();
                read = add(read, t);
            }
            for (Map.Entry<String, HitOrder> m : methods.entrySet()) {
                List<Hit> ranked = hits;
                for (int i = 0; i < REPEAT; i++) {
                    long t = System.nanoTime();
                    ranked = ProductSearch.ranked(hits, q.path("q").asString(), m.getValue());
                    took.put(m.getKey(), add(took.get(m.getKey()), t));
                }
                assertThat(ranked).as(q.path("id").asString() + " " + m.getKey()).containsExactlyInAnyOrderElementsOf(hits);
                out.get(m.getKey()).put(q.path("id").asString(), ranked.stream().map(Hit::styleNo).limit(K).toList());
            }
            System.out.println("EVAL_COUNT " + q.path("id").asString() + " " + hits.size());
            for (String no : q.path("rel").propertyNames()) if (hits.stream().noneMatch(h -> h.styleNo().equals(no))) System.out.println("EVAL_MISSING " + q.path("id").asString() + " " + no);   // 정답은 고치지 않는다: 모든 방법에서 똑같이 빠진다
            out.forEach((m, x) -> System.out.println("EVAL_JSON " + m + " " + q.path("id").asString() + " " + json.writeValueAsString(x.get(q.path("id").asString()))));
        }
        Path dir = Files.createDirectories(Path.of("build/test-results/test"));
        for (Map.Entry<String, Map<String, List<String>>> e : out.entrySet()) Files.writeString(dir.resolve("search_eval_" + e.getKey() + ".json"), json.writeValueAsString(e.getValue()));
        System.out.println("EVAL_MS 조건 거르기와 DB 읽기 " + spread(read));
        took.forEach((m, t) -> System.out.println("EVAL_MS 차례 " + m + " " + spread(t)));
    }

    /** 데모 상품을 넣는다. 테스트 데이터가 없는 빈 DB여야 한다 */
    private void demo() throws Exception {
        try (Connection c = db.getConnection(); Statement st = c.createStatement()) {
            for (String line : Files.readAllLines(Path.of("../db/demo/demo.sql"))) {
                String t = line.strip();
                if (!t.isEmpty() && !t.startsWith("--")) st.execute(t.endsWith(";") ? t.substring(0, t.length() - 1) : t);
            }
            st.execute("SET FOREIGN_KEY_CHECKS = 1");
            if (!c.getAutoCommit()) c.commit();
        }
    }

    private static SearchState state(JsonNode cond) {
        SearchState s = SearchState.EMPTY;
        for (Map.Entry<String, JsonNode> e : cond.properties()) {
            Kind k = switch (e.getKey()) { case "BELOW" -> Kind.PRICE_BELOW; case "UPTO" -> Kind.MAX_PRICE; default -> Kind.valueOf(e.getKey()); };
            s = s.set(k, List.of(e.getValue().asString().split(",")), true);
        }
        return s;
    }

    private static double[] add(double[] a, long from) {
        double[] b = Arrays.copyOf(a, a.length + 1);
        b[a.length] = (System.nanoTime() - from) / 1e6;
        return b;
    }

    private static String spread(double[] ms) {
        double[] s = ms.clone();
        Arrays.sort(s);
        return String.format("p50 %.2fms p95 %.2fms (%d번)", s[s.length / 2], s[(int) (s.length * 0.95)], s.length);
    }
}
