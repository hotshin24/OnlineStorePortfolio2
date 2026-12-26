package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswer.Conflict;
import com.shop.ai.answer.AiAnswer.Option;
import com.shop.ai.answer.AiAnswer.Side;
import com.shop.ai.answer.AiAnswer.Stock;
import com.shop.ai.answer.MeetingWords.Goods;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 회의에서 판단이 갈리는 상품을 찾는 규칙 (켜기-회의 A, AI-222). 총괄은 여기서 찾은 것의 차례만 고르고 어느 쪽이 맞는지 정하지 않는다. DB를 읽지 않는다.
 * 품번이 같을 때만 묶는다: 이름이 같은 다른 상품이 있다. 빠진 부분이나 일부만 본 자료로는 만들지 않고, 견주지 못한 것은 까닭과 함께 적는다.
 * 모델이 답의 표에 무엇을 골랐는지는 보지 않는다: 조회한 줄을 모두 견준다 (STB-158 HX-11).
 */
final class MeetingConflicts {

    /** 판매 순위 몇 위까지를 잘 팔린다고 볼지 [제안] */
    static final int TOP = 10;
    static final String PENDING = "결재 대기";
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    enum Pair {
        DISCOUNT_LOW_STOCK("할인 요청이 있는데 재고가 적음"), DISCOUNT_SELLS_WELL("할인 요청이 있는데 이미 잘 팔림"), SELLS_WELL_LOW_STOCK("잘 팔리는데 재고가 적음");

        final String label;

        Pair(String label) { this.label = label; }
    }

    /**
     * 부분 하나나 서버가 조회한 것.
     * @param rows     조회한 줄 모두
     * @param complete 조건에 맞는 줄을 모두 읽었고 담당 창고가 전부인가
     * @param period   조회한 기간 "2026-12-20 ~ 2026-12-26", 기간이 없는 자료면 null
     * @param head     요청 하나를 읽은 것이면 그 요청의 요약, 아니면 빈 것
     */
    record Seen(String agent, String tool, List<Map<String, Object>> rows, boolean complete, String period, LocalDateTime at, Map<String, Object> head) {
        Seen(String agent, String tool, List<Map<String, Object>> rows, boolean complete) { this(agent, tool, rows, complete, null, null, Map.of()); }
    }

    private MeetingConflicts() {}

    static Seen seen(String agent, Outcome o) {
        // 품절만 조회했으면 다른 창고에 남은 재고가 빠져 있다
        boolean whole = !o.truncated() && (!o.tool().equals("stock_search") || o.warehouses() != null && o.warehouses().all() && !"Y".equals(o.args() == null ? null : o.args().get("soldOut")));
        Object from = o.conditions().get("from"), to = o.conditions().get("to");
        return new Seen(agent, o.tool(), o.rows(), whole, from == null || to == null ? null : from + " ~ " + to, o.asOf(), o.tool().equals("price_request") ? o.summary() : Map.of());
    }

    /** @param used 답의 표가 고른 줄. 견주는 데 쓰지 않는다 */
    static Seen seen(String agent, Outcome o, List<Integer> used) { return seen(agent, o); }

    /**
     * 이 회차가 볼 요청과 상품. 정했으면 다른 요청은 갈린 판단, 결론, 도우미의 값 어디에도 나오지 않는다. 정한 요청이 없거나 끝났으면 남는 것이 없는 것이고, 그렇다고 다른 요청을 보이지 않는다 (HX-41)
     * @param requestNos null이면 전체 @param styleNos null이면 전체
     */
    record Focus(java.util.Collection<String> requestNos, java.util.Collection<String> styleNos) {
        static final Focus EVERYTHING = new Focus(null, null);

        boolean has(String styleNo) { return styleNos == null || styleNos.contains(styleNo); }

        private boolean asks(Object requestNo) { return requestNos == null || requestNos.contains(Objects.toString(requestNo, "")); }

        /** 정하지 않은 요청의 줄을 뺀 것. 요청 하나를 읽은 것이 정한 요청이 아니면 null */
        Seen narrow(Seen s) {
            if (s.tool().equals("price_request")) return asks(s.head().get("requestNo")) ? s : null;
            if (!s.tool().equals("price_requests")) return s;
            return new Seen(s.agent(), s.tool(), s.rows().stream().filter(r -> asks(r.get("requestNo"))).toList(), s.complete(), s.period(), s.at(), s.head());
        }
    }

    /** 재고를 견줘야 할 품번: 결재를 기다리는 요청의 상품과 잘 팔리는 상품 */
    static Set<String> toCheck(List<Seen> seen) {
        Set<String> l = new TreeSet<>(requests(seen).keySet());
        ranks(seen).forEach((no, r) -> { if (r.stream().anyMatch(x -> x.rank() <= TOP)) l.add(no); });
        return l;
    }

    /** 상품이 둘 이상이라 목록에는 첫 상품만 나온 결재 대기 요청 */
    static Set<String> manyStyles(List<Seen> seen) {
        return seen.stream().filter(s -> s.tool().equals("price_requests")).flatMap(s -> s.rows().stream()).filter(r -> PENDING.equals(r.get("approvalStatus")) && num(r.get("styleCnt")) > 1 && r.get("requestNo") != null)
                .map(r -> r.get("requestNo").toString()).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** 결재를 기다리는 요청 모두. 할인 한도는 요청 하나를 읽어야 있다. 상품이 여럿인 것부터 */
    static List<String> waiting(List<Seen> seen) {
        Set<String> l = new LinkedHashSet<>(manyStyles(seen));
        requests(seen).values().stream().flatMap(List::stream).map(Request::no).filter(no -> !no.isEmpty()).forEach(l::add);
        return List.copyOf(l);
    }

    static List<AiAnswer.Discount> discounts(List<Seen> seen, String no) { return requests(seen).getOrDefault(no, List.of()).stream().map(Request::value).toList(); }

    static List<AiAnswer.Rank> rankOf(List<Seen> seen, String no) { return ranks(seen).getOrDefault(no, List.of()).stream().map(Rank::value).distinct().toList(); }

    /** 읽은 결재 대기 요청의 상품 모두. 갈린 판단이 없어도 있다 */
    static Set<String> requested(List<Seen> seen) { return requests(seen).keySet(); }

    /** 이 요청에 든 상품 */
    static List<String> stylesOf(List<Seen> seen, java.util.Collection<String> requestNos) { return requests(seen).entrySet().stream().filter(e -> e.getValue().stream().anyMatch(r -> requestNos.contains(r.no()))).map(Map.Entry::getKey).toList(); }

    /** 다 읽은 재고의 마지막 조회: 적은 옵션 셋과 모든 옵션의 합계. 다 읽지 못했거나 읽지 못한 수량이 있으면 null */
    static Stock stock(List<Seen> seen, String no) {
        Seen last = of(seen, "stock_search").stream().filter(s -> s.complete() && s.rows().stream().anyMatch(r -> no.equals(r.get("styleNo")))).reduce((a, b) -> a.at() != null && b.at() != null && a.at().isAfter(b.at()) ? a : b).orElse(null);
        if (last == null) return null;
        List<Map<String, Object>> mine = last.rows().stream().filter(r -> no.equals(r.get("styleNo"))).toList();
        if (mine.stream().anyMatch(r -> r.get("orderableQty") == null)) return null;
        Map<Sku, Long> qty = new LinkedHashMap<>();
        for (Map<String, Object> r : mine) qty.merge(new Sku(no, Objects.toString(r.get("color"), ""), Objects.toString(r.get("size"), "")), num(r.get("orderableQty")), Long::sum);
        return new Stock(qty.entrySet().stream().sorted(Map.Entry.comparingByValue()).limit(3).map(e -> new Option(e.getKey().color(), e.getKey().size(), e.getValue())).toList(), qty.values().stream().mapToLong(Long::longValue).sum(), qty.size(), at(last));
    }

    /** 조회한 기간마다의 상품 순위, 앞의 다섯 줄 */
    static List<AiAnswer.Ranking> rankings(List<Seen> seen) {
        return of(seen, "product_stat").stream().filter(s -> s.rows().stream().anyMatch(r -> r.get("styleNo") != null && r.get("rank") != null)).map(s -> new AiAnswer.Ranking(from(s), to(s), at(s), s.rows().stream().filter(r -> r.get("styleNo") != null && r.get("rank") != null)
                .sorted(Comparator.comparingLong(r -> num(r.get("rank")))).limit(5).map(r -> new AiAnswer.Ranked(num(r.get("rank")), r.get("styleNo").toString(), Objects.toString(r.get("name"), null), r.get("soldQty") == null ? null : num(r.get("soldQty")), r.get("salesAmt") == null ? null : num(r.get("salesAmt")))).toList())).distinct().toList();
    }

    private static String from(Seen s) { return s.period() == null ? null : s.period().split(" ~ ")[0]; }

    private static String to(Seen s) { return s.period() == null ? null : s.period().split(" ~ ")[1]; }

    /** 무엇을 견주지 못했는지와 그 까닭. "갈린 판단이 없다"로 읽히지 않게 한다 */
    static List<String> notCompared(List<Seen> seen) {
        List<String> l = new ArrayList<>();
        List<Seen> price = of(seen, "price_requests"), one = of(seen, "price_request"), rank = of(seen, "product_stat"), stock = of(seen, "stock_search");
        if (price.isEmpty() && one.isEmpty()) l.add("가격 변경 요청 목록이 답에 없어 할인 요청과는 견주지 못했습니다.");
        else if (price.stream().anyMatch(s -> !s.complete())) l.add("가격 변경 요청을 일부만 읽어, 읽지 못한 할인 요청과는 견주지 못했습니다.");
        else if (requests(seen).isEmpty()) l.add("읽은 가격 변경 요청에 결재를 기다리는 것이 없어 할인 요청과는 견주지 못했습니다.");
        for (String no : manyStyles(seen)) {
            long all = price.stream().flatMap(s -> s.rows().stream()).filter(r -> no.equals(r.get("requestNo"))).mapToLong(r -> num(r.get("styleCnt"))).max().orElse(0), read = requests(seen).values().stream().filter(r -> r.stream().anyMatch(x -> x.no().equals(no))).count();
            if (read < all) l.add("가격 변경 요청 " + no + "의 상품 " + all + "개 가운데 " + read + "개만 견줬습니다.");
        }
        if (rank.isEmpty()) l.add("상품 판매 순위가 답에 없어 잘 팔리는 상품과는 견주지 못했습니다.");
        else if (rank.stream().noneMatch(s -> s.rows().stream().anyMatch(r -> r.get("styleNo") != null))) l.add(rank.stream().allMatch(s -> s.rows().isEmpty()) ? "조회한 기간에 팔린 상품이 없어 판매 순위와는 견주지 못했습니다." : "상품마다의 판매 순위가 아니라 분류나 브랜드의 순위만 읽어 잘 팔리는 상품과는 견주지 못했습니다.");
        else if (rank.stream().allMatch(s -> !s.complete() && s.rows().stream().mapToLong(r -> num(r.get("rank"))).max().orElse(0) < TOP)) l.add("판매 순위를 일부만 읽어 " + TOP + "위까지 견주지 못했습니다.");
        if (stock.isEmpty()) l.add("재고가 답에 없어 재고가 적은 상품과는 견주지 못했습니다.");
        else {
            Set<String> known = stock.stream().filter(Seen::complete).flatMap(s -> s.rows().stream()).filter(r -> r.get("orderableQty") != null).map(r -> Objects.toString(r.get("styleNo"), "")).collect(Collectors.toSet());
            List<String> not = toCheck(seen).stream().filter(no -> !known.contains(no)).toList();
            if (stock.stream().noneMatch(Seen::complete)) l.add("재고를 일부만 읽었거나 일부 창고만 볼 수 있어 재고가 적은지는 견주지 못했습니다.");
            else if (!not.isEmpty()) l.add("재고를 모두 읽지 못해 견주지 못한 상품이 " + not.size() + "개 있습니다: " + String.join(", ", not.subList(0, Math.min(5, not.size()))) + (not.size() > 5 ? " 외" : "") + ".");
        }
        return l;
    }

    /** @param lowStock 이 수량 이하면 재고가 적다. 고객 화면의 "남은 수량" 기준과 같은 정책값 */
    static List<Conflict> find(List<Seen> seen, int lowStock) { return find(seen, lowStock, no -> new Goods(null, "장")); }

    /** @param goods 품번 → 상품 이름과 세는 말. 사실의 글은 화면이 읽는 모양이라 세는 말을 "장"으로 두고, 바른 말은 unit으로 준다 */
    static List<Conflict> find(List<Seen> seen, int lowStock, Function<String, Goods> goods) {
        Map<String, Side> discount = new TreeMap<>(), sells = new TreeMap<>(), low = lowStock(seen, lowStock);
        requests(seen).forEach((no, l) -> discount.put(no, new Side(l.getFirst().agent(), l.stream().map(Request::fact).distinct().collect(Collectors.joining(" / ")), null, l.stream().map(Request::value).toList(), null)));
        ranks(seen).forEach((no, l) -> {
            if (l.stream().noneMatch(r -> r.rank() <= TOP)) return;
            sells.put(no, new Side(l.getFirst().agent(), l.stream().map(Rank::fact).distinct().collect(Collectors.joining(" / ")) + (l.stream().map(Rank::rank).distinct().count() > 1 ? " (조회마다 다름)" : ""), null, null, l.stream().map(Rank::value).distinct().toList()));
        });
        List<Conflict> found = new ArrayList<>();
        discount.forEach((no, d) -> {
            add(found, no, Pair.DISCOUNT_LOW_STOCK, d, low.get(no));
            add(found, no, Pair.DISCOUNT_SELLS_WELL, d, sells.get(no));
        });
        sells.forEach((no, s) -> add(found, no, Pair.SELLS_WELL_LOW_STOCK, s, low.get(no)));
        found.sort(Comparator.comparing(Conflict::styleNo));   // 같은 품번끼리. 짝의 차례는 그대로
        return found.stream().map(c -> new Conflict(c.styleNo(), c.pair(), c.sides(), goods.apply(c.styleNo()).name(), goods.apply(c.styleNo()).unit())).toList();
    }

    /** 견줄 자료가 두 가지 이상 있는가: 결재를 기다리는 요청의 목록, 상품의 판매 순위, 다 읽은 재고. 하나뿐이면 갈린 것이 없다고도 할 수 없다 */
    static boolean compared(List<Seen> seen) {
        int n = 0;
        if (!of(seen, "price_requests").isEmpty() || !of(seen, "price_request").isEmpty()) n++;
        if (of(seen, "product_stat").stream().anyMatch(s -> s.rows().stream().anyMatch(r -> r.get("styleNo") != null))) n++;
        if (of(seen, "stock_search").stream().anyMatch(Seen::complete)) n++;
        return n > 1;
    }

    private static List<Seen> of(List<Seen> seen, String tool) { return seen.stream().filter(s -> s.tool().equals(tool)).toList(); }

    private record Request(String agent, String no, double rate, String fact, AiAnswer.Discount value) {}

    private static String at(Seen s) { return s.at() == null ? null : s.at().toString(); }

    private static java.math.BigDecimal dec(Object v) { return v instanceof Number n ? new java.math.BigDecimal(n.toString()) : null; }

    /** 품번 → 결재를 기다리는 요청 모두, 할인율이 큰 것부터. 요청 하나를 읽은 것이 있으면 상품마다의 할인율이 있는 그것을 쓴다 */
    private static Map<String, List<Request>> requests(List<Seen> seen) {
        Map<String, Map<String, Request>> out = new TreeMap<>();
        for (Seen s : of(seen, "price_request")) {
            if (!PENDING.equals(s.head().get("approvalStatus")) || s.head().get("requestNo") == null) continue;
            String no = s.head().get("requestNo").toString();
            for (Map<String, Object> r : s.rows()) if (r.get("styleNo") != null) {
                Object rate = r.get("styleMaxDiscountRt") != null ? r.get("styleMaxDiscountRt") : r.get("discountRt");
                Request x = new Request(s.agent(), no, rate(rate), "가격 변경 요청 " + no + (rate == null ? "" : ", 최대 할인율 " + rate + "%") + ", 결재 대기",
                        new AiAnswer.Discount(no, PENDING, dec(rate), dec(r.get("styleLimitRt") != null ? r.get("styleLimitRt") : s.head().get("limitRt")), r.get("overLimit") == null ? null : "예".equals(r.get("overLimit")) || Boolean.TRUE.equals(r.get("overLimit")), null, at(s)));
                out.computeIfAbsent(r.get("styleNo").toString(), k -> new LinkedHashMap<>()).merge(no, x, (a, b) -> b.rate() > a.rate() ? b : a);
            }
        }
        for (Seen s : of(seen, "price_requests")) for (Map<String, Object> r : s.rows()) {
            if (!PENDING.equals(r.get("approvalStatus")) || r.get("styleNo") == null) continue;
            String no = Objects.toString(r.get("requestNo"), "");
            out.computeIfAbsent(r.get("styleNo").toString(), k -> new LinkedHashMap<>()).putIfAbsent(no, new Request(s.agent(), no, rate(r.get("maxDiscountRt")), "가격 변경 요청 " + no
                    + (r.get("maxDiscountRt") == null ? "" : ", 최대 할인율 " + r.get("maxDiscountRt") + "%") + ", 결재 대기" + (num(r.get("styleCnt")) > 1 ? " (상품 " + r.get("styleCnt") + "개 가운데 하나)" : ""),
                    new AiAnswer.Discount(no, PENDING, dec(r.get("maxDiscountRt")), null, null, r.get("styleCnt") == null ? null : num(r.get("styleCnt")), at(s))));
        }
        Map<String, List<Request>> sorted = new TreeMap<>();
        out.forEach((no, m) -> sorted.put(no, m.values().stream().sorted(Comparator.comparingDouble(Request::rate).reversed()).toList()));
        return sorted;
    }

    private record Rank(String agent, long rank, String fact, AiAnswer.Rank value) {}

    /** 품번 → 조회마다의 순위. 순위는 기간이 다르면 다른 값이라 늘 기간을 함께 적는다 (HX-15, 18) */
    private static Map<String, List<Rank>> ranks(List<Seen> seen) {
        Map<String, List<Rank>> out = new TreeMap<>();
        for (Seen s : of(seen, "product_stat")) for (Map<String, Object> r : s.rows()) if (r.get("styleNo") != null && r.get("rank") != null)
            out.computeIfAbsent(r.get("styleNo").toString(), k -> new ArrayList<>()).add(new Rank(s.agent(), num(r.get("rank")),
                    "판매 순위 " + r.get("rank") + "위" + (r.get("soldQty") == null ? "" : ", " + r.get("soldQty") + "장") + (s.period() == null ? "" : " (" + s.period() + ")") + ", 판매 금액 기준",
                    new AiAnswer.Rank(num(r.get("rank")), r.get("soldQty") == null ? null : num(r.get("soldQty")), r.get("salesAmt") == null ? null : num(r.get("salesAmt")), from(s), to(s), at(s))));
        return out;
    }

    private record Sku(String styleNo, String color, String size) {
        String name() { return (color + " / " + size).replaceAll("^ / | / $", ""); }
    }

    /**
     * 사이즈마다 모든 창고를 더한 수량으로 본다. 0장도 적은 것이다. 다 읽은 조회만 쓰고, 수량을 읽지 못한 줄이 있는 사이즈는 견주지 않는다.
     * 조회마다 수량이 다르면 하나를 고르지 않고 읽은 시각과 함께 모두 적는다
     */
    private static Map<String, Side> lowStock(List<Seen> seen, int lowStock) {
        Map<Sku, Map<String, Long>> reads = new LinkedHashMap<>();   // 사이즈 → 읽은 시각 → 수량
        Map<String, String> agents = new LinkedHashMap<>();
        for (Seen s : of(seen, "stock_search")) {
            if (!s.complete()) continue;
            Map<Sku, Long> qty = new LinkedHashMap<>();
            Set<Sku> unknown = new LinkedHashSet<>();
            for (Map<String, Object> r : s.rows()) if (r.get("styleNo") != null) {
                Sku k = new Sku(r.get("styleNo").toString(), Objects.toString(r.get("color"), ""), Objects.toString(r.get("size"), ""));
                if (r.get("orderableQty") == null) unknown.add(k);
                else qty.merge(k, num(r.get("orderableQty")), Long::sum);
            }
            unknown.forEach(qty::remove);
            qty.forEach((k, v) -> {
                reads.computeIfAbsent(k, x -> new TreeMap<>()).put(s.at() == null ? "" : CLOCK.format(s.at()), v);
                agents.putIfAbsent(k.styleNo(), s.agent());
            });
        }
        Map<String, List<String>> few = new LinkedHashMap<>();
        Map<String, List<Option>> options = new LinkedHashMap<>();
        reads.forEach((k, at) -> {
            if (at.values().stream().noneMatch(v -> v <= lowStock)) return;
            boolean same = at.values().stream().distinct().count() == 1;
            options.computeIfAbsent(k.styleNo(), x -> new ArrayList<>()).add(new Option(k.color(), k.size(), ((TreeMap<String, Long>) at).lastEntry().getValue()));
            few.computeIfAbsent(k.styleNo(), x -> new ArrayList<>()).add(k.name() + " " + (same ? at.values().iterator().next() + "장"
                    : at.entrySet().stream().map(e -> e.getValue() + "장(" + e.getKey() + ")").collect(Collectors.joining(", ")) + " 조회마다 다름"));
        });
        Map<String, Side> out = new LinkedHashMap<>();
        few.forEach((no, l) -> {
            Seen last = of(seen, "stock_search").stream().filter(s -> s.complete() && s.rows().stream().anyMatch(r -> no.equals(r.get("styleNo")))).reduce((a, b) -> a.at() != null && b.at() != null && a.at().isAfter(b.at()) ? a : b).orElseThrow();
            List<Map<String, Object>> mine = last.rows().stream().filter(r -> no.equals(r.get("styleNo"))).toList();
            boolean known = mine.stream().allMatch(r -> r.get("orderableQty") != null);   // 읽지 못한 수량이 있으면 전체를 말하지 않는다
            long all = mine.stream().mapToLong(r -> num(r.get("orderableQty"))).sum();
            Stock stock = !known ? null : new Stock(options.get(no).stream().sorted(Comparator.comparingLong(Option::qty)).toList(), all, (int) mine.stream().map(r -> r.get("color") + "/" + r.get("size")).distinct().count(), last.at() == null ? null : last.at().toString());
            out.put(no, new Side(agents.get(no), "재고 " + String.join(", ", l.subList(0, Math.min(3, l.size()))) + " (주문 가능)" + (l.size() > 3 ? " 외 " + (l.size() - 3) + "개" : ""), stock, null, null));
        });
        return out;
    }

    private static void add(Collection<Conflict> to, String styleNo, Pair pair, Side a, Side b) {
        if (a != null && b != null) to.add(new Conflict(styleNo, pair.label, List.of(a, b)));
    }

    private static double rate(Object v) { return v instanceof Number n ? n.doubleValue() : -1; }

    private static long num(Object v) { return v instanceof Number n ? n.longValue() : 0; }
}
