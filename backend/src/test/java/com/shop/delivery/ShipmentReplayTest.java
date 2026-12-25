package com.shop.delivery;

import com.shop.delivery.tracking.ShipmentReplay;
import com.shop.delivery.tracking.ShipmentReplay.Event;
import com.shop.delivery.tracking.ShipmentReplay.Outcome;
import com.shop.delivery.tracking.WaybillStep;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static com.shop.delivery.tracking.WaybillStep.*;
import static org.assertj.core.api.Assertions.assertThat;

/** 출고 추적 재판정 계산 (DB 없음) */
class ShipmentReplayTest {

    static final LocalDateTime T = LocalDateTime.of(2026, 12, 6, 0, 0);

    static Event e(WaybillStep s, int hour) {
        return new Event(s + "@" + hour, T.plusHours(hour), null, s);
    }

    @Test
    @DisplayName("정한 전이만 지난다: 부재 뒤 다시 배송, 반송 중 → 반송 완료, 반송 중의 배송 완료·집화 없는 분실·완료 뒤 분실은 모순")
    void transitions() {
        assertThat(ShipmentReplay.decide(List.of()).step()).isEqualTo(WAYBILL_ISSUED);
        assertThat(ShipmentReplay.decide(List.of(e(OUT_FOR_DELIVERY, 1), e(DELIVERY_FAILED, 2), e(OUT_FOR_DELIVERY, 25), e(DELIVERED, 26))).step()).isEqualTo(DELIVERED);
        assertThat(ShipmentReplay.decide(List.of(e(PICKED_UP, 1), e(COURIER_RETURNING, 2), e(COURIER_RETURNED, 3))).step()).isEqualTo(COURIER_RETURNED);
        for (List<Event> bad : List.of(List.of(e(PICKED_UP, 1), e(COURIER_RETURNING, 2), e(DELIVERED, 3)), List.of(e(LOST, 1)), List.of(e(PICKED_UP, 1), e(DELIVERED, 2), e(LOST, 3)),
                List.of(e(PICKED_UP, 1), e(COURIER_RETURNED, 2)))) {
            Outcome o = ShipmentReplay.decide(bad);
            assertThat(o.contradictory()).as(bad.toString()).isTrue();
            assertThat(o.step().isFinal()).as(bad.toString()).isFalse();
        }
        assertThat(ShipmentReplay.decide(List.of(e(PICKED_UP, 1), e(DELIVERED, 2), e(LOST, 2))).contradictory()).isTrue();   // 같은 시각
    }

    @Test
    @DisplayName("같은 기록을 어떤 순서로, 몇 번 받아도 결과가 같다 (5,000번 섞음)")
    void orderDoesNotMatter() {
        Random r = new Random(19);
        WaybillStep[] steps = {PICKED_UP, IN_TRANSIT, OUT_FOR_DELIVERY, DELIVERY_FAILED, DELIVERED, COURIER_RETURNING, COURIER_RETURNED, LOST};
        for (int n = 0; n < 5_000; n++) {
            List<Event> events = new ArrayList<>();
            for (int i = 0, m = 1 + r.nextInt(7); i < m; i++) events.add(e(steps[r.nextInt(steps.length)], r.nextInt(5)));
            Outcome o = ShipmentReplay.decide(events);
            events.addAll(events.subList(0, 1));
            Collections.shuffle(events, r);
            assertThat(ShipmentReplay.decide(events)).isEqualTo(o);
        }
    }
}
