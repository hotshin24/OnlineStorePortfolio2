package com.shop.delivery.tracking;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 출고 추적 이벤트를 발생 순서로 다시 판정한다 (배송 DC-263 A, 확정설계_배송.md 24-11·26-3). DB를 모르는 계산만 있다.
 * 넣지 않을 것(부르는 쪽이 거름): 무효 처리된 이벤트, 대응 상태를 모르는 이벤트, 관리자 정정·시스템 행.
 */
public final class ShipmentReplay {

    /** @param sequenceNo 택배사 순번. 없으면 null */
    public record Event(String key, LocalDateTime occurredAt, Long sequenceNo, WaybillStep step) {}

    /**
     * @param step             이벤트만으로 정해지는 상태. 앞뒤가 맞지 않으면 끝나기 전 마지막 상태
     * @param basisKey         그 상태로 만든 이벤트. 송장 발번 그대로면 null
     * @param contradictory    끝난 결과가 서로 다르거나 갈 수 없는 끝 상태가 옴. 사람이 본다
     * @param pickedUpAt       첫 집화
     * @param outForDeliveryAt 마지막 배송 출발
     */
    public record Outcome(WaybillStep step, String basisKey, boolean contradictory, LocalDateTime pickedUpAt, LocalDateTime outForDeliveryAt) {}

    private static final Comparator<Event> BY_PROGRESS = Comparator.comparingInt((Event e) -> e.step().progress).thenComparing(Event::key);

    private ShipmentReplay() {}

    public static Outcome decide(Collection<Event> events) {
        Set<String> seen = new HashSet<>();
        List<Event> all = new ArrayList<>(events.stream().filter(e -> seen.add(e.key())).sorted(Comparator.comparing(Event::occurredAt)).toList());
        WaybillStep s = WaybillStep.WAYBILL_ISSUED, open = s;
        String basis = null, openBasis = null;
        LocalDateTime picked = null, out = null;
        boolean contradictory = false;
        for (int i = 0; i < all.size(); ) {
            int j = i;
            while (j < all.size() && all.get(j).occurredAt().equals(all.get(i).occurredAt())) j++;
            List<Event> same = new ArrayList<>(all.subList(i, j));
            i = j;
            boolean sequenced = same.stream().allMatch(e -> e.sequenceNo() != null);
            same.sort(sequenced ? Comparator.comparing(Event::sequenceNo).thenComparing(BY_PROGRESS) : BY_PROGRESS);
            for (Event e : same) {
                if (e.step() == WaybillStep.PICKED_UP && picked == null && !s.isFinal()) picked = e.occurredAt();
                if (s.next().contains(e.step())) {
                    s = e.step();
                    basis = e.key();
                    if (s == WaybillStep.OUT_FOR_DELIVERY) out = e.occurredAt();
                    if (!s.isFinal()) {
                        open = s;
                        openBasis = basis;
                    }
                } else if (e.step() != s && e.step().isFinal()) {
                    contradictory = true;   // 예: 배송 완료 뒤 분실, 반송 중에 배송 완료, 집화 없이 분실
                }
            }
        }
        return contradictory ? new Outcome(open, openBasis, true, picked, out) : new Outcome(s, basis, false, picked, out);
    }
}
