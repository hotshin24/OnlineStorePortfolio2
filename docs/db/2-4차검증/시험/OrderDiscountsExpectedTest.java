package com.shop.order.discount;

import com.shop.promotion.rule.DiscountRules.Benefit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** 23번의 독립 시험 (DB 없음): 서버의 할인 계산을 discount_calc.py가 글만 보고 셈한 답 6,000개와 견준다 */
class OrderDiscountsExpectedTest {

    @Test
    @DisplayName("겹친 할인의 금액이 23번의 기대값과 상품마다 같다")
    void same() throws Exception {
        List<String> bad = new ArrayList<>();
        int n = 0;
        for (String row : new String(getClass().getResourceAsStream("/discount_expected.tsv").readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
            String[] c = row.split("\t"), p = c[0].split(","), g = c[1].split(","), e = c[2].split(","), i = c[3].split(","), k = c[4].split(",");
            List<OrderDiscounts.Line> lines = new ArrayList<>();
            for (int x = 0; x < p.length; x++) lines.add(new OrderDiscounts.Line(Long.parseLong(p[x]), Long.parseLong(g[x]), Long.parseLong(e[x]), benefit(i[x]), benefit(k[x])));
            OrderDiscounts.Result r = OrderDiscounts.calculate(lines, shared(c[5], c[6]), shared(c[7], c[8]));
            String got = String.join("\t", all(r, OrderDiscounts.LineResult::promotionAmt), all(r, OrderDiscounts.LineResult::couponAmt), all(r, OrderDiscounts.LineResult::cartCouponAmt), all(r, OrderDiscounts.LineResult::paymentMethodAmt));
            String want = String.join("\t", c[9], c[10], c[11], c[12]);
            n++;
            if (!got.equals(want)) bad.add(row + " → 서버 " + got);
        }
        System.out.println("나온 결과 견준 주문 " + n + ", 다른 것 " + bad.size());
        assertThat(n).isEqualTo(6000);
        assertThat(bad).as(bad.size() + "개 다름. 앞의 몇 개:\n" + bad.stream().limit(5).collect(Collectors.joining("\n"))).isEmpty();
    }

    private static String all(OrderDiscounts.Result r, ToLongFunction<OrderDiscounts.LineResult> f) {
        return r.lines().stream().map(l -> Long.toString(f.applyAsLong(l))).collect(Collectors.joining(","));
    }

    private static OrderDiscounts.Shared shared(String b, String t) {
        return b.equals("-") ? null : new OrderDiscounts.Shared(benefit(b), Arrays.stream(t.split(",")).map(Integer::valueOf).collect(Collectors.toCollection(LinkedHashSet::new)));
    }

    private static Benefit benefit(String b) {
        if (b.equals("-")) return null;
        int q = b.indexOf('%');
        if (q < 0) return new Benefit.Fixed(Long.parseLong(b));
        return new Benefit.Rate(new BigDecimal(b.substring(0, q)), q == b.length() - 1 ? null : Long.valueOf(b.substring(q + 2)));
    }
}
