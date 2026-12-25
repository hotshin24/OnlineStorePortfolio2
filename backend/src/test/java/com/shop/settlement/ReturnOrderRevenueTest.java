package com.shop.settlement;

import com.shop.settlement.RevenueRows.Item;
import com.shop.settlement.RevenueRows.ReturnDetail;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** STB-155의 정산 쪽 (11번). 환불 재현에서 나온 뺀 배송비를 매출 인식에 넣어 줄을 찍는다. 임시 회계 기준이라 금액을 맞는 값으로 적지 않는다 */
class ReturnOrderRevenueTest {

    /** @param deducted 첫 반품에서 뺀 면제 배송비 */
    void show(String title, long first, long second, long deducted) {
        RevenueReturnsTest t = new RevenueReturnsTest();
        Item a = t.item(8, first, 0, 0, 1), b = t.item(9, second, 0, 0, 1);
        t.event("DELIVERED", 1, a, RevenueReturnsTest.DAY);
        t.event("DELIVERED", 2, b, RevenueReturnsTest.DAY);
        ReturnDetail d = t.back(a, 1, RevenueReturnsTest.DAY.plusDays(1));
        d.waivedDeliveryFeeAmt = deducted;
        t.back(b, 1, RevenueReturnsTest.DAY.plusDays(2));
        t.run();
        System.out.println("STB155|정산|" + title + "|" + t.ledger.stream().map(l -> l.ledgerKeyVal + " " + l.netRevenueAmt + "(부가세 " + l.vatAmt + ")").toList()
                + " 순매출 " + t.net() + " 부가세 " + t.ledger.stream().mapToLong(l -> l.vatAmt).sum());
    }

    @Test
    @DisplayName("양말 2,000 + 니트 49,000을 모두 반품: 차례에 따라 남는 배송비 매출")
    void bothOrders() {
        show("양말 먼저", 2000, 49000, 2000);
        show("니트 먼저", 49000, 2000, 3000);
    }
}
