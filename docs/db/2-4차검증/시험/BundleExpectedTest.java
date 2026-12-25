package com.shop.order.discount;

import com.shop.promotion.rule.DiscountRules.Benefit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 23번의 기대값(도구/bundle_model.py가 글만 읽고 만든 4,000개)과 함께 구매의 마지막 금액을 견준다. DB 없음 */
class BundleExpectedTest {

    private static DiscountResolver.Policy rate(long id, int pct) {
        return new DiscountResolver.Policy(id, "PRM2612%04d".formatted(id), new Benefit.Rate(new BigDecimal(pct), null), 0, true, LocalDateTime.of(2027, 1, 1, 0, 0));
    }

    @Test
    @DisplayName("함께 구매: 고객이 낼 돈이 23번의 가장 적은 값과 같고, 상품마다 할인이 상품값을 넘지 않는다")
    void sameAsExpected() throws Exception {
        List<String> diff = new ArrayList<>();
        int n = 0, inexact = 0;
        for (String row : new String(getClass().getResourceAsStream("/bundle_expected.tsv").readAllBytes(), StandardCharsets.UTF_8).strip().split("\n")) {
            String[] c = row.split("\t");
            List<DiscountResolver.Line> lines = new ArrayList<>();
            Set<Integer> a = new HashSet<>(), b = new HashSet<>();
            long sale = 0;
            for (String x : c[0].split(";")) {
                String[] v = x.split(",");
                int at = lines.size(), qty = Integer.parseInt(v[2]), inst = Integer.parseInt(v[3]), coupon = Integer.parseInt(v[4]);
                (v[0].equals("A") ? a : b).add(at);
                long amt = Long.parseLong(v[1]) * qty;
                sale += amt;
                lines.add(new DiscountResolver.Line(amt, qty, Long.parseLong(v[5]), inst == 0 ? List.of() : List.of(rate(100 + at, inst)),
                        coupon == 0 ? null : new DiscountResolver.Coupon(at + 1, rate(200 + at, coupon)), true));
            }
            DiscountResolver.Resolved r = DiscountResolver.resolve(lines, null, List.of(new BundlePlanner.Bundle(rate(1, Integer.parseInt(c[3])),
                    Map.of(1, Integer.parseInt(c[1]), 2, Integer.parseInt(c[2])), Map.of(1, a, 2, b))));
            n++;
            if (!r.exact()) inexact++;
            long pay = sale - r.amounts().total(), want = Long.parseLong(c[4]);
            if (pay != want) diff.add(row + " -> " + pay);
            for (int i = 0; i < lines.size(); i++) assertThat(r.amounts().lines().get(i).total()).as(row).isBetween(0L, lines.get(i).saleAmt());
        }
        System.out.println("나온 결과 함께 구매 " + n + ", 다른 것 " + diff.size() + ", 두 가지만 견준 것 " + inexact);
        assertThat(diff.stream().limit(15).toList()).as("다른 것 " + diff.size()).isEmpty();
    }
}
