package com.shop.settlement;

import com.shop.settlement.RevenueRows.Item;
import com.shop.settlement.RevenueRows.ReturnDetail;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

/**
 * STB-140 독립 판정 (11번). 기존 시험이 지나지 않은 "장부를 열기 전에 일부만 반품된 주문"만 본다. 기대값은 WC-461 A의 확정 문서에서 정했다.
 * 일부 반품은 주문 상품이 RETURNED가 되지 않아 상태 이력이 없고(lastReturnedAt = null) 끝난 클레임만 남는다.
 */
class RevenueJudgeTest {

    static final LocalDateTime OLD = LocalDateTime.of(2026, 12, 20, 9, 0), DAY = RevenueReturnsTest.DAY;

    final RevenueReturnsTest t = new RevenueReturnsTest();

    /** 10,000원 3개를 열기 전에 배송하고 1개를 상세 없이 반품 */
    Item partlyReturned() {
        Item i = t.item(8, 10000, 0, 0, 3);
        t.event("DELIVERED", 1, i, OLD);
        i.returnedQty = 1;
        set(i, "missingClaimAt", OLD.plusDays(3));
        return i;
    }

    /** 고치기 전 코드에는 missingClaimAt, lastReturnedAt 칸이 없다 */
    static void set(Item i, String field, LocalDateTime at) {
        try {
            Item.class.getField(field).set(i, at);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    ReturnDetail restReturned(Item i) {
        ReturnDetail d = t.back(i, 2, DAY);
        d.discountAmt = 0;   // 가짜 도구는 상세 없는 1개의 환불액을 모른다
        return d;
    }

    @Test
    @DisplayName("열기 전에 일부 반품된 상품이 있어도 같은 주문의 다른 상품이 배송 완료되면 5,000원 한 줄")
    void otherItemDelivered() {
        partlyReturned();
        Item j = t.item(9, 5000, 0, 0, 1);
        t.event("DELIVERED", 2, j, DAY);
        t.run();
        assertThat(t.rows(0)).containsExactly("RECOGNIZE:2 1 5000");
    }

    @Test
    @DisplayName("열기 전에 1개, 연 뒤에 나머지 2개를 반품하면 이행 조정 −2개 −20,000원 한 줄")
    void restReturnedAfterOpening() {
        Item i = partlyReturned();
        restReturned(i);
        set(i, "lastReturnedAt", DAY);   // 이제 전량이라 연 뒤의 이력이 생긴다
        t.run();
        assertThat(t.rows(0)).containsExactly("PRE_OPENING_RETURN:1 -2 -20000");
        assertThat(t.run()).isZero();
    }

    @Test
    @DisplayName("열기 전에 1개, 연 뒤에 1개를 반품하면(1개는 고객에게 남음) −1개 −10,000원 한 줄")
    void oneMoreReturned() {
        Item i = partlyReturned();
        t.back(i, 1, DAY).discountAmt = 0;
        t.run();
        assertThat(t.rows(0)).containsExactly("PRE_OPENING_RETURN:1 -1 -10000");
    }

    @Test
    @DisplayName("울타리: 연 뒤에 끝난 일부 반품에 상세가 없으면 넣지 않고 알림")
    void partialAfterOpening() {
        set(partlyReturned(), "missingClaimAt", DAY);
        assertThatThrownBy(t::run).hasMessageContaining("금액 상세가 없는 반품");
    }

    @Test
    @DisplayName("울타리: 끝난 때를 어디서도 알 수 없는 반품은 짐작하지 않고 알림")
    void unknownTime() {
        set(partlyReturned(), "missingClaimAt", null);
        assertThatThrownBy(t::run).hasMessageContaining("금액 상세가 없는 반품");
    }

    @Test
    @DisplayName("열기 전에 3개 배송, 1개 반품(상세 있음), 되돌림. 연 뒤 다시 배송 완료되면 고객이 가진 2개 20,000원이거나 알림. 3개는 안 됨")
    void redeliveredAfterPartialReturn() {
        Item i = t.item(8, 10000, 0, 0, 3);
        t.event("DELIVERED", 1, i, OLD);
        t.back(i, 1, OLD.plusDays(1));
        t.event("REVERTED", 2, i, OLD.plusDays(2));
        t.event("DELIVERED", 3, i, DAY);
        try {
            t.run();
        } catch (RuntimeException e) {
            if (e instanceof UnsupportedOperationException) throw e;
            return;   // 알리고 멈추는 것도 정책에 맞다
        }
        if (!t.rows(0).equals(java.util.List.of("RECOGNIZE:3 2 20000"))) fail("원장: " + t.rows(0));
    }
}
