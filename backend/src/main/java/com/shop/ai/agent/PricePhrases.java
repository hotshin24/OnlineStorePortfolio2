package com.shop.ai.agent;

import com.shop.ai.answer.AiPhrases;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * 가격 결재 도우미의 문장표 (AI-141 B, 켜기-가격 A). 모델은 항목만 고르고 문장은 조회한 값으로 여기서 쓴다.
 * 승인과 반려를 권하는 항목이 없다. 요청의 제목처럼 사람이 적은 글은 옮기지 않는다. 볼 권한이 없는 값은 "없음"이나 0이 아니라 권한이 없다고 쓴다.
 */
final class PricePhrases implements AiPhrases {

    private static final int LINES = 5;
    private static final List<Item> ITEMS = List.of(
            new Item("REQUEST_LIST", "가격 변경 요청 목록", "요청의 목록, 건수, 결재를 기다리는 요청을 물을 때. price_requests의 결과", true),
            new Item("STATUS", "요청의 상태", "요청 하나가 지금 어떤 상태인지, 결재할 것이 남았는지 물을 때. 요청 하나를 물으면 늘 고른다. price_request의 결과", true),
            new Item("CHANGE", "바뀌는 가격과 기간", "무엇이 언제부터 얼마로 바뀌는지 물을 때. 요청 하나를 정리해 달라고 하면 늘 고른다. price_request의 결과", true),
            new Item("APPROVAL_BASIS", "결재가 필요한 까닭", "왜 결재가 필요한지, 할인율과 한도를 물을 때. price_request의 결과", true),
            new Item("RETURN", "돌아오는 가격과 때", "언제 얼마로 돌아오는지, 끝나는 때를 물을 때. price_request의 결과", true),
            new Item("REASON", "요청한 사유와 때", "왜, 언제 요청했는지 물을 때. price_request의 결과", true),
            new Item("OTHER_PLANNED", "다른 예약", "같은 상품에 다른 가격 예약이 있는지 물을 때. price_request나 style_prices의 결과", true),
            new Item("PAST_PRICES", "지난 가격", "상품의 지난 가격이나 지금 가격을 물을 때. style_prices의 결과", true),
            new Item("STOCK", "재고", "재고를 물을 때. 볼 권한이 없어도 고른다. style_facts의 결과", true),
            new Item("SOLD", "판매량", "얼마나 팔렸는지 물을 때. 볼 권한이 없어도 고른다. style_facts의 결과", true),
            new Item("HUMAN_DECIDES", "결정", "승인이나 반려를 해도 되는지, 어느 쪽이 나은지 물을 때", false),
            new Item("NO_DATA", "답할 수 없음", "이 도구들로 알 수 없는 것을 물을 때. 매출 예측, 할인의 효과, 법에 맞는지 등", false));

    @Override public List<Item> items() { return ITEMS; }

    @Override public String write(Pick p, Outcome o) {
        return switch (p.item()) {
            case "HUMAN_DECIDES" -> HUMAN;
            case "NO_DATA" -> "이 도우미가 읽는 자료로는 답할 수 없는 부분이 있습니다. 매출 예측, 할인의 효과, 법에 맞는지는 다루지 않습니다.";
            case "REQUEST_LIST" -> is(o, "price_requests") ? list(o) : null;
            case "STATUS" -> request(o) ? status(o.summary()) : null;
            case "CHANGE" -> request(o) ? lines(p, o, PricePhrases::change) : null;
            case "APPROVAL_BASIS" -> request(o) ? basis(p, o) : null;
            case "RETURN" -> request(o) ? lines(p, o, PricePhrases::back) : null;
            case "REASON" -> request(o) ? reason(p, o) : null;
            case "OTHER_PLANNED" -> request(o) ? others(p, o) : prices(o) ? planned(o) : null;
            case "PAST_PRICES" -> prices(o) ? past(o) : null;
            case "STOCK" -> facts(o) ? stock(o) : null;
            case "SOLD" -> facts(o) ? sold(o) : null;
            default -> null;
        };
    }

    /** 읽은 요청의 상태는 모델이 고르지 않아도 늘 보인다: 이미 끝난 요청을 아직 결재할 것으로 읽지 않게 */
    @Override public List<Pick> along(List<Pick> picks, Map<String, Outcome> evidence) {
        return evidence.entrySet().stream().filter(e -> request(e.getValue())).map(e -> new Pick("STATUS", null, e.getKey())).toList();
    }

    /** 요청 하나를 읽었으면 서버의 규칙이 고른 점을 늘 보인다. 걸린 것이 없어도 문제가 없다는 뜻이 아님을 밝힌다 */
    @Override public List<String> checkPoints(Map<String, Outcome> evidence) {
        List<Outcome> read = evidence.values().stream().filter(PricePhrases::request).toList();
        List<String> l = new ArrayList<>();
        for (Outcome o : read) {
            String who = read.stream().map(x -> x.summary().get("requestNo")).distinct().count() > 1 ? o.summary().get("requestNo") + ": " : "";
            List<String> checks = o.summary().get("checks") instanceof List<?> c ? c.stream().map(Object::toString).toList() : List.of();
            if (checks.isEmpty()) l.add(who + "정해 둔 확인할 점에 걸린 것이 없습니다. 문제가 없다는 뜻은 아닙니다");
            checks.forEach(c -> l.add(who + c));
            if (o.truncated()) l.add(who + "줄이 많아 앞의 " + o.rows().size() + "줄만 읽고 확인했습니다");
        }
        return l.stream().distinct().toList();
    }

    // ---------------------------------------------------------------- 요청 하나

    /** 지금 결재할 것이 남은 요청인지 */
    private static boolean waiting(Map<String, Object> s) { return !yes(s, "withdrawn") && "결재 대기".equals(s.get("approvalStatus")); }

    private static String status(Map<String, Object> s) {
        String head = "요청 " + s.get("requestNo") + ": ";
        if (yes(s, "withdrawn")) return head + "철회한 요청이라 결재할 것이 없습니다.";
        if (!yes(s, "approvalRequired")) return head + "결재가 필요 없는 요청입니다.";
        if (waiting(s)) return head + "결재를 기다리고 있습니다.";
        return head + "결재 상태는 \"" + s.get("approvalStatus") + "\"입니다" + (s.get("decidedAt") == null ? "" : " (" + at(s.get("decidedAt")) + ")") + ". 지금 결재할 것이 없습니다.";
    }

    private static String change(Map<String, Object> r) {
        String head = head(r);
        if ("종료 바꾸기".equals(r.get("type"))) return head + "특가가 끝나는 때를 " + (r.get("beforeEndAt") == null ? "정하지 않은 것" : at(r.get("beforeEndAt"))) + "에서 " + at(r.get("endAt")) + "로 바꿉니다" + state(r) + ".";
        String price = r.get("currentPrice") == null ? won(r.get("newPrice")) + "으로 정합니다. 지금 가격은 찾지 못했습니다" : won(r.get("currentPrice")) + "에서 " + won(r.get("newPrice")) + "으로 바뀝니다";
        return head + r.get("type") + (last(r.get("type")) ? "이 " : "가 ") + price + state(r) + ". " + at(r.get("startAt")) + "부터" + (r.get("endAt") == null ? "이고 끝나는 때는 없습니다." : " " + at(r.get("endAt")) + "까지입니다.")
                + (r.get("discountRt") == null ? "" : " 정가 대비 " + rate(r.get("discountRt")) + " 할인입니다.");
    }

    /** 받침으로 끝나는 말인지 */
    private static boolean last(Object word) { char c = word.toString().charAt(word.toString().length() - 1); return c >= '가' && c <= '힣' && (c - '가') % 28 != 0; }

    private static String back(Map<String, Object> r) {
        if (!"판매가".equals(r.get("type"))) return null;
        String head = head(r);
        if (r.get("endAt") == null) return head + "끝나는 때가 없어 저절로 돌아오지 않습니다" + state(r) + ".";
        if (r.get("returnPrice") == null) return head + at(r.get("endAt")) + "에 끝나는데 돌아올 가격을 찾지 못했습니다" + state(r) + ".";
        return head + at(r.get("returnAt")) + "에 " + won(r.get("returnPrice")) + "으로 돌아옵니다" + state(r) + ".";
    }

    /** 한도 초과는 요청이 저장한 근거를 옮긴다. 다시 판정하지 않는다 */
    private static String basis(Pick p, Outcome o) {
        Map<String, Object> s = o.summary();
        List<String> l = new ArrayList<>();
        l.add(yes(s, "approvalRequired") ? (waiting(s) ? "결재가 필요한 요청입니다. 상품 " : "결재가 필요했던 요청입니다. 상품 ") + s.get("styleCnt") + "개" + (s.get("maxDiscountRt") == null ? "" : ", 가장 큰 할인율 " + rate(s.get("maxDiscountRt")))
                + (num(s.get("overLimitStyleCnt")) > 0 ? ", 할인 한도를 넘는 상품 " + s.get("overLimitStyleCnt") + "개" : "") + "입니다." : "결재가 필요 없는 요청입니다.");
        List<String> each = rows(p, o).stream().filter(r -> r.get("styleLimitRt") != null).map(r -> r.get("styleNo") + ": 요청의 최대 할인율 " + rate(r.get("styleMaxDiscountRt")) + ", 한도 " + rate(r.get("styleLimitRt"))
                + ("예".equals(r.get("overLimit")) ? "로 한도를 넘습니다." : "로 한도 안입니다.")).distinct().toList();
        l.addAll(cut(each));
        return String.join("\n", l);
    }

    private static String reason(Pick p, Outcome o) {
        List<String> why = rows(p, o).stream().map(r -> r.get("reason")).filter(Objects::nonNull).map(Object::toString).distinct().toList();
        Object when = o.summary().get("requestedAt");
        return why.isEmpty() && when == null ? null : (when == null ? "" : "요청한 때는 " + at(when) + "입니다. ") + (why.isEmpty() ? "정해 둔 사유가 없습니다." : "고른 사유는 " + String.join(", ", why) + "입니다.");
    }

    private static String others(Pick p, Outcome o) {
        List<String> l = rows(p, o).stream().filter(r -> num(r.get("otherPlannedCnt")) > 0).map(r -> head(r) + "다른 요청의 예약이 " + r.get("otherPlannedCnt") + "건 있습니다.").distinct().toList();
        if (!l.isEmpty()) return String.join("\n", cut(l));
        return rows(p, o).isEmpty() ? null : o.truncated() ? "읽은 줄에서는 같은 대상에 다른 요청의 예약을 찾지 못했습니다. 앞의 " + o.rows().size() + "줄만 읽었습니다." : "같은 대상에 다른 요청의 예약이 없습니다.";
    }

    // ---------------------------------------------------------------- 목록, 상품의 가격, 재고와 판매량

    private static String list(Outcome o) {
        Map<String, Object> c = o.conditions();
        String what = ("내가 결재할 것만".equals(c.get("waitingForMe")) ? "내가 결재할 수 있는 " : "") + (c.get("approval") == null || "전체".equals(c.get("approval")) ? "가격 변경 요청" : "\"" + c.get("approval") + "\" 상태의 가격 변경 요청");
        if (o.rows().isEmpty()) return what + "이 없습니다. 철회한 요청은 세지 않았습니다.";
        List<String> l = new ArrayList<>(List.of(what + "이 " + o.totalCnt() + "건입니다. 철회한 요청은 세지 않았습니다."));
        List<String> each = o.rows().stream().map(r -> r.get("requestNo") + ": " + r.get("styleNo") + (num(r.get("styleCnt")) > 1 ? " 외 " + (num(r.get("styleCnt")) - 1) + "개" : "") + ", " + r.get("approvalStatus")
                + (r.get("maxDiscountRt") == null ? "" : ", 최대 할인율 " + rate(r.get("maxDiscountRt"))) + (num(r.get("overLimitStyleCnt")) > 0 ? ", 한도를 넘는 상품 " + r.get("overLimitStyleCnt") + "개" : "")
                + (r.get("requestedAt") == null ? "" : ", " + at(r.get("requestedAt")) + " 요청")).toList();
        l.addAll(each.stream().limit(LINES).toList());
        if (o.totalCnt() > LINES && each.size() > LINES) l.add("이 밖에 " + (o.totalCnt() - LINES) + "건이 있습니다.");
        return String.join("\n", l);
    }

    private static String planned(Outcome o) {
        List<Map<String, Object>> on = o.rows().stream().filter(r -> "예약".equals(r.get("state")) && !List.of("반려", "결재 기한 경과").contains(Objects.toString(r.get("approvalStatus"), ""))).toList();
        if (on.isEmpty()) return o.truncated() ? null : no(o) + "아직 시작하지 않은 가격 예약이 없습니다.";
        return String.join("\n", cut(on.stream().map(r -> no(o) + "예약된 " + price(r) + (r.get("requestNo") == null ? "" : ", 요청 " + r.get("requestNo")) + ".").toList()));
    }

    private static String past(Outcome o) {
        List<Map<String, Object>> on = o.rows().stream().filter(r -> List.of("적용 중", "끝남").contains(Objects.toString(r.get("state"), ""))).toList();
        return on.isEmpty() ? null : String.join("\n", cut(on.stream().map(r -> no(o) + ("끝남".equals(r.get("state")) ? "지난 " : "지금 적용 중인 ") + price(r) + ".").toList()));
    }

    private static String price(Map<String, Object> r) {
        return r.get("type") + " " + target(r) + " " + won(r.get("amount")) + ", " + at(r.get("startAt")) + "부터" + (r.get("endAt") == null ? "" : " " + at(r.get("endAt")) + "까지");
    }

    private static String stock(Outcome o) {
        Object q = o.summary().get("orderableQty");
        return no(o) + (q == null ? "재고는 볼 권한이 없습니다. 재고 조회 권한과 모든 창고의 담당이 있어야 보입니다." : "지금 모든 창고에서 일반 주문을 받을 수 있는 수량은 " + n(q) + "장입니다.");
    }

    private static String sold(Outcome o) {
        Object q = o.summary().get("soldQty");
        if (q == null) return no(o) + "판매량은 볼 권한이 없습니다. 상품 통계 조회 권한이 있어야 보입니다.";
        long lost = num(o.summary().get("unconfirmedDays"));
        return no(o) + o.conditions().get("from") + "부터 " + o.conditions().get("to") + "까지 결제된 수량은 " + n(q) + "장입니다. 취소와 반품은 빼지 않았습니다." + (lost > 0 ? " 집계를 확인하지 못한 날이 " + lost + "일 있어 적게 잡혔을 수 있습니다." : "");
    }

    // ---------------------------------------------------------------- 값 읽기

    private static boolean is(Outcome o, String tool) { return o != null && o.ok() && tool.equals(o.tool()); }

    /** 없는 요청과 볼 수 없는 요청은 똑같이 요약이 비어 있다 */
    private static boolean request(Outcome o) { return is(o, "price_request") && o.summary().get("requestNo") != null; }

    private static boolean prices(Outcome o) { return is(o, "style_prices") && !o.rows().isEmpty(); }

    private static boolean facts(Outcome o) { return is(o, "style_facts") && o.summary().get("styleNo") != null; }

    private static List<Map<String, Object>> rows(Pick p, Outcome o) { return o.rows().stream().filter(r -> p.styleNo() == null || p.styleNo().equals(r.get("styleNo"))).toList(); }

    private static String lines(Pick p, Outcome o, Function<Map<String, Object>, String> each) {
        List<String> l = cut(rows(p, o).stream().map(each).filter(Objects::nonNull).toList());
        return l.isEmpty() ? null : String.join("\n", l) + (o.truncated() ? "\n줄이 많아 앞의 " + o.rows().size() + "줄만 읽었습니다." : "");
    }

    private static List<String> cut(List<String> l) {
        if (l.size() <= LINES) return l;
        List<String> x = new ArrayList<>(l.subList(0, LINES));
        x.add("이 밖에 " + (l.size() - LINES) + "줄이 더 있습니다. 요청이나 상품 화면에서 확인하세요.");
        return x;
    }

    private static String no(Outcome o) { return o.conditions().get("styleNo") + ": "; }

    private static String head(Map<String, Object> r) { return r.get("styleNo") + " " + target(r) + ": "; }

    /** 컬러 이름은 사람이 적은 글이라 이름처럼 생긴 것(영문과 숫자, 짧은 것)만 옮긴다. 종료 바꾸기 줄은 앞에 "컬러"가 없다 */
    private static String target(Map<String, Object> r) {
        String t = Objects.toString(r.get("target"), "");
        if (t.equals("상품 전체") || t.matches("SKU [A-Z0-9-]{1,30}")) return t;
        String c = t.replaceFirst("^컬러 ", "");
        return c.matches("[A-Za-z0-9][A-Za-z0-9 &/'.-]{0,29}") ? "컬러 " + c : "컬러 하나";
    }

    /** 예약이 아니면 그 줄의 상태를 붙인다: 철회하거나 이미 끝난 줄을 앞으로 바뀔 가격으로 읽지 않게 */
    private static String state(Map<String, Object> r) { return r.get("state") == null || List.of("예약", "예정").contains(r.get("state").toString()) ? "" : " (" + r.get("state") + ")"; }

    private static boolean yes(Map<String, Object> m, String key) { return "예".equals(m.get(key)); }

    private static long num(Object v) { return v == null ? 0 : ((Number) v).longValue(); }

    private static String n(Object v) { return String.format("%,d", num(v)); }

    private static String won(Object v) { return n(v) + "원"; }

    private static String rate(Object v) { return new BigDecimal(v.toString()).stripTrailingZeros().toPlainString() + "%"; }

    private static String at(Object v) { String s = Objects.toString(v, "때를 알 수 없음").replace('T', ' '); return s.length() > 16 ? s.substring(0, 16) : s; }
}
