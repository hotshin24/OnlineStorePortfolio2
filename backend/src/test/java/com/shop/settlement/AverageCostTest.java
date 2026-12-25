package com.shop.settlement;

import com.shop.settlement.AverageCost.Inbound;
import com.shop.settlement.AverageCost.Opening;
import com.shop.settlement.AverageCost.Result;
import com.shop.settlement.AverageCost.Sale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 기대값은 S-9 문서(시험_한달정산_S-9.md 3장)의 숫자다. 서버가 낸 값으로 고치지 않는다 */
class AverageCostTest {

    static BigDecimal d(String v) { return new BigDecimal(v); }

    @Test
    @DisplayName("S-9 니트 1월과 2월: 평균 22,250 → 22,995.1923, 월말 2,091,500 → 2,391,500, 반품 단가 차이 −745")
    void knit() {
        Result jan = AverageCost.calculate(new Opening(10, 200_000L, null, "CONFIRMED"), List.of(new Inbound(90, d("22500"))),
                List.of(new Sale(1, 3, false, null), new Sale(3, 2, false, null), new Sale(4, -1, true, d("22250")), new Sale(6, 1, false, null)), 1);
        assertThat(jan.unitCost()).isEqualByComparingTo("22250");
        assertThat(List.of(jan.costOfGoodsSoldAmt(), jan.otherOutAmt(), jan.closingAmt())).containsExactly(111_250L, 22_250L, 2_091_500L);
        assertThat(jan.closingQty()).isEqualTo(94);
        Result feb = AverageCost.calculate(new Opening(jan.closingQty(), jan.closingAmt(), jan.unitCost(), jan.statusCd()), List.of(new Inbound(10, d("30000"))),
                List.of(new Sale(7, 1, false, null), new Sale(8, -1, true, d("22250"))), 0);
        assertThat(feb.unitCost()).isEqualByComparingTo("22995.1923");
        assertThat(feb.sales().getFirst().costAmt()).isEqualTo(22_995L);
        assertThat(List.of(feb.costOfGoodsSoldAmt(), feb.otherOutAmt(), feb.closingAmt())).containsExactly(745L, -745L, 2_391_500L);
        assertThat(feb.closingQty()).isEqualTo(104);
    }

    @Test
    @DisplayName("S-9 양말: 20켤레 가운데 2켤레 팔고 1켤레 돌아와 월말 19켤레 209,000")
    void socks() {
        Result r = AverageCost.calculate(new Opening(20, 220_000L, null, "CONFIRMED"), List.of(), List.of(new Sale(1, 1, false, null), new Sale(2, 1, false, null), new Sale(3, -1, true, d("11000"))), 0);
        assertThat(List.of(r.costOfGoodsSoldAmt(), r.otherOutAmt(), r.closingAmt())).containsExactly(11_000L, 0L, 209_000L);
    }

    @Test
    @DisplayName("분실 환불(WC-464): 순 판매 −1, 기타 출고 +1이면 월말 수량은 그대로이고 매출원가가 기타로 옮겨 감")
    void lost() {
        Result r = AverageCost.calculate(new Opening(10, 222_500L, null, "CONFIRMED"), List.of(), List.of(new Sale(1, 1, false, null), new Sale(2, -1, true, d("22250"))), 1);
        assertThat(List.of(r.costOfGoodsSoldAmt(), r.otherOutAmt(), r.closingAmt())).containsExactly(0L, 22_250L, 200_250L);
        assertThat(r.closingQty()).isEqualTo(9);
    }

    @Test
    @DisplayName("모르는 원가가 섞이면 금액을 모두 비우고 수량은 셈. 월초 수량이 0이면 앞 달이 미확인이어도 다시 시작. 추정은 재고가 남은 동안 따라감")
    void unknown() {
        for (Result r : List.of(AverageCost.calculate(new Opening(5, null, null, "UNKNOWN"), List.of(new Inbound(1, d("10"))), List.of(new Sale(1, 1, false, null)), 0),
                AverageCost.calculate(new Opening(5, 50L, null, "CONFIRMED"), List.of(new Inbound(1, null)), List.of(new Sale(1, 1, false, null)), 0),
                AverageCost.calculate(new Opening(5, 50L, null, "CONFIRMED"), List.of(), List.of(new Sale(1, -1, true, null)), 0))) {
            assertThat(r.statusCd()).isEqualTo("UNKNOWN");
            assertThat(java.util.Arrays.asList(r.unitCost(), r.openingAmt(), r.costOfGoodsSoldAmt(), r.otherOutAmt(), r.closingAmt())).containsOnlyNulls();
            assertThat(r.sales().getFirst().costAmt()).isNull();
        }
        assertThat(AverageCost.calculate(new Opening(0, null, null, "UNKNOWN"), List.of(new Inbound(2, d("100"))), List.of(), 0).statusCd()).isEqualTo("CONFIRMED");
        assertThat(AverageCost.calculate(new Opening(1, 100L, null, "ESTIMATED"), List.of(), List.of(), 0).statusCd()).isEqualTo("ESTIMATED");
        assertThatThrownBy(() -> AverageCost.calculate(new Opening(1, 100L, null, "CONFIRMED"), List.of(), List.of(new Sale(1, 2, false, null)), 0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("입고 정정으로 나눌 수량이 0이면 앞 달 단가를 씀")
    void previousUnit() {
        Result r = AverageCost.calculate(new Opening(2, 200L, d("100"), "CONFIRMED"), List.of(new Inbound(-2, d("100"))), List.of(), 0);
        assertThat(r.unitCost()).isEqualByComparingTo("100");
        assertThat(List.of(r.closingAmt(), r.otherOutAmt())).containsExactly(0L, 0L);
    }

    @Test
    @DisplayName("아무 숫자 20만 벌: 월초 + 입고 = 매출원가 + 기타 + 월말, 줄 원가의 합 = 매출원가, 판 것과 되돌린 것의 크기가 같음")
    void identity() {
        Random rnd = new Random(20);
        for (int i = 0; i < 200_000; i++) {
            int oq = rnd.nextInt(50);
            List<Inbound> in = new ArrayList<>();
            for (int k = rnd.nextInt(3); k > 0; k--) in.add(new Inbound(1 + rnd.nextInt(40), BigDecimal.valueOf(rnd.nextInt(900_000_000), 4)));
            int left = oq + in.stream().mapToInt(Inbound::qty).sum();
            List<Sale> sales = new ArrayList<>();
            for (int k = rnd.nextInt(4); k > 0 && left > 0; k--) {
                int q = 1 + rnd.nextInt(left);
                left -= q;
                sales.add(new Sale(k, q, false, null));
            }
            if (rnd.nextBoolean()) sales.add(new Sale(9, -1 - rnd.nextInt(3), true, BigDecimal.valueOf(rnd.nextInt(900_000_000), 4)));
            int other = left > 0 ? rnd.nextInt(left + 1) : 0;
            Result r = AverageCost.calculate(new Opening(oq, oq == 0 ? 0L : (long) rnd.nextInt(5_000_000), d("1"), "CONFIRMED"), in, sales, other);
            assertThat(r.openingAmt() + r.inboundAmt()).isEqualTo(r.costOfGoodsSoldAmt() + r.otherOutAmt() + r.closingAmt());
            assertThat(r.sales().stream().mapToLong(AverageCost.SaleCost::costAmt).sum()).isEqualTo(r.costOfGoodsSoldAmt());
            assertThat(r.closingAmt() == 0 || r.closingQty() > 0).isTrue();
        }
        assertThat(AverageCost.won(d("-2.5"))).isEqualTo(-AverageCost.won(d("2.5")));
    }
}
