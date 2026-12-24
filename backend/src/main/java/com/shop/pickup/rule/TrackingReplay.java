package com.shop.pickup.rule;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 회수 추적 이벤트를 발생 순서로 다시 판정한다 (배송 DC-263 A, 확정설계_배송.md 24-11·26-3).
 * 택배사 이벤트는 순서가 바뀌거나 두 번 올 수 있어, 새 이벤트가 오면 그 운송장의 이벤트 전부로 상태를 다시 구한다.
 * <ul>
 *   <li>넣지 않을 것(부르는 쪽이 거름): 무효 처리된 이벤트, 대응 상태를 모르는 이벤트, 출처가 시스템인 재판정 행.</li>
 *   <li>관리자 정정은 여기서 다루지 않는다.</li>
 * </ul>
 */
public final class TrackingReplay {

    /** @param sequenceNo 택배사 순번. 없으면 null */
    public record Event(String dedupKey, LocalDateTime occurredAt, Long sequenceNo, PickupWaybillState state) {}

    /** @param needsManualCheck true면 상태를 자동으로 바꾸지 않고 예외 처리함에 올린다 */
    public record Outcome(PickupWaybillState state, boolean needsManualCheck) {}

    private TrackingReplay() {}

    /** @param current 운송장의 지금 상태. 운송장 행을 잠근 뒤 읽은 값이어야 한다 */
    public static Outcome decide(PickupWaybillState current, Collection<Event> events) {
        Map<String, Event> unique = new LinkedHashMap<>();
        for (Event e : events) unique.putIfAbsent(e.dedupKey(), e);
        TreeMap<LocalDateTime, List<Event>> byTime = new TreeMap<>();
        for (Event e : unique.values()) byTime.computeIfAbsent(e.occurredAt(), k -> new ArrayList<>()).add(e);

        PickupWaybillState s = PickupWaybillState.ISSUED;
        for (List<Event> same : byTime.values()) {
            boolean sequenced = same.stream().allMatch(e -> e.sequenceNo() != null);
            if (!sequenced && !s.isFinal() && has(same, PickupWaybillState.ARRIVED) && has(same, PickupWaybillState.LOST))
                return new Outcome(current, true);   // 같은 시각의 도착과 분실: 어느 쪽인지 정하지 않는다
            Comparator<Event> order = Comparator.comparingInt((Event e) -> e.state().progress).thenComparing(Event::dedupKey);
            if (sequenced) order = Comparator.comparing(Event::sequenceNo).thenComparing(order);
            same.sort(order);
            for (Event e : same) if (s.canMoveTo(e.state())) s = e.state();
        }
        if (current.isFinal()) {
            // 끝난 결과는 자동으로 뒤집지 않는다. 취소한 송장은 도착 같은 움직임이 오면 사람이 본다
            boolean differs = current == PickupWaybillState.CANCELED ? s != PickupWaybillState.ISSUED : s != current;
            return new Outcome(current, differs);
        }
        return new Outcome(s, false);
    }

    private static boolean has(List<Event> events, PickupWaybillState state) {
        return events.stream().anyMatch(e -> e.state() == state);
    }
}
