package com.shop.ai.search;

import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Option;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.SearchState.Condition;
import com.shop.ai.search.SearchState.Kind;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 화면에 줄 조건 줄, 건수, 선택 단추 (검토서 01의 5-5, 5-7). 글자와 건수는 서버가 만든다. 화면의 말은 영어다 */
public final class SearchAnswer {

    /** @param source 조건이 어디서 왔나: MESSAGE, CHOICE, PHOTO, SUGGESTED (사진조건-1 A) */
    public record Cond(Kind kind, String value, boolean must, String label, SearchState.Source source) {}

    /**
     * 새로 찾지 않은 답(상품 하나를 더 물은 것 등)이면 조건만 이어지고 건수는 모두 null이다
     *
     * @param totalCount     지금 살 수 있고 조건에 맞는 전체
     * @param remainingCount 이번에 보인 것까지 빼고 남은 수
     * @param candidateCount 모델에 준 후보의 수. 전체가 아니다. 모델을 부르지 않았으면 0
     * @param exact          false면 읽기 한도에 걸려 totalCount보다 더 있을 수 있다
     * @param notApplied     고객이 말했지만 적용하지 못한 조건의 이름 (STB-159). 앞서 저장한 답에는 없어 null이면 빈 목록
     * @param withoutPriceCount 가격 조건만 뺐을 때의 totalCount. 가격 조건이 없거나 exact가 false면 null
     * @param removed 고객이 빼 달라고 해서 이번에 뺀 조건 (조건철회-1 A). 지금 적용 중인 것은 conditions
     * @param waived  앞의 말까지 고객이 빼 달라고 한 종류와 싫다고 한 값. 화면에는 쓰지 않는다
     */
    public record Search(List<Cond> conditions, List<Cond> relaxed, List<String> shown, List<String> last, List<String> excluded, SearchState.Sort sort,
                         Integer totalCount, Integer remainingCount, Integer candidateCount, Boolean exact, Integer soldOutCount, List<String> notApplied, Integer withoutPriceCount, List<Cond> removed, List<String> waived) {
        public Search {
            if (notApplied == null) notApplied = List.of();
            if (removed == null) removed = List.of();
            if (waived == null) waived = List.of();
        }

        public SearchState state() {
            return new SearchState(conditions.stream().map(c -> new Condition(c.kind, c.value, c.must, c.source)).toList(), shown, last, excluded, sort, waived);
        }
    }

    /** @param count 이 단추를 누르면 몇 개인지. 모르면 null */
    public record Button(int optionNo, String op, String kind, String value, String label, Integer count) {}

    /** @param conditionHash 단추를 만들 때의 조건. 누를 때 다르면 거절한다 */
    public record Choices(String question, List<Button> options, String conditionHash) {}

    /** 도구가 답 검사로 넘기는 것 */
    public record Turn(Result result) {}

    private SearchAnswer() {}

    public static Search search(Result r, List<String> showing, int candidates) {
        SearchState s = r.state().show(showing);
        return new Search(conds(s.conditions(), r.categories()), conds(r.relaxed(), r.categories()), s.shown(), s.last(), s.excluded(), s.sort(), r.total(), r.remainingAfter(showing), candidates, r.exact(), r.soldOut(), r.notApplied(), r.withoutPrice(), conds(r.removed(), r.categories()), s.waived());
    }

    /** 새로 찾지 않은 답: 대화의 조건을 잃지 않게 그대로 적는다. 보인 상품이 있으면 차례를 바꾼다 */
    public static Search carried(SearchState state, List<String> showing) {
        SearchState s = showing.isEmpty() ? state : state.show(showing);
        return new Search(conds(s.conditions(), Map.of()), List.of(), s.shown(), s.last(), s.excluded(), s.sort(), null, null, null, null, null, List.of(), null, List.of(), s.waived());
    }

    private static List<Cond> conds(List<Condition> cs, Map<String, String> categories) { return cs.stream().map(c -> new Cond(c.kind(), c.value(), c.must(), label(c.kind(), c.value(), categories), c.source())).toList(); }

    /** 0건이거나 조건을 빼 달라고 했을 때 서버가 만드는 단추. 없으면 null */
    public static Choices offered(Result r) {
        if (r.options().isEmpty()) return null;
        List<Button> out = new ArrayList<>();
        for (Option o : r.options()) out.add(new Button(out.size() + 1, o.op(), o.kind().name(), o.value(), o.op().equals("REMOVE") ? any(o.kind()) : label(o.kind(), o.value(), r.categories()), o.count()));
        return new Choices(r.total() == 0 ? "Nothing matches all of that. What would you like to change?" : "Would you like to change one of these?", out, r.state().conditionHash());
    }

    /** 모델이 낸 질문의 단추 하나. 우리 값이 아니면 null이라 단추가 되지 않는다 */
    public static Button proposed(int no, String kind, String value, Map<String, String> categories) {
        if (kind.equals("TEXT")) return value.isBlank() || value.length() > 40 ? null : new Button(no, "SET", "TEXT", value.strip(), value.strip(), null);
        for (Kind k : Kind.values()) if (k.name().equals(kind)) return !k.accepts(value) || k == Kind.CATEGORY && !categories.containsKey(value) ? null : new Button(no, "SET", kind, value, label(k, value, categories), null);
        return null;
    }

    /** 문장 안에 쓰는 조건의 말. 화면의 조건 표시와 같은 말이다 */
    public static String spoken(Kind k, String v, Map<String, String> categories) {
        String s = label(k, v, categories);
        return switch (k) {
            case MIN_PRICE, MAX_PRICE, PRICE_BELOW, SIZE, ON_SALE -> s.substring(0, 1).toLowerCase(Locale.ROOT) + s.substring(1);
            default -> s;
        };
    }

    public static String label(Kind k, String v, Map<String, String> categories) {
        return switch (k) {
            case CATEGORY -> categories.getOrDefault(v, title(v.substring(v.lastIndexOf('/') + 1)));
            case GENDER -> v.equals("MALE") ? "Men" : "Women";
            case MIN_PRICE -> "From " + won(v);
            case MAX_PRICE -> "Up to " + won(v);
            case PRICE_BELOW -> "Under " + won(v);
            case COLOR -> v.equals("MULTI") ? "Multicolor" : title(v);
            case SIZE -> "Size " + v;
            case MATERIAL -> title(v);
            case ON_SALE -> "On sale";
        };
    }

    private static String any(Kind k) {
        return switch (k) {
            case CATEGORY -> "Any category";
            case GENDER -> "Men, women and unisex";
            case MIN_PRICE, MAX_PRICE, PRICE_BELOW -> "Any price";
            case COLOR -> "Any color";
            case SIZE -> "Any size";
            case MATERIAL -> "Any material";
            case ON_SALE -> "Include full price";
        };
    }

    private static String won(String v) { return "₩" + NumberFormat.getIntegerInstance(Locale.US).format(Long.parseLong(v)); }

    private static String title(String s) { return s.charAt(0) + s.substring(1).toLowerCase(Locale.ROOT).replace('_', ' '); }

    /** 답에 넣어도 되는 상품: 이번에 찾은 것만 */
    public static Hit hit(Result r, String styleNo) {
        for (List<Hit> hits : List.of(r.hits(), r.soldOutHits())) for (Hit h : hits) if (h.styleNo().equals(styleNo)) return h;
        return null;
    }
}
