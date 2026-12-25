package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer.Conflict;
import com.shop.ai.answer.AiAnswer.Side;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 회의에서 판단이 갈리는 상품을 찾는 규칙 (켜기-회의 A, AI-222). 총괄은 여기서 찾은 것만 설명하고 어느 쪽이 맞는지 정하지 않는다. DB를 읽지 않는다.
 * 품번이 같을 때만 묶는다: 이름이 같은 다른 상품이 있다. 빠진 부분이나 일부만 본 자료로는 만들지 않는다.
 */
final class MeetingConflicts {

    /** 판매 순위 몇 위까지를 잘 팔린다고 볼지 [제안] */
    static final int TOP = 10;

    enum Pair {
        DISCOUNT_LOW_STOCK("할인 요청이 있는데 재고가 적음"), DISCOUNT_SELLS_WELL("할인 요청이 있는데 이미 잘 팔림"), SELLS_WELL_LOW_STOCK("잘 팔리는데 재고가 적음");

        final String label;

        Pair(String label) { this.label = label; }
    }

    /**
     * 부분 하나가 조회한 것.
     * @param rows     답의 표에 쓴 줄. 재고는 그 사이즈의 다른 창고 줄까지
     * @param complete 조건에 맞는 줄을 모두 읽었고 담당 창고가 전부인가
     */
    record Seen(String agent, String tool, List<Map<String, Object>> rows, boolean complete) {}

    private MeetingConflicts() {}

    /** 조회 하나에서 견줄 줄을 꺼낸다 @param used 답의 표가 고른 줄의 번호 */
    static Seen seen(String agent, Outcome o, List<Integer> used) {
        List<Map<String, Object>> rows = used.stream().map(o.rows()::get).toList();
        if (!o.tool().equals("stock_search")) return new Seen(agent, o.tool(), rows, !o.truncated());
        // 한 창고의 줄만 보고 적다고 하지 않게, 답에 나온 사이즈는 조회한 창고를 모두 더한다. 품절만 조회했으면 다른 창고의 재고가 빠져 있다
        java.util.Set<List<String>> skus = rows.stream().map(MeetingConflicts::sku).collect(java.util.stream.Collectors.toSet());
        return new Seen(agent, o.tool(), o.rows().stream().filter(r -> skus.contains(sku(r))).toList(), !o.truncated() && o.warehouses() != null && o.warehouses().all() && !"Y".equals(o.args() == null ? null : o.args().get("soldOut")));
    }

    private static List<String> sku(Map<String, Object> r) { return List.of(Objects.toString(r.get("styleNo"), ""), Objects.toString(r.get("color"), ""), Objects.toString(r.get("size"), "")); }

    /** 무엇을 견주지 못했는지. "갈린 판단이 없다"로 읽히지 않게 한다 */
    static List<String> notCompared(List<Seen> seen) {
        List<String> l = new ArrayList<>();
        java.util.Set<String> tools = seen.stream().map(Seen::tool).collect(java.util.stream.Collectors.toSet());
        if (!tools.contains("price_requests")) l.add("가격 변경 요청 목록이 답에 없어 할인 요청과는 견주지 못했습니다.");
        if (!tools.contains("product_stat")) l.add("상품 판매 순위가 답에 없어 잘 팔리는 상품과는 견주지 못했습니다.");
        if (!tools.contains("stock_search")) l.add("재고가 답에 없어 재고가 적은 상품과는 견주지 못했습니다.");
        else if (seen.stream().noneMatch(s -> s.tool().equals("stock_search") && s.complete())) l.add("재고를 일부만 읽었거나 일부 창고만 볼 수 있어 재고가 적은지는 견주지 못했습니다.");
        return l;
    }

    /** @param lowStock 이 수량 이하면 재고가 적다. 고객 화면의 "남은 수량" 기준과 같은 정책값 */
    static List<Conflict> find(List<Seen> seen, int lowStock) {
        Map<String, Side> discount = new TreeMap<>(), sells = new HashMap<>(), low = new HashMap<>();
        for (Seen s : seen) {
            switch (s.tool()) {
                case "price_requests" -> s.rows().stream().filter(r -> "결재 대기".equals(r.get("approvalStatus")) && r.get("styleNo") != null).forEach(r -> discount.putIfAbsent(r.get("styleNo").toString(),
                        new Side(s.agent(), "가격 변경 요청 " + r.get("requestNo") + ", 최대 할인율 " + r.get("maxDiscountRt") + "%, 결재 대기" + (num(r.get("styleCnt")) > 1 ? " (상품 " + r.get("styleCnt") + "개 가운데 하나)" : ""))));
                case "product_stat" -> s.rows().stream().filter(r -> r.get("styleNo") != null && r.get("rank") != null && num(r.get("rank")) <= TOP).forEach(r -> sells.putIfAbsent(r.get("styleNo").toString(),
                        new Side(s.agent(), "판매 순위 " + r.get("rank") + "위, " + r.get("soldQty") + "장")));
                case "stock_search" -> {
                    if (s.complete()) lowStock(s, lowStock).forEach(low::putIfAbsent);
                }
                default -> { }
            }
        }
        List<Conflict> found = new ArrayList<>();
        discount.forEach((no, d) -> {
            add(found, no, Pair.DISCOUNT_LOW_STOCK, d, low.get(no));
            add(found, no, Pair.DISCOUNT_SELLS_WELL, d, sells.get(no));
        });
        sells.keySet().stream().sorted().forEach(no -> add(found, no, Pair.SELLS_WELL_LOW_STOCK, sells.get(no), low.get(no)));
        found.sort(Comparator.comparing(Conflict::styleNo));   // 같은 품번끼리. 짝의 차례는 그대로
        return List.copyOf(found);
    }

    /** 사이즈마다 모든 창고를 더한 수량으로 본다. 0장도 적은 것이다 */
    private static Map<String, Side> lowStock(Seen s, int lowStock) {
        record Sku(String styleNo, String color, String size) {}
        Map<Sku, Long> qty = new LinkedHashMap<>();
        for (Map<String, Object> r : s.rows()) if (r.get("styleNo") != null)
            qty.merge(new Sku(r.get("styleNo").toString(), Objects.toString(r.get("color"), ""), Objects.toString(r.get("size"), "")), num(r.get("orderableQty")), Long::sum);
        Map<String, List<String>> few = new LinkedHashMap<>();
        qty.forEach((k, v) -> { if (v <= lowStock) few.computeIfAbsent(k.styleNo(), x -> new ArrayList<>()).add(k.color() + " / " + k.size() + " " + v + "장"); });
        Map<String, Side> out = new LinkedHashMap<>();
        few.forEach((no, l) -> out.put(no, new Side(s.agent(), "재고 " + String.join(", ", l.subList(0, Math.min(3, l.size()))) + (l.size() > 3 ? " 외 " + (l.size() - 3) + "개" : ""))));
        return out;
    }

    private static void add(List<Conflict> to, String styleNo, Pair pair, Side a, Side b) {
        if (a != null && b != null) to.add(new Conflict(styleNo, pair.label, List.of(a, b)));
    }

    private static long num(Object v) { return v instanceof Number n ? n.longValue() : 0; }
}
