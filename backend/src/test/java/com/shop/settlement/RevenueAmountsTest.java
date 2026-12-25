package com.shop.settlement;

import com.shop.settlement.RevenueAmounts.Sold;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** 매출의 끝수. DB 없이 돈다 */
class RevenueAmountsTest {

    /** 지금 서버가 환불하는 금액: 회차마다 분담액 × 수량 ÷ 주문 수량(버림), 마지막 회차는 남은 금액. 앞의 취소 환불 하나도 같은 식 */
    static List<Long> refunds(long total, int orderQty, int canceled, List<Integer> qtys) {
        long left = total - total * canceled / orderQty;
        int held = orderQty - canceled;
        List<Long> out = new ArrayList<>();
        for (int q : qtys) {
            held -= q;
            long amt = held == 0 ? left : total * q / orderQty;
            left -= amt;
            out.add(amt);
        }
        return out;
    }

    @Test
    @DisplayName("100,000원 3장, 할인 10,000원을 한 장씩 세 번 반품: 줄마다 실제 환불 96,666, 96,666, 96,668원과 같음 (23번이 찾음)")
    void eachReturnEqualsRefund() {
        Sold s = new Sold(100000, 10000, 0, 3, RoundingMode.DOWN);
        RevenueAmounts left = RevenueAmounts.recognized(s, 3);
        assertThat(left).isEqualTo(new RevenueAmounts(300000, 10000, 0, 290000, 26363));
        List<Long> net = new ArrayList<>();
        for (int held = 3; held > 0; held--) {
            RevenueAmounts row = RevenueAmounts.taken(s, left, held, 1);
            net.add(-row.net());
            left = left.plus(row);
        }
        assertThat(net).containsExactly(96666L, 96666L, 96668L);
        assertThat(left).isEqualTo(RevenueAmounts.ZERO);
    }

    @Test
    @DisplayName("부가세의 끝수는 규칙 한 곳에서: 배송비 3,000원이면 버림 272원, 반올림 273원")
    void vatRule() {
        assertThat(List.of(SettlementRules.vat(3000, RoundingMode.DOWN), SettlementRules.vat(3000, RoundingMode.HALF_UP), SettlementRules.vat(110000, RoundingMode.HALF_UP))).containsExactly(272L, 273L, 10000L);
    }

    @Test
    @DisplayName("무작위: 다 반품하면 모든 칸의 합이 0, 줄의 부호와 셈이 원장의 규칙과 맞음, 할인이 수량에 견줘 작지 않으면 줄마다 실제 환불과 같음")
    void anySplit() {
        Random r = new Random(20261225);
        int same = 0;
        for (int n = 0; n < 50000; n++) {
            int qty = 1 + r.nextInt(9), canceled = r.nextInt(3) == 0 ? r.nextInt(qty) : 0;
            long unit = 100 + r.nextInt(500000), off = r.nextInt(4) == 0 ? 0 : (long) (r.nextDouble() * unit * qty * 0.6), point = r.nextInt(2) == 0 ? 0 : (long) (r.nextDouble() * unit * qty * 0.3);
            if (r.nextInt(10) == 0) off = r.nextInt(12);   // 아주 작은 할인
            Sold s = new Sold(unit, off, point, qty, n % 3 == 0 ? null : n % 3 == 1 ? RoundingMode.DOWN : RoundingMode.HALF_UP);
            List<Integer> parts = new ArrayList<>();
            for (int held = qty - canceled; held > 0; held -= parts.getLast()) parts.add(1 + r.nextInt(held));
            List<Long> paid = refunds(s.net(), qty, canceled, parts);
            RevenueAmounts left = RevenueAmounts.recognized(s, qty - canceled);
            boolean small = off > 0 && off < qty * qty || point > 0 && point < qty * qty;
            int held = qty - canceled;
            for (int i = 0; i < parts.size(); i++) {
                RevenueAmounts row = RevenueAmounts.taken(s, left, held, parts.get(i));
                assertThat(List.of(row.gross(), row.discount(), row.point(), row.net(), row.vat())).as("%s %s", s, parts).allMatch(v -> v <= 0);
                assertThat(row.net()).isEqualTo(row.gross() - row.discount() - row.point());
                if (!small) {
                    assertThat(-row.net()).as("%s 취소 %d %s", s, canceled, parts).isEqualTo(paid.get(i));
                    same++;
                }
                left = left.plus(row);
                held -= parts.get(i);
                assertThat(List.of(left.gross(), left.discount(), left.point(), left.net(), left.vat())).as("%s %s", s, parts).allMatch(v -> v >= 0);
                assertThat(left.vat()).isEqualTo(s.vat() == null ? 0 : SettlementRules.vat(left.net(), s.vat()));
            }
            assertThat(left).isEqualTo(RevenueAmounts.ZERO);
        }
        assertThat(same).isGreaterThan(50000);
    }
}
