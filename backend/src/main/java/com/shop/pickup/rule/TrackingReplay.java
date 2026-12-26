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
 *   <li>집화 이벤트 없이 분실이 오면 택배사가 박스를 받았는지부터 알 수 없어 확인으로 올린다.</li>
 *   <li>집화 이벤트 없이 이동 중이나 도착이 오면 상태만 바꾸고 집화 일시는 비워 둔다. 시각을 지어내지 않는다. 집화 이벤트가 늦게 오면 그때 채운다 (DC-269 A).</li>
 * </ul>
 */
public final class TrackingReplay {

    /** @param sequenceNo 택배사 순번. 없으면 null */
    public record Event(String dedupKey, LocalDateTime occurredAt, Long sequenceNo, PickupWaybillState state) {}

    /**
     * @param needsManualCheck true면 상태를 자동으로 바꾸지 않고 예외 처리함에 올린다
     * @param pickedUpAt       첫 집화 이벤트의 발생 일시. 없으면 null. 상태가 그대로여도 운송장의 빈 집화 일시는 이 값으로 채운다 (20-4).
     *                         null이어도 이미 저장된 집화 일시를 지우지 않는다
     */
    public record Outcome(PickupWaybillState state, boolean needsManualCheck, LocalDateTime pickedUpAt) {}

    private TrackingReplay() {}

    /** @param current 운송장의 지금 상태. 운송장 행을 잠근 뒤 읽은 값이어야 한다 */
    public static Outcome decide(PickupWaybillState current, Collection<Event> events) {
        Map<String, Event> unique = new LinkedHashMap<>();
        for (Event e : events) unique.putIfAbsent(e.dedupKey(), e);
        TreeMap<LocalDateTime, List<Event>> byTime = new TreeMap<>();
        for (Event e : unique.values()) byTime.computeIfAbsent(e.occurredAt(), k -> new ArrayList<>()).add(e);

        PickupWaybillState s = PickupWaybillState.ISSUED;
        LocalDateTime pickedUpAt = null;
        boolean taken = false;
        for (List<Event> same : byTime.values()) {
            boolean sequenced = same.stream().allMatch(e -> e.sequenceNo() != null);
            if (!sequenced && !s.isFinal() && has(same, PickupWaybillState.ARRIVED) && has(same, PickupWaybillState.LOST))
                return new Outcome(current, true, pickedUpAt);   // 같은 시각의 도착과 분실: 어느 쪽인지 정하지 않는다
            Comparator<Event> order = Comparator.comparingInt((Event e) -> e.state().progress).thenComparing(Event::dedupKey);
            if (sequenced) order = Comparator.comparing(Event::sequenceNo).thenComparing(order);
            same.sort(order);
            for (Event e : same) {
                // 도착보다 늦은 집화는 넣지 않는다 (도착 일시 ≥ 집화 일시)
                if (e.state() == PickupWaybillState.PICKED_UP && pickedUpAt == null && !s.isFinal()) pickedUpAt = e.occurredAt();
                if (s.canMoveTo(e.state())) s = e.state();
                taken |= s == PickupWaybillState.PICKED_UP || s == PickupWaybillState.IN_TRANSIT;
            }
        }
        if (current.isFinal()) {
            // 끝난 결과는 자동으로 뒤집지 않는다. 취소한 송장은 도착 같은 움직임이 오면 사람이 본다
            // 창고가 도착을 직접 넣은 박스는 택배사의 집화·이동 기록이 뒤늦게 온다. 끝난 결과끼리 다를 때만 모순이다
            boolean differs = current == PickupWaybillState.CANCELED ? s != PickupWaybillState.ISSUED : s.isFinal() && s != current;
            // 상태는 같아도 도착이나 분실이 집화보다 이르다고 나오면 시각이 모순이다
            boolean pickupAfterEnd = s.isFinal() && pickedUpAt == null && has(unique.values(), PickupWaybillState.PICKED_UP);
            // 가져갔다는 소식보다 이른 분실이 뒤늦게 왔다
            boolean lostBeforeTaken = s == PickupWaybillState.LOST && !taken;
            return new Outcome(current, differs || pickupAfterEnd || lostBeforeTaken, pickedUpAt);
        }
        // 분실보다 앞서 가져갔거나 옮기고 있다는 소식이 없다: 택배사가 박스를 받았는지부터 확인한다
        if (s == PickupWaybillState.LOST && !taken) return new Outcome(current, true, null);
        return new Outcome(s, false, pickedUpAt);
    }

    private static boolean has(Collection<Event> events, PickupWaybillState state) {
        return events.stream().anyMatch(e -> e.state() == state);
    }
}
