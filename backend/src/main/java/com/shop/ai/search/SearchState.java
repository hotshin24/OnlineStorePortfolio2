package com.shop.ai.search;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.shop.common.crypto.Hasher;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 상품 찾기 대화의 상태 (AI-104 B, AI-108 B, AI-110 A). 조건, 보인 상품, 뺀 상품, 정렬을 서버가 이어 간다.
 * 바뀌지 않는 값이다: 고치면 새 상태가 나온다. 가격과 재고는 넣지 않는다(쓸 때마다 다시 읽는다).
 *
 * @param conditions 고객이 말한 순서. 같은 종류가 여럿이면 "그중 하나"라는 뜻이다
 * @param shown      이 대화에서 보인 품번
 * @param last       방금 보인 품번, 화면의 차례대로 ("두 번째 거")
 * @param excluded   고객이 싫다고 한 품번
 * @param wish       상황이나 느낌을 뽑은 짧은 영어 ("job interview, formal"). 거르는 조건이 아니라 차례에만 쓴다 (STB-131). 없으면 null
 */
public record SearchState(List<Condition> conditions, List<String> shown, List<String> last, List<String> excluded, Sort sort, @JsonInclude(JsonInclude.Include.NON_NULL) String wish) {

    public static final SearchState EMPTY = new SearchState(List.of(), List.of(), List.of(), List.of(), Sort.MATCH);
    /** 같은 종류의 값, 기억하는 품번의 수 */
    // 보인 품번이 이보다 많으면 오래된 것부터 잊어 더 보기에 다시 나온다. 검색을 SQL로 옮기는 기준(보이는 상품 1,000개, AI-124)과 같다
    static final int MAX_VALUES = 3, MAX_SHOWN = 1_000, MAX_EXCLUDED = 50;
    /** AI가 받는 품번의 모양은 여기 하나다. 브랜드 약어로 시작하므로 숫자만 있는 번호(전화, 송장)는 품번이 아니다 */
    public static final Pattern STYLE_NO = Pattern.compile("[A-Z][A-Z0-9]{7,11}");

    /** MATCH는 말에 맞는 순서(후보는 신상품부터) */
    public enum Sort { MATCH, NEW, PRICE_ASC }

    public enum Kind {
        CATEGORY("[A-Z_]{2,30}(?:/[A-Z_]{2,30}){0,2}"), GENDER("MALE|FEMALE"), MIN_PRICE("[0-9]{1,9}"), MAX_PRICE("[0-9]{1,9}"), PRICE_BELOW("[1-9][0-9]{0,8}"),
        COLOR("BLACK|WHITE|GRAY|BEIGE|BROWN|NAVY|BLUE|GREEN|KHAKI|RED|PINK|PURPLE|YELLOW|ORANGE|MULTI"), SIZE("[A-Z0-9]{1,10}"),
        MATERIAL(String.join("|", Materials.WORDS.keySet())), ON_SALE("Y");

        private final Pattern pattern;

        Kind(String regex) { this.pattern = Pattern.compile(regex); }

        public boolean accepts(String value) { return value != null && pattern.matcher(value).matches(); }

        /** 예산 상한은 "되도록"이라고 해도 늘 필수다 (AI-104) */
        public boolean alwaysMust() { return this == MAX_PRICE || this == PRICE_BELOW; }

        /** 값이 하나뿐인 종류 */
        public boolean single() { return this != CATEGORY && this != COLOR && this != SIZE && this != MATERIAL; }
    }

    /** @param must 필수면 true. 선호(false)만 서버가 풀 수 있다 */
    public record Condition(Kind kind, String value, boolean must) {
        public Condition {
            if (kind == null || !kind.accepts(value)) throw new IllegalArgumentException("조건 값");
            if (kind.alwaysMust()) must = true;
        }
    }

    public SearchState {
        conditions = List.copyOf(conditions);
        shown = tail(shown, MAX_SHOWN);
        last = List.copyOf(last);
        excluded = tail(excluded, MAX_EXCLUDED);
        if (sort == null) sort = Sort.MATCH;
        if (wish != null && !WISH.matcher(wish).matches()) wish = null;
    }

    public SearchState(List<Condition> conditions, List<String> shown, List<String> last, List<String> excluded, Sort sort) { this(conditions, shown, last, excluded, sort, null); }

    /** 영어 낱말만 100자까지. 숫자를 받지 않으므로 몸 치수, 나이, 전화번호가 상태에 남지 않는다 */
    private static final Pattern WISH = Pattern.compile("[A-Za-z][A-Za-z ,'-]{1,99}");

    /** @param w null이면 지운다. 모양이 다르면 지운 것과 같다 */
    public SearchState wish(String w) { return new SearchState(conditions, shown, last, excluded, sort, w == null || com.shop.ai.engine.AiBodyText.named(w) ? null : w.strip()); }

    private static List<String> tail(Collection<String> nos, int max) {
        List<String> u = List.copyOf(new LinkedHashSet<>(nos));
        return u.size() <= max ? u : u.subList(u.size() - max, u.size());
    }

    public List<String> values(Kind k) { return conditions.stream().filter(c -> c.kind == k).map(Condition::value).toList(); }

    public boolean has(Kind k) { return conditions.stream().anyMatch(c -> c.kind == k); }

    BigDecimal price(Kind k) { return conditions.stream().filter(c -> c.kind == k).map(c -> new BigDecimal(c.value)).findFirst().orElse(null); }

    /** 그 종류를 새 값으로 바꾼다. 예산의 "이하"와 "미만"은 하나만 남는다. 대분류가 바뀌면 사이즈 이름의 뜻이 달라져 사이즈를 뺀다 */
    public SearchState set(Kind kind, Collection<String> values, boolean must) {
        if (values.isEmpty() || values.size() > (kind.single() ? 1 : MAX_VALUES)) throw new IllegalArgumentException("조건 값의 수");
        List<Condition> next = new ArrayList<>(conditions);
        next.removeIf(c -> c.kind == kind || kind.alwaysMust() && c.kind.alwaysMust());
        if (kind == Kind.CATEGORY && has(Kind.CATEGORY) && !tops(values(Kind.CATEGORY)).containsAll(tops(values))) next.removeIf(c -> c.kind == Kind.SIZE);
        new LinkedHashSet<>(values).forEach(v -> next.add(new Condition(kind, v, must)));
        SearchState s = new SearchState(next, shown, last, excluded, sort, wish);
        BigDecimal min = s.price(Kind.MIN_PRICE), max = s.price(Kind.MAX_PRICE) != null ? s.price(Kind.MAX_PRICE) : s.price(Kind.PRICE_BELOW);
        if (min != null && max != null && min.compareTo(max) > 0) {   // 새로 말한 쪽을 남긴다
            next.removeIf(c -> kind == Kind.MIN_PRICE ? c.kind.alwaysMust() : c.kind == Kind.MIN_PRICE);
            return new SearchState(next, shown, last, excluded, sort, wish);
        }
        return s;
    }

    /** 그 종류가 필수로 정해져 있는가. 예산은 "이하"와 "미만"을 함께 본다 */
    public boolean required(Kind k) { return conditions.stream().anyMatch(c -> c.must && (c.kind == k || k.alwaysMust() && c.kind.alwaysMust())); }

    private static Set<String> tops(Collection<String> paths) {
        Set<String> out = new LinkedHashSet<>();
        paths.forEach(p -> out.add(p.split("/")[0]));
        return out;
    }

    /** @param value null이면 그 종류를 모두 */
    public SearchState remove(Kind kind, String value) {
        return new SearchState(conditions.stream().filter(c -> c.kind != kind || value != null && !c.value.equals(value)).toList(), shown, last, excluded, sort, wish);
    }

    public SearchState show(Collection<String> styleNos) {
        List<String> all = new ArrayList<>(shown);
        all.removeAll(styleNos);
        all.addAll(styleNos);
        return new SearchState(conditions, all, List.copyOf(styleNos), excluded, sort, wish);
    }

    public SearchState exclude(Collection<String> styleNos) {
        List<String> all = new ArrayList<>(excluded);
        all.addAll(styleNos);
        return new SearchState(conditions, shown, last, all, sort, wish);
    }

    /** 고객이 품번으로 다시 찾은 상품 */
    public SearchState include(String styleNo) { return new SearchState(conditions, shown, last, excluded.stream().filter(n -> !n.equals(styleNo)).toList(), sort, wish); }

    public SearchState sort(Sort s) { return new SearchState(conditions, shown, last, excluded, s, wish); }

    /** 모델에 줄 한 줄. 앞 대화 3개에서 밀려난 뒤에도 조건과 차례를 알게 한다. 이름과 글은 넣지 않는다 */
    public String describe() {
        if (conditions.isEmpty() && last.isEmpty() && excluded.isEmpty() && wish == null) return "";
        List<String> part = new ArrayList<>();
        if (!conditions.isEmpty()) part.add("Current filters: " + String.join(", ", conditions.stream().map(c -> c.kind + "=" + c.value + (c.must ? "" : " (preferred)")).toList()));
        if (!last.isEmpty()) part.add("Products on screen in order: " + String.join(", ", java.util.stream.IntStream.range(0, last.size()).mapToObj(i -> (i + 1) + ") " + last.get(i)).toList()));
        if (wish != null) part.add("Looking for: " + wish);
        if (!excluded.isEmpty()) part.add("Not wanted: " + String.join(", ", excluded));
        return "[" + String.join(". ", part) + "]";
    }

    /** 단추를 만들 때의 조건과 지금 조건이 같은지 본다. 보인 상품, 정렬, 상황 말처럼 건수를 바꾸지 않는 것은 넣지 않는다 */
    public String conditionHash() {
        String all = String.join("|", conditions.stream().map(c -> c.kind + "=" + c.value + (c.must ? "!" : "?")).sorted().toList());
        return HexFormat.of().formatHex(Hasher.sha256(all)).substring(0, 16);
    }
}
