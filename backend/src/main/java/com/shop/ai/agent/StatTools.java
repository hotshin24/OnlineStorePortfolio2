package com.shop.ai.agent;

import com.shop.ai.agent.ToolKit.BadArgument;
import com.shop.ai.agent.ToolKit.Found;
import com.shop.ai.agent.ToolKit.Period;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.code.CodeCache;
import com.shop.common.web.BusinessException;
import com.shop.stat.StatProperties;
import com.shop.stat.service.StatService;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static com.shop.ai.agent.ToolKit.num;
import static com.shop.ai.agent.ToolKit.rate;
import static com.shop.ai.tool.AiTool.row;

/**
 * 매출·상품 분석(#10)과 운영 도우미(#4)의 통계 도구 (구현 명세 3-1). 통계 화면과 같은 서비스를 읽는다.
 * 오늘 숫자를 계산하는 프로시저가 임시 테이블을 만들어 유입 경로 말고는 읽기 전용이 아니다.
 */
public class StatTools {

    static final int MAX_DAYS = 92;
    private static final Set<String> CHANNEL = Set.of("PC", "MOBILE_WEB", "APP");
    private static final List<String> DISCOUNTS = List.of("gradeDiscountAmt", "couponDiscountAmt", "promotionDiscountAmt", "employeeDiscountAmt", "paymentMethodDiscountAmt");

    private final StatService stats;
    private final StatProperties props;
    private final CodeCache codes;
    private final Clock clock;

    public StatTools(StatService stats, StatProperties props, CodeCache codes, Clock clock) {
        this.stats = stats;
        this.props = props;
        this.codes = codes;
        this.clock = clock;
    }

    public List<AiTool> all() { return List.of(sales(), products(), members(), attribution()); }

    private static List<Param> period(Param... more) {
        List<Param> l = new ArrayList<>(List.of(Param.date("from", "시작일. 없으면 끝나는 날까지 7일", false), Param.date("to", "끝나는 날. 오늘까지. 없으면 어제", false)));
        l.addAll(List.of(more));
        return l;
    }

    private Map<String, Object> conditions(Period p, Object... more) {
        Map<String, Object> m = row("from", p.from(), "to", p.to());
        m.putAll(row(more));
        return m;
    }

    private String today(Period p, String note) { return p.to().equals(LocalDate.now(clock)) ? note + " 마지막 날은 오늘이라 아직 끝나지 않은 하루다." : note; }

    /** 서비스가 기간을 거절하면 인자 거절로 바꾼다. 사유에 조회한 값은 없다 */
    private static <T> T asked(java.util.function.Supplier<T> q) {
        try {
            return q.get();
        } catch (BusinessException e) {
            throw new BadArgument("기간");
        }
    }

    private record Sum(long netSales, long orderCnt, long discount, long canceled) {
        static Sum of(List<Map<String, Object>> rows) {
            return new Sum(add(rows, "netSalesAmt"), add(rows, "paidOrderCnt"), DISCOUNTS.stream().mapToLong(k -> add(rows, k)).sum(), add(rows, "refundTotalAmt"));
        }
    }

    private static long add(List<Map<String, Object>> rows, String key) { return rows.stream().mapToLong(r -> num(r.get(key))).sum(); }

    private AiTool sales() {
        return ToolKit.tool("sales_stat", "날짜별 매출. 순매출 = 결제 금액 - 취소·환불. compare=Y면 바로 앞 같은 길이의 기간과 비교한 값을 함께 준다",
                period(Param.code("channel", "판매 채널. 없으면 전체", false, CHANNEL), ToolKit.yes("compare", "앞 기간과 비교하려면 Y")),
                "SYS_STAT_SALES", Scope.NONE, false, Set.of("date", "netSales", "orderCnt", "discount", "canceled", "bestDate", "bestNetSales", "channels", "previousNetSales", "netSalesDiff", "netSalesDiffRt",
                        "previousOrderCnt", "orderCntDiff", "orderCntDiffRt", "previousCanceled", "canceledDiff"), MAX_DAYS, c -> {
            Period p = ToolKit.period(c, LocalDate.now(clock), MAX_DAYS);
            String ch = c.code("channel");
            List<Map<String, Object>> raw = asked(() -> stats.sales(p.from(), p.to(), ch));
            Map<LocalDate, List<Map<String, Object>>> days = raw.stream().collect(Collectors.groupingBy(r -> (LocalDate) r.get("salesDt"), TreeMap::new, Collectors.toList()));
            List<Map<String, Object>> rows = new ArrayList<>();
            days.forEach((d, l) -> {
                Sum s = Sum.of(l);
                rows.add(row("date", d, "netSales", s.netSales(), "orderCnt", s.orderCnt(), "discount", s.discount(), "canceled", s.canceled()));
            });
            Sum t = Sum.of(raw);
            Map<String, Object> sum = row("netSales", t.netSales(), "orderCnt", t.orderCnt(), "discount", t.discount(), "canceled", t.canceled());
            // 같은 값이면 앞선 날. 팔린 것이 없으면 가장 높은 날도 없다
            rows.stream().max(Comparator.comparingLong((Map<String, Object> r) -> num(r.get("netSales"))).thenComparing(r -> (String) r.get("date"), Comparator.reverseOrder()))
                    .filter(b -> num(b.get("netSales")) > 0).ifPresent(b -> {
                sum.put("bestDate", b.get("date"));
                sum.put("bestNetSales", b.get("netSales"));
            });
            if (ch == null) sum.put("channels", raw.stream().collect(Collectors.groupingBy(r -> (String) r.get("salesChannelCd"), LinkedHashMap::new, Collectors.toList())).entrySet().stream()
                    .map(e -> row("channel", ToolKit.name(codes, "SALES_CHANNEL", e.getKey()), "netSales", Sum.of(e.getValue()).netSales(), "orderCnt", Sum.of(e.getValue()).orderCnt())).toList());
            Map<String, Object> cond = conditions(p, "channel", ch == null ? "전체" : ToolKit.name(codes, "SALES_CHANNEL", ch),
                    "note", today(p, "테스트 계정 주문은 빠져 있다." + (days.size() < p.days() ? " 집계된 자료가 없는 날이 있다." : "")));
            if ("Y".equals(c.code("compare"))) {
                Period q = p.previous();
                List<Map<String, Object>> before = asked(() -> stats.sales(q.from(), q.to(), ch));
                cond.put("previousFrom", q.from().toString());
                cond.put("previousTo", q.to().toString());
                if (before.isEmpty()) cond.put("previousNote", "앞 기간의 집계 자료가 없어 비교할 수 없다.");
                else {
                    Sum b = Sum.of(before);
                    sum.putAll(row("previousNetSales", b.netSales(), "netSalesDiff", t.netSales() - b.netSales(), "netSalesDiffRt", rate(t.netSales() - b.netSales(), b.netSales()),
                            "previousOrderCnt", b.orderCnt(), "orderCntDiff", t.orderCnt() - b.orderCnt(), "orderCntDiffRt", rate(t.orderCnt() - b.orderCnt(), b.orderCnt()),
                            "previousCanceled", b.canceled(), "canceledDiff", t.canceled() - b.canceled()));
                }
            }
            return new Found(rows, rows.size(), sum, cond);
        });
    }

    private AiTool products() {
        return ToolKit.tool("product_stat", "상품 판매 순위. 판매 금액(할인 전)이 큰 순. compare=Y면 줄마다 앞 기간 금액과 차이를 준다",
                period(Param.code("groupBy", "무엇으로 묶을지. 없으면 상품", false, Set.of("STYLE", "CATEGORY", "BRAND")), ToolKit.yes("compare", "앞 기간과 비교하려면 Y"), ToolKit.limit()),
                "SYS_STAT_PRODUCT", Scope.NONE, false, Set.of("rank", "name", "styleNo", "soldQty", "salesAmt", "canceledQty", "canceledAmt", "previousSalesAmt", "salesAmtDiff", "salesAmtDiffRt"), ToolKit.MAX_ROWS, c -> {
            Period p = ToolKit.period(c, LocalDate.now(clock), Math.min(MAX_DAYS, props.maxProductDays()));
            String g = Objects.requireNonNullElse(c.code("groupBy"), "STYLE");
            int all = props.productLimitMax();
            List<Map<String, Object>> raw = asked(() -> stats.products(p.from(), p.to(), g, all));
            boolean whole = raw.size() < all;   // 다 읽었을 때만 합계를 말할 수 있다
            Map<String, Object> cond = conditions(p, "groupBy", Map.of("STYLE", "상품", "CATEGORY", "소분류", "BRAND", "브랜드").get(g),
                    "note", today(p, "수량과 금액은 취소·반품을 빼지 않은 숫자이고, 금액은 할인 전이다." + (whole ? "" : " 상품이 많아 전체 합계는 구하지 않았다.")));
            Map<Object, Long> before = null;
            if ("Y".equals(c.code("compare"))) {
                Period q = p.previous();
                List<Map<String, Object>> b = asked(() -> stats.products(q.from(), q.to(), g, all));
                cond.put("previousFrom", q.from().toString());
                cond.put("previousTo", q.to().toString());
                before = b.stream().collect(Collectors.toMap(r -> r.get("keyId"), r -> num(r.get("orderAmt"))));
                if (b.size() >= all) before.put(null, -1L);   // 앞 기간을 다 읽지 못함: 없는 상품을 0원으로 말하지 않는다
            }
            Map<Object, Long> prev = before;
            List<Map<String, Object>> rows = raw.stream().limit(c.number("limit", 10)).map(r -> {
                long amt = num(r.get("orderAmt"));
                Map<String, Object> m = row("rank", r.get("rank"), "name", r.get("keyNm"), "soldQty", r.get("orderQty"), "salesAmt", amt, "canceledQty", r.get("canceledQty"), "canceledAmt", r.get("canceledAmt"));
                if (g.equals("STYLE")) m.put("styleNo", r.get("keyCd"));
                if (prev != null) {
                    Long b = prev.containsKey(r.get("keyId")) ? prev.get(r.get("keyId")) : prev.containsKey(null) ? null : Long.valueOf(0);
                    m.putAll(row("previousSalesAmt", b, "salesAmtDiff", b == null ? null : amt - b, "salesAmtDiffRt", b == null ? null : rate(amt - b, b)));
                }
                return m;
            }).toList();
            return new Found(rows, raw.size(), whole ? row("soldQty", add(raw, "orderQty"), "salesAmt", add(raw, "orderAmt"), "canceledQty", add(raw, "canceledQty"), "canceledAmt", add(raw, "canceledAmt")) : Map.of(), cond);
        });
    }

    private AiTool members() {
        return ToolKit.tool("member_stat", "날짜별 가입과 탈퇴 확정 수", period(Param.code("channel", "가입한 채널. 없으면 전체", false, CHANNEL)),
                "SYS_STAT_MEMBER", Scope.NONE, false, Set.of("date", "joinCnt", "withdrawnCnt"), MAX_DAYS, c -> {
            Period p = ToolKit.period(c, LocalDate.now(clock), MAX_DAYS);
            String ch = c.code("channel");
            List<Map<String, Object>> raw = asked(() -> stats.members(p.from(), p.to(), ch));
            List<Map<String, Object>> rows = new ArrayList<>();
            raw.stream().collect(Collectors.groupingBy(r -> (LocalDate) r.get("statDt"), TreeMap::new, Collectors.toList()))
                    .forEach((d, l) -> rows.add(row("date", d, "joinCnt", add(l, "joinCnt"), "withdrawnCnt", add(l, "withdrawalConfirmedCnt"))));
            return new Found(rows, rows.size(), row("joinCnt", add(raw, "joinCnt"), "withdrawnCnt", add(raw, "withdrawalConfirmedCnt")),
                    conditions(p, "channel", ch == null ? "전체" : ToolKit.name(codes, "SALES_CHANNEL", ch), "note", today(p, "테스트 계정은 빠져 있다." + (rows.size() < p.days() ? " 집계된 자료가 없는 날이 있다." : ""))));
        });
    }

    private AiTool attribution() {
        return ToolKit.tool("attribution_stat", "가입한 회원이 어디서 왔는지. 가입이 많은 순", period(Param.code("basis", "JOIN은 가입 직전, FIRST_VISIT은 첫 방문. 없으면 JOIN", false, Set.of("JOIN", "FIRST_VISIT")),
                Param.code("groupBy", "SOURCE 출처, SOURCE_MEDIUM 출처와 매체, CAMPAIGN 출처와 캠페인. 없으면 SOURCE", false, Set.of("SOURCE", "SOURCE_MEDIUM", "CAMPAIGN")), ToolKit.limit()),
                "SYS_STAT_MEMBER", Scope.NONE, true, Set.of("group", "joinCnt", "joinRt"), ToolKit.MAX_ROWS, c -> {
            Period p = ToolKit.period(c, LocalDate.now(clock), MAX_DAYS);
            String basis = Objects.requireNonNullElse(c.code("basis"), "JOIN"), g = Objects.requireNonNullElse(c.code("groupBy"), "SOURCE");
            List<Map<String, Object>> raw = asked(() -> stats.attribution(p.from(), p.to(), basis, g));
            List<Map<String, Object>> rows = raw.stream().limit(c.number("limit", ToolKit.MAX_ROWS)).map(r -> row("group", java.util.stream.Stream.of("sourceNm", "mediumNm", "campaignNm")
                    .map(r::get).filter(Objects::nonNull).map(StatTools::shorten).collect(Collectors.joining(" / ")), "joinCnt", r.get("joinCnt"), "joinRt", r.get("joinRt"))).toList();
            return new Found(rows, raw.size(), row("joinCnt", add(raw, "joinCnt")), conditions(p, "basis", basis.equals("JOIN") ? "가입 직전" : "첫 방문", "note", today(p, "테스트 계정은 빠지고 탈퇴한 회원은 들어 있다.")));
        });
    }

    /** 주소에서 온 글이라 누구나 적을 수 있다. 길게 보내지 않는다 */
    private static String shorten(Object v) { return v.toString().length() <= 60 ? v.toString() : v.toString().substring(0, 60); }
}
