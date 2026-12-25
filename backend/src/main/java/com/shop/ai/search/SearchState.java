package com.shop.ai.search;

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
 * @param waived     고객이 빼 달라고 한 종류("COLOR")와 싫다고 한 값("COLOR=BLACK") (조건철회-1 A). 고객이 다시 말하기 전에는 모델의 짐작으로 되살리지 않는다
 */
public record SearchState(List<Condition> conditions, List<String> shown, List<String> last, List<String> excluded, Sort sort, List<String> waived) {

    public SearchState(List<Condition> conditions, List<String> shown, List<String> last, List<String> excluded, Sort sort) { this(conditions, shown, last, excluded, sort, List.of()); }

    public static final SearchState EMPTY = new SearchState(List.of(), List.of(), List.of(), List.of(), Sort.MATCH);
    /** 같은 종류의 값, 기억하는 품번의 수 */
    // 보인 품번이 이보다 많으면 오래된 것부터 잊어 더 보기에 다시 나온다. 검색을 SQL로 옮기는 기준(보이는 상품 1,000개, AI-124)과 같다
    public static final int MAX_VALUES = 3;
    static final int MAX_SHOWN = 1_000, MAX_EXCLUDED = 50;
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

        boolean price() { return alwaysMust() || this == MIN_PRICE; }

        /** 값이 하나뿐인 종류 */
        public boolean single() { return this != CATEGORY && this != COLOR && this != SIZE && this != MATERIAL; }
    }

    /**
     * 조건이 어디서 왔나 (사진조건-1 A). 모델의 말이 아니라 서버가 정한다.
     * MESSAGE 고객의 글, CHOICE 고객이 누른 단추, PHOTO 사진이 있는 답에서 글에 없던 종류와 색, SUGGESTED 모델의 짐작
     */
    public enum Source { MESSAGE, CHOICE, PHOTO, SUGGESTED }

    /** @param must 필수면 true. 선호(false)만 서버가 풀 수 있다 */
    public record Condition(Kind kind, String value, boolean must, Source source) {
        public Condition(Kind kind, String value, boolean must) { this(kind, value, must, null); }

        public Condition {
            if (source == null) source = must ? Source.CHOICE : Source.SUGGESTED;   // 앞서 저장한 답에는 없다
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
        waived = waived == null ? List.of() : List.copyOf(new LinkedHashSet<>(waived));
    }

    private static List<String> tail(Collection<String> nos, int max) {
        List<String> u = List.copyOf(new LinkedHashSet<>(nos));
        return u.size() <= max ? u : u.subList(u.size() - max, u.size());
    }

    public List<String> values(Kind k) { return conditions.stream().filter(c -> c.kind == k).map(Condition::value).toList(); }

    public boolean has(Kind k) { return conditions.stream().anyMatch(c -> c.kind == k); }

    BigDecimal price(Kind k) { return conditions.stream().filter(c -> c.kind == k).map(c -> new BigDecimal(c.value)).findFirst().orElse(null); }

    /** 그 종류를 새 값으로 바꾼다. 예산의 "이하"와 "미만"은 하나만 남는다. 대분류가 바뀌면 사이즈 이름의 뜻이 달라져 사이즈를 뺀다 */
    public SearchState set(Kind kind, Collection<String> values, boolean must) { return set(kind, values, must, null); }

    /** 사진이 있던 답이면 글에서 오지 않은 종류와 색은 사진에서 온 것이다 */
    public SearchState fromPhoto() {
        return new SearchState(conditions.stream().map(c -> c.source == Source.SUGGESTED && (c.kind == Kind.CATEGORY || c.kind == Kind.COLOR) ? new Condition(c.kind, c.value, c.must, Source.PHOTO) : c).toList(), shown, last, excluded, sort, waived);
    }

    public SearchState set(Kind kind, Collection<String> values, boolean must, Source source) {
        if (values.isEmpty() || values.size() > (kind.single() ? 1 : MAX_VALUES)) throw new IllegalArgumentException("조건 값의 수");
        List<Condition> next = new ArrayList<>(conditions);
        next.removeIf(c -> c.kind == kind || kind.alwaysMust() && c.kind.alwaysMust());
        if (kind == Kind.CATEGORY && has(Kind.CATEGORY) && !tops(values(Kind.CATEGORY)).containsAll(tops(values))) next.removeIf(c -> c.kind == Kind.SIZE);
        new LinkedHashSet<>(values).forEach(v -> next.add(new Condition(kind, v, must, source)));
        List<String> waived = source == Source.SUGGESTED ? this.waived : this.waived.stream().filter(w -> !w.equals(kind.name()) && !(kind.price() && w.contains("PRICE")) && !(w.startsWith(kind + "=") && values.contains(w.substring(w.indexOf('=') + 1)))).toList();
        SearchState s = new SearchState(next, shown, last, excluded, sort, waived);
        BigDecimal min = s.price(Kind.MIN_PRICE), max = s.price(Kind.MAX_PRICE) != null ? s.price(Kind.MAX_PRICE) : s.price(Kind.PRICE_BELOW);
        if (min != null && max != null && min.compareTo(max) > 0) {   // 새로 말한 쪽을 남긴다
            next.removeIf(c -> kind == Kind.MIN_PRICE ? c.kind.alwaysMust() : c.kind == Kind.MIN_PRICE);
            return new SearchState(next, shown, last, excluded, sort, waived);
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
        return new SearchState(conditions.stream().filter(c -> c.kind != kind || value != null && !c.value.equals(value)).toList(), shown, last, excluded, sort, waived);
    }

    /** 고객이 이 종류를 빼 달라고 했다 */
    public SearchState waive(Kind kind) {
        return waive(kind.name());
    }

    /** 고객이 이 값을 싫다고 했다 */
    public SearchState refuse(Kind kind, String value) { return waive(kind + "=" + value); }

    private SearchState waive(String what) {
        List<String> all = new ArrayList<>(waived);
        all.add(what);
        return new SearchState(conditions, shown, last, excluded, sort, all);
    }

    public boolean waived(Kind kind) { return waived.contains(kind.name()) || kind.price() && waived.stream().anyMatch(w -> w.contains("PRICE") && !w.contains("=")); }

    public boolean refused(Kind kind, String value) { return waived.contains(kind + "=" + value); }

    public SearchState show(Collection<String> styleNos) {
        List<String> all = new ArrayList<>(shown);
        all.removeAll(styleNos);
        all.addAll(styleNos);
        return new SearchState(conditions, all, List.copyOf(styleNos), excluded, sort, waived);
    }

    public SearchState exclude(Collection<String> styleNos) {
        List<String> all = new ArrayList<>(excluded);
        all.addAll(styleNos);
        return new SearchState(conditions, shown, last, all, sort, waived);
    }

    /** 고객이 품번으로 다시 찾은 상품 */
    public SearchState include(String styleNo) { return new SearchState(conditions, shown, last, excluded.stream().filter(n -> !n.equals(styleNo)).toList(), sort, waived); }

    public SearchState sort(Sort s) { return new SearchState(conditions, shown, last, excluded, s, waived); }

    /** 모델에 줄 한 줄. 앞 대화 3개에서 밀려난 뒤에도 조건과 차례를 알게 한다. 이름과 글은 넣지 않는다 */
    public String describe() {
        if (conditions.isEmpty() && last.isEmpty() && excluded.isEmpty()) return "";
        List<String> part = new ArrayList<>();
        if (!conditions.isEmpty()) part.add("Current filters: " + String.join(", ", conditions.stream().map(c -> c.kind + "=" + c.value + (c.must ? "" : " (preferred)")).toList()));
        if (!last.isEmpty()) part.add("Products on screen in order: " + String.join(", ", java.util.stream.IntStream.range(0, last.size()).mapToObj(i -> (i + 1) + ") " + last.get(i)).toList()));
        if (!excluded.isEmpty()) part.add("Not wanted: " + String.join(", ", excluded));
        return "[" + String.join(". ", part) + "]";
    }

    /** 단추를 만들 때의 조건과 지금 조건이 같은지 본다. 보인 상품이나 정렬은 넣지 않는다 */
    public String conditionHash() {
        String all = String.join("|", conditions.stream().map(c -> c.kind + "=" + c.value + (c.must ? "!" : "?")).sorted().toList());
        return HexFormat.of().formatHex(Hasher.sha256(all)).substring(0, 16);
    }
}
