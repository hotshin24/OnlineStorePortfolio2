package com.shop.product.search;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import com.shop.display.mapper.SearchDictionaryMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 고객이 쓰는 말 → 상품 이름의 낱말, 분류, 컬러. 파일 사전에 관리자 동의어를 함께 쓴다. */
@Component
public class SearchDictionary {

    /** 뜻 하나 */
    record Concept(List<String> words, List<String> names, List<String> categories, List<String> colors, boolean modifier) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern GAPS = Pattern.compile("[\\s\\-_/·.'’]+"), SPLIT = Pattern.compile("[^\\p{L}\\p{N}\\-_'’]+");

    private final List<Concept> concepts = new ArrayList<>();
    private final Map<String, List<Integer>> byWord = new HashMap<>();
    private final Map<String, String> genders = new HashMap<>();
    private final Set<String> stop = new HashSet<>();
    private final List<String[]> typo = new ArrayList<>();   // {낱말, 자모로 푼 것}
    private int longest;

    private SearchDictionaryMapper mapper;
    private Clock clock;
    private volatile Map<String, List<Concept>> synonyms = Map.of();
    private long refreshAt;

    @Autowired
    public SearchDictionary(SearchDictionaryMapper mapper, Clock clock) {
        this();
        this.mapper = mapper;
        this.clock = clock;
    }

    public SearchDictionary() {
        try (InputStream in = SearchDictionary.class.getResourceAsStream("/search/dictionary.tsv")) {
            new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.isBlank() && !l.startsWith("#")).forEach(this::add);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byWord.keySet().stream().filter(w -> w.length() > 1).forEach(w -> typo.add(new String[]{w, jamo(w)}));
        longest = java.util.stream.Stream.of(byWord.keySet(), genders.keySet(), stop).flatMap(Set::stream).mapToInt(String::length).max().orElse(0);
    }

    private void add(String line) {
        String[] c = line.split("\t", -1);
        List<String> words = list(c[0]);
        if (c[0].startsWith("!")) {
            for (String w : list(c[1])) if (c[0].equals("!STOP")) stop.add(squeeze(w)); else genders.put(squeeze(w), c[0].substring(1));
            return;
        }
        concepts.add(new Concept(words, list(c[1]), list(c[2]), list(c[3]), c[4].equals("Y")));
        for (String w : words) byWord.computeIfAbsent(squeeze(w), k -> new ArrayList<>()).add(concepts.size() - 1);
    }

    private static List<String> list(String s) { return s.isBlank() ? List.of() : Arrays.stream(s.split(",")).map(String::strip).filter(x -> !x.isEmpty()).toList(); }

    static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).strip(); }

    private static String squeeze(String s) { return GAPS.matcher(plain(s)).replaceAll(""); }

    private static boolean ascii(String s) { return s.chars().allMatch(ch -> ch < 128); }

    private List<Concept> base(String word) { return byWord.getOrDefault(word, List.of()).stream().map(concepts::get).toList(); }

    List<Concept> of(String word) {
        refresh();
        List<Concept> out = new ArrayList<>(base(word));
        out.addAll(synonyms.getOrDefault(word, List.of()));
        return out.stream().distinct().toList();
    }

    /** 사용 중인 관리자 동의어만 30초마다 다시 읽는다. 완성된 사전을 한 번에 교체하여 종료·되돌리기도 반영한다. */
    private synchronized void refresh() {
        if (mapper == null || clock.millis() < refreshAt) return;
        Map<String, List<Concept>> next = new HashMap<>();
        for (var row : mapper.search("SYNONYM", null, "ACTIVE", null, 0, Integer.MAX_VALUE)) {
            for (String target : JSON.readValue(row.targetKeywordJson, String[].class)) {
                alias(next, row.keywordVal, target);
                if ("Y".equals(row.bidirectionalYn)) alias(next, target, row.keywordVal);
            }
        }
        next.replaceAll((key, value) -> List.copyOf(value));
        synonyms = Map.copyOf(next);
        refreshAt = clock.millis() + 30_000;
    }

    /** 순환 동의어도 한 단계만 확장한다. 파일에 있는 말은 분류·컬러 해석을 보존하고, 새 말은 상품명에서 찾는다. */
    private void alias(Map<String, List<Concept>> next, String source, String target) {
        List<Concept> meanings = base(squeeze(target));
        if (meanings.isEmpty()) meanings = List.of(new Concept(List.of(target), List.of(target), List.of(), List.of(), false));
        next.computeIfAbsent(squeeze(source), key -> new ArrayList<>()).addAll(meanings);
    }

    String gender(String word) { return genders.get(word); }

    boolean ignored(String word) { return stop.contains(word); }

    private boolean known(String w) { return synonyms.containsKey(w) || byWord.containsKey(w) || genders.containsKey(w) || stop.contains(w); }

    /** 낱말로 나눈다. 두세 낱말로 된 말("숄더 백")을 먼저 보고, 붙여 쓴 한글("검정코트")은 아는 말 가운데 가장 긴 것부터 뗀다 */
    List<String> split(String query) {
        refresh();
        List<String> raw = Arrays.stream(SPLIT.split(plain(query))).filter(w -> !squeeze(w).isEmpty()).toList(), out = new ArrayList<>();
        for (int i = 0; i < raw.size(); ) {
            int used = 0;
            for (int j = Math.min(raw.size(), i + 3); j > i && used == 0; j--) {
                String w = squeeze(String.join("", raw.subList(i, j)));
                String k = known(w) ? w : ascii(w) && w.endsWith("s") && known(w.substring(0, w.length() - 1)) ? w.substring(0, w.length() - 1)
                        : ascii(w) && w.endsWith("es") && known(w.substring(0, w.length() - 2)) ? w.substring(0, w.length() - 2) : null;
                if (k != null) { out.add(k); used = j - i; }
            }
            if (used == 0) { unglue(squeeze(raw.get(i)), out); used = 1; }
            i += used;
        }
        return out;
    }

    /**
     * 통째로 아는 말로 나뉘면 그렇게("울코트" → 울, 코트), 아니면 두 글자가 넘는 아는 말만 뗀다. 한 글자까지 떼면 "파자마"에서 "마"(린넨)를 떼게 된다
     */
    private void unglue(String w, List<String> out) {
        List<String> whole = whole(w, 0, new HashSet<>());
        if (whole != null) { out.addAll(whole); return; }
        StringBuilder rest = new StringBuilder();
        for (int k = 0; k < w.length(); ) {
            int end = 0;
            for (int e = Math.min(w.length(), k + Math.max(longest, 34)); e > k + 1 && end == 0; e--) if (glued(w.substring(k, e))) end = e;
            if (end == 0) { rest.append(w.charAt(k++)); continue; }
            if (!rest.isEmpty()) { out.add(rest.toString()); rest.setLength(0); }
            out.add(w.substring(k, end));
            k = end;
        }
        if (!rest.isEmpty()) out.add(rest.toString());
    }

    private boolean glued(String part) { return !ascii(part) && known(part); }

    private List<String> whole(String w, int from, Set<Integer> dead) {
        if (from == w.length()) return new ArrayList<>();
        if (!dead.add(from)) return null;
        for (int e = Math.min(w.length(), from + Math.max(longest, 34)); e > from; e--) {
            if (!glued(w.substring(from, e))) continue;
            List<String> next = whole(w, e, dead);
            if (next != null) { next.addFirst(w.substring(from, e)); return next; }
        }
        return null;
    }

    /** 오타로 보이면 가장 가까운 사전의 말. 첫 글자(자음)는 맞게 적었다고 본다 */
    String near(String word) {
        String j = jamo(word);
        if (j.length() < 5 || j.length() > 40) return null;
        String best = null;
        int d = j.length() < 8 ? 1 : 2, gap = 99;
        for (String[] t : typo) {
            if (t[1].charAt(0) != j.charAt(0)) continue;
            int x = distance(j, t[1], d), g = Math.abs(j.length() - t[1].length());
            if (x > d || x == d && best != null && (g > gap || g == gap && t[0].compareTo(best) >= 0)) continue;
            best = t[0]; d = x; gap = g;
        }
        return best == null ? null : written(best);
    }

    /** 붙여 둔 말을 사전에 적은 띄어쓰기로 */
    private String written(String key) { return of(key).stream().flatMap(c -> c.words().stream()).filter(w -> squeeze(w).equals(key)).findFirst().orElse(key); }

    private static String jamo(String s) { return Normalizer.normalize(s, Normalizer.Form.NFD); }

    /** 바꾸기, 더하기, 빼기, 이웃한 둘의 자리 바꾸기 */
    private static int distance(String a, String b, int max) {
        if (Math.abs(a.length() - b.length()) > max) return 99;
        int[] pp = null, p = new int[b.length() + 1];
        for (int j = 0; j < p.length; j++) p[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int[] r = new int[p.length];
            r[0] = i;
            for (int j = 1; j < p.length; j++) {
                r[j] = Math.min(Math.min(p[j], r[j - 1]) + 1, p[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                if (pp != null && i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) r[j] = Math.min(r[j], pp[j - 2] + 1);
            }
            pp = p;
            p = r;
        }
        return p[b.length()];
    }
}
