package com.shop.member.employeelimit;

import com.shop.member.employeelimit.EmployeeLimit.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmployeeLimitTest {

    private static EmployeeLimit of(State s, long limit, long merged) {
        return new EmployeeLimit(s, limit, 0, 0, merged, 0);
    }

    @Test
    @DisplayName("한도는 1원 차이로 갈리고, 자격이 끝나거나 마감되면 새로 쓰지 못하지만 결제와 환불은 된다")
    void reserveAndState() {
        EmployeeLimit l = of(State.AVAILABLE, 1_000_000, 0).reserve(999_999);
        assertThat(l.canReserve(1)).isTrue();
        assertThat(l.canReserve(2)).isFalse();
        for (State s : List.of(State.ELIGIBILITY_ENDED, State.CLOSED)) {
            EmployeeLimit x = new EmployeeLimit(s, 1_000_000, 300_000, 0, 0, 0);
            assertThat(x.canReserve(1)).isFalse();
            assertThat(x.settle(300_000).restore(100_000)).isEqualTo(new EmployeeLimit(s, 1_000_000, 0, 200_000, 0, 100_000));
        }
        assertThatThrownBy(() -> l.settle(1_000_000)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("넘어온 금액이 한도를 넘어도 기록하고, 남은 한도는 0이다")
    void mergedOverLimit() {
        EmployeeLimit a = of(State.AVAILABLE, 1_000_000, 0).reserve(700_000).settle(700_000).reserve(100_000);
        EmployeeLimit b = of(State.AVAILABLE, 1_000_000, 0).reserve(600_000);
        Pair p = a.mergeInto(b);
        assertThat(p.survivor().mergedUsed()).isEqualTo(800_000);
        assertThat(p.survivor().remaining()).isZero();
        assertThat(p.old().canReserve(1)).isFalse();
        // 옛 주문 결제: 남는 행은 그대로. 환불: 두 행이 함께 준다
        EmployeeLimit old = p.old().settle(100_000);
        Pair refunded = old.restoreMerged(700_000, p.survivor());
        assertThat(refunded.old().used()).isEqualTo(100_000);
        assertThat(refunded.survivor().mergedUsed()).isEqualTo(100_000);
        assertThat(refunded.survivor().remaining()).isEqualTo(300_000);
        assertThatThrownBy(() -> b.restoreMerged(1, a)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> p.old().mergeInto(b)).isInstanceOf(IllegalStateException.class);
    }

    /** 세 계정이 차례로 합쳐지는 동안 주문·결제·만료·환불을 섞는다. 기대값은 주문 목록에서 따로 센다 */
    @Test
    @DisplayName("5,000번 섞기: 살아 있는 행이 센 금액의 합 = 끝나지 않은 주문 금액의 합")
    void randomEvents() {
        Random r = new Random(16);
        for (int n = 0; n < 5_000; n++) {
            EmployeeLimit[] row = {of(State.AVAILABLE, 100, 0), of(State.AVAILABLE, 100, 0), of(State.AVAILABLE, 100, 0)};
            int[] next = {-1, -1, -1};
            List<long[]> orders = new ArrayList<>();   // {행, 금액, 0 예약 / 1 결제}
            for (int step = 0; step < 30; step++) {
                int k = r.nextInt(3), end = k;
                switch (r.nextInt(4)) {
                    case 0 -> {
                        long amt = 1 + r.nextInt(40);
                        if (row[k].canReserve(amt)) {
                            row[k] = row[k].reserve(amt);
                            orders.add(new long[]{k, amt, 0});
                        }
                    }
                    case 1 -> {
                        int to = r.nextInt(3);
                        if (to != k && row[k].state() != State.MERGED && row[to].state() != State.MERGED && r.nextInt(5) == 0) {
                            Pair p = row[k].mergeInto(row[to]);
                            row[k] = p.old();
                            row[to] = p.survivor();
                            next[k] = to;
                        }
                    }
                    default -> {
                        if (orders.isEmpty()) continue;
                        int at = r.nextInt(orders.size());
                        long[] o = orders.get(at);
                        k = (int) o[0];
                        for (end = k; next[end] >= 0; ) end = next[end];
                        if (o[2] == 0 && r.nextBoolean()) {
                            row[k] = row[k].settle(o[1]);
                            o[2] = 1;
                            continue;
                        }
                        orders.remove(at);
                        if (end == k) row[k] = o[2] == 0 ? row[k].release(o[1]) : row[k].restore(o[1]);
                        else {
                            Pair p = o[2] == 0 ? row[k].releaseMerged(o[1], row[end]) : row[k].restoreMerged(o[1], row[end]);
                            row[k] = p.old();
                            row[end] = p.survivor();
                        }
                    }
                }
                long counted = 0, expected = orders.stream().mapToLong(o -> o[1]).sum();
                for (EmployeeLimit l : row) if (l.state() != State.MERGED) counted += l.reserved() + l.used() + l.mergedUsed();
                assertThat(counted).isEqualTo(expected);
            }
        }
    }

    @Test
    @DisplayName("한도 낮추기 (C-324 A): 쓴 30만 + 넘어온 50만 = 80만 원 아래로는 못 낮춘다. 결제 대기 금액도 센다")
    void lowerLimit() {
        EmployeeLimit e = new EmployeeLimit(EmployeeLimit.State.AVAILABLE, 1_000_000, 0, 300_000, 500_000, 0);
        assertThat(e.canChangeLimit(800_000)).isTrue();
        assertThat(e.canChangeLimit(799_999)).isFalse();
        assertThat(e.canChangeLimit(600_000)).isFalse();
        EmployeeLimit waiting = new EmployeeLimit(EmployeeLimit.State.AVAILABLE, 1_000_000, 100_000, 300_000, 500_000, 0);
        assertThat(waiting.canChangeLimit(899_999)).isFalse();
        assertThat(waiting.canChangeLimit(900_000)).isTrue();
        // 이미 한도를 넘은 회원: 올리기만
        EmployeeLimit over = new EmployeeLimit(EmployeeLimit.State.AVAILABLE, 1_000_000, 0, 300_000, 900_000, 0);
        assertThat(over.canChangeLimit(1_000_000)).isFalse();
        assertThat(over.canChangeLimit(1_100_000)).isTrue();
    }
}
