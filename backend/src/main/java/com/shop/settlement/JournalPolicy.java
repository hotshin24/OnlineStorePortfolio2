package com.shop.settlement;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 전기 자료의 짝 계정 (WC-473 A). 판마다 파일 하나이고 고치지 않는다. 같은 원천을 어느 판으로든 다시 셀 수 있게 하기 위해서다.
 * draft면 회계 검토 전이라 회계로 넘기거나 결산을 확정할 수 없다.
 */
public record JournalPolicy(int version, boolean draft, Map<String, Pair> pairs) {

    /** 새 달에 쓰는 판 */
    public static final int CURRENT = 1;
    static final String ROW = "ROW", ROW_COUNTER = "ROW_COUNTER";

    public record Pair(String debit, String credit, String basis) {}

    static JournalPolicy load(int version) {
        String name = "/settlement-journal-policy-" + version + ".tsv";
        try (InputStream in = JournalPolicy.class.getResourceAsStream(name)) {
            if (in == null) throw new IllegalArgumentException("없는 회계 정책: " + version);
            Map<String, Pair> m = new HashMap<>();
            Boolean draft = null;
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] c = line.split("\t");
                if (c[0].equals("STATUS")) draft = !c[1].equals("REVIEWED");
                else if (c.length != 5 || m.put(c[0] + ":" + c[1], new Pair(c[2], c[3], c[4])) != null) throw new IllegalStateException("틀린 줄: " + line);
            }
            if (draft == null) throw new IllegalStateException("검토 여부가 없음: " + name);
            return new JournalPolicy(version, draft, Map.copyOf(m));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Pair pair(String source, String kind) { return pairs.get(source + ":" + kind); }
}
