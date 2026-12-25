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

    private static final Event PICK = ev("p", 0, null, PICKED_UP);

    @Test
    @DisplayName("집화 이벤트가 빠져도 이동 중과 도착은 받고 집화 일시는 비워 둔다. 늦게 온 집화는 시각만 채운다. 분실만 왔으면 사람이 확인한다 (DC-269 A)")
    void missingPickup() {
        Event moving = ev("m", 3, null, IN_TRANSIT), arrived = ev("d", 5, null, ARRIVED);
        assertThat(TrackingReplay.decide(ISSUED, List.of(moving))).isEqualTo(new Outcome(IN_TRANSIT, false, null));
        assertThat(TrackingReplay.decide(ISSUED, List.of(moving, arrived))).isEqualTo(new Outcome(ARRIVED, false, null));
        assertThat(TrackingReplay.decide(ISSUED, List.of(moving, ev("l", 5, null, LOST)))).isEqualTo(new Outcome(LOST, false, null));
        assertThat(TrackingReplay.decide(ISSUED, List.of(ev("l", 5, null, LOST)))).isEqualTo(new Outcome(ISSUED, true, null));
        assertThat(TrackingReplay.decide(ISSUED, List.of(PICK, ev("l", 5, null, LOST)))).isEqualTo(new Outcome(LOST, false, T0));
        assertThat(TrackingReplay.decide(ISSUED, List.of(moving, arrived, PICK))).isEqualTo(new Outcome(ARRIVED, false, T0));
    }

    @Test
    @DisplayName("수기로 도착한 박스에 늦은 집화가 오면 집화 일시만 알려 준다. 도착보다 늦은 집화는 쓰지 않고 확인으로 올린다")
    void latePickup() {
        assertThat(TrackingReplay.decide(ARRIVED, List.of(PICK, ev("d", 5, null, ARRIVED)))).isEqualTo(new Outcome(ARRIVED, false, T0));
        assertThat(TrackingReplay.decide(ARRIVED, List.of(ev("d", 5, null, ARRIVED), ev("p", 6, null, PICKED_UP)))).isEqualTo(new Outcome(ARRIVED, true, null));
    }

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
                s = o.state();
                if (stored.size() == 6) assertThat(o.needsManualCheck()).isFalse();
            }
            assertThat(s).isEqualTo(ARRIVED);
        }
    }

    @Test
    @DisplayName("도착한 뒤 더 이른 분실이 늦게 오면 상태를 두고 사람이 확인한다")
    void finalNotFlipped() {
        List<Event> es = new ArrayList<>(NORMAL);
        es.add(ev("d", 4, null, LOST));
        assertThat(TrackingReplay.decide(ARRIVED, es)).isEqualTo(new Outcome(ARRIVED, true, T0.plusHours(1)));
    }

    @Test
    @DisplayName("같은 시각의 도착과 분실: 순번이 없으면 정하지 않고, 모두 있으면 순번대로")
    void sameTime() {
        assertThat(TrackingReplay.decide(IN_TRANSIT, List.of(PICK, ev("a", 5, null, ARRIVED), ev("b", 5, 2L, LOST)))).isEqualTo(new Outcome(IN_TRANSIT, true, T0));
        assertThat(TrackingReplay.decide(IN_TRANSIT, List.of(PICK, ev("a", 5, 2L, ARRIVED), ev("b", 5, 1L, LOST)))).isEqualTo(new Outcome(LOST, false, T0));
    }

    @Test
    @DisplayName("취소한 송장에 움직임이 오면 상태는 그대로, 사람이 확인")
    void canceledWaybill() {
        assertThat(TrackingReplay.decide(CANCELED, NORMAL)).isEqualTo(new Outcome(CANCELED, true, T0.plusHours(1)));
        assertThat(TrackingReplay.decide(CANCELED, List.of())).isEqualTo(new Outcome(CANCELED, false, null));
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
                if (o.state() != s && (o.state() == PICKED_UP || o.state() == IN_TRANSIT || o.state() == ARRIVED))
                    assertThat(o.pickedUpAt()).isNotNull();   // 이 상태로 바꾸는 UPDATE를 DB가 받는 조건
                s = o.state();
                flagged |= o.needsManualCheck();
            }
            if (want.needsManualCheck()) assertThat(flagged).isTrue();
            else if (!flagged) assertThat(s).isEqualTo(want.state());
        }
    }
}
