package com.shop.ai.search;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 같은 글이 늘 같은 벡터가 되는지 (STB-131). 8비트 모델의 검색 결과가 실행마다 달라, 코드나 스레드 탓인지 기계 탓인지 가른다.
 * 한 실행 안의 것은 여기서 판정하고, 벡터를 파일로 남겨 다른 기계의 것과는 밖에서 견준다.
 */
@EnabledIfEnvironmentVariable(named = "SHOP_AI_MODELS_DIR", matches = ".+")
class ModelRepeatTest {

    private static final List<String> TEXTS = List.of("job interview", "warm for the neck, not wool", "travel, hands-free",
            "Double-Breasted Wool Blazer wool A tailored blazer with peak lapels.", "면접 볼 때 입을 남자 자켓");

    @Test
    @DisplayName("한 실행 안에서는 같은 글이 몇 번이든, 스레드가 몇이든 같은 벡터가 된다")
    void same() throws Exception {
        SearchEvalTest.cpu();
        Path root = Path.of(System.getenv("SHOP_AI_MODELS_DIR"));
        Map<String, List<float[]>> out = new LinkedHashMap<>();
        Map<String, Boolean> again = new LinkedHashMap<>(), threads = new LinkedHashMap<>();
        try (var list = Files.list(root)) {
            for (Path p : list.filter(Files::isDirectory).filter(x -> !x.getFileName().toString().startsWith("rerank-")).sorted().toList()) {
                String name = p.getFileName().toString();
                List<float[]> two, one;
                try (TextEmbedder e = TextEmbedder.open(root, name, 2)) {
                    two = TEXTS.stream().map(e::query).toList();
                    boolean ok = true;
                    for (int i = 0; i < 20; i++) for (int t = 0; t < TEXTS.size(); t++) ok &= Arrays.equals(two.get(t), e.query(TEXTS.get(t)));
                    again.put(name, ok);
                }
                try (TextEmbedder e = TextEmbedder.open(root, name, 1)) {
                    one = TEXTS.stream().map(e::query).toList();
                }
                double least = 1;
                for (int t = 0; t < TEXTS.size(); t++) {
                    double dot = 0;
                    for (int i = 0; i < one.get(t).length; i++) dot += one.get(t)[i] * two.get(t)[i];
                    least = Math.min(least, dot);
                }
                threads.put(name, least > 0.9999);
                System.out.printf("EVAL_REPEAT %s 다시 셈해도 같음 %s, 스레드 1개와 2개의 가까운 정도(가장 낮은 것) %.6f%n", name, again.get(name), least);
                out.put(name, two);
            }
        }
        Files.writeString(Files.createDirectories(Path.of("build/test-results/test")).resolve("vectors.json"), JsonMapper.builder().build().writeValueAsString(out));
        assertThat(again).as("다시 셈해도 같음").isNotEmpty().doesNotContainValue(false);
        assertThat(threads).as("스레드 수가 달라도 같음").doesNotContainValue(false);
    }
}
