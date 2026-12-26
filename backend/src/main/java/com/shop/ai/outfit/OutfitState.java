package com.shop.ai.outfit;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Kind;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 코디 대화의 상태. 답과 함께 암호화해 저장하고 다음 질문이 이어 쓴다. 이름, 가격, 재고는 넣지 않는다: 볼 때마다 다시 읽는다.
 *
 * @param gender    고객이 말한 성별, 모르면 null
 * @param anyGender 성별을 가리지 않기로 고객이 누른 부위
 * @param maxTotal  총액의 상한(이하), 없으면 null. below면 화면에 "Under 1을 더한 값"으로 보인다
 * @param now       지금 코디. 부위의 차례
 * @param refused   싫다고 한 색과 소재. "COLOR=BLACK"은 모든 부위, "SHOES:COLOR=BLACK"은 그 부위 (STB-160)
 * @param current   이 답에서 새로 고른 코디인가. 아니면 앞의 것을 이어 적은 것이라 화면에 다시 보이지 않는다
 * @param notApplied 고객이 말했지만 거르지 못한 조건의 이름. 검색 조건과 별개로 답에 보존한다
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OutfitState(String gender, List<String> anyGender, List<String> parts, Long maxTotal, boolean below, List<Want> wants, List<Item> now, List<String> excluded, boolean current, List<String> refused, List<String> notApplied) {

    /** 앞서 저장한 답과 기존 호출은 적용하지 못한 조건이 없던 형태다. */
    public OutfitState(String gender, List<String> anyGender, List<String> parts, Long maxTotal, boolean below, List<Want> wants, List<Item> now, List<String> excluded, boolean current, List<String> refused) {
        this(gender, anyGender, parts, maxTotal, below, wants, now, excluded, current, refused, List.of());
    }

    /** 부위 → 상품 분류. 모자와 스카프는 같은 분류에 있어 따로 둔다 */
    public static final Map<String, String> PARTS = new LinkedHashMap<>();
    static {
        PARTS.put("OUTER", "OUTER");
        PARTS.put("TOP", "TOP");
        PARTS.put("BOTTOM", "BOTTOM");
        PARTS.put("DRESS", "DRESS");
        PARTS.put("SHOES", "SHOES");
        PARTS.put("HAT", "ACC/HAT");
        PARTS.put("SCARF", "ACC/SCARF");
        PARTS.put("BAG", "BAG");
    }

    public static final OutfitState EMPTY = new OutfitState(null, List.of(), List.of(), null, false, List.of(), List.of(), List.of(), false, List.of());
    private static final int MAX_EXCLUDED = 50;

    /** @param must 고객이 말한 것이면 true. 아니면 모델이 고른 것이라 상품이 없을 때 서버가 푼다 */
    public record Want(String part, Kind kind, String value, boolean must) {
        public Want {
            if (!PARTS.containsKey(part) || kind != Kind.COLOR && kind != Kind.MATERIAL && kind != Kind.SIZE || !kind.accepts(value)) throw new IllegalArgumentException("부위 조건");
        }
    }

    /** @param colorCd 고른 컬러, 정하지 않았으면 null */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(String part, String styleNo, String colorCd) {}

    public OutfitState {
        notApplied = notApplied == null ? List.of() : List.copyOf(new LinkedHashSet<>(notApplied));
        anyGender = anyGender == null ? List.of() : List.copyOf(anyGender);
        parts = parts == null ? List.of() : List.copyOf(parts);
        wants = wants == null ? List.of() : List.copyOf(wants);
        now = now == null ? List.of() : List.copyOf(now);
        refused = refused == null ? List.of() : List.copyOf(new LinkedHashSet<>(refused));
        List<String> x = excluded == null ? List.of() : List.copyOf(new LinkedHashSet<>(excluded));
        excluded = x.size() <= MAX_EXCLUDED ? x : x.subList(x.size() - MAX_EXCLUDED, x.size());
    }

    /** 둘에서 여섯, 겹치지 않고, 원피스는 상의나 하의와 함께 고르지 않는다 */
    public static List<String> checked(List<String> parts) {
        boolean ok = parts.size() >= 2 && parts.size() <= 6 && new LinkedHashSet<>(parts).size() == parts.size() && PARTS.keySet().containsAll(parts)
                && !(parts.contains("DRESS") && (parts.contains("TOP") || parts.contains("BOTTOM")));
        if (!ok) throw new IllegalArgumentException("부위");
        return parts;
    }

    OutfitState gender(String g) { return new OutfitState(g, anyGender, parts, maxTotal, below, wants, now, excluded, current, refused, notApplied); }
    OutfitState anyGender(String part) { return new OutfitState(gender, plus(anyGender, part), parts, maxTotal, below, wants, now, excluded, current, refused, notApplied); }
    OutfitState parts(List<String> p) { return new OutfitState(gender, anyGender, checked(p), maxTotal, below, wants.stream().filter(w -> p.contains(w.part)).toList(), now, excluded, current, refused, notApplied); }
    OutfitState budget(Long max, boolean under) { return new OutfitState(gender, anyGender, parts, max, under, wants, now, excluded, current, refused, notApplied); }
    OutfitState wants(List<Want> w) { return new OutfitState(gender, anyGender, parts, maxTotal, below, w, now, excluded, current, refused, notApplied); }
    OutfitState exclude(List<String> nos) {
        List<String> all = new ArrayList<>(excluded);
        all.addAll(nos);
        return new OutfitState(gender, anyGender, parts, maxTotal, below, wants, now, all, current, refused, notApplied);
    }

    OutfitState refused(List<String> all) { return new OutfitState(gender, anyGender, parts, maxTotal, below, wants, now, excluded, current, all, notApplied); }

    OutfitState notApplied(List<String> notes) { return new OutfitState(gender, anyGender, parts, maxTotal, below, wants, now, excluded, current, refused, notes); }

    boolean refuses(String part, Kind k, String v) { return refused.contains(k + "=" + v) || refused.contains(part + ":" + k + "=" + v); }

    /** 상품 상세에서 시작한 코디: 보고 있던 상품을 그 부위에 둔다 */
    OutfitState start(Item item) {
        List<Item> all = new ArrayList<>(now.stream().filter(i -> !i.part.equals(item.part)).toList());
        all.add(item);
        return new OutfitState(gender, anyGender, parts, maxTotal, below, wants, all, excluded, current, refused, notApplied);
    }

    /** 분류 경로가 속한 부위, 없으면 null (벨트, 장갑) */
    static String partOf(String path) { return PARTS.entrySet().stream().filter(e -> path != null && (path.equals(e.getValue()) || path.startsWith(e.getValue() + "/"))).map(Map.Entry::getKey).findFirst().orElse(null); }

    /** 새로 고른 코디 */
    public OutfitState pick(List<Item> items) { return new OutfitState(gender, anyGender, parts, maxTotal, below, wants, items, excluded, true, refused, notApplied); }

    /** 이어 적기 */
    public OutfitState carried() { return new OutfitState(gender, anyGender, parts, maxTotal, below, wants, now, excluded, false, refused, notApplied); }

    private static List<String> plus(List<String> l, String x) {
        List<String> all = new ArrayList<>(l);
        if (!all.contains(x)) all.add(x);
        return all;
    }

    long budget() { return maxTotal == null ? Long.MAX_VALUE / 4 : maxTotal; }

    /** 이 부위에서 찾을 조건. 싼 것부터 */
    SearchState search(String part, boolean softToo) {
        SearchState s = SearchState.EMPTY.set(Kind.CATEGORY, List.of(PARTS.get(part)), true);
        if (gender != null && !anyGender.contains(part)) s = s.set(Kind.GENDER, List.of(gender), true);
        for (Kind k : List.of(Kind.COLOR, Kind.MATERIAL, Kind.SIZE)) {
            List<String> v = wants.stream().filter(w -> w.part.equals(part) && w.kind == k && (w.must || softToo)).map(Want::value).distinct().toList();
            if (!v.isEmpty()) s = s.set(k, v, true);
        }
        return s.exclude(excluded).sort(SearchState.Sort.PRICE_ASC);
    }

    List<String> sizes(String part) { return wants.stream().filter(w -> w.part.equals(part) && w.kind == Kind.SIZE).map(Want::value).toList(); }

    /** 모델에 줄 한 줄 */
    public String describe() {
        if (equals(EMPTY)) return "";
        List<String> out = new ArrayList<>();
        if (gender != null) out.add("Gender: " + gender);
        if (!parts.isEmpty()) out.add("Parts: " + String.join(", ", parts));
        if (maxTotal != null) out.add(below ? "Total below " + (maxTotal + 1) : "Total up to " + maxTotal);
        if (!wants.isEmpty()) out.add("Wanted: " + String.join(", ", wants.stream().map(w -> w.part + ":" + w.kind + "=" + w.value).toList()));
        if (!now.isEmpty()) out.add("Current outfit: " + String.join(", ", now.stream().map(i -> i.part + " " + i.styleNo).toList()));
        if (!refused.isEmpty()) out.add("Dislikes: " + String.join(", ", refused));
        if (!excluded.isEmpty()) out.add("Not wanted: " + String.join(", ", excluded));
        return "[" + String.join(". ", out) + "]";
    }
}
