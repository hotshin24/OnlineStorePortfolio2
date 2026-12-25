package com.shop.promotion.rule;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 할인 정책 하나의 금액 계산과 고르기 (프로모션 PM-3 A·PM-4 A·PM-21 A·PM-22 A·PM-24 A, 주문 6-4 A·OC-98 A).
 * 여러 할인을 어떤 순서로 겹쳐 계산할지는 정해지지 않아(PM-192 답 대기) 여기에 없다. 부르는 쪽이 대상 금액을 준다.
 */
public final class DiscountRules {

    /** 혜택. 정액은 amt, 정률은 rate(퍼센트 숫자, 0.1~100, 소수 첫째 자리)와 선택 maxAmt */
    public sealed interface Benefit {
        record Fixed(long amt) implements Benefit {
            public Fixed {
                if (amt < 1) throw new IllegalArgumentException("할인 금액은 1원 이상이다");
            }
        }

        record Rate(BigDecimal rate, Long maxAmt) implements Benefit {
            public Rate {
                if (rate.compareTo(new BigDecimal("0.1")) < 0 || rate.compareTo(new BigDecimal(100)) > 0 || rate.stripTrailingZeros().scale() > 1)
                    throw new IllegalArgumentException("할인율은 0.1~100, 소수 첫째 자리까지다");
                if (maxAmt != null && maxAmt < 1) throw new IllegalArgumentException("최대 할인 금액은 1원 이상이다");
            }
        }
    }

    /** 고를 후보. 사은품이면 amt가 가액이다. endAt이 null이면 끝나는 날이 없어 가장 늦은 것으로 본다 */
    public record Candidate(String policyNo, long amt, LocalDateTime endAt) {}

    private DiscountRules() {}

    /** 원 미만은 버리고 대상 금액을 넘지 않는다 */
    public static long discount(Benefit benefit, long baseAmt) {
        if (baseAmt < 0) throw new IllegalArgumentException("대상 금액은 0 이상이다");
        return switch (benefit) {
            case Benefit.Fixed f -> Math.min(f.amt(), baseAmt);
            case Benefit.Rate r -> {
                long d = r.rate().multiply(BigDecimal.valueOf(baseAmt)).movePointLeft(2).setScale(0, RoundingMode.DOWN).longValueExact();
                yield r.maxAmt() == null ? d : Math.min(d, r.maxAmt());
            }
        };
    }

    /** 최소 구매 금액은 쿠폰과 프로모션을 빼기 전 대상 상품의 판매가 합계로 본다. 0이면 조건이 없다 */
    public static boolean meetsMinimum(long minPurchaseAmt, long targetSaleAmt) {
        return targetSaleAmt >= minPurchaseAmt;
    }

    /**
     * 할인을 상품 금액 비율로 나눈다. 원 미만은 버리고, 남는 원은 금액이 가장 큰 행(같으면 번호가 빠른 행)에 더한다.
     *
     * @param itemAmts 주문 상품 번호 순서의 대상 금액
     * @throws IllegalStateException 남는 원을 더하면 그 행의 할인이 상품 금액을 넘는다. 어느 행으로 넘길지 정해지지 않았다 (OC-391 답 대기)
     */
    public static List<Long> allocate(long discountAmt, List<Long> itemAmts) {
        long total = itemAmts.stream().mapToLong(Long::longValue).reduce(0, Math::addExact);
        if (itemAmts.stream().anyMatch(a -> a < 0) || discountAmt < 0 || discountAmt > total) throw new IllegalArgumentException("할인은 대상 금액 합계를 넘지 못한다");
        List<Long> out = new ArrayList<>();
        if (discountAmt == 0) {
            itemAmts.forEach(a -> out.add(0L));
            return out;
        }
        long given = 0;
        int largest = 0;
        for (int n = 0; n < itemAmts.size(); n++) {
            long share = BigDecimal.valueOf(discountAmt).multiply(BigDecimal.valueOf(itemAmts.get(n))).divideToIntegralValue(BigDecimal.valueOf(total)).longValueExact();
            out.add(share);
            given += share;
            if (itemAmts.get(n) > itemAmts.get(largest)) largest = n;
        }
        long last = out.get(largest) + discountAmt - given;
        if (last > itemAmts.get(largest)) throw new IllegalStateException("남는 원을 더하면 상품 금액을 넘는다");
        out.set(largest, last);
        return out;
    }

    /** 할인(사은품은 가액)이 큰 것, 같으면 종료가 이른 것, 그것도 같으면 정책 번호가 작은 것. 0원짜리는 고르지 않는다 */
    public static Optional<Candidate> best(Collection<Candidate> candidates) {
        return candidates.stream().filter(c -> c.amt() > 0).min(Comparator.comparingLong(Candidate::amt).reversed()
                .thenComparing(Candidate::endAt, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Candidate::policyNo));
    }

    /**
     * 함께 구매 할인을 몇 벌에 적용할지. 구성 그룹마다 최소 수량을 모두 채운 짝의 수다.
     *
     * @param minQtyByGroup    구성 그룹 번호 → 최소 수량
     * @param boughtQtyByGroup 구성 그룹 번호 → 담은 수량
     */
    public static int bundleCount(Map<Integer, Integer> minQtyByGroup, Map<Integer, Integer> boughtQtyByGroup) {
        if (minQtyByGroup.isEmpty() || minQtyByGroup.values().stream().anyMatch(q -> q < 1)) throw new IllegalArgumentException("구성 그룹마다 최소 수량이 1 이상이어야 한다");
        return minQtyByGroup.entrySet().stream().mapToInt(e -> boughtQtyByGroup.getOrDefault(e.getKey(), 0) / e.getValue()).min().orElseThrow();
    }
}
