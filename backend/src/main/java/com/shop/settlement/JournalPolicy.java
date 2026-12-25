package com.shop.settlement;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 정산의 회계 기준: 계정의 짝과 셈의 기준 (WC-473 A, WC-474 A). 판마다 파일 하나이고 고치지 않는다. 같은 원천을 어느 판으로든 다시 셀 수 있게 하기 위해서다.
 * 이름이 V와 숫자(V1)일 때만 회계 검토를 마친 것이다. 그 밖의 이름은 모두 검토 전이라 회계로 넘기거나 결산을 확정할 수 없다.
 */
public record JournalPolicy(String version, String fingerprint, Map<String, String> values, Map<String, Pair> pairs) {

    /** 새 달에 쓰는 판 */
    public static final String CURRENT = "TEMP-1";
    static final String ROW = "ROW", ROW_COUNTER = "ROW_COUNTER";

    public record Pair(String debit, String credit, String basis) {}

    /** 회계 검토를 마친 기준인가 */
    public static boolean reviewed(String version) { return version != null && version.matches("V[0-9]+"); }

    public static JournalPolicy load(String version) {
        String name = "/settlement-journal-policy-" + version + ".tsv";
        try (InputStream in = JournalPolicy.class.getResourceAsStream(name)) {
            if (in == null) throw new IllegalArgumentException("없는 회계 정책: " + version);
            byte[] file = in.readAllBytes();
            Map<String, Pair> m = new HashMap<>();
            Map<String, String> values = new HashMap<>();
            for (String line : new String(file, StandardCharsets.UTF_8).split("\n")) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] c = line.split("\t");
                if (c[0].equals("META")) continue;   // 사람이 읽는 것
                if (c[0].equals("VALUE")) {
                    if (c.length != 4 || values.put(c[1], c[2]) != null) throw new IllegalStateException("틀린 줄: " + line);
                } else if (c.length != 5 || m.put(c[0] + ":" + c[1], new Pair(c[2], c[3], c[4])) != null) throw new IllegalStateException("틀린 줄: " + line);
            }
            return new JournalPolicy(version, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file)), Map.copyOf(values), Map.copyOf(m));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 셈의 기준. 정책값은 덮어써지므로 여기 적힌 값으로 셈한다 (WC-474 A) */
    boolean yes(String name) {
        String v = Objects.requireNonNull(values.get(name), "기준 파일에 없는 값: " + name);
        if (!v.equals("Y") && !v.equals("N")) throw new IllegalStateException("Y나 N: " + name);
        return v.equals("Y");
    }

    /** 이름이 같은 정책값 가운데 이 파일과 다른 것. 누가 정책값만 바꾸면 기준이 몰래 바뀐 것처럼 보이므로 알린다 */
    List<String> differentFrom(Map<String, String> settings) {
        return values.keySet().stream().filter(k -> settings.containsKey(k) && !values.get(k).equals(settings.get(k))).sorted().toList();
    }

    Pair pair(String source, String kind) { return pairs.get(source + ":" + kind); }
}
