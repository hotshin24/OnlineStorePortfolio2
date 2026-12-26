package com.shop.admin.dashboard;

import com.shop.admin.AdminPolicy;
import com.shop.claim.service.ReturnListService;
import com.shop.admin.query.AdminAuditService;
import com.shop.admin.query.AdminQueryService;
import com.shop.admin.query.AdminQueryService.Paging;
import com.shop.admin.query.AdminQueryService.ShipmentSearch;
import com.shop.admin.query.AdminStockMoveQueryService;
import com.shop.admin.query.PurgeReviewService;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.service.AdminRoleService;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.ReconRunRow;
import com.shop.inventory.service.StockExceptionService;
import com.shop.order.service.SupplyDeadlineService;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.StyleAdminService;
import com.shop.stat.service.StatService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 관리자 33 대시보드 8개 (구현 IM-951~IM-953, 참고 이미지 관리자 대시보드 매칭).
 * <ul>
 *   <li>응답은 { baseAt, sections }이고 권한 없는 구역은 넣지 않는다. 대시보드 자체는 그 대시보드가 쓰는 메뉴 READ 중 하나라도 있어야 연다.</li>
 *   <li>숫자는 그 숫자가 여는 목록과 같은 조건으로 센다(담당 창고·브랜드 범위 그대로). 숫자·코드·상품명만이라 열람 사유·접속 기록이 없다.
 *       회원 이름이 나오는 최근 가입 회원만 따로 API(회원 목록과 같은 접속 기록).</li>
 *   <li>매출·회원 숫자는 통계 메뉴와 같은 계산(StatService: 저장된 일 집계 + 오늘은 계산 프로시저, IM-217 A)을 쓴다.</li>
 * </ul>
 */
@Service
public class AdminDashboardService {

    public static final List<String> NAMES = List.of("orders", "products", "members", "notifications", "stats", "analytics", "inventory", "security");
    /** 대시보드마다 열 수 있는 메뉴 READ (하나라도) */
    static final Map<String, List<String>> MENUS = Map.of(
            "orders", List.of("ORD_ORDER"),
            "products", List.of("PRD_STYLE"),
            "members", List.of("MBR_MEMBER"),
            "notifications", List.of("SYS_NOTIFICATION"),
            "stats", List.of("SYS_STAT_SALES"),
            "analytics", List.of("SYS_STAT_SALES"),
            "inventory", List.of("INV_STOCK", "DLV_SHIPMENT"),
            "security", List.of("SYS_ADMIN_USER", "SYS_PII_ACCESS_LOG"));
    static final int TREND_DAYS = 14;
    /** 주문·환불 목록이 한 번에 여는 최대 기간 (일) */
    static final int LIST_DAYS = 92;
    static final int LOW_QTY = 5;
    /** 취소·반품 비율 순위에 넣는 최소 판매 수량 */
    static final int RATE_MIN_QTY = 5;
    static final Set<Integer> ANALYTICS_DAYS = Set.of(7, 14, 30);
    /** 장기 미사용 잠금(정책값) 며칠 전부터 "임박"으로 셀지 */
    static final int INACTIVE_WARN_DAYS = 10;

    private final AdminDashboardMapper mapper;
    private final AdminAuthorization authz;
    private final AdminQueryService queries;
    private final SupplyDeadlineService supply;
    private final StyleAdminService styles;
    private final PriceChangeService prices;
    private final StatService stats;
    private final StockExceptionService stockExceptions;
    private final AdminStockMoveQueryService moves;
    private final AdminAuditService audit;
    private final AdminRoleService roles;
    private final PurgeReviewService purge;
    private final AdminPolicy adminPolicy;
    private final Clock clock;
    private final ReturnListService returns;
    @Value("${shop.stat.annual-target-amt:#{null}}")
    private BigDecimal annualTargetAmt;

    public AdminDashboardService(AdminDashboardMapper mapper, AdminAuthorization authz, AdminQueryService queries, SupplyDeadlineService supply,
                                 StyleAdminService styles, PriceChangeService prices, StatService stats, StockExceptionService stockExceptions,
                                 AdminStockMoveQueryService moves, AdminAuditService audit, AdminRoleService roles, PurgeReviewService purge,
                                 AdminPolicy adminPolicy, ReturnListService returns, Clock clock) {
        this.mapper = mapper;
        this.authz = authz;
        this.queries = queries;
        this.supply = supply;
        this.styles = styles;
        this.prices = prices;
        this.stats = stats;
        this.stockExceptions = stockExceptions;
        this.moves = moves;
        this.audit = audit;
        this.roles = roles;
        this.purge = purge;
        this.adminPolicy = adminPolicy;
        this.clock = clock;
        this.returns = returns;
    }

    public record Dashboard(String name, LocalDateTime baseAt, Map<String, Object> sections) {}

    /** 대시보드 하나. name은 NAMES 중 하나, days는 애널리틱스(기본 7)와 재고·물류의 출고 추이(기본 14)의 기간: 7·14·30 */
    @Transactional
    public Dashboard dashboard(long adminUserId, String name, Integer days) {
        if (!MENUS.containsKey(name)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "대시보드 이름이 없습니다: " + name);
        Set<String> perms = Set.copyOf(authz.permissions(adminUserId));
        requireAny(perms, name);
        Ctx c = new Ctx(adminUserId, perms, LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS));
        Map<String, Object> s = switch (name) {
            case "orders" -> orders(c);
            case "products" -> products(c);
            case "members" -> members(c);
            case "notifications" -> notifications(c);
            case "stats" -> statsToday(c);
            case "analytics" -> analytics(c, days == null ? 7 : days);
            case "inventory" -> inventory(c, days == null ? TREND_DAYS : days);
            default -> security(c);
        };
        return new Dashboard(name, c.now, s);
    }

    /** 대시보드 메뉴를 보일지: 메뉴 READ 하나라도 */
    public static boolean allowed(Set<String> perms, String name) {
        return MENUS.getOrDefault(name, List.of()).stream().anyMatch(m -> perms.contains(m + ":READ"));
    }

    private static void requireAny(Set<String> perms, String name) {
        if (!allowed(perms, name))
            throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "권한이 없습니다: " + String.join(" 또는 ", MENUS.get(name)) + " READ");
    }

    private record Ctx(long adminUserId, Set<String> perms, LocalDateTime now) {
        LocalDate today() { return now.toLocalDate(); }
        LocalDateTime dayStart() { return today().atStartOfDay(); }
        LocalDateTime tomorrow() { return today().plusDays(1).atStartOfDay(); }
        boolean can(String menu) { return perms.contains(menu + ":READ"); }
        List<Long> warehouses(AdminAuthorization a) {
            List<Long> s = a.warehouseScopes(adminUserId);
            return s.contains(-1L) ? null : s;
        }
    }

    // ================================================================== 1. 주문

    private Map<String, Object> orders(Ctx c) {
        Map<String, Object> out = new LinkedHashMap<>();
        boolean pay = c.can("PAY_PAYMENT");
        Map<String, Object> today = nums(mapper.orderSales(c.dayStart(), c.tomorrow()));
        Map<String, Object> month = nums(mapper.orderSales(c.today().withDayOfMonth(1).atStartOfDay(), c.tomorrow()));
        if (!pay) for (Map<String, Object> m : List.of(today, month)) { m.remove("refundAmt"); m.remove("refundRequestCompletedCnt"); }
        out.put("sales", Map.of("today", today, "month", month, "monthFrom", c.today().withDayOfMonth(1)));

        // 목록이 한 번에 여는 최근 92일과 같은 범위 (화면 링크 from = since)
        LocalDateTime since = c.today().minusDays(LIST_DAYS - 1).atStartOfDay();
        Map<String, Object> open = new LinkedHashMap<>(nums(mapper.orderOpen(since)));
        if (c.can("DLV_SHIPMENT")) {
            List<Long> ws = c.warehouses(authz);
            open.put("WAITING_STOCK", ws != null && ws.isEmpty() ? 0L : queries.shipments(new ShipmentSearch(null, null, "WAITING_STOCK", null, null, null, null,
                    null, null, false, true, false, false, false, false, false, null), new Paging(1, 1), ws).totalCnt());
        }
        SupplyDeadlineService.Result sd = supply.list(null, 1, 1);
        open.put("SUPPLY_DUE", (long) sd.overdueCnt() + sd.dueTodayCnt());
        if (pay) open.putAll(nums(mapper.refundOpen(since)));
        out.put("listFrom", c.today().minusDays(LIST_DAYS - 1));
        out.put("todo", open);

        Map<String, Object> done = new LinkedHashMap<>();
        done.put("PAID", today.get("paidCnt"));
        boolean shipmentRead = c.can("DLV_SHIPMENT");
        done.putAll(nums(mapper.orderDone(c.dayStart(), c.tomorrow(), shipmentRead,
                shipmentRead ? c.warehouses(authz) : null)));
        if (!shipmentRead) done.remove("SHIPPED");
        Map<String, Object> hist = nums(mapper.histToday(c.dayStart(), c.tomorrow()));
        done.put("CUSTOMER_CANCELED", hist.get("customerCanceledCnt"));
        done.put("RETURNED", hist.get("returnedCnt"));
        if (pay) done.put("REFUND_COMPLETED", today.get("refundRequestCompletedCnt"));
        out.put("done", done);

        List<Map<String, Object>> trend = fillDays(c.today().minusDays(TREND_DAYS - 1), c.today(),
                mapper.orderTrend(c.today().minusDays(TREND_DAYS - 1).atStartOfDay(), c.tomorrow()),
                List.of("orderAmt", "orderCnt", "paidAmt", "paidCnt", "refundAmt", "refundRequestCompletedCnt"));
        if (!pay) for (Map<String, Object> r : trend) { r.remove("refundAmt"); r.remove("refundRequestCompletedCnt"); }
        out.put("trend", trend);
        Map<String, Object> flow = new LinkedHashMap<>();
        flow.put("from", since.toLocalDate());
        flow.put("orderCounts", mapper.orderStages(since).stream().map(AdminDashboardService::nums).toList());
        Map<String, Object> delays = new LinkedHashMap<>();
        delays.put("supplyOverdueItemCnt", (long) sd.overdueCnt());
        var returnSummary = returns.list(new ReturnListService.Search("WAITING", null, null, null, null, null, null, false, false, null), 1, 1).summary();
        flow.put("returnWaitingItemCnt", returnSummary.waitingCnt());
        delays.put("returnArrivalLateItemCnt", returnSummary.lateCnt());
        flow.put("returnArrivalLateDays", 7);
        if (shipmentRead) {
            var stall = queries.shipmentStallCounts(c.warehouses(authz));
            delays.put("dispatchStalledRequestCnt", stall.dispatchStalledCnt());
            delays.put("cancelStalledRequestCnt", stall.cancelStalledCnt());
            flow.put("delayThresholdHours", Map.of("dispatch", stall.dispatchStalledHours(), "cancel", stall.cancelStalledHours()));
        }
        flow.put("delays", delays);
        out.put("stageFlow", flow);
        return out;
    }

    // ================================================================== 2. 상품

    private Map<String, Object> products(Ctx c) {
        Map<String, Object> out = new LinkedHashMap<>();
        Function<StyleAdminService.Search, Long> cnt = s -> styles.list(c.adminUserId, s, 1, 1).totalCnt();
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("ALL", cnt.apply(new StyleAdminService.Search(null, null, null, null, null, null, null)));
        for (String ss : List.of("ON_SALE", "READY", "SUSPENDED", "DISCONTINUED"))
            status.put(ss, cnt.apply(new StyleAdminService.Search(null, null, null, null, ss, null, null)));
        Map<String, Object> so = nums(mapper.productSoldOut(c.adminUserId, c.now));
        status.put("SOLD_OUT_SKU", so.get("soldOutCnt"));
        status.put("ON_SALE_SKU", so.get("skuCnt"));
        out.put("status", status);

        Map<String, Object> todo = new LinkedHashMap<>();
        for (String rs : List.of("REVIEW_REQUESTED", "MODIFICATION_REQUESTED", "REJECTED", "DRAFT"))
            todo.put(rs, cnt.apply(new StyleAdminService.Search(null, null, null, rs, null, null, null)));
        todo.put("MEDIA_PENDING", mapper.mediaPending(c.adminUserId, c.now));
        if (c.can("PRD_PRICE_CHANGE")) {
            todo.put("PRICE_APPROVAL", prices.list(c.adminUserId, "ACTIVE", null, true, null, null, null, 1, 1).totalCnt());
            todo.put("PRICE_SCHEDULED", mapper.scheduledPrices(c.adminUserId, c.now, c.now.plusDays(7)));
        }
        out.put("todo", todo);
        out.put("seasons", mapper.productSeasons(c.adminUserId, c.now).stream().map(AdminDashboardService::nums).toList());
        List<Long> ws = c.warehouses(authz);
        if (c.can("INV_STOCK")) out.put("lowStock", ws != null && ws.isEmpty() ? List.of() : mapper.lowStockSkus(c.adminUserId, c.now, ws).stream().map(AdminDashboardService::nums).toList());
        return out;
    }

    // ================================================================== 3. 고객

    private Map<String, Object> members(Ctx c) {
        Map<String, Object> out = new LinkedHashMap<>();
        LocalDate from = c.today().minusDays(TREND_DAYS - 1), monthFrom = c.today().withDayOfMonth(1);
        LocalDate statFrom = from.isBefore(monthFrom) ? from : monthFrom;
        List<Map<String, Object>> rows = stats.members(statFrom, c.today(), null);
        Map<LocalDate, long[]> byDay = new HashMap<>();
        for (Map<String, Object> r : rows) {
            long[] v = byDay.computeIfAbsent((LocalDate) r.get("statDt"), k -> new long[3]);
            v[0] += lng(r.get("joinCnt"));
            v[1] += lng(r.get("withdrawalConfirmedCnt"));
            v[2] += lng(r.get("dormantConvertedCnt"));
        }
        Map<String, Object> counts = nums(mapper.memberCounts(c.dayStart(), c.tomorrow()));
        long joinToday = byDay.getOrDefault(c.today(), new long[3])[0];
        long joinYesterday = byDay.getOrDefault(c.today().minusDays(1), new long[3])[0];
        long joinMonth = 0, withdrawnMonth = 0;
        for (Map.Entry<LocalDate, long[]> e : byDay.entrySet()) {
            if (e.getKey().isBefore(monthFrom)) continue;
            joinMonth += e.getValue()[0];
            withdrawnMonth += e.getValue()[1];
        }
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("joinToday", joinToday);
        status.put("joinDelta", joinToday - joinYesterday);
        status.put("joinMonth", joinMonth);
        status.put("loginToday", counts.get("loginCnt"));
        status.put("withdrawnMonth", withdrawnMonth);
        status.put("withdrawalPending", counts.get("withdrawalPendingCnt"));
        status.put("dormant", counts.get("dormantCnt"));
        status.put("total", counts.get("totalCnt"));
        out.put("status", status);
        List<Map<String, Object>> trend = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(c.today()); d = d.plusDays(1)) {
            long[] v = byDay.getOrDefault(d, new long[3]);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("dt", d.toString());
            r.put("joinCnt", v[0]);
            r.put("withdrawalConfirmedCnt", v[1]);
            r.put("dormantConvertedCnt", v[2]);
            trend.add(r);
        }
        out.put("trend", trend);
        // 등급 분포: 마지막 날짜 행들(채널별)의 등급 수 합
        LocalDate last = rows.stream().map(r -> (LocalDate) r.get("statDt")).max(Comparator.naturalOrder()).orElse(null);
        Map<String, Long> grades = new LinkedHashMap<>();
        for (Map<String, Object> r : rows) {
            if (!r.get("statDt").equals(last) || !(r.get("gradeMemberCount") instanceof Map<?, ?> g)) continue;
            for (Map.Entry<?, ?> e : g.entrySet()) grades.merge(String.valueOf(e.getKey()), lng(e.getValue()), Long::sum);
        }
        // 등급 순서대로 [{gradeCd, gradeNm, cnt}] (등급 행에 없는 코드는 뒤에 코드 그대로)
        List<Map<String, Object>> gradeRows = new ArrayList<>();
        Map<String, Long> manual = new HashMap<>();
        for (Map<String, Object> r : mapper.manualGrades()) manual.put(String.valueOf(r.get("gradeCd")), lng(r.get("cnt")));
        for (Map<String, Object> g : mapper.grades()) {
            Long cnt = grades.remove(String.valueOf(g.get("gradeCd")));
            if (cnt != null) gradeRows.add(new LinkedHashMap<>(Map.of("gradeCd", g.get("gradeCd"), "gradeNm", g.get("gradeNm"), "cnt", cnt,
                    "manualCnt", manual.getOrDefault(String.valueOf(g.get("gradeCd")), 0L))));
        }
        grades.forEach((k, v) -> gradeRows.add(new LinkedHashMap<>(Map.of("gradeCd", k, "gradeNm", k, "cnt", v, "manualCnt", 0L))));
        out.put("grades", gradeRows);
        return out;
    }

    /** 최근 가입 회원 10명 (이름은 가림). 회원 목록과 같은 접속 기록을 컨트롤러가 남긴다 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> recentMembers() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> r : mapper.recentMembers()) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            m.put("memberNm", maskName((String) r.get("memberNm")));
            m.remove("memberId");
            rows.add(m);
        }
        return rows;
    }

    // ================================================================== 4. 메시지

    private Map<String, Object> notifications(Ctx c) {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> channels = new LinkedHashMap<>();
        long fallback = 0, suppressed = 0;
        for (String ch : List.of("ALIMTALK", "SMS", "LMS", "EMAIL")) channels.put(ch, zeroChannel());
        for (Map<String, Object> r : mapper.sendByChannel(c.dayStart(), c.tomorrow())) {
            Map<String, Object> m = nums(r);
            fallback += lng(m.get("fallbackCnt"));
            suppressed += lng(m.get("suppressedCnt"));
            channels.put((String) m.get("channelCd"), Map.of("sent", m.get("sentCnt"), "failed", m.get("failedCnt"), "waiting", m.get("waitingCnt")));
        }
        out.put("today", Map.of("channels", channels, "fallback", fallback, "suppressed", suppressed));
        if (c.can("MBR_MEMBER")) {
            Map<String, Object> consent = new LinkedHashMap<>();
            consent.put("total", nums(mapper.memberCounts(c.dayStart(), c.tomorrow())).get("totalCnt"));
            for (Map<String, Object> r : mapper.consents(c.dayStart(), c.tomorrow())) {
                Map<String, Object> m = nums(r);
                consent.put((String) m.get("itemCd"), Map.of("agreed", m.get("agreedCnt"), "todayAgreed", m.get("todayAgreedCnt"), "todayRevoked", m.get("todayRevokedCnt")));
            }
            out.put("consent", consent);
        }
        LocalDate from = c.today().minusDays(TREND_DAYS - 1);
        Map<String, Map<String, Object>> byDay = new LinkedHashMap<>();
        for (LocalDate d = from; !d.isAfter(c.today()); d = d.plusDays(1)) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("dt", d.toString());
            for (String k : List.of("ALIMTALK", "SMS", "LMS", "EMAIL", "failed")) r.put(k, 0L);
            byDay.put(d.toString(), r);
        }
        for (Map<String, Object> r : mapper.sendTrend(from.atStartOfDay(), c.tomorrow())) {
            Map<String, Object> m = byDay.get(String.valueOf(r.get("dt")));
            if (m == null) continue;
            String ch = (String) r.get("channelCd");
            if (m.containsKey(ch)) m.put(ch, lng(m.get(ch)) + lng(r.get("sentCnt")));
            m.put("failed", lng(m.get("failed")) + lng(r.get("failedCnt")));
        }
        out.put("trend", List.copyOf(byDay.values()));
        out.put("types", mapper.templateTypes(c.now, c.dayStart(), c.tomorrow()).stream().map(AdminDashboardService::nums).toList());
        out.put("failures", mapper.recentFailures());
        return out;
    }

    private static Map<String, Object> zeroChannel() {
        return Map.of("sent", 0L, "failed", 0L, "waiting", 0L);
    }

    // ================================================================== 5. 통계 (Today 리포트)

    private Map<String, Object> statsToday(Ctx c) {
        Map<String, Object> out = new LinkedHashMap<>();
        LocalDate today = c.today();
        // 일별: 최근 7일 평균 · 어제 · 오늘 / 주별 12주 / 월별 12개월 (모두 통계와 같은 순매출)
        LocalDate monthsFrom = today.withDayOfMonth(1).minusMonths(11);
        Map<LocalDate, long[]> byDay = new HashMap<>();
        for (Map<String, Object> r : stats.sales(monthsFrom, today, null)) {
            long[] v = byDay.computeIfAbsent((LocalDate) r.get("salesDt"), k -> new long[4]);
            v[0] += lng(r.get("netSalesAmt"));
            v[1] += lng(r.get("paidAmt"));
            v[2] += lng(r.get("refundTotalAmt"));
            v[3] += lng(r.get("paidOrderCnt"));
        }
        addBusinessIntelligence(out, c, byDay);
        LocalDate paidFrom = today.minusDays(27);
        Map<String, Map<String, Object>> hourly = new HashMap<>();
        for (Map<String, Object> raw : mapper.paidHourly(paidFrom.atStartOfDay(), c.tomorrow())) {
            Map<String, Object> r = nums(raw);
            hourly.put(lng(r.get("weekday")) + ":" + lng(r.get("hour")), r);
        }
        List<Map<String, Object>> hourlyRows = new ArrayList<>();
        for (int weekday = 1; weekday <= 7; weekday++) for (int hour = 0; hour < 24; hour++)
            hourlyRows.add(hourly.getOrDefault(weekday + ":" + hour,
                    Map.of("weekday", weekday, "hour", hour, "paidAmt", 0L, "paidOrderCnt", 0L)));
        out.put("paidHourly4Weeks", Map.of("basis", "결제 금액 기준", "from", paidFrom, "to", today, "rows", hourlyRows));
        long[] t = byDay.getOrDefault(today, new long[4]);
        long[] y = byDay.getOrDefault(today.minusDays(1), new long[4]);
        Map<String, Object> items = nums(mapper.todayItemCounts(c.dayStart(), c.tomorrow()));
        Map<String, Object> todayBox = new LinkedHashMap<>();
        todayBox.put("netSalesAmt", t[0]);
        // 어제 같은 시각까지의 순매출과 비교 (같은 계산 프로시저)
        long ySame = stats.netSalesUntil(today.minusDays(1), c.now.minusDays(1));
        todayBox.put("deltaAmt", t[0] - ySame);
        todayBox.put("yesterdaySameTimeAmt", ySame);
        todayBox.put("paidAmt", t[1]);
        todayBox.put("refundAmt", t[2]);
        todayBox.put("paidCnt", t[3]);
        Map<String, Object> hist = nums(mapper.histToday(c.dayStart(), c.tomorrow()));
        todayBox.put("cancelReturnQty", lng(hist.get("canceledQty")) + lng(hist.get("returnedQty")));
        todayBox.put("shippedCnt", items.get("shippedCnt"));
        todayBox.put("deliveredCnt", items.get("deliveredCnt"));
        out.put("today", todayBox);

        long avg7 = 0;
        for (int i = 1; i <= 7; i++) avg7 += byDay.getOrDefault(today.minusDays(i), new long[4])[0];
        Map<String, Object> trend = new LinkedHashMap<>();
        trend.put("daily", List.of(Map.of("label", "최근 7일 평균", "netSalesAmt", avg7 / 7), Map.of("label", "어제", "netSalesAmt", y[0]),
                Map.of("label", "오늘", "netSalesAmt", t[0])));
        List<Map<String, Object>> weekly = new ArrayList<>();
        LocalDate week0 = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        for (int w = 11; w >= 0; w--) {
            LocalDate ws = week0.minusWeeks(w);
            long sum = 0;
            for (int i = 0; i < 7; i++) sum += byDay.getOrDefault(ws.plusDays(i), new long[4])[0];
            weekly.add(Map.of("label", ws.toString(), "netSalesAmt", sum));
        }
        trend.put("weekly", weekly);
        List<Map<String, Object>> monthly = new ArrayList<>();
        for (int mth = 11; mth >= 0; mth--) {
            LocalDate ms = today.withDayOfMonth(1).minusMonths(mth);
            long sum = 0;
            for (LocalDate d = ms; d.getMonth() == ms.getMonth() && !d.isAfter(today); d = d.plusDays(1)) sum += byDay.getOrDefault(d, new long[4])[0];
            monthly.add(Map.of("label", ms.toString().substring(0, 7), "netSalesAmt", sum));
        }
        trend.put("monthly", monthly);
        trend.put("byMethod", mapper.paidByMethod(today.withDayOfMonth(1).atStartOfDay(), c.tomorrow()).stream().map(AdminDashboardService::nums).toList());
        out.put("trend", trend);

        if (c.can("SYS_STAT_PRODUCT")) {
            Map<String, Object> ranks = new LinkedHashMap<>();
            ranks.put("todayTop", mapper.todayTopSkus(c.dayStart(), c.tomorrow(), 10).stream().map(AdminDashboardService::nums).toList());
            LocalDate yesterday = today.minusDays(1);
            ranks.put("weekCancelQty", mapper.cancelReturnSkus(yesterday.minusDays(6), yesterday, false, RATE_MIN_QTY).stream().map(AdminDashboardService::nums).toList());
            ranks.put("weekCancelRate", mapper.cancelReturnSkus(yesterday.minusDays(6), yesterday, true, RATE_MIN_QTY).stream().map(AdminDashboardService::nums).toList());
            ranks.put("weekCategory", stats.products(today.minusDays(6), today, "CATEGORY", 5));
            LocalDate lastMonth = today.withDayOfMonth(1).minusMonths(1);
            ranks.put("monthCategory", stats.products(lastMonth, lastMonth.with(TemporalAdjusters.lastDayOfMonth()), "CATEGORY", 5));
            ranks.put("weekFrom", yesterday.minusDays(6));
            ranks.put("weekTo", yesterday);
            ranks.put("lastMonth", lastMonth.toString().substring(0, 7));
            out.put("ranks", ranks);
        }
        return out;
    }

    private void addBusinessIntelligence(Map<String, Object> out, Ctx c, Map<LocalDate, long[]> byDay) {
        LocalDate today = c.today(), month = today.withDayOfMonth(1), previous = month.minusMonths(1);
        List<Map<String, Object>> daily = new ArrayList<>(), cumulative = new ArrayList<>();
        for (LocalDate d = today.minusDays(13); !d.isAfter(today); d = d.plusDays(1)) {
            long[] v = byDay.get(d);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("dt", d.toString());
            String[] keys = {"netSalesAmt", "paidAmt", "refundAmt", "paidCnt"};
            for (int i = 0; i < keys.length; i++) row.put(keys[i], v == null ? null : v[i]);
            row.put("perOrderAmt", v == null ? null : v[3] == 0 ? 0L : v[0] / v[3]);
            daily.add(row);
        }
        for (LocalDate d = month; !d.isAfter(today); d = d.plusDays(1)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("dt", d.toString());
            row.put("netSalesAmt", netSum(byDay, month, d));
            row.put("prevNetSalesAmt", netSum(byDay, previous,
                    previous.withDayOfMonth(Math.min(d.getDayOfMonth(), previous.lengthOfMonth()))));
            cumulative.add(row);
        }
        Long annualAmt = netSum(byDay, today.withDayOfYear(1), today);
        BigDecimal target = annualTargetAmt != null && annualTargetAmt.signum() > 0 ? annualTargetAmt : null;
        Map<String, Object> annual = new LinkedHashMap<>();
        annual.put("year", today.getYear());
        annual.put("netSalesAmt", annualAmt);
        annual.put("targetAmt", target);
        annual.put("achievementRt", target == null || annualAmt == null ? null :
                BigDecimal.valueOf(annualAmt).multiply(BigDecimal.valueOf(100)).divide(target, 2, RoundingMode.HALF_UP));
        out.put("kpiTrend", daily);
        out.put("cumulative", cumulative);
        out.put("annual", annual);
    }

    private static Long netSum(Map<LocalDate, long[]> byDay, LocalDate from, LocalDate to) {
        long sum = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            long[] v = byDay.get(d);
            if (v == null) return null;
            sum += v[0];
        }
        return sum;
    }

    // ================================================================== 6. 애널리틱스

    private Map<String, Object> analytics(Ctx c, int days) {
        if (!ANALYTICS_DAYS.contains(days)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "기간은 7, 14, 30일 중 하나입니다.");
        Map<String, Object> out = new LinkedHashMap<>();
        LocalDate to = c.today(), from = to.minusDays(days - 1L), pTo = from.minusDays(1), pFrom = pTo.minusDays(days - 1L);
        out.put("period", Map.of("from", from, "to", to, "prevFrom", pFrom, "prevTo", pTo, "days", days));

        Map<LocalDate, long[]> byDay = new HashMap<>();
        for (Map<String, Object> r : stats.sales(pFrom, to, null)) {
            long[] v = byDay.computeIfAbsent((LocalDate) r.get("salesDt"), k -> new long[2]);
            v[0] += lng(r.get("netSalesAmt"));
            v[1] += lng(r.get("paidOrderCnt"));
        }
        long amt = 0, cnt = 0, pAmt = 0, pCnt = 0;
        List<Map<String, Object>> trend = new ArrayList<>();
        for (LocalDate d = pFrom; !d.isAfter(to); d = d.plusDays(1)) {
            long[] v = byDay.getOrDefault(d, new long[2]);
            if (d.isBefore(from)) { pAmt += v[0]; pCnt += v[1]; continue; }
            amt += v[0];
            cnt += v[1];
            trend.add(Map.of("dt", d.toString(), "netSalesAmt", v[0], "paidOrderCnt", v[1]));
        }
        Map<String, Object> sales = new LinkedHashMap<>();
        sales.put("totalAmt", amt);
        sales.put("prevTotalAmt", pAmt);
        sales.put("perOrderAmt", cnt == 0 ? 0 : amt / cnt);
        sales.put("prevPerOrderAmt", pCnt == 0 ? 0 : pAmt / pCnt);
        sales.put("paidOrderCnt", cnt);
        sales.put("trend", trend);
        out.put("sales", sales);

        if (c.can("SYS_STAT_MEMBER")) {
            List<Map<String, Object>> src = new ArrayList<>(mapper.sourceBuyers(from.atStartOfDay(), to.plusDays(1).atStartOfDay()).stream().map(AdminDashboardService::nums).toList());
            for (Map<String, Object> r : src) {
                long j = lng(r.get("joinCnt")), b = lng(r.get("buyerCnt"));
                r.put("buyerRt", j == 0 ? 0.0 : Math.round(b * 1000.0 / j) / 10.0);
            }
            Map<String, Object> utm = new LinkedHashMap<>();
            src.sort(Comparator.comparingLong((Map<String, Object> r) -> lng(r.get("joinCnt"))).reversed());
            utm.put("sources", src.size() > 6 ? withOther(src) : src);
            utm.put("bestJoin", src.isEmpty() ? null : src.get(0));
            utm.put("bestBuyer", src.stream().max(Comparator.comparingLong(r -> lng(r.get("buyerCnt")))).filter(r -> lng(r.get("buyerCnt")) > 0).orElse(null));
            utm.put("bestRate", src.stream().filter(r -> lng(r.get("joinCnt")) >= 3)
                    .max(Comparator.comparingDouble(r -> (Double) r.get("buyerRt"))).filter(r -> lng(r.get("buyerCnt")) > 0).orElse(null));
            out.put("utm", utm);
        }

        Map<String, Object> f = nums(mapper.funnel(from.atStartOfDay(), to.plusDays(1).atStartOfDay()));
        List<Long> secs = mapper.payMinutes(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
        long created = lng(f.get("orderCreatedCnt")), paid = lng(f.get("paidCnt"));
        Map<String, Object> funnel = new LinkedHashMap<>();
        funnel.put("orderCreatedCnt", created);
        funnel.put("paidCnt", paid);
        funnel.put("paidRt", created == 0 ? 0.0 : Math.round(paid * 1000.0 / created) / 10.0);
        funnel.put("medianPaySeconds", secs.isEmpty() ? null : secs.get(secs.size() / 2));
        out.put("funnel", funnel);

        Map<String, Object> b = nums(mapper.buyers(pFrom.atStartOfDay(), from.atStartOfDay(), to.plusDays(1).atStartOfDay()));
        out.put("customer", Map.of(
                "first", lng(b.get("firstCnt")), "repeat", lng(b.get("buyerCnt")) - lng(b.get("firstCnt")),
                "prevFirst", lng(b.get("prevFirstCnt")), "prevRepeat", lng(b.get("prevBuyerCnt")) - lng(b.get("prevFirstCnt"))));

        if (c.can("SYS_STAT_PRODUCT")) {
            List<Map<String, Object>> curRows = stats.products(from, to, "STYLE", 500);
            List<Map<String, Object>> prevRows = stats.products(pFrom, pTo, "STYLE", 500);
            Map<Object, Long> prevAmt = new HashMap<>();
            for (Map<String, Object> r : prevRows) prevAmt.put(r.get("keyId"), lng(r.get("netAmt")));
            List<Map<String, Object>> top = new ArrayList<>(curRows);
            top.sort(Comparator.comparingLong((Map<String, Object> r) -> lng(r.get("netAmt"))).reversed());
            List<Map<String, Object>> rising = new ArrayList<>();
            for (Map<String, Object> r : curRows) {
                long before = prevAmt.getOrDefault(r.get("keyId"), 0L), now = lng(r.get("netAmt"));
                if (now <= before) continue;
                Map<String, Object> m = new LinkedHashMap<>(r);
                m.put("prevNetAmt", before);
                m.put("increaseAmt", now - before);
                rising.add(m);
            }
            rising.sort(Comparator.comparingLong((Map<String, Object> r) -> lng(r.get("increaseAmt"))).reversed());
            out.put("products", Map.of("top", top.subList(0, Math.min(3, top.size())), "rising", rising.subList(0, Math.min(3, rising.size()))));
        }
        return out;
    }

    /** 위 5개 + 나머지 합 "기타" */
    private static List<Map<String, Object>> withOther(List<Map<String, Object>> src) {
        List<Map<String, Object>> out = new ArrayList<>(src.subList(0, 5));
        long j = 0, b = 0;
        for (Map<String, Object> r : src.subList(5, src.size())) { j += lng(r.get("joinCnt")); b += lng(r.get("buyerCnt")); }
        Map<String, Object> other = new LinkedHashMap<>();
        other.put("sourceVal", "기타");
        other.put("joinCnt", j);
        other.put("buyerCnt", b);
        other.put("buyerRt", j == 0 ? 0.0 : Math.round(b * 1000.0 / j) / 10.0);
        other.put("other", true);
        out.add(other);
        return out;
    }

    // ================================================================== 7. 재고·물류

    private Map<String, Object> inventory(Ctx c, int days) {
        if (!ANALYTICS_DAYS.contains(days)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "기간은 7, 14, 30일 중 하나입니다.");
        Map<String, Object> out = new LinkedHashMap<>();
        List<Long> ws = c.warehouses(authz);
        boolean none = ws != null && ws.isEmpty();
        Map<String, Object> todo = new LinkedHashMap<>();
        if (c.can("INV_STOCK")) {
            List<Long> raw = authz.warehouseScopes(c.adminUserId);   // 창고 이동 조회는 -1(전체)이 든 목록을 그대로 받는다
            out.put("stocks", none ? List.of() : mapper.stockByWarehouse(ws).stream().map(AdminDashboardService::nums).toList());
            out.put("stockShare", Map.of("byCategory", none ? List.of() : mapper.stockShare("CATEGORY", ws).stream().map(AdminDashboardService::nums).toList(),
                    "byBrand", none ? List.of() : mapper.stockShare("BRAND", ws).stream().map(AdminDashboardService::nums).toList()));
            out.put("shortage", none ? List.of() : mapper.shortage(ws).stream().map(AdminDashboardService::nums).toList());
            out.put("shortageCnt", none ? 0L : mapper.countShortage(ws));
            todo.put("EXCEPTION_CHECKING", none ? 0L : (long) stockExceptions.list(null, "CHECKING", ws, null, null).size());
            todo.put("TRANSFER_OVERDUE", none ? 0L : moves.transfers(new AdminStockMoveQueryService.TransferSearch(null, null, null, null, null, null, null, true, false), 1, 1, raw).totalCnt());
            todo.put("TRANSFER_PLANNED", none ? 0L : moves.transfers(new AdminStockMoveQueryService.TransferSearch("PLANNED", null, null, null, null, null, null, false, false), 1, 1, raw).totalCnt());
            todo.put("TRANSFER_LOSS_PENDING", none ? 0L : moves.transfers(new AdminStockMoveQueryService.TransferSearch(null, null, null, null, null, null, null, false, true), 1, 1, raw).totalCnt());
            List<ReconRunRow> runs = stockExceptions.runs(null, c.today().minusDays(30), c.today());
            out.put("recon", runs.stream().sorted(Comparator.comparing((ReconRunRow r) -> r.reconciliationRunId).reversed()).limit(5).map(r -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("reconciliationRunId", r.reconciliationRunId);
                m.put("typeCd", r.reconciliationTypeCd);
                m.put("targetCd", r.reconciliationTargetCd);
                m.put("reconciliationDt", r.reconciliationDt);
                m.put("statusCd", r.reconciliationRunStatusCd);
                m.put("outcomeCd", r.runOutcomeCd);
                m.put("differenceCnt", r.differenceCnt);
                m.put("newExceptionCnt", r.newExceptionCnt);
                m.put("startedAt", r.startedAt);
                return m;
            }).toList());
        }
        if (c.can("DLV_SHIPMENT")) {
            for (String st : List.of("READY", "WAREHOUSE_WORKING"))
                todo.put("SHIPMENT_" + st, none ? 0L : queries.shipments(new ShipmentSearch(null, null, st, null, null, null, null, null, null,
                        false, true, false, false, false, false, false, null), new Paging(1, 1), ws).totalCnt());
            long working = (long) todo.get("SHIPMENT_WAREHOUSE_WORKING"), awaiting = none ? 0L : mapper.countAwaitingDispatch(ws);
            out.put("stages", Map.of("ready", todo.get("SHIPMENT_READY"), "working", Math.max(0, working - awaiting), "awaitingDispatch", awaiting));   // 출고 요청 하나는 한 칸에만
            todo.put("OVERDUE", none ? 0L : queries.shipments(new ShipmentSearch(null, null, null, null, null, null, null, null, null,
                    false, false, true, false, false, false, false, null), new Paging(1, 1), ws).totalCnt());
            AdminQueryService.StallCounts stall = queries.shipmentStallCounts(ws);
            todo.put("DISPATCH_STALLED", stall.dispatchStalledCnt());
            todo.put("CANCEL_STALLED", stall.cancelStalledCnt());
            todo.put("MISSING_OPEN", stall.missingOpenCnt());   // 못 받은 수량이 남은 박스 (IM-982)
            todo.put("DUE_SOON", none ? 0L : queries.shipments(new ShipmentSearch(null, null, null, null, null, null, null, null, null,
                    false, false, false, true, false, false, false, null), new Paging(1, 1), ws).totalCnt());
            todo.put("CUTOFF_MISSED", stall.cutoffMissedCnt());   // 당일 출고 마감 지난 미지시 (IM-964 B)
            out.put("stallHours", Map.of("dispatch", stall.dispatchStalledHours(), "cancel", stall.cancelStalledHours()));
            out.put("dueSoonHours", stall.dueSoonHours());
            out.put("shipCutoff", stall.cutoff());
            LocalDate from = c.today().minusDays(days - 1);
            out.put("trendDays", days);
            out.put("trend", fillDays(from, c.today(), none ? List.of() : mapper.logisticsTrend(from.atStartOfDay(), c.tomorrow(), ws), List.of("shippedCnt", "deliveredCnt")));
        }
        out.put("todo", todo);
        return out;
    }

    // ================================================================== 8. 관리자·보안

    private Map<String, Object> security(Ctx c) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (c.can("SYS_ADMIN_USER")) {
            long lockDays = adminPolicy.longInactiveLockPeriod().toDays();
            Map<String, Object> acc = nums(mapper.adminAccounts(c.now.minusDays(Math.max(0, lockDays - INACTIVE_WARN_DAYS)), c.today().withDayOfMonth(1).atStartOfDay()));
            acc.put("inactiveLockDays", lockDays);
            acc.put("inactiveWarnDays", INACTIVE_WARN_DAYS);
            out.put("accounts", acc);
        }
        Map<String, Object> due = new LinkedHashMap<>();
        if (c.can("SYS_PII_ACCESS_LOG")) {
            AdminAuditService.Review r = audit.review(c.today(), c.today());
            Map<String, Object> today = new LinkedHashMap<>();
            today.put("loginFailure", r.loginFailureCnt());
            today.put("offHours", r.offHoursCnt());
            today.put("download", r.downloadCnt());
            today.put("unmask", mapper.unmaskCnt(c.dayStart(), c.tomorrow()));
            out.put("today", today);
            due.put("PII_REVIEW", Map.of("lastAt", r.lastReview() == null ? "" : String.valueOf(r.lastReview().get("loggedAt")),
                    "dueDt", String.valueOf(r.nextReviewDueDt())));
            PurgeReviewService.Summary p = purge.summary(null, null);
            due.put("PURGE_REVIEW", Map.of("lastAt", p.lastReview() == null ? "" : String.valueOf(p.lastReview().get("loggedAt")),
                    "dueDt", String.valueOf(p.nextReviewDueDt())));
            LocalDate from = c.today().minusDays(TREND_DAYS - 1);
            out.put("trend", fillDays(from, c.today(), mapper.securityTrend(from.atStartOfDay(), c.tomorrow()),
                    List.of("loginFailureCnt", "bulkViewCnt", "downloadUnmaskCnt")));
        }
        if (c.can("SYS_ADMIN_ROLE")) {
            AdminRoleService.Review rr = roles.review();
            due.put("PERMISSION_REVIEW", Map.of("lastAt", String.valueOf(rr.lastReviewedAt()), "dueDt", String.valueOf(rr.nextDueDt())));
        }
        if (c.can("SYS_PII_BREACH")) due.put("OPEN_BREACHES", mapper.openBreaches());
        out.put("due", due);
        return out;
    }

    // ================================================================== 도우미

    /** 날짜마다 한 줄 (없는 날도 0), 오래된 날부터 */
    private static List<Map<String, Object>> fillDays(LocalDate from, LocalDate to, List<Map<String, Object>> rows, List<String> keys) {
        Map<String, Map<String, Object>> byDay = new LinkedHashMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("dt", d.toString());
            for (String k : keys) r.put(k, 0L);
            byDay.put(d.toString(), r);
        }
        for (Map<String, Object> row : rows) {
            Map<String, Object> r = byDay.get(String.valueOf(row.get("dt")));
            if (r == null) continue;
            for (String k : keys) r.put(k, lng(row.get(k)));
        }
        return new ArrayList<>(byDay.values());
    }

    /** 숫자 칸을 long으로 (BigDecimal 합계 등), 소수가 있는 값(비율)은 double */
    private static Map<String, Object> nums(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (r == null) return m;
        for (Map.Entry<String, Object> e : r.entrySet()) {
            Object v = e.getValue();
            if (v instanceof java.math.BigDecimal d) v = d.scale() > 0 ? (Object) d.doubleValue() : (Object) d.longValue();
            else if (v instanceof Number n && !(v instanceof Double)) v = n.longValue();
            m.put(e.getKey(), v);
        }
        return m;
    }

    /** 홍길동 → 홍*동 (관리자 회원 목록과 같은 가림) */
    static String maskName(String n) {
        if (n == null || n.isEmpty()) return n;
        int len = n.codePointCount(0, n.length());
        if (len == 1) return "*";
        String first = n.substring(0, n.offsetByCodePoints(0, 1));
        if (len == 2) return first + "*";
        return first + "*".repeat(len - 2) + n.substring(n.offsetByCodePoints(0, len - 1));
    }

    private static long lng(Object v) {
        return v == null ? 0L : ((Number) v).longValue();
    }
}
