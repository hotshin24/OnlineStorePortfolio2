package com.shop.ai.agent;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 에이전트의 지시문과 말뜻 (resources/ai). 원본은 docs/AI설계_구현명세_2026-12-24.md이고 7번 세션이 고친다.
 * 지시문은 부를 때마다 글자까지 같아야 한다 (설정 버전 AI-82 A, 업체 캐시). 날짜·화면·상품 번호는 첫 질문에 넣는다.
 */
public final class AgentTexts {

    private static final Set<String> CUSTOMER = Set.of("PRODUCT_FINDER", "SIZE_HELPER", "IMAGE_PRODUCT_FINDER", "STYLIST");

    /** 공통 지시문을 붙이지 않는 것. 음성은 한국어로 짧게 말하고 담기를 돕기 때문에 규칙을 스스로 다 적었다 */
    private static final Set<String> ALONE = Set.of("VIRTUAL_CUSTOMER", "VOICE_SHOPPING");

    /** 칸 이름의 이름표와 단위. 단위가 없는 칸은 숫자가 아니다. "번호"는 세는 값이 아닌 숫자 */
    public record Label(String name, String unit) {}

    private AgentTexts() {}

    /** 공통 지시문 + 에이전트 지시문. 가상 고객은 우리 화면의 도우미가 아니라 공통 지시문을 붙이지 않는다 */
    public static String system(String agent) {
        String own = read(agent + ".txt");
        return ALONE.contains(agent) ? own : read(CUSTOMER.contains(agent) ? "common-customer.txt" : "common-admin.txt") + "\n" + own;
    }

    public static Map<String, Label> labels() {
        Map<String, Label> m = new LinkedHashMap<>();
        for (String[] r : tsv("labels.tsv", 3)) m.put(r[0], new Label(r[1], r[2].isEmpty() ? null : r[2]));
        return m;
    }

    private static List<String[]> tsv(String file, int columns) {
        return read(file).lines().filter(l -> !l.isBlank()).map(l -> l.split("\t", -1)).peek(r -> {
            if (r.length != columns) throw new IllegalStateException(file + " 칸 수가 다름: " + Arrays.toString(r));
        }).toList();
    }

    private static String read(String file) {
        try (InputStream in = AgentTexts.class.getResourceAsStream("/ai/" + file)) {
            if (in == null) throw new IllegalStateException("AI 글 파일이 없음: " + file);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
