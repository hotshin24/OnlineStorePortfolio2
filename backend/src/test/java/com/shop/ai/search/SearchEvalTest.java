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
    @org.junit.jupiter.api.condition.DisabledIf("hiddenReady")
    @DisplayName("조율용 질문 24개를 데모 상품에서 찾아 방법마다의 차례를 적는다. 방법이 달라도 찾은 상품과 수는 같다")
    void write() throws Exception {
        demo();
        cpu();
        ProductSearch search = new ProductSearch(products);
        Map<String, HitOrder> methods = new LinkedHashMap<>();
        methods.put("newest", (w, d) -> new double[d.size()]);
        methods.put("words", new WordOrder());
        meaning(methods, ProductSearch.docs(search.search(SearchState.EMPTY, false, false, Integer.MAX_VALUE).hits()));
        Map<String, Map<String, List<String>>> out = new LinkedHashMap<>();
        Map<String, double[]> took = new LinkedHashMap<>();
        methods.keySet().forEach(m -> { out.put(m, new LinkedHashMap<>()); took.put(m, new double[0]); });
        double[] read = {};
        JsonMapper json = JsonMapper.builder().build();
        JsonNode wishes = json.readTree(Files.readString(Path.of("../tools/search_eval/wishes_v2.json")));   // 실제 찾기처럼 AI가 넘길 짧은 영어 말로 잰다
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
                for (int i = 0; i < (m.getKey().contains("_rerank-") ? 5 : REPEAT); i++) {
                    long t = System.nanoTime();
                    ranked = ProductSearch.ranked(hits, wishes.path(q.path("id").asString()).asString(), m.getValue());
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
        open.forEach(MeaningOrder::close);
        System.out.println("EVAL_MS 조건 거르기와 DB 읽기 " + spread(read));
        took.forEach((m, t) -> System.out.println("EVAL_MS 차례 " + m + " " + spread(t)));
    }

    /**
     * 숨긴 질문의 한 번뿐인 시험. 파일은 돌리는 날에만 넣고, 번호·조건·짧은 영어 말만 있다. 질문의 글과 정답은 없고 출력에도 번호와 품번만 남는다.
     * 방식은 미리 정한 하나이고, 지금 방식과 낱말은 견주는 기준이다 (4번, 2026-12-25: 의미만, 줄이지 않은 bge-m3. 8비트는 CPU에 따라 답이 달라 뺌)
     */
    @Test
    @org.junit.jupiter.api.condition.EnabledIf("hiddenReady")
    @DisplayName("숨긴 질문: 정해 둔 방식 하나와 기준 둘(지금, 낱말)의 앞 20개만 적는다")
    void hidden() throws Exception {
        demo();
        cpu();
        ProductSearch search = new ProductSearch(products);
        JsonMapper json = JsonMapper.builder().build();
        Map<String, List<String>> now = new LinkedHashMap<>(), chosen = new LinkedHashMap<>(), words = new LinkedHashMap<>();
        TextEmbedder e = TextEmbedder.open(Path.of(System.getenv("SHOP_AI_MODELS_DIR")), "bge-m3", 2);
        try (MeaningOrder m = new MeaningOrder(() -> e, new FileVectorStore(null), 0)) {
            List<HitOrder.Doc> docs = ProductSearch.docs(search.search(SearchState.EMPTY, false, false, Integer.MAX_VALUE).hits());
            assertThat(m.prepare(docs)).isEqualTo(docs.size());
            for (JsonNode q : json.readTree(Files.readString(HIDDEN))) {
                String id = q.path("id").asString(), wish = q.path("wish").asString();
                assertThat(q.propertyNames()).as(id + ": 질문의 글과 정답을 넣지 않는다").containsExactlyInAnyOrder("id", "cond", "wish");
                assertThat(wish).as(id).isNotBlank();
                List<Hit> hits = search.search(state(q.path("cond")), false, false, Integer.MAX_VALUE).hits();
                // ranked()는 실패하면 지금 차례를 돌려주므로 점수를 먼저 셈해 조용한 실패를 막는다
                assertThat(m.scores(wish, ProductSearch.docs(hits))).as(id).hasSize(hits.size());
                List<Hit> ranked = ProductSearch.ranked(hits, wish, m);
                assertThat(ranked).as(id).containsExactlyInAnyOrderElementsOf(hits);
                now.put(id, hits.stream().map(Hit::styleNo).limit(K).toList());
                words.put(id, ProductSearch.ranked(hits, wish, new WordOrder()).stream().map(Hit::styleNo).limit(K).toList());   // 기준으로 함께 적음
                chosen.put(id, ranked.stream().map(Hit::styleNo).limit(K).toList());
            }
        }
        Path dir = Files.createDirectories(Path.of("build/test-results/test"));
        Files.writeString(dir.resolve("hidden_newest.json"), json.writeValueAsString(now));
        Files.writeString(dir.resolve("hidden_words.json"), json.writeValueAsString(words));
        Files.writeString(dir.resolve("hidden_meaning_bge-m3.json"), json.writeValueAsString(chosen));
    }

    private static final Path HIDDEN = Path.of("../tools/search_eval/hidden_run.json");

    static boolean hiddenReady() { return Files.exists(HIDDEN); }

    private final List<MeaningOrder> open = new java.util.ArrayList<>();

    /** SHOP_AI_MODELS_DIR에 받아 둔 모델마다 의미 점수만 쓰는 방법과 낱말 점수를 합친 방법을 더하고, 여는 시간·벡터 만드는 시간·메모리·CPU·파일 크기를 찍는다. 폴더가 없으면 아무것도 더하지 않는다 */
    private void meaning(Map<String, HitOrder> methods, List<HitOrder.Doc> docs) throws Exception {
        String dir = System.getenv("SHOP_AI_MODELS_DIR");
        if (dir == null || dir.isBlank()) return;
        try (var list = Files.list(Path.of(dir))) {
            for (Path p : list.filter(Files::isDirectory).sorted().toList()) {
                String name = p.getFileName().toString();
                if (name.startsWith("rerank-")) continue;
                long rss = rssKb(), t = System.nanoTime();
                TextEmbedder e = TextEmbedder.open(Path.of(dir), name, 2);
                double openMs = (System.nanoTime() - t) / 1e6;
                double[] doc = {}, query = {};
                for (HitOrder.Doc d : docs) { t = System.nanoTime(); e.passage(d.text()); doc = add(doc, t); }
                long cpu = cpuNanos(), wall = System.nanoTime();
                for (int i = 0; i < 200; i++) { t = System.nanoTime(); e.query("비 오는 날 입을 가벼운 겉옷 " + i); query = add(query, t); }
                double cores = (double) (cpuNanos() - cpu) / (System.nanoTime() - wall);
                Path file = Files.createTempFile("vec", ".bin");
                Files.delete(file);
                MeaningOrder m = new MeaningOrder(() -> e, new FileVectorStore(file), 0);
                assertThat(m.prepare(docs)).isEqualTo(docs.size());
                assertThat(m.prepare(docs)).as("글이 그대로면 다시 만들지 않는다").isZero();
                System.out.printf("EVAL_MODEL %s 열기 %.0fms 메모리 +%dMB 상품 %d개 벡터 파일 %dKB CPU 코어 %.2f개%n", name, openMs, (rssKb() - rss) / 1024, docs.size(), Files.size(file) / 1024, cores);
                System.out.println("EVAL_MS 상품 글 하나 " + name + " " + spread(doc));
                System.out.println("EVAL_MS 고객 글 하나 " + name + " " + spread(query));
                open.add(m);
                methods.put("meaning_" + name, m);
                methods.put("hybrid_" + name, new RankFusion(List.of(new WordOrder(), m)));
            }
        }
        // 재정렬은 8비트 임베딩으로 합친 차례의 앞 5, 10, 20개에
        try (var list = Files.list(Path.of(dir))) {
            for (Path p : list.filter(x -> x.getFileName().toString().startsWith("rerank-")).sorted().toList()) {
                String name = p.getFileName().toString();
                long rss = rssKb(), t = System.nanoTime();
                LocalModel m = LocalModel.open(Path.of(dir), name, 512, 2);
                double openMs = (System.nanoTime() - t) / 1e6;
                double[] one = {};
                long cpu = cpuNanos(), wall = System.nanoTime();
                for (HitOrder.Doc d : docs) { t = System.nanoTime(); m.run("비 오는 날 입을 가벼운 겉옷", d.text(), "logits"); one = add(one, t); }
                System.out.printf("EVAL_MODEL %s 열기 %.0fms 메모리 +%dMB CPU 코어 %.2f개%n", name, openMs, (rssKb() - rss) / 1024, (double) (cpuNanos() - cpu) / (System.nanoTime() - wall));
                System.out.println("EVAL_MS 상품 하나 재정렬 " + name + " " + spread(one));
                for (String base : List.copyOf(methods.keySet())) if (base.startsWith("hybrid_") && base.endsWith("-int8"))
                    for (int top : new int[]{5, 10, 20}) methods.put(base + "_" + name + "_" + top, new RerankOrder(methods.get(base), m, top));
            }
        }
    }

    /** 8비트 모델의 셈은 CPU의 종류(VNNI가 있는지)에 따라 달라질 수 있어, 어느 기계의 결과인지 남긴다 */
    static void cpu() throws java.io.IOException {
        Path p = Path.of("/proc/cpuinfo");
        if (!Files.exists(p)) return;
        List<String> l = Files.readAllLines(p);
        String flags = l.stream().filter(x -> x.startsWith("flags")).findFirst().orElse("");
        System.out.println("EVAL_CPU " + l.stream().filter(x -> x.startsWith("model name")).findFirst().orElse("모름").replaceAll(".*:\\s*", "")
                + java.util.stream.Stream.of("avx2", "avx512f", "avx512_vnni", "avx_vnni").filter(f -> (flags + " ").contains(" " + f + " ")).toList());
    }

    /** 서버 프로세스가 실제로 쓰는 메모리 (리눅스). 자바 힙 바깥의 모델도 들어 있다 */
    private static long rssKb() throws java.io.IOException {
        Path p = Path.of("/proc/self/status");
        return Files.exists(p) ? Files.readAllLines(p).stream().filter(l -> l.startsWith("VmRSS:")).mapToLong(l -> Long.parseLong(l.replaceAll("\\D", ""))).sum() : 0;
    }

    private static long cpuNanos() {
        return java.lang.management.ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean b ? b.getProcessCpuTime() : 0;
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
        return String.format("평균 %.2fms p50 %.2fms p95 %.2fms p99 %.2fms (%d번)", Arrays.stream(s).average().orElse(0), s[s.length / 2], s[(int) (s.length * 0.95)], s[(int) (s.length * 0.99)], s.length);
    }
}
