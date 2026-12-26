package com.shop.stat.service;

import com.shop.admin.service.AdminAuthorization;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.ProductPolicy;
import com.shop.stat.StatProperties;
import com.shop.stat.mapper.SimulationMapper;
import com.shop.stat.service.SalesSimulation.Assumption;
import com.shop.stat.service.SalesSimulation.Outcome;
import com.shop.stat.service.SalesSimulation.Result;
import com.shop.stat.service.SalesSimulation.Sku;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 할인 시뮬레이터 (경영 시뮬레이터 #14, 켜기-시뮬 A, AI-206 A). 자료를 읽어 {@link SalesSimulation}에 넘기고 실제, 가정, 계산을 나눠 돌려준다.
 * 화면의 [계산]과 AI의 도구가 이 서비스 하나를 부른다. 조회만 하고 가격을 바꾸지 않는다.
 * 실적은 끝난 날만 쓴다. 볼 권한이 없는 값은 비우고 까닭을 notes에 적는다.
 */
@Service
public class SimulationService {

    public static final int DAYS = 28;
    /** 이보다 먼 소진일은 날짜로 말하지 않는다 */
    private static final long FAR = 5 * 365;

    /** 실제 자료. 상품이 아니면 가격과 재고가 비고, 상품이면 순매출이 빈다 */
    public record Actual(long soldQty, long productSalesAmt, Long netSalesAmt, Long listPriceAmt, Integer discountLimitRt, Long orderableQty, Integer missingDays) {}

    /** 지금 판매가로 다시 곱한 기준값. priceChangeAmt = 기준값 - 실제 금액(그동안의 가격 변화) */
    public record Base(long amt, long priceChangeAmt, long droppedQty, Long afterCostAmt) {}

    /** 컬러마다 새 판매가. 정가와 한도는 볼 수 있을 때만. registrable = 10원 단위라 그대로 등록할 수 있음 */
    public record NewPrice(String color, long currentAmt, BigDecimal newAmt, BigDecimal fromListPriceRt, Boolean overLimit, boolean registrable) {}

    /** @param soldOutDt 날짜로 말하지 않을 만큼 멀면 null이고 days는 있다. 기간에 안 팔렸거나 재고를 볼 수 없으면 둘 다 null */
    public record SoldOut(String skuNo, String color, String size, Long days, LocalDate soldOutDt) {}

    public record Scenario(int discountRt, int qtyChangeRt, BigDecimal projectedQty, long projectedAmt, long diffAmt, BigDecimal diffRt, long discountGivenAmt, Long stockLimitedAmt,
                           BigDecimal breakEvenRt, boolean breakEvenInRange, Long afterCostAmt, List<NewPrice> prices, SoldOut firstSoldOut, List<SoldOut> soldOut,
                           List<SellOut> sellOut) {
        /** 모든 사이즈의 지금 재고가 다 팔린다고 할 때의 금액. 비교표와 회의실의 글이 함께 쓴다. 하나라도 볼 수 없으면 null */
        public Long sellOutAmt() { return sellOut.isEmpty() || sellOut.stream().anyMatch(s -> s.amt() == null) ? null : Long.valueOf(sellOut.stream().mapToLong(SellOut::amt).sum()); }

        public Long sellOutQty() { return sellOut.isEmpty() || sellOut.stream().anyMatch(s -> s.qty() == null) ? null : Long.valueOf(sellOut.stream().mapToLong(SellOut::qty).sum()); }
    }

    /** 사이즈마다 지금 재고가 모두 팔린다고 할 때의 금액. 재고를 볼 수 없으면 qty와 amt가 null */
    public record SellOut(String skuNo, String color, String size, Long qty, Long amt) {}

    public record SizeRow(String skuNo, String color, String size, long soldQty, Long orderableQty) {}

    /** @param base 기간에 팔린 것이 없어 계산할 수 없으면 null이고 scenarios가 비어 있다 */
    public record View(String styleNo, String styleNm, LocalDate from, LocalDate to, long days, LocalDateTime readAt, Integer costRt, Actual actual, Base base, List<Scenario> scenarios, List<SizeRow> sizes,
                       List<String> notes, List<Day> daily) {
        public View(String styleNo, String styleNm, LocalDate from, LocalDate to, long days, LocalDateTime readAt, Integer costRt, Actual actual, Base base, List<Scenario> scenarios, List<SizeRow> sizes, List<String> notes) {
            this(styleNo, styleNm, from, to, days, readAt, costRt, actual, base, scenarios, sizes, notes, List.of());
        }
    }

    /** 이 상품의 하루 판매. 팔린 것이 없는 날은 0이다 (집계가 끝나지 않은 날은 notes에 있다) */
    public record Day(LocalDate date, long soldQty, long salesAmt) {}

    private final StatService stats;
    private final SimulationMapper mapper;
    private final AdminAuthorization authz;
    private final ProductPolicy policy;
    private final StatProperties props;
    private final Clock clock;

    public SimulationService(StatService stats, SimulationMapper mapper, AdminAuthorization authz, ProductPolicy policy, StatProperties props, Clock clock) {
        this.stats = stats;
        this.mapper = mapper;
        this.authz = authz;
        this.policy = policy;
        this.props = props;
        this.clock = clock;
    }

    /** 전체 매출. 통계 조회가 임시 테이블을 만들 수 있어 읽기 전용이 아니다 */
    @Transactional
    public View sales(LocalDate from, LocalDate to, List<Assumption> assumptions, Integer costRt) {
        StatService.Period p = check(from, to, assumptions, costRt);
        List<Map<String, Object>> rows = stats.sales(p.from(), p.to(), null);
        long qty = sum(rows, "paidItemQty"), amt = sum(rows, "productSalesAmt"), days = days(p);
        int missing = (int) (days - rows.stream().map(r -> r.get("salesDt")).distinct().count());
        Outcome o = SalesSimulation.total(qty, amt, assumptions, costRt);
        List<String> notes = new ArrayList<>();
        if (missing > 0) notes.add("매출 집계가 없는 날이 " + missing + "일 있어 실제보다 적게 잡혔습니다.");
        if (o.base() == null) notes.add("이 기간에 판매가 없어 계산할 수 없습니다.");
        notes.add("전체는 상품마다 재고가 달라 재고로 팔 수 있는 금액을 보지 않습니다.");
        return new View(null, null, p.from(), p.to(), days, LocalDateTime.now(clock), costRt, new Actual(qty, amt, sum(rows, "netSalesAmt"), null, null, null, missing),
                o.base() == null ? null : new Base(o.base().amt(), 0, 0, o.base().afterCostAmt()), o.results().stream().map(r -> scenario(r, List.of(), List.of(), List.of())).toList(), List.of(), notes);
    }

    /** 상품 하나. 실적은 통계 화면처럼 담당 브랜드로 거르지 않는다. 정가와 할인 한도는 상품 조회 권한과 담당 브랜드가, 재고는 재고 조회 권한과 창고 전체 담당이 있어야 보인다.
     *  없는 품번은 null이다: 예외를 내면 도구가 함께 쓰는 트랜잭션이 되돌림으로 표시되어 도구 전체가 실패한다 */
    @Transactional(readOnly = true)
    public View product(long adminUserId, String styleNo, LocalDate from, LocalDate to, List<Assumption> assumptions, Integer costRt) {
        StatService.Period p = check(from, to, assumptions, costRt);
        List<Map<String, Object>> rows = mapper.skus(styleNo, p.from(), p.to());
        if (rows.isEmpty()) return null;
        Map<String, Object> style = rows.getFirst();
        List<String> perms = authz.permissions(adminUserId), notes = new ArrayList<>();
        boolean stock = perms.contains("INV_STOCK:READ"), everyWarehouse = stock && authz.warehouseScopes(adminUserId).contains(-1L);
        boolean list = perms.contains("PRD_STYLE:READ") && authz.hasBrand(adminUserId, num(style.get("BRAND_ID")));
        List<Sku> skus = rows.stream().map(r -> new Sku(num(r.get("SKU_ID")), num(r.get("ORDER_QTY")), sells(r) ? won(r.get("SALE_PRICE_AMT")) : null, num(r.get("EXTRA_PRICE_AMT")),
                everyWarehouse ? num(r.get("ORDERABLE_QTY")) : null)).toList();
        long days = days(p);
        Outcome o = SalesSimulation.product(skus, days, assumptions, costRt);
        long sold = rows.stream().filter(SimulationService::sells).mapToLong(r -> num(r.get("ORDER_AMT"))).sum();
        int unknown = stats.unconfirmedProductDays(p.from(), p.to());
        if (unknown > 0) notes.add("상품 판매 집계가 끝났는지 확인하지 못한 날이 " + unknown + "일 있습니다. 그날의 판매는 빠졌을 수 있습니다.");
        if (!stock) notes.add("재고 조회 권한이 없어 재고와 소진일은 보이지 않습니다.");
        else if (!everyWarehouse) notes.add("일부 창고만 담당하고 있어 재고와 소진일은 보이지 않습니다.");
        else notes.add("앞으로 들어올 재고는 자료가 없어 넣지 않았습니다.");
        if (!list) notes.add("이 상품의 정가와 할인 한도를 볼 권한이 없어 결재가 필요한지는 알 수 없습니다.");
        if (o.base() == null) notes.add("이 기간에 지금 파는 상품의 판매가 없어 계산할 수 없습니다.");
        else if (o.base().droppedQty() > 0) notes.add("이제 팔지 않는 사이즈의 판매 " + o.base().droppedQty() + "장은 계산에서 뺐습니다.");
        Long listPrice = list ? won(style.get("LIST_PRICE_AMT")) : null;
        Integer limit = !list ? null : style.get("DISCOUNT_LIMIT_RT") != null ? (int) num(style.get("DISCOUNT_LIMIT_RT")) : (Integer) policy.maxDiscountRateDefault();
        Map<Long, Map<String, Object>> byId = new LinkedHashMap<>();
        rows.forEach(r -> byId.put(num(r.get("SKU_ID")), r));
        return new View(styleNo, (String) style.get("STYLE_NM"), p.from(), p.to(), days, LocalDateTime.now(clock), costRt,
                new Actual(rows.stream().mapToLong(r -> num(r.get("ORDER_QTY"))).sum(), rows.stream().mapToLong(r -> num(r.get("ORDER_AMT"))).sum(), null, listPrice, limit,
                        everyWarehouse ? skus.stream().filter(s -> s.salePrice() != null).mapToLong(Sku::stockQty).sum() : null, null),
                o.base() == null ? null : new Base(o.base().amt(), o.base().amt() - sold, o.base().droppedQty(), o.base().afterCostAmt()),
                o.results().stream().map(r -> scenario(r, prices(rows, r.assumption(), listPrice, limit), r.soldOut().stream().map(s -> soldOut(byId.get(s.skuId()), s.days())).toList(),
                        r.sellOut().stream().map(s -> { Map<String, Object> k = byId.get(s.skuId()); return new SellOut((String) k.get("SKU_NO"), (String) k.get("COLOR_DISPLAY_NM"), (String) k.get("SIZE_CD"), s.qty(), s.amt()); }).toList())).toList(),
                rows.stream().filter(SimulationService::sells).map(r -> new SizeRow((String) r.get("SKU_NO"), (String) r.get("COLOR_DISPLAY_NM"), (String) r.get("SIZE_CD"), num(r.get("ORDER_QTY")),
                        everyWarehouse ? num(r.get("ORDERABLE_QTY")) : null)).toList(), notes, daily(styleNo, p));
    }

    private List<Day> daily(String styleNo, StatService.Period p) {
        Map<LocalDate, Day> found = new LinkedHashMap<>();
        for (Map<String, Object> r : mapper.daily(styleNo, p.from(), p.to())) {
            LocalDate d = LocalDate.parse(r.get("SALES_DT").toString());
            found.put(d, new Day(d, num(r.get("ORDER_QTY")), num(r.get("ORDER_AMT"))));
        }
        return p.from().datesUntil(p.to().plusDays(1)).map(d -> found.getOrDefault(d, new Day(d, 0, 0))).toList();
    }

    /** 상품의 지금 재고와 끝난 30일의 판매량. 볼 수 없는 값은 null이다. 없는 품번이면 null */
    public record Facts(String styleNm, LocalDate from, LocalDate to, Long soldQty, Integer unconfirmedDays, Long orderableQty, boolean stockAllowed, List<SizeRow> sizes) {}

    /** facts에서 판매와 재고 가운데 하나라도 볼 수 있는가. 품번과 상관없는 답이라, 상품을 찾기 전에 물어 "권한 없음"이 품번이 있는지를 드러내지 않게 한다 */
    @Transactional(readOnly = true)
    public boolean factsVisible(long adminUserId) {
        List<String> perms = authz.permissions(adminUserId);
        return perms.contains("SYS_STAT_PRODUCT:READ") || perms.contains("INV_STOCK:READ") && authz.warehouseScopes(adminUserId).contains(-1L);
    }

    @Transactional(readOnly = true)
    public Facts facts(long adminUserId, String styleNo) {
        LocalDate to = LocalDate.now(clock).minusDays(1), from = to.minusDays(29);
        List<Map<String, Object>> rows = mapper.skus(styleNo, from, to);
        if (rows.isEmpty()) return null;
        List<String> perms = authz.permissions(adminUserId);
        boolean sales = perms.contains("SYS_STAT_PRODUCT:READ"), stock = perms.contains("INV_STOCK:READ"), all = stock && authz.warehouseScopes(adminUserId).contains(-1L);
        return new Facts((String) rows.getFirst().get("STYLE_NM"), from, to, sales ? rows.stream().mapToLong(r -> num(r.get("ORDER_QTY"))).sum() : null, sales ? (Integer) stats.unconfirmedProductDays(from, to) : null,
                all ? rows.stream().mapToLong(r -> num(r.get("ORDERABLE_QTY"))).sum() : null, stock, rows.stream().map(r -> new SizeRow((String) r.get("SKU_NO"), (String) r.get("COLOR_DISPLAY_NM"), (String) r.get("SIZE_CD"),
                        sales ? num(r.get("ORDER_QTY")) : 0, all ? num(r.get("ORDERABLE_QTY")) : null)).toList());
    }

    private StatService.Period check(LocalDate from, LocalDate to, List<Assumption> assumptions, Integer costRt) {
        LocalDate yesterday = LocalDate.now(clock).minusDays(1), end = to == null ? yesterday : to, start = from == null ? end.minusDays(DAYS - 1) : from;
        if (start.isAfter(end)) throw new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "시작일이 끝나는 날보다 뒤입니다.");
        if (end.isAfter(yesterday)) throw new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "실적은 어제까지만 고를 수 있습니다. 오늘은 아직 끝나지 않았습니다.");
        if (ChronoUnit.DAYS.between(start, end) + 1 > props.maxProductDays()) throw new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "실적 기간은 " + props.maxProductDays() + "일까지입니다.");
        if (assumptions.isEmpty() || assumptions.size() > SalesSimulation.SCENARIO_MAX) throw new BusinessException(ErrorCode.INVALID_REQUEST, "비교할 안은 1~" + SalesSimulation.SCENARIO_MAX + "개입니다.");
        if (costRt != null && (costRt < 1 || costRt > 99)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "원가율은 1~99%입니다.");
        return new StatService.Period(start, end);
    }

    private Scenario scenario(Result r, List<NewPrice> prices, List<SoldOut> soldOut, List<SellOut> sellOut) {
        SoldOut first = soldOut.stream().filter(s -> s.days() != null).min(java.util.Comparator.comparingLong(SoldOut::days)).orElse(null);
        return new Scenario(r.assumption().discountRt(), r.assumption().qtyChangeRt(), r.projectedQty(), r.projectedAmt(), r.diffAmt(), r.diffRt(), r.discountGivenAmt(), r.stockLimitedAmt(), r.breakEvenRt(),
                r.breakEvenRt().compareTo(BigDecimal.valueOf(SalesSimulation.CHANGE_MAX)) <= 0, r.afterCostAmt(), prices, first, soldOut, sellOut);
    }

    private SoldOut soldOut(Map<String, Object> r, Long days) {
        return new SoldOut((String) r.get("SKU_NO"), (String) r.get("COLOR_DISPLAY_NM"), (String) r.get("SIZE_CD"), days, days == null || days > FAR ? null : LocalDate.now(clock).plusDays(days));
    }

    private static List<NewPrice> prices(List<Map<String, Object>> rows, Assumption a, Long listPrice, Integer limit) {
        Map<Object, NewPrice> m = new LinkedHashMap<>();   // 표시 이름이 같은 컬러가 둘일 수 있어 번호로 묶는다
        for (Map<String, Object> r : rows) if (sells(r)) m.computeIfAbsent(r.get("STYLE_COLOR_ID"), id -> {
            long now = won(r.get("SALE_PRICE_AMT"));
            BigDecimal next = SalesSimulation.price(now, a);
            // 비율을 반올림한 값이 아니라 금액으로 견준다: 새 가격 × 100 < 정가 × (100 - 한도)
            Boolean over = listPrice == null || limit == null ? null : next.multiply(BigDecimal.valueOf(100)).compareTo(BigDecimal.valueOf(listPrice).multiply(BigDecimal.valueOf(100 - limit))) < 0;
            return new NewPrice((String) r.get("COLOR_DISPLAY_NM"), now, next.stripTrailingZeros().scale() <= 0 ? next.setScale(0) : next, listPrice == null ? null : SalesSimulation.fromListPrice(next, listPrice), over,
                    next.remainder(BigDecimal.TEN).signum() == 0);
        });
        return List.copyOf(m.values());
    }

    private static boolean sells(Map<String, Object> r) {
        return r.get("SALE_PRICE_AMT") != null && List.of("STYLE_STATUS_CD", "COLOR_STATUS_CD", "SKU_STATUS_CD").stream().allMatch(k -> Objects.equals("ON_SALE", r.get(k)));
    }

    private static long days(StatService.Period p) { return ChronoUnit.DAYS.between(p.from(), p.to()) + 1; }

    private static long sum(List<Map<String, Object>> rows, String key) { return rows.stream().mapToLong(r -> num(r.get(key))).sum(); }

    private static long num(Object v) { return v == null ? 0 : ((Number) v).longValue(); }

    private static Long won(Object v) { return v == null ? null : ((Number) v).longValue(); }
}
