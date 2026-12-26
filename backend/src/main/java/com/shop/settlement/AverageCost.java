package com.shop.settlement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 품목 하나의 한 달 원가 계산. DB를 모른다 (WC-45 A, WC-46 A, WC-425 A, WC-443 A).
 * <ul>
 *   <li>평균 단가 = (월초 금액 + 입고 금액) ÷ (월초 수량 + 입고 수량), 소수 넷째 자리 반올림. 나눌 수량이 0 이하면 앞 달 단가.</li>
 *   <li>판 것은 이번 달 평균, 돌아온 것은 처음 인식한 단가로 센다. 월말은 이번 달 평균 × 월말 수량이다.</li>
 *   <li>그래서 생기는 끝전과 반품 단가 차이는 모두 "기타 순 출고 금액"으로 간다. 월초 + 입고 = 매출원가 + 기타 + 월말이 언제나 맞는다.</li>
 *   <li>모르는 원가가 하나라도 섞이면 금액을 모두 비운다. 0원으로 적지 않는다.</li>
 * </ul>
 */
public final class AverageCost {

    private AverageCost() {}

    public static final String CONFIRMED = "CONFIRMED", ESTIMATED = "ESTIMATED", UNKNOWN = "UNKNOWN";

    /** 월초. 앞 달 월말이나 승인한 처음 값. 수량이 0이면 금액도 0이고 상태는 보지 않는다 */
    public record Opening(int qty, Long amt, BigDecimal previousUnitCost, String statusCd) {}

    /** 입고 한 줄. unitCost가 null이면 아직 원가를 모른다. 정정이면 수량이 0보다 작다 */
    public record Inbound(int qty, BigDecimal unitCost) {}

    /** 매출 원장 한 줄. originalUnitCost는 되돌리는 줄(반품, 되돌림, 정정)만 있고, 처음 인식 줄의 단가다. 아직 모르면 null */
    public record Sale(long ledgerId, int qty, boolean reverses, BigDecimal originalUnitCost) {}

    /** 매출 원장 줄에 채울 원가 */
    public record SaleCost(long ledgerId, BigDecimal unitCost, Long costAmt) {}

    public record Result(String statusCd, BigDecimal unitCost, int inboundQty, long inboundAmt, int soldQty, Long costOfGoodsSoldAmt, int otherOutQty, Long otherOutAmt, int closingQty, Long closingAmt,
                         long openingQty, Long openingAmt, List<SaleCost> sales) {}

    public static Result calculate(Opening o, List<Inbound> inbound, List<Sale> sales, int otherOutQty) {
        int inQty = inbound.stream().mapToInt(Inbound::qty).sum(), sold = sales.stream().mapToInt(Sale::qty).sum();
        BigDecimal inSum = inbound.stream().filter(i -> i.unitCost != null).map(i -> i.unitCost.multiply(BigDecimal.valueOf(i.qty))).reduce(BigDecimal.ZERO, BigDecimal::add);
        long inAmt = won(inSum);   // 줄마다 반올림하고 끝전을 가장 큰 줄에 몰면 합은 한 번 반올림한 값과 같다
        int closingQty = Math.subtractExact(Math.subtractExact(Math.addExact(o.qty, inQty), sold), otherOutQty);
        if (closingQty < 0) throw new IllegalStateException("월말 수량이 0보다 작음: " + closingQty);

        boolean unknown = o.qty > 0 && (UNKNOWN.equals(o.statusCd) || o.amt == null) || inbound.stream().anyMatch(i -> i.unitCost == null);
        Long openAmt = o.qty == 0 ? Long.valueOf(0) : o.amt;
        BigDecimal unit = null;
        if (!unknown) {
            int q = o.qty + inQty;
            long a = openAmt + inAmt;
            unit = q > 0 && a >= 0 ? BigDecimal.valueOf(a).divide(BigDecimal.valueOf(q), 4, RoundingMode.HALF_UP) : o.previousUnitCost;
        }
        if (unit == null || sales.stream().anyMatch(s -> s.reverses && s.originalUnitCost == null))
            return new Result(UNKNOWN, null, inQty, inAmt, sold, null, otherOutQty, null, closingQty, null, o.qty, null,
                    sales.stream().map(s -> new SaleCost(s.ledgerId, null, null)).toList());

        BigDecimal u = unit;
        List<SaleCost> costs = sales.stream().map(s -> {
            BigDecimal c = s.reverses ? s.originalUnitCost : u;
            return new SaleCost(s.ledgerId, c, won(c.multiply(BigDecimal.valueOf(s.qty))));
        }).toList();
        long cogs = costs.stream().mapToLong(SaleCost::costAmt).sum(), closingAmt = closingQty == 0 ? 0 : won(unit.multiply(BigDecimal.valueOf(closingQty)));
        return new Result(o.qty > 0 && ESTIMATED.equals(o.statusCd) ? ESTIMATED : CONFIRMED, unit, inQty, inAmt, sold, cogs, otherOutQty, openAmt + inAmt - cogs - closingAmt, closingQty, closingAmt,
                o.qty, openAmt, costs);
    }

    /** 원 미만 반올림. 0보다 작은 금액도 크기로 반올림해 판 것과 되돌린 것이 같은 크기가 된다 */
    static long won(BigDecimal v) { return v.setScale(0, RoundingMode.HALF_UP).longValueExact(); }
}
