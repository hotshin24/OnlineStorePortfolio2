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
import com.shop.stat.service.SalesCompare;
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
    private static final Set<String> NAMED = Set.of("LAST_7_DAYS", "LAST_WEEK", "THIS_WEEK", "LAST_MONTH", "THIS_MONTH");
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
        List<Param> l = new ArrayList<>(List.of(Param.code("period", "말로 부르는 기간. 지난주 LAST_WEEK(월~일), 이번 주 THIS_WEEK, 지난달 LAST_MONTH, 이번 달 THIS_MONTH, 최근 7일 LAST_7_DAYS. from, to와 함께 쓰지 않는다", false, NAMED),
                Param.date("from", "시작일. 없으면 끝나는 날까지 7일", false), Param.date("to", "끝나는 날. 오늘까지. 없으면 어제", false)));
        l.addAll(List.of(more));
        return l;
    }

    private Map<String, Object> conditions(Period p, Object... more) {
        Map<String, Object> m = row("from", p.from(), "to", p.to());
        m.putAll(row(more));
        return m;
    }

    /** 조회할 기간. 끝나는 날을 말하지 않으면 어제까지다: 끝나지 않은 오늘이 저절로 끼지 않게. 시작일이 오늘이면 오늘 하루 */
    private Period asked(AiTool.Call c, int maxDays) {
        LocalDate today = LocalDate.now(clock);
        if (c.code("period") != null) {
            if (c.date("from") != null || c.date("to") != null) throw new BadArgument("기간");
            return named(c.code("period"), today);
        }
        boolean open = c.date("to") == null && c.date("from") != null && c.date("from").isBefore(today);
        Period p = ToolKit.period(c, today, open ? maxDays + 1 : maxDays);
        return open ? new Period(p.from(), today.minusDays(1)) : p;
    }

    /** 날짜를 모델이 세지 않게 서버가 정한다. 이번 주와 이번 달은 어제까지이고, 첫날이면 끝난 날이 없어 오늘 하루다 */
    static Period named(String name, LocalDate today) {
        LocalDate yesterday = today.minusDays(1), monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)), first = today.withDayOfMonth(1);
        return switch (name) {
            case "LAST_WEEK" -> new Period(monday.minusDays(7), monday.minusDays(1));
            case "THIS_WEEK" -> new Period(monday, monday.equals(today) ? today : yesterday);
            case "LAST_MONTH" -> new Period(first.minusMonths(1), first.minusDays(1));
            case "THIS_MONTH" -> new Period(first, first.equals(today) ? today : yesterday);
            default -> new Period(today.minusDays(7), yesterday);
        };
    }

    private static boolean month(AiTool.Call c) { return c.code("period") != null && c.code("period").endsWith("MONTH"); }

    /** 앞 기간과의 비교 (IM-1090, 켜기-매출 A). 비교할 기간은 {@link SalesCompare}가 정한다. 끝난 날끼리, 두 기간의 집계가 모두 확인됐을 때만 한다. ok가 아니면 까닭을 previousNote에 적었다 */
    private record Compare(Period now, Period before, boolean ok) {}

    /** @param missing 그 기간에서 집계가 없거나 확인하지 못한 날 수 */
    private Compare compare(Period p, boolean month, Map<String, Object> cond, String what, java.util.function.ToLongFunction<Period> missing) {
        LocalDate today = LocalDate.now(clock);
        boolean cut = p.to().equals(today);
        if (cut && p.from().equals(today)) {
            cond.put("previousNote", "오늘은 아직 끝나지 않은 하루라 앞 기간과 비교하지 않는다.");
            return new Compare(p, null, false);
        }
        Period now = cut ? new Period(p.from(), today.minusDays(1)) : p;
        SalesCompare.Range r = SalesCompare.before(new SalesCompare.Range(now.from(), now.to()), month);
        Period before = new Period(r.from(), r.to());
        cond.put("previousFrom", before.from().toString());
        cond.put("previousTo", before.to().toString());
        long a = missing.applyAsLong(now), b = missing.applyAsLong(before);
        if (a + b > 0) {
            cond.put("previousNote", what + " 집계가 빠진 날이 있어 비교할 수 없다. 이번 기간은 " + now.days() + "일 가운데 " + (now.days() - a) + "일, 앞 기간은 " + before.days() + "일 가운데 " + (before.days() - b) + "일만 확인됐다.");
            return new Compare(now, before, false);
        }
        List<String> notes = new ArrayList<>();
        if (cut) notes.add("차이와 비율은 오늘을 뺀 " + now.from() + "~" + now.to() + "의 값으로 구했다. 합계에는 오늘이 들어 있다.");
        if (now.days() != before.days()) notes.add("두 기간의 날 수가 다르다. 이번은 " + now.days() + "일, 앞은 " + before.days() + "일이다.");
        if (!notes.isEmpty()) cond.put("compareNote", String.join(" ", notes));
        return new Compare(now, before, true);
    }

    private static void note(Map<String, Object> cond, String more) { cond.merge("compareNote", more, (x, y) -> x + " " + y); }

    private static void coverage(Map<String, Object> cond, StatService.Coverage coverage) {
        cond.put("missingDates", coverage.missingDates().stream().map(LocalDate::toString).toList());
        cond.put("liveDate", coverage.liveDate() == null ? null : coverage.liveDate().toString());
        if (!coverage.missingDates().isEmpty()) cond.put("coverageNote", coverage.note());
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
        /** 순매출 = 결제 금액 - 취소·환불이라 결제 금액은 둘을 더한 값이다 */
        SalesCompare.Totals totals() { return new SalesCompare.Totals(orderCnt, netSales + canceled, canceled); }

        static Sum of(List<Map<String, Object>> rows) {
            return new Sum(add(rows, "netSalesAmt"), add(rows, "paidOrderCnt"), DISCOUNTS.stream().mapToLong(k -> add(rows, k)).sum(), add(rows, "refundTotalAmt"));
        }
    }

    private static long add(List<Map<String, Object>> rows, String key) { return rows.stream().mapToLong(r -> num(r.get(key))).sum(); }

    private AiTool sales() {
        return ToolKit.tool("sales_stat", "날짜별 매출. 순매출 = 결제 금액 - 취소·환불. compare=Y면 앞 기간과 비교한 값과 차이를 나눈 몫을 함께 준다. 비교할 기간은 서버가 정한다",
                period(Param.code("channel", "판매 채널. 없으면 전체", false, CHANNEL), ToolKit.yes("compare", "앞 기간과 비교하려면 Y")),
                "SYS_STAT_SALES", Scope.NONE, false, Set.of("date", "netSales", "orderCnt", "discount", "canceled", "bestDate", "bestNetSales", "channels", "previousNetSales", "netSalesDiff", "netSalesDiffRt",
                        "previousOrderCnt", "orderCntDiff", "orderCntDiffRt", "previousCanceled", "canceledDiff",
                        "paidAmt", "previousPaidAmt", "orderPart", "perOrderPart", "cancelPart", "dailyNetSales", "previousDailyNetSales"), MAX_DAYS, c -> {
            Period p = asked(c, MAX_DAYS);
            String ch = c.code("channel");
            List<Map<String, Object>> raw = asked(() -> stats.sales(p.from(), p.to(), ch));
            Map<LocalDate, List<Map<String, Object>>> days = raw.stream().collect(Collectors.groupingBy(r -> (LocalDate) r.get("salesDt"), TreeMap::new, Collectors.toList()));
            List<Map<String, Object>> rows = new ArrayList<>();
            days.forEach((d, l) -> {
                Sum s = Sum.of(l);
                rows.add(row("date", d, "netSales", s.netSales(), "orderCnt", s.orderCnt(), "discount", s.discount(), "canceled", s.canceled()));
            });
            Sum t = Sum.of(raw);
            Map<String, Object> sum = row("netSales", t.netSales(), "paidAmt", t.totals().paidAmt(), "orderCnt", t.orderCnt(), "discount", t.discount(), "canceled", t.canceled());
            // 같은 값이면 앞선 날. 팔린 것이 없으면 가장 높은 날도 없다
            rows.stream().max(Comparator.comparingLong((Map<String, Object> r) -> num(r.get("netSales"))).thenComparing(r -> (String) r.get("date"), Comparator.reverseOrder()))
                    .filter(b -> num(b.get("netSales")) > 0).ifPresent(b -> {
                sum.put("bestDate", b.get("date"));
                sum.put("bestNetSales", b.get("netSales"));
            });
            Map<String, Object> cond = conditions(p, "channel", ch == null ? "전체" : ToolKit.name(codes, "SALES_CHANNEL", ch),
                    "note", today(p, "테스트 계정 주문은 빠져 있다."));
            coverage(cond, asked(() -> stats.salesCoverage(p.from(), p.to())));
            Map<String, Sum> now = byChannel(raw), before = null;
            if ("Y".equals(c.code("compare"))) {
                Map<Period, List<Map<String, Object>>> read = new java.util.HashMap<>(Map.of(p, raw));
                java.util.function.Function<Period, List<Map<String, Object>>> of = q -> read.computeIfAbsent(q, x -> asked(() -> stats.sales(x.from(), x.to(), ch)));
                // 집계 작업은 팔린 것이 없는 날에도 줄을 넣는다. 줄이 없는 날은 집계가 안 된 날이다
                Compare q = compare(p, month(c), cond, "매출", x -> asked(() -> stats.salesCoverage(x.from(), x.to())).missingDates().size());
                if (q.ok()) {   // 일부만 집계된 앞 기간의 합계는 주지 않는다: 두 값이 나란히 있으면 비교하게 된다
                    Sum a = Sum.of(of.apply(q.now())), b = Sum.of(of.apply(q.before()));
                    sum.putAll(row("previousNetSales", b.netSales(), "previousPaidAmt", b.totals().paidAmt(), "previousOrderCnt", b.orderCnt(), "previousCanceled", b.canceled(), "netSalesDiff", a.netSales() - b.netSales(),
                            "netSalesDiffRt", rate(a.netSales() - b.netSales(), b.netSales()), "orderCntDiff", a.orderCnt() - b.orderCnt(), "orderCntDiffRt", rate(a.orderCnt() - b.orderCnt(), b.orderCnt()), "canceledDiff", a.canceled() - b.canceled()));
                    SalesCompare.Parts parts = SalesCompare.parts(b.totals(), a.totals());
                    if (parts != null) sum.putAll(row("orderPart", parts.order(), "perOrderPart", parts.perOrder(), "cancelPart", parts.cancel()));
                    if (q.now().days() != q.before().days()) sum.putAll(row("dailyNetSales", daily(a, q.now()), "previousDailyNetSales", daily(b, q.before())));
                    if (SalesCompare.few(b.totals(), a.totals())) note(cond, "주문이 " + SalesCompare.FEW_ORDERS + "건보다 적은 기간이 있어 비율은 참고만 한다.");
                    now = byChannel(of.apply(q.now()));
                    before = byChannel(of.apply(q.before()));
                }
            }
            if (ch == null) {
                Map<String, Sum> whole = byChannel(raw), x = now, y = before;
                java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>(whole.keySet());
                if (y != null) names.addAll(y.keySet());
                sum.put("channels", names.stream().map(k -> {
                    Sum none = new Sum(0, 0, 0, 0), w = whole.getOrDefault(k, none);
                    Map<String, Object> m = row("channel", ToolKit.name(codes, "SALES_CHANNEL", k), "netSales", w.netSales(), "orderCnt", w.orderCnt());
                    if (y != null) m.putAll(row("previousNetSales", y.getOrDefault(k, none).netSales(), "netSalesDiff", x.getOrDefault(k, none).netSales() - y.getOrDefault(k, none).netSales()));
                    return m;
                }).toList());
            }
            return new Found(rows, rows.size(), sum, cond);
        });
    }

    private static Map<String, Sum> byChannel(List<Map<String, Object>> rows) {
        Map<String, Sum> m = new LinkedHashMap<>();
        rows.stream().collect(Collectors.groupingBy(r -> (String) r.get("salesChannelCd"), LinkedHashMap::new, Collectors.toList())).forEach((k, l) -> m.put(k, Sum.of(l)));
        return m;
    }

    /** 하루 평균, 원 단위 반올림 */
    private static long daily(Sum s, Period p) { return java.math.BigDecimal.valueOf(s.netSales()).divide(java.math.BigDecimal.valueOf(p.days()), 0, java.math.RoundingMode.HALF_UP).longValue(); }

    private AiTool products() {
        return ToolKit.tool("product_stat", "상품 판매 순위. 판매 금액(할인 전)이 큰 순. compare=Y면 줄마다 앞 기간 금액과 차이를, movers에 크게 달라진 것 셋을 준다",
                period(Param.code("groupBy", "무엇으로 묶을지. 없으면 상품", false, Set.of("STYLE", "CATEGORY", "BRAND")), ToolKit.yes("compare", "앞 기간과 비교하려면 Y"), ToolKit.limit()),
                "SYS_STAT_PRODUCT", Scope.NONE, false, Set.of("rank", "name", "styleNo", "soldQty", "returnedQty", "netQty", "salesAmt", "canceledQty", "canceledAmt", "previousSalesAmt", "salesAmtDiff", "salesAmtDiffRt", "movers"), ToolKit.MAX_ROWS, c -> {
            Period p = asked(c, Math.min(MAX_DAYS, props.maxProductDays()));
            String g = Objects.requireNonNullElse(c.code("groupBy"), "STYLE");
            int all = props.productLimitMax();
            List<Map<String, Object>> raw = asked(() -> stats.products(p.from(), p.to(), g, all));
            boolean whole = raw.size() < all;   // 다 읽었을 때만 합계를 말할 수 있다
            Map<String, Object> cond = conditions(p, "groupBy", Map.of("STYLE", "상품", "CATEGORY", "소분류", "BRAND", "브랜드").get(g),
                    "note", today(p, "판매 수량과 금액은 취소·반품을 빼지 않은 숫자이고, 금액은 할인 전이다. netQty만 취소와 반품을 뺀 수량이다. 취소와 반품은 처리된 날에 들어간다." + (whole ? "" : " 상품이 많아 전체 합계는 구하지 않았다.")));
            StatService.Coverage covered = asked(() -> stats.productCoverage(p.from(), p.to()));
            coverage(cond, covered);
            Map<Object, Long> before = null, now = null;
            List<Map<String, Object>> movers = null;
            if ("Y".equals(c.code("compare"))) {
                Compare q = compare(p, month(c), cond, "상품 판매", x -> Math.max(asked(() -> stats.unconfirmedProductDays(x.from(), x.to())), asked(() -> stats.productCoverage(x.from(), x.to())).missingDates().size()));
                if (q.ok() && covered.missingDates().isEmpty()) {
                    List<Map<String, Object>> b = asked(() -> stats.products(q.before().from(), q.before().to(), g, all)), a = q.now().equals(p) ? raw : asked(() -> stats.products(q.now().from(), q.now().to(), g, all));
                    before = amounts(b);
                    if (b.size() >= all) before.put(null, -1L);   // 앞 기간을 다 읽지 못함: 없는 상품을 0원으로 말하지 않는다
                    now = amounts(a);
                    if (a.size() >= all) now.put(null, -1L);
                    movers = SalesCompare.movers(items(b), items(a), a.size() < all && b.size() < all).stream().map(m -> {
                        Map<String, Object> x = row("name", m.name(), "salesAmt", m.now(), "previousSalesAmt", m.before(), "salesAmtDiff", m.diff(), "salesAmtDiffRt", rate(m.diff(), m.before()));
                        if (g.equals("STYLE")) x.put("styleNo", m.code());
                        return x;
                    }).toList();
                    note(cond, "줄은 이번 기간에 팔린 것만이다. movers는 앞 기간에만 팔린 것까지 보고 금액이 크게 달라진 순으로 셋이다." + (a.size() < all && b.size() < all ? "" : " 상품이 많아 두 기간에 모두 나온 것에서만 골랐다."));
                }
            }
            Map<Object, Long> prev = before, cur = now;
            List<Map<String, Object>> rows = raw.stream().limit(c.number("limit", 10)).map(r -> {
                long amt = num(r.get("orderAmt"));
                Map<String, Object> m = row("rank", r.get("rank"), "name", r.get("keyNm"), "soldQty", r.get("orderQty"), "salesAmt", amt, "canceledQty", r.get("canceledQty"), "canceledAmt", r.get("canceledAmt"),
                        "returnedQty", num(r.get("returnedQty")), "netQty", num(r.get("orderQty")) - num(r.get("canceledQty")) - num(r.get("returnedQty")));
                if (g.equals("STYLE")) m.put("styleNo", r.get("keyCd"));
                if (prev != null) {
                    Long b = amount(prev, r.get("keyId")), a = amount(cur, r.get("keyId"));
                    boolean known = a != null && b != null;
                    m.putAll(row("previousSalesAmt", b, "salesAmtDiff", known ? a - b : null, "salesAmtDiffRt", known ? rate(a - b, b) : null));
                }
                return m;
            }).toList();
            Map<String, Object> sum = whole ? row("soldQty", add(raw, "orderQty"), "salesAmt", add(raw, "orderAmt"), "canceledQty", add(raw, "canceledQty"), "canceledAmt", add(raw, "canceledAmt"),
                    "returnedQty", add(raw, "returnedQty"), "netQty", add(raw, "orderQty") - add(raw, "canceledQty") - add(raw, "returnedQty")) : row();
            if (movers != null) sum.put("movers", movers);
            return new Found(rows, raw.size(), sum, cond);
        });
    }

    private static List<SalesCompare.Item> items(List<Map<String, Object>> rows) {
        return rows.stream().map(r -> new SalesCompare.Item(r.get("keyId"), (String) r.get("keyCd"), Objects.toString(r.get("keyNm"), ""), num(r.get("orderAmt")))).toList();
    }

    private static Map<Object, Long> amounts(List<Map<String, Object>> rows) {
        Map<Object, Long> m = new java.util.HashMap<>();
        rows.forEach(r -> m.put(r.get("keyId"), num(r.get("orderAmt"))));
        return m;
    }

    /** 목록에 없으면 0원. 다 읽지 못한 목록(null 키가 있음)이면 모른다 */
    private static Long amount(Map<Object, Long> m, Object key) { return m.containsKey(key) ? m.get(key) : m.containsKey(null) ? null : Long.valueOf(0); }

    private AiTool members() {
        return ToolKit.tool("member_stat", "날짜별 가입과 탈퇴 확정 수", period(Param.code("channel", "가입한 채널. 없으면 전체", false, CHANNEL)),
                "SYS_STAT_MEMBER", Scope.NONE, false, Set.of("date", "joinCnt", "withdrawnCnt"), MAX_DAYS, c -> {
            Period p = asked(c, MAX_DAYS);
            String ch = c.code("channel");
            List<Map<String, Object>> raw = asked(() -> stats.members(p.from(), p.to(), ch));
            List<Map<String, Object>> rows = new ArrayList<>();
            raw.stream().collect(Collectors.groupingBy(r -> (LocalDate) r.get("statDt"), TreeMap::new, Collectors.toList()))
                    .forEach((d, l) -> rows.add(row("date", d, "joinCnt", add(l, "joinCnt"), "withdrawnCnt", add(l, "withdrawalConfirmedCnt"))));
            Map<String, Object> cond = conditions(p, "channel", ch == null ? "전체" : ToolKit.name(codes, "SALES_CHANNEL", ch), "note", today(p, "테스트 계정은 빠져 있다."));
            coverage(cond, asked(() -> stats.memberCoverage(p.from(), p.to())));
            return new Found(rows, rows.size(), row("joinCnt", add(raw, "joinCnt"), "withdrawnCnt", add(raw, "withdrawalConfirmedCnt")), cond);
        });
    }

    private AiTool attribution() {
        return ToolKit.tool("attribution_stat", "가입한 회원이 어디서 왔는지. 가입이 많은 순", period(Param.code("basis", "JOIN은 가입 직전, FIRST_VISIT은 첫 방문. 없으면 JOIN", false, Set.of("JOIN", "FIRST_VISIT")),
                Param.code("groupBy", "SOURCE 출처, SOURCE_MEDIUM 출처와 매체, CAMPAIGN 출처와 캠페인. 없으면 SOURCE", false, Set.of("SOURCE", "SOURCE_MEDIUM", "CAMPAIGN")), ToolKit.limit()),
                "SYS_STAT_MEMBER", Scope.NONE, true, Set.of("group", "joinCnt", "joinRt"), ToolKit.MAX_ROWS, c -> {
            Period p = asked(c, MAX_DAYS);
            String basis = Objects.requireNonNullElse(c.code("basis"), "JOIN"), g = Objects.requireNonNullElse(c.code("groupBy"), "SOURCE");
            List<Map<String, Object>> raw = asked(() -> stats.attribution(p.from(), p.to(), basis, g));
            List<Map<String, Object>> rows = raw.stream().limit(c.number("limit", ToolKit.MAX_ROWS)).map(r -> row("group", java.util.stream.Stream.of("sourceNm", "mediumNm", "campaignNm")
                    .map(r::get).filter(Objects::nonNull).map(StatTools::shorten).collect(Collectors.joining(" / ")), "joinCnt", r.get("joinCnt"), "joinRt", r.get("joinRt"))).toList();
            return new Found(rows, raw.size(), row("joinCnt", add(raw, "joinCnt")), conditions(p, "basis", basis.equals("JOIN") ? "가입 직전" : "첫 방문", "note", today(p, "테스트 계정은 빠지고 탈퇴한 회원은 들어 있다.")));
        });
    }

    private static final java.util.regex.Pattern EMAIL = java.util.regex.Pattern.compile("[^\\s/]*(?:@|%40)[^\\s/]*", java.util.regex.Pattern.CASE_INSENSITIVE);
    /** 아홉 자리부터. 광고 이름에 흔한 날짜(20261224, 2026-12-24)는 여덟 자리라 남는다 */
    private static final java.util.regex.Pattern LONG_NUMBER = java.util.regex.Pattern.compile("(?:[0-9][ ._+()-]{0,3}){8,}[0-9]");

    /** 주소에서 온 글이라 누구나 적을 수 있다. 이메일과 긴 숫자를 먼저 가린 뒤 자른다(먼저 자르면 반만 남은 번호를 알아보지 못한다) */
    static String shorten(Object v) {
        String s = java.text.Normalizer.normalize(v.toString(), java.text.Normalizer.Form.NFKC);
        s = LONG_NUMBER.matcher(EMAIL.matcher(s).replaceAll("#")).replaceAll("#");
        return s.length() <= 60 ? s : s.substring(0, 60);
    }
}
