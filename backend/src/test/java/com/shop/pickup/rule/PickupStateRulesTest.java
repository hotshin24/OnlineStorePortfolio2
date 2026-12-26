package com.shop.pickup.rule;

import com.shop.pickup.rule.PickupStateRules.Booking;
import com.shop.pickup.rule.PickupStateRules.Request;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.shop.pickup.rule.PickupStateRules.booking;
import static com.shop.pickup.rule.PickupStateRules.request;
import static com.shop.pickup.rule.PickupWaybillState.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PickupStateRulesTest {

    @Test
    @DisplayName("박스 결과로 접수 상태를 정한다")
    void bookingState() {
        assertThat(booking(List.of(CANCELED, CANCELED))).isEqualTo(Booking.CANCELED);
        assertThat(booking(List.of(ISSUED, FAILED))).isEqualTo(Booking.REQUESTED);
        assertThat(booking(List.of(ISSUED, ARRIVED))).isEqualTo(Booking.IN_TRANSIT);
        assertThat(booking(List.of(ARRIVED, CANCELED))).isEqualTo(Booking.ARRIVED);   // 도착 1, 취소 1이면 도착
        assertThat(booking(List.of(LOST, LOST))).isEqualTo(Booking.LOST);
        assertThat(booking(List.of(FAILED))).isEqualTo(Booking.FAILED);
        assertThat(booking(List.of(ARRIVED, LOST))).isEqualTo(Booking.MIXED_CLOSED);
        assertThatThrownBy(() -> booking(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("박스 3개까지 모든 조합: 안 끝난 박스가 있으면 접수 완료, 도착이 있고 모두 끝났으면 수량 확인 중")
    void allCombinations() {
        for (PickupWaybillState a : values()) for (PickupWaybillState b : values()) for (PickupWaybillState c : values()) {
            List<PickupWaybillState> boxes = List.of(a, b, c);
            Request q = request(booking(boxes), false, false);
            boolean open = boxes.stream().anyMatch(PickupWaybillState::isOpen);
            assertThat(q == Request.BOOKED).as("%s", boxes).isEqualTo(open);
            boolean arrivedOrLost = boxes.contains(ARRIVED) || boxes.contains(LOST);
            assertThat(q == Request.ARRIVAL_CHECKING).as("%s", boxes).isEqualTo(!open && arrivedOrLost);
        }
    }

    @Test
    @DisplayName("요청 상태: 접수만 취소되면 접수 대기, 상품이 모두 취소면 취소, 상품이 모두 끝나면 완료")
    void requestState() {
        assertThat(request(Booking.CANCELED, false, false)).isEqualTo(Request.READY);
        assertThat(request(Booking.CANCELED, true, false)).isEqualTo(Request.CANCELED);
        assertThat(request(Booking.ARRIVED, false, true)).isEqualTo(Request.COMPLETED);
    }

    @Test
    @DisplayName("전이표에 없는 전이는 막는다")
    void transitions() {
        assertThat(Request.ARRIVAL_CHECKING.canMoveTo(Request.BOOKED)).isTrue();    // 실패한 박스 재접수
        assertThat(Request.ARRIVAL_CHECKING.canMoveTo(Request.CANCELED)).isFalse(); // 도착·분실 박스가 하나도 없으면 회수 실패를 거친다 (8번 확인)
        assertThat(Request.READY.canMoveTo(Request.COMPLETED)).isFalse();
        for (Request r : Request.values()) {
            assertThat(Request.COMPLETED.canMoveTo(r)).isFalse();
            assertThat(Request.CANCELED.canMoveTo(r)).isFalse();
        }
    }
}
