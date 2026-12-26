package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer.Discount;
import com.shop.ai.answer.AiAnswer.Option;
import com.shop.ai.answer.AiAnswer.ProductFacts;
import com.shop.ai.answer.AiAnswer.Rank;
import com.shop.ai.answer.AiAnswer.Stock;
import com.shop.ai.answer.Ko;
import com.shop.ai.answer.MeetingWords.Goods;
import com.shop.ai.run.MeetingConflicts.Seen;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

/**
 * 회차마다 상품별로 돌아온 값과 그것으로 서버가 쓰는 결론. 질문의 글은 보지 않는다: 이번에 돌아온 자료의 종류와 앞 회차에 저장된 값으로만 문장이 달라진다.
 * 앞 회차에 같은 종류의 값이 있으면 같은지 달라졌는지를 말하고, 없으면 처음 읽은 값으로 말한다. 승인이나 반려를 권하지 않는다.
 */
final class MeetingFacts {

    static final int PRODUCTS = 5;
    static final String DECIDE = "할인 여부는 이 사실을 보고 결정해 주세요.";

    private MeetingFacts() {}

    /** @param previous 앞 회차 답의 meeting, 없으면 null @param label 물은 기간의 이름("최근 7일"). 조회한 기간과 같을 때만 준다 @param first 정한 요청. 그 상품에 요청이 여럿이면 이것으로 말한다 @param today 물은 날. 조회한 7일이 오늘이나 어제 끝나면 "최근 7일"이라고 한다 @param called 이번에 답한 도우미. 부르지 않은 도우미의 몫은 서버가 견주려고 읽었어도 결론에 말하지 않는다 */
    static List<ProductFacts> of(Collection<String> styleNos, List<Seen> seen, int lowStock, Function<String, Goods> goods, JsonNode previous, String label, Collection<String> first, LocalDate today, java.util.Set<String> called) {
        List<ProductFacts> out = new ArrayList<>();
        for (String no : styleNos.stream().distinct().limit(PRODUCTS).toList()) {
            List<Discount> discounts = MeetingConflicts.discounts(seen, no).stream().sorted(java.util.Comparator.comparing(d -> !first.contains(d.requestNo()))).toList();
            List<Rank> ranks = MeetingConflicts.rankOf(seen, no);
            Stock stock = MeetingConflicts.stock(seen, no);
            if (discounts.isEmpty() && ranks.isEmpty() && stock == null) continue;
            Goods g = goods.apply(no);
            out.add(new ProductFacts(no, g.name(), g.unit(), discounts, ranks, stock, words(called.contains("PRICE_REVIEW") ? discounts : List.of(), called.contains("SALES_ANALYST") ? ranks : List.of(), called.contains("OPERATIONS_ASSISTANT") ? stock : null, before(previous, no), g.unit(), lowStock, label != null ? label : recent(ranks, today))));
        }
        return out;
    }

    /** 모든 옵션의 주문 가능 재고(장)와 그것이 모두 팔린 금액. 기간의 판매량과 상관없다 */
    record SellOut(long qty, long amt) {}

    /** 할인 계산 하나에서 주문 가능 재고가 모두 팔린 금액(재고 × 새 판매가의 합, 화면의 비교표와 같은 계산). 지금 정가로 팔지 않는 색이 있으면 정가 대비로 말할 수 없어 null */
    static SellOut sellOut(com.shop.ai.tool.AiToolGate.Outcome o) {
        if (o.rows().isEmpty() || !(o.summary().get("listPrice") instanceof Number list) || !(o.rows().getFirst().get("sellOutAmt") instanceof Number amt) || !(o.rows().getFirst().get("sellOutQty") instanceof Number qty) || qty.longValue() == 0 || !(o.rows().getFirst().get("newPrices") instanceof List<?> l) || l.isEmpty()) return null;
        for (Object x : l) if (!(x instanceof java.util.Map<?, ?> m) || !(m.get("currentPrice") instanceof Number now) || now.longValue() != list.longValue()) return null;
        return new SellOut(qty.longValue(), amt.longValue());
    }

    /** 두 할인율로 재고가 모두 팔린 금액을 견준 글. 어느 쪽이 낫다고 하지 않는다 */
    static String compare(BigDecimal asked, long askedAmt, BigDecimal limit, long limitAmt, long qty, String unit) {
        return "모든 옵션 " + Ko.subject(Ko.n(qty) + unit) + " 모두 팔린다고 가정하면, 정가에서 " + rate(asked) + " 할인할 때 " + Ko.won(askedAmt) + ", 할인 한도인 " + rate(limit) + "로 할인할 때 " + Ko.won(limitAmt) + "입니다. 차이는 " + Ko.won(Math.abs(limitAmt - askedAmt)) + "입니다. 얼마나 팔릴지 예측한 값이 아니고, 더 할인했을 때 얼마나 더 팔릴지는 자료로 알 수 없습니다.";
    }

    private static ProductFacts before(JsonNode previous, String no) {
        if (previous != null) for (JsonNode p : previous.path("products")) if (no.equals(p.path("styleNo").asString(""))) try {
            return AiRunStore.JSON.treeToValue(p, ProductFacts.class);
        } catch (tools.jackson.core.JacksonException e) {
            return null;   // 옛 모양의 답
        }
        return null;
    }

    private static String words(List<Discount> discounts, List<Rank> ranks, Stock stock, ProductFacts was, String unit, int lowStock, String label) {
        List<String> l = new ArrayList<>();
        Discount d = discounts.isEmpty() ? null : discounts.getFirst();
        Rank r = ranks.isEmpty() ? null : ranks.getFirst();
        if (was == null) {
            String rank = r == null ? null : period(r, label) + " " + sold(r, unit) + "판매 금액 " + r.rank() + "위인 상품";
            if (d != null && d.maxDiscountRt() != null) l.add((rank == null ? "이 상품" : rank) + "에 " + rate(d.maxDiscountRt()) + " 할인 요청이 접수되었습니다." + limit(d));
            else if (rank != null) l.add(rank + "입니다.");
            if (stock != null) l.add(stockNow(stock, unit, lowStock) + "입니다.");
            return l.isEmpty() ? null : String.join(" ", l);
        }
        // 앞 회차에 읽은 것은 같은지 달라졌는지로 말한다
        if (r != null) {
            Rank b = was.ranks() == null ? null : was.ranks().stream().filter(x -> java.util.Objects.equals(x.from(), r.from()) && java.util.Objects.equals(x.to(), r.to())).findFirst().orElse(null);
            String head = period(r, label) + " 판매 금액 순위는 ";
            l.add(b == null ? head + r.rank() + "위" + (r.soldQty() == null ? "" : "(" + Ko.n(r.soldQty()) + unit + " 판매)") + "입니다."
                    : b.rank() == r.rank() ? head + "앞 회차와 같은 " + r.rank() + "위" + (r.soldQty() == null ? "" : "(" + Ko.n(r.soldQty()) + unit + " 판매)") + "입니다." : head + b.rank() + "위에서 " + r.rank() + "위로 바뀌었습니다.");
        }
        if (stock != null) {
            Option now = stock.options().isEmpty() ? null : stock.options().getFirst(), then = was.stock() == null || now == null ? null : was.stock().options().stream().filter(o -> o.color().equals(now.color()) && o.size().equals(now.size())).findFirst().orElse(null);
            if (was.stock() == null || now == null || then == null) l.add(stockNow(stock, unit, lowStock) + "입니다.");
            else if (now.qty() == then.qty()) l.add(name(now) + "의 주문 가능 재고는 앞 회차와 같은 " + Ko.n(now.qty()) + unit + "입니다." + (stock.totalQty() == was.stock().totalQty() ? "" : " 모든 옵션을 더한 재고는 " + Ko.n(was.stock().totalQty()) + unit + "에서 " + Ko.to(Ko.n(stock.totalQty()) + unit) + " 바뀌었습니다."));
            else l.add(name(now) + "의 주문 가능 재고가 " + Ko.n(then.qty()) + unit + "에서 " + Ko.to(Ko.n(now.qty()) + unit) + " 바뀌었습니다.");
        }
        if (d != null && d.maxDiscountRt() != null) {
            Discount b = was.discounts() == null ? null : was.discounts().stream().filter(x -> d.requestNo().equals(x.requestNo())).findFirst().orElse(null);
            if (b == null) l.add(rate(d.maxDiscountRt()) + " 할인 요청이 접수되어 있습니다." + limit(d));
            else if (d.limitRt() != null && b.limitRt() == null || l.isEmpty()) l.add("요청 할인율은 " + rate(d.maxDiscountRt()) + "입니다." + limit(d));
            l.add(DECIDE);
        } else if (was.discounts() != null && !was.discounts().isEmpty() && !l.isEmpty()) l.add(DECIDE);
        return l.isEmpty() ? null : String.join(" ", l);
    }

    private static String recent(List<Rank> ranks, LocalDate today) {
        if (today == null || ranks.isEmpty() || ranks.getFirst().from() == null || ranks.getFirst().to() == null) return null;
        LocalDate from = LocalDate.parse(ranks.getFirst().from()), to = LocalDate.parse(ranks.getFirst().to());
        return from.plusDays(6).equals(to) && !to.isAfter(today) && !to.isBefore(today.minusDays(1)) ? "최근 7일" : null;
    }

    private static String sold(Rank r, String unit) { return r.soldQty() == null ? "" : Ko.n(r.soldQty()) + unit + " 판매로 "; }

    private static String period(Rank r, String label) { return label != null ? label : r.from() == null ? "조회한 기간에" : Ko.period(LocalDate.parse(r.from()), LocalDate.parse(r.to()), r.readAt() == null ? null : java.time.LocalDateTime.parse(r.readAt()).toLocalDate()); }

    private static String limit(Discount d) { return d.limitRt() == null || d.maxDiscountRt() == null ? "" : d.maxDiscountRt().compareTo(d.limitRt()) > 0 ? " 할인 한도 " + rate(d.limitRt()) + "를 넘는 요청입니다." : " 할인 한도 " + rate(d.limitRt()) + " 안의 요청입니다."; }

    private static String stockNow(Stock s, String unit, int lowStock) {
        Option least = s.options().isEmpty() ? null : s.options().getFirst();
        String all = "모든 옵션을 더한 주문 가능 재고는 " + Ko.n(s.totalQty()) + unit;
        return least == null || s.optionCnt() == 1 || least.qty() > lowStock ? all : name(least) + "의 주문 가능 재고는 " + Ko.n(least.qty()) + unit + ", 모든 옵션을 더하면 " + Ko.n(s.totalQty()) + unit;
    }

    private static String name(Option o) { return (o.color() + " / " + o.size()).replaceAll("^ / | / $", ""); }

    private static String rate(BigDecimal v) { return v.stripTrailingZeros().toPlainString() + "%"; }
}
