package com.shop.settlement;

import com.shop.settlement.TransitCount.BoxReturn;
import com.shop.settlement.TransitCount.Line;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 월말 배송 중 수량의 셈. DB를 쓰지 않는다 */
class TransitCountTest {

    final List<String> problems = new ArrayList<>();

    /** SKU는 1. 처음 떠난 수, 떠난 총수, 줄 벌, 매출, 반품, 분실 */
    static Line line(long order, int first, int sent, int owed, int sold, int returned, int lost) {
        Line l = new Line();
        l.orderId = order;
        l.skuId = 1;
        l.firstQty = first;
        l.sentQty = sent;
        l.owedQty = owed;
        l.soldQty = sold;
        l.returnedQty = returned;
        l.lostQty = lost;
        return l;
    }

    static BoxReturn back(long waybill, long order, int backQty, int boxQty) {
        BoxReturn r = new BoxReturn();
        r.waybillId = waybill;
        r.skuId = 1;
        r.orderId = order;
        r.backQty = backQty;
        r.boxQty = boxQty;
        return r;
    }

    int count(List<Line> lines, BoxReturn... returns) { return TransitCount.count(lines, List.of(returns), problems).getOrDefault(1L, 0); }

    @Test
    @DisplayName("분실, 재발송, 재발송 대신 환불(23번의 예들)")
    void lostAndRefunded() {
        assertThat(count(List.of(line(1, 2, 2, 2, 0, 0, 1)))).as("두 상자 중 하나를 잃음").isEqualTo(1);
        assertThat(count(List.of(line(1, 1, 2, 1, 0, 0, 1)))).as("잃고 다시 보냄").isEqualTo(1);
        assertThat(count(List.of(line(1, 1, 2, 1, 0, 0, 0)))).as("처음 상자와 다시 보낸 상자가 함께 나가 있어도 줄 것은 하나").isEqualTo(1);
        assertThat(count(List.of(line(1, 2, 2, 1, 0, 0, 1)))).as("2벌 중 1벌을 잃고 그 1벌만 환불, 나머지는 배송 중").isEqualTo(1);
        assertThat(count(List.of(line(1, 3, 4, 2, 2, 0, 2)))).as("3벌 중 2벌 분실, 1벌 재발송, 1벌 환불, 남은 2벌 배송 완료").isZero();
        assertThat(problems).isEmpty();
    }

    @Test
    @DisplayName("함께 포장한 상자의 일부만 돌아오면 한 번만 뺀다. 이미 배송 완료된 주문의 것은 빼지 않는다")
    void sharedBox() {
        assertThat(count(List.of(line(1, 1, 1, 1, 0, 0, 0), line(2, 1, 1, 1, 0, 0, 0)), back(9, 1, 1, 1), back(9, 2, 1, 1))).as("두 주문의 1벌씩 가운데 하나만 돌아옴").isEqualTo(1);
        assertThat(count(List.of(line(1, 1, 1, 1, 0, 0, 0), line(2, 1, 1, 1, 0, 0, 0)), back(9, 1, 2, 1), back(9, 2, 2, 1))).as("둘 다 돌아옴").isZero();
        assertThat(count(List.of(line(2, 1, 1, 1, 0, 0, 0)), back(9, 1, 1, 1), back(9, 2, 1, 1))).as("주문 1은 매출이 되어 줄에 없음").isZero();
        assertThat(count(List.of(line(1, 2, 2, 2, 0, 0, 0)), back(8, 1, 1, 1), back(9, 1, 1, 1))).as("상자 둘").isZero();
        assertThat(problems).isEmpty();
    }

    @Test
    @DisplayName("일부만 매출이고 추가로 보낸 상자까지 있으면 알린다")
    void unclear() {
        TransitCount.count(List.of(line(7, 2, 3, 2, 1, 0, 0)), List.of(), problems);
        assertThat(problems).singleElement().asString().contains("주문 7");
    }
}
