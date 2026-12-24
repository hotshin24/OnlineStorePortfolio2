package com.shop.pickup.rule;

import com.shop.pickup.rule.PickupItemTally.Box;
import com.shop.pickup.rule.PickupItemTally.Result;
import com.shop.pickup.rule.PickupItemTally.State;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.shop.pickup.rule.PickupItemTally.tally;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PickupItemTallyTest {

    private static Box notCounted(int booked) {
        return new Box(true, booked, null, 0, 0, 0, 0, false);
    }

    private static Box counted(int booked, int counted, int lost, int notPacked, int otherBox) {
        return new Box(true, booked, counted, lost, notPacked, otherBox, 0, Math.max(0, booked - counted) == lost + notPacked + otherBox);
    }

    @Test
    @DisplayName("문서의 예: 3벌을 2 + 1로 접수했는데 4벌과 0벌이 나오면 도착 3, 초과 1, 미도착 0")
    void excessFillsShortage() {
        List<Box> boxes = List.of(counted(2, 4, 0, 0, 0), counted(1, 0, 0, 0, 1));
        Result waiting = tally(3, 0, true, false, boxes);
        assertThat(waiting.state()).isEqualTo(State.EXCEPTION);   // 초과 1벌을 어떻게 할지 정하기 전
        Result done = tally(3, 0, true, true, boxes);
        assertThat(done).isEqualTo(new Result(State.COMPLETED, 3, 3, 0, 1, 0, 0));
    }

    @Test
    @DisplayName("한 박스만 세었으면 회수 중, 부족 원인을 나누기 전이면 예외 확인 중, 나누면 완료")
    void shortage() {
        assertThat(tally(3, 0, true, false, List.of(counted(2, 2, 0, 0, 0), notCounted(1))).state()).isEqualTo(State.COLLECTING);
        assertThat(tally(3, 0, true, false, List.of(counted(2, 2, 0, 0, 0), counted(1, 0, 0, 0, 0))).state()).isEqualTo(State.EXCEPTION);
        Result r = tally(3, 0, true, false, List.of(counted(2, 1, 0, 1, 0), counted(1, 0, 1, 0, 0)));
        assertThat(r).isEqualTo(new Result(State.COMPLETED, 3, 1, 2, 0, 1, 0));
    }

    @Test
    @DisplayName("실패한 박스는 수량에서 빠지고, 남은 수량을 다시 접수할 때까지 완료되지 않는다")
    void failedBox() {
        Box failed = new Box(false, 1, null, 0, 0, 0, 0, false);
        Result r = tally(3, 0, true, false, List.of(counted(2, 2, 0, 0, 0), failed));
        assertThat(r.state()).isEqualTo(State.EXCEPTION);
        assertThat(r.bookableQty(3, 0)).isEqualTo(1);
        assertThat(tally(3, 0, true, false, List.of(failed)).state()).isEqualTo(State.COLLECTING);
        assertThat(tally(3, 1, true, false, List.of(counted(2, 2, 0, 0, 0), failed)).state()).isEqualTo(State.COMPLETED);   // 남은 1벌 취소
    }

    /** 확정 설계의 빈 곳 (23번 D23-1, 답 대기). 기대는 2벌 도착으로 완료지만 완료 조건이 "취소 + 접수 = 요청"(10-9)이라 끝낼 수 없다. 답이 오면 이 시험을 바꾼다 */
    @Test
    @DisplayName("[답 대기] 한 박스에 2벌이 다 들어 있고 다른 박스는 회수 실패: 지금 규칙으로는 예외 확인 중에 머문다")
    void allArrivedInOneBoxWhileOtherFailed() {
        List<Box> boxes = List.of(counted(1, 2, 0, 0, 0), new Box(false, 1, null, 0, 0, 0, 0, false));
        Result r = tally(2, 0, true, false, boxes);
        assertThat(r.arrivedQty()).isEqualTo(2);
        assertThat(r.excessQty()).isZero();
        assertThat(r.state()).isEqualTo(State.EXCEPTION);
        Result canceledOne = tally(2, 1, true, true, boxes);   // 1벌을 취소하면 끝나지만 1벌만 인정된다
        assertThat(canceledOne.state()).isEqualTo(State.COMPLETED);
        assertThat(canceledOne.arrivedQty()).isEqualTo(1);
    }

    @Test
    @DisplayName("접수 전은 접수 대기, 모두 취소하면 취소")
    void beforeBooking() {
        assertThat(tally(2, 0, false, false, List.of()).state()).isEqualTo(State.WAITING);
        assertThat(tally(2, 2, false, false, List.of()).state()).isEqualTo(State.CANCELED);
    }

    @Test
    @DisplayName("요청보다 많이 접수하거나, 부족보다 많은 원인을 적거나, 덜 나눈 채 확정하면 거절")
    void rejects() {
        assertThatThrownBy(() -> tally(3, 1, true, false, List.of(notCounted(3)))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Box(true, 2, 1, 1, 1, 0, 0, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Box(true, 2, 0, 1, 0, 0, 0, true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Box(true, 2, 1, 0, 0, 0, 2, false)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("작은 수의 모든 조합: 완료면 요청 = 취소 + 도착 + 미도착이고 센 수량 = 도착 + 초과")
    void invariants() {
        int completed = 0;
        for (int req = 1; req <= 4; req++) for (int cancel = 0; cancel <= req; cancel++)
            for (int b1 = 1; b1 <= 3; b1++) for (int b2 = 1; b2 <= 3; b2++) {
                if (cancel + b1 + b2 > req) continue;
                for (int c1 = 0; c1 <= 5; c1++) for (int c2 = 0; c2 <= 5; c2++)
                    for (int o1 = 0; o1 <= Math.max(0, b1 - c1); o1++) for (int o2 = 0; o2 <= Math.max(0, b2 - c2); o2++) {
                        Box x = counted(b1, c1, Math.max(0, b1 - c1) - o1, 0, o1), y = counted(b2, c2, 0, Math.max(0, b2 - c2) - o2, o2);
                        Result r = tally(req, cancel, true, true, List.of(x, y));
                        assertThat(r.arrivedQty() + r.excessQty()).isEqualTo(c1 + c2);
                        if (r.excessQty() > 0) assertThat(cancel + r.arrivedQty()).isEqualTo(req);
                        if (r.state() != State.COMPLETED) continue;
                        completed++;
                        assertThat(cancel + r.arrivedQty() + r.notArrivedQty()).isEqualTo(req);
                        assertThat(r.courierLostQty()).isLessThanOrEqualTo(r.notArrivedQty());
                    }
            }
        assertThat(completed).isPositive();
    }
}
