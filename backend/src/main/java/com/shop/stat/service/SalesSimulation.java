package com.shop.stat.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 할인 시뮬레이션의 식 (켜기-시뮬 A, AI-201~206). DB를 모르고 숫자만 받아 숫자를 돌려준다. 화면과 AI 도구가 이 식 하나를 쓴다.
 * 지난 판매를 지금 판매가로 다시 곱한 기준값에, 사람이 넣은 가정(할인율, 주문량 변화)을 곱한다. 예측이 아니다.
 * <ul>
 *   <li>할인은 판매가에만 건다. 사이즈 추가 금액은 가격 변경으로 바뀌지 않는다.</li>
 *   <li>분수로 끝까지 계산하고 합계에서 한 번만 원 단위로 반올림한다.</li>
 * </ul>
 */
public final class SalesSimulation {

    public static final int DISCOUNT_MAX = 90, CHANGE_MIN = -90, CHANGE_MAX = 500, SCENARIO_MAX = 3;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private SalesSimulation() {}

    /**
     * @param salePrice 지금 판매가(추가 금액 빼고). 이제 팔지 않으면 null이고 계산에서 뺀다
     * @param stockQty  지금 주문할 수 있는 재고. 볼 수 없으면 null
     */
    public record Sku(long skuId, long soldQty, Long salePrice, long extraPrice, Long stockQty) {
        boolean sells() { return salePrice != null; }
    }

    /** 사람이 넣은 가정: 지금 판매가에서의 할인율(%), 주문량 변화(%) */
    public record Assumption(int discountRt, int qtyChangeRt) {
        public Assumption {
            if (discountRt < 0 || discountRt > DISCOUNT_MAX || qtyChangeRt < CHANGE_MIN || qtyChangeRt > CHANGE_MAX) throw new IllegalArgumentException("범위 밖의 가정");
        }
    }

    /** 가정이 없을 때의 값. droppedQty = 이제 팔지 않아 뺀 판매 수량. 원가를 뺀 금액은 원가율을 넣었을 때만 */
    public record Base(long amt, long soldQty, long droppedQty, Long afterCostAmt) {}

    /**
     * @param projectedAmt     수요대로 팔렸을 때의 상품 판매가 합계
     * @param stockLimitedAmt  사이즈마다 가정한 주문량과 지금 재고 가운데 적은 쪽만큼 팔린 금액. 재고가 모두 팔린 금액이 아니다 (그것은 SellOut). 재고를 볼 수 없으면 null
     * @param discountGivenAmt 할인으로 덜 받는 금액
     * @param breakEvenRt      매출이 그대로이려면 필요한 주문 증가(%)
     * @param soldOut          SKU마다 며칠 뒤 떨어지는지. 순서는 받은 순서
     */
    public record Result(Assumption assumption, BigDecimal projectedQty, long projectedAmt, long diffAmt, BigDecimal diffRt, long discountGivenAmt, Long stockLimitedAmt,
                         BigDecimal breakEvenRt, Long afterCostAmt, List<SoldOut> soldOut, List<SellOut> sellOut) {}

    /** 지금 재고가 모두 팔린다고 할 때의 금액 (재고 × 새 판매가). 판매량과 상관없고 수요의 예측이 아니다. 재고를 볼 수 없으면 null */
    public record SellOut(long skuId, Long qty, Long amt) {}

    /** @param days 오늘부터 며칠 뒤. 기간에 팔리지 않았거나 재고를 볼 수 없으면 null */
    public record SoldOut(long skuId, Long days) {}

    /** 기간에 팔린 것이 없어 계산할 수 없으면 base가 null */
    public record Outcome(Base base, List<Result> results) {}

    /** 상품 하나: SKU마다 */
    public static Outcome product(List<Sku> skus, long periodDays, List<Assumption> assumptions, Integer costRt) {
        List<Sku> selling = skus.stream().filter(Sku::sells).toList();
        long qty = selling.stream().mapToLong(Sku::soldQty).sum(), dropped = skus.stream().filter(s -> !s.sells()).mapToLong(Sku::soldQty).sum();
        BigDecimal priced = sum(selling.stream().map(s -> times(s.soldQty(), s.salePrice())).toList()), extra = sum(selling.stream().map(s -> times(s.soldQty(), s.extraPrice())).toList());
        return calculate(qty, dropped, priced, extra, assumptions, costRt, a -> selling.stream().anyMatch(s -> s.stockQty() == null) ? null : won(sum(selling.stream().map(s ->
                        demand(s.soldQty(), a).min(BigDecimal.valueOf(Math.max(0, s.stockQty()))).multiply(price(s.salePrice(), a).add(BigDecimal.valueOf(s.extraPrice())))).toList())),
                a -> selling.stream().map(s -> new SoldOut(s.skuId(), days(s, periodDays, a))).toList(),
                a -> selling.stream().map(s -> sellOut(s, a)).toList());
    }

    /** 전체: 상품마다 가격과 재고가 달라 지난 금액에 바로 곱하고 재고는 보지 않는다 */
    public static Outcome total(long soldQty, long soldAmt, List<Assumption> assumptions, Integer costRt) {
        return calculate(soldQty, 0, BigDecimal.valueOf(soldAmt), BigDecimal.ZERO, assumptions, costRt, a -> null, a -> List.of(), a -> List.of());
    }

    private static Outcome calculate(long qty, long dropped, BigDecimal priced, BigDecimal extra, List<Assumption> assumptions, Integer costRt,
                                     java.util.function.Function<Assumption, Long> byStock, java.util.function.Function<Assumption, List<SoldOut>> soldOut,
                                     java.util.function.Function<Assumption, List<SellOut>> sellOut) {
        BigDecimal base = priced.add(extra);
        if (qty <= 0 || base.signum() <= 0) return new Outcome(null, List.of());
        long baseAmt = won(base);
        BigDecimal cost = costRt == null ? null : part(base, costRt);   // 한 장의 원가는 할인해도 그대로라 지금 판매가를 기준으로 한다
        List<Result> out = new ArrayList<>();
        for (Assumption a : assumptions) {
            BigDecimal grown = part(priced, 100 + a.qtyChangeRt()), one = part(priced, 100 - a.discountRt()).add(extra);
            BigDecimal projected = part(one, 100 + a.qtyChangeRt());
            long amt = won(projected);
            out.add(new Result(a, demand(qty, a).setScale(1, RoundingMode.HALF_UP), amt, amt - baseAmt, percent(BigDecimal.valueOf(amt - baseAmt), base), won(part(grown, a.discountRt())),
                    byStock.apply(a), percent(base.subtract(one), one), cost == null ? null : won(projected.subtract(part(cost, 100 + a.qtyChangeRt()))), soldOut.apply(a), sellOut.apply(a)));
        }
        return new Outcome(new Base(baseAmt, qty, dropped, cost == null ? null : won(base.subtract(cost))), out);
    }

    /** 새 판매가. 10원 단위가 아닐 수 있다 */
    public static BigDecimal price(long salePrice, Assumption a) { return part(BigDecimal.valueOf(salePrice), 100 - a.discountRt()); }

    /** 정가에서 얼마나 내린 값인지 (%) */
    public static BigDecimal fromListPrice(BigDecimal price, long listPrice) { return percent(BigDecimal.valueOf(listPrice).subtract(price), BigDecimal.valueOf(listPrice)); }

    private static Long days(Sku s, long periodDays, Assumption a) {
        if (s.stockQty() == null || s.soldQty() <= 0) return null;
        return Math.max(0, s.stockQty()) * periodDays * 100 / (s.soldQty() * (100 + a.qtyChangeRt()));
    }

    private static SellOut sellOut(Sku s, Assumption a) {
        if (s.stockQty() == null) return new SellOut(s.skuId(), null, null);
        long qty = Math.max(0, s.stockQty());
        return new SellOut(s.skuId(), qty, won(BigDecimal.valueOf(qty).multiply(price(s.salePrice(), a).add(BigDecimal.valueOf(s.extraPrice())))));
    }

    private static BigDecimal demand(long qty, Assumption a) { return part(BigDecimal.valueOf(qty), 100 + a.qtyChangeRt()); }

    private static BigDecimal part(BigDecimal v, int percent) { return v.multiply(BigDecimal.valueOf(percent)).divide(HUNDRED); }   // 100으로 나누면 늘 떨어진다

    private static BigDecimal percent(BigDecimal v, BigDecimal of) { return v.multiply(HUNDRED).divide(of, 1, RoundingMode.HALF_UP); }

    private static BigDecimal times(long a, long b) { return BigDecimal.valueOf(a).multiply(BigDecimal.valueOf(b)); }

    private static BigDecimal sum(List<BigDecimal> l) { return l.stream().filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add); }

    private static long won(BigDecimal v) { return v.setScale(0, RoundingMode.HALF_UP).longValueExact(); }
}
