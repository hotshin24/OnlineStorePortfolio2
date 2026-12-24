package com.shop.pickup.rule;

import com.shop.pickup.rule.TrackingReplay.Event;
import com.shop.pickup.rule.TrackingReplay.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static com.shop.pickup.rule.PickupWaybillState.*;
import static org.assertj.core.api.Assertions.assertThat;

class TrackingReplayTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 25, 9, 0);

    private static Event ev(String key, int hour, Long seq, PickupWaybillState s) {
        return new Event(key, T0.plusHours(hour), seq, s);
    }

    private static final List<Event> NORMAL = List.of(ev("a", 1, null, PICKED_UP), ev("b", 3, null, IN_TRANSIT), ev("c", 5, null, ARRIVED));

    @Test
    @DisplayName("집화·이동·도착이 어떤 순서로 와도, 두 번 와도 도착이 된다")
    void anyOrder() {
        for (int[] p : new int[][]{{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}}) {
            PickupWaybillState s = ISSUED;
            List<Event> stored = new ArrayList<>();
            for (int i : p) {
                stored.add(NORMAL.get(i));
                stored.add(NORMAL.get(i));
                Outcome o = TrackingReplay.decide(s, stored);
                assertThat(o.needsManualCheck()).isFalse();
                s = o.state();
            }
            assertThat(s).isEqualTo(ARRIVED);
        }
    }

    @Test
    @DisplayName("도착한 뒤 더 이른 분실이 늦게 오면 상태를 두고 사람이 확인한다")
    void finalNotFlipped() {
        List<Event> es = new ArrayList<>(NORMAL);
        es.add(ev("d", 4, null, LOST));
        assertThat(TrackingReplay.decide(ARRIVED, es)).isEqualTo(new Outcome(ARRIVED, true));
    }

    @Test
    @DisplayName("같은 시각의 도착과 분실: 순번이 없으면 정하지 않고, 모두 있으면 순번대로")
    void sameTime() {
        assertThat(TrackingReplay.decide(IN_TRANSIT, List.of(ev("a", 5, null, ARRIVED), ev("b", 5, 2L, LOST)))).isEqualTo(new Outcome(IN_TRANSIT, true));
        assertThat(TrackingReplay.decide(IN_TRANSIT, List.of(ev("a", 5, 2L, ARRIVED), ev("b", 5, 1L, LOST)))).isEqualTo(new Outcome(LOST, false));
    }

    @Test
    @DisplayName("취소한 송장에 움직임이 오면 상태는 그대로, 사람이 확인")
    void canceledWaybill() {
        assertThat(TrackingReplay.decide(CANCELED, NORMAL)).isEqualTo(new Outcome(CANCELED, true));
        assertThat(TrackingReplay.decide(CANCELED, List.of())).isEqualTo(new Outcome(CANCELED, false));
    }

    @Test
    @DisplayName("섞어서 20,000번: 순서대로 받은 결과와 다르면 반드시 확인 표시가 있다")
    void neverSilentlyWrong() {
        Random r = new Random(16);
        PickupWaybillState[] kinds = {FAILED, PICKED_UP, IN_TRANSIT, ARRIVED, LOST};
        for (int n = 0; n < 20_000; n++) {
            List<Event> all = new ArrayList<>();
            for (int i = 0, m = 2 + r.nextInt(5); i < m; i++)
                all.add(ev("k" + i, r.nextInt(6), r.nextBoolean() ? null : (long) i, kinds[r.nextInt(kinds.length)]));
            Outcome want = TrackingReplay.decide(ISSUED, all);
            List<Event> arriving = new ArrayList<>(all);
            arriving.addAll(all.subList(0, 2));
            Collections.shuffle(arriving, r);
            PickupWaybillState s = ISSUED;
            boolean flagged = false;
            List<Event> stored = new ArrayList<>();
            for (Event e : arriving) {
                stored.add(e);
                Outcome o = TrackingReplay.decide(s, stored);
                s = o.state();
                flagged |= o.needsManualCheck();
            }
            if (want.needsManualCheck()) assertThat(flagged).isTrue();
            else if (!flagged) assertThat(s).isEqualTo(want.state());
        }
    }
}
