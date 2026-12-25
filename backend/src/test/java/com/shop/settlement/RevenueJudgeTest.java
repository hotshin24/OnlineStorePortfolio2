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

    // ---------------------------------------------------------------- 고침(c64e3604f)이 옆의 경우를 깨지 않았는지

    @Test
    @DisplayName("상세 없는 1개(열기 전), 상세 있는 1개(열기 전), 1개(연 뒤): 연 뒤의 1개만 −10,000원. 하나 더 오면 판 수량을 넘어 알림")
    void threeKinds() {
        Item i = partlyReturned();
        t.back(i, 1, OLD.plusDays(5)).discountAmt = 0;
        t.back(i, 1, DAY).discountAmt = 0;
        set(i, "lastReturnedAt", DAY);
        t.run();
        assertThat(t.rows(0)).containsExactly("PRE_OPENING_RETURN:2 -1 -10000");
        t.back(i, 1, DAY.plusDays(1)).discountAmt = 0;
        assertThatThrownBy(t::run).hasMessageContaining("보다 많은 반품");
    }

    @Test
    @DisplayName("열기 전 1개, 연 뒤 1개씩 두 번: 배치가 사이에 돌아도 한 번에 돌아도 −10,000원 두 줄")
    void oneByOne() {
        Item i = partlyReturned();
        t.back(i, 1, DAY).discountAmt = 0;
        t.run();
        t.back(i, 1, DAY.plusDays(1)).discountAmt = 0;
        set(i, "lastReturnedAt", DAY.plusDays(1));
        t.run();
        assertThat(t.rows(0)).containsExactly("PRE_OPENING_RETURN:1 -1 -10000", "PRE_OPENING_RETURN:2 -1 -10000");
        java.util.List<String> daily = t.rows(0);
        t.ledger.clear();
        t.run();
        assertThat(t.rows(0)).isEqualTo(daily);
    }

    @Test
    @DisplayName("연 뒤의 반품 둘 가운데 하나에만 상세가 있고 전량이 되면 열기 전 것으로 여기지 않고 알림")
    void oneDetailMissingAfterOpening() {
        Item i = partlyReturned();
        t.back(i, 1, DAY).discountAmt = 0;
        i.returnedQty++;   // 상세가 없는 연 뒤의 반품
        set(i, "missingClaimAt", DAY.plusDays(1));
        set(i, "lastReturnedAt", DAY.plusDays(1));
        assertThatThrownBy(t::run).hasMessageContaining("금액 상세가 없는 반품");
        assertThat(t.ledger).isEmpty();
    }

    @Test
    @DisplayName("열기 전 1개 반품(상세 없음)과 되돌림, 연 뒤 재배송 +2개 20,000원, 나머지 2개 반품 −20,000원이면 합 0원")
    void redeliveredThenAllReturned() {
        Item i = partlyReturned();
        t.event("REVERTED", 2, i, OLD.plusDays(5));
        t.event("DELIVERED", 3, i, DAY);
        t.run();
        assertThat(t.rows(0)).containsExactly("RECOGNIZE:3 2 20000");
        t.back(i, 2, DAY.plusDays(1)).discountAmt = 0;
        set(i, "lastReturnedAt", DAY.plusDays(1));
        t.run();
        assertThat(t.rows(1)).containsExactly("RETURN:1 -2 -20000");
        assertThat(t.net()).isZero();
        assertThat(t.run()).isZero();
    }

    @Test
    @DisplayName("환불한 날에 빼는 기준: 연 뒤 전량이 됐지만 환불 전이면 0줄이고 알리지 않음. 환불되면 −20,000원")
    void refundBasis() {
        Item i = partlyReturned();
        ReturnDetail d = restReturned(i);
        set(i, "lastReturnedAt", DAY);
        d.refundedAt = null;
        assertThat(t.run(true)).isZero();
        d.refundedAt = DAY.plusDays(2);
        t.run(true);
        assertThat(t.rows(0)).containsExactly("PRE_OPENING_RETURN:1 -2 -20000");
    }

    @Test
    @DisplayName("열기 전에 전량 반품된 상품(상세 없음)은 조용하고, 같은 주문의 다른 상품 매출은 들어감")
    void allReturnedBefore() {
        Item i = partlyReturned();
        i.returnedQty = 3;
        set(i, "lastReturnedAt", OLD.plusDays(3));
        t.event("DELIVERED", 2, t.item(9, 5000, 0, 0, 1), DAY);
        t.run();
        assertThat(t.rows(0)).containsExactly("RECOGNIZE:2 1 5000");
        assertThat(t.notices).isEmpty();
    }
}
