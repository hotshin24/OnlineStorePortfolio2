package com.shop.stat.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 두 기간의 매출을 견주는 규칙과 계산 (켜기-매출 A: AI-207 비교 기간, AI-208 몫 나누기, AI-209 큰 변화 셋). 자료를 읽지 않는다.
 * 비교할 기간은 이번 기간만 보고 정해지므로 같은 기간을 물으면 늘 같은 비교가 된다.
 */
public final class SalesCompare {

    /** 이보다 적으면 비율이 크게 흔들린다 [제안] */
    public static final int FEW_ORDERS = 10;
    public static final int MOVERS = 3;

    private SalesCompare() {}

    public record Range(LocalDate from, LocalDate to) {
        public long days() { return ChronoUnit.DAYS.between(from, to) + 1; }
    }

    /**
     * 비교할 앞 기간.
     * 7일 이하면 7일 앞(같은 요일), 한 달의 1일부터 같은 달 안이면 지난달 같은 날짜, 그 밖에는 바로 앞 같은 길이.
     * 사용자가 달로 물었으면(month) 며칠이든 지난달 같은 날짜다. 달 전체면 지난달 전체이고, 지난달에 그 날짜가 없으면 지난달 말일까지라 날 수가 다를 수 있다.
     */
    public static Range before(Range now, boolean month) {
        if (now.days() <= 7 && !month) return new Range(now.from().minusDays(7), now.to().minusDays(7));
        YearMonth ym = YearMonth.from(now.from());
        if (now.from().getDayOfMonth() == 1 && ym.equals(YearMonth.from(now.to()))) {
            YearMonth last = ym.minusMonths(1);
            int day = now.to().equals(ym.atEndOfMonth()) ? last.lengthOfMonth() : Math.min(now.to().getDayOfMonth(), last.lengthOfMonth());
            return new Range(last.atDay(1), last.atDay(day));
        }
        return new Range(now.from().minusDays(now.days()), now.from().minusDays(1));
    }

    /** 주문 수, 결제 금액, 처리된 취소·환불 */
    public record Totals(long orderCnt, long paidAmt, long canceledAmt) {
        public long netSales() { return paidAmt - canceledAmt; }
    }

    /** 순매출 차이를 나눈 몫. 셋을 더하면 차이와 정확히 같다 */
    public record Parts(long order, long perOrder, long cancel) {}

    /**
     * 주문 몫 = 주문 수 차이 × 앞 기간의 주문당 결제 금액(1원 단위 반올림), 주문당 몫 = 결제 금액 차이의 나머지, 취소 몫 = 취소·환불이 준 만큼.
     * 앞 기간에 주문이 없으면 주문당 금액이 없어 나누지 못한다(null).
     */
    public static Parts parts(Totals before, Totals now) {
        if (before.orderCnt() == 0) return null;
        long order = BigDecimal.valueOf(now.orderCnt() - before.orderCnt()).multiply(BigDecimal.valueOf(before.paidAmt())).divide(BigDecimal.valueOf(before.orderCnt()), 0, RoundingMode.HALF_UP).longValue();
        return new Parts(order, now.paidAmt() - before.paidAmt() - order, before.canceledAmt() - now.canceledAmt());
    }

    public static boolean few(Totals before, Totals now) { return Math.min(before.orderCnt(), now.orderCnt()) < FEW_ORDERS; }

    /** 기간마다의 상품(또는 묶음) 하나 */
    public record Item(Object key, String code, String name, long amt) {}

    public record Mover(String code, String name, long before, long now) {
        public long diff() { return now - before; }
    }

    /**
     * 두 기간을 합쳐 금액 차이가 큰 순으로 셋. 앞 기간에만 팔린 것도 들어간다. 달라지지 않은 것은 뺀다.
     * @param whole 두 목록을 끝까지 읽었는지. 아니면 한쪽에만 있는 것은 0원인지 못 읽은 것인지 몰라 뺀다
     */
    public static List<Mover> movers(List<Item> before, List<Item> now, boolean whole) {
        Map<Object, Item> a = new LinkedHashMap<>(), b = new LinkedHashMap<>();
        before.forEach(i -> a.put(i.key(), i));
        now.forEach(i -> b.put(i.key(), i));
        return Stream.concat(b.keySet().stream(), a.keySet().stream()).distinct().filter(k -> whole || a.containsKey(k) && b.containsKey(k)).map(k -> {
            Item named = b.containsKey(k) ? b.get(k) : a.get(k);
            return new Mover(named.code(), named.name(), a.containsKey(k) ? a.get(k).amt() : 0, b.containsKey(k) ? b.get(k).amt() : 0);
        }).filter(m -> m.diff() != 0).sorted(Comparator.comparingLong((Mover m) -> Math.abs(m.diff())).reversed().thenComparing(Mover::name)).limit(MOVERS).toList();
    }
}
