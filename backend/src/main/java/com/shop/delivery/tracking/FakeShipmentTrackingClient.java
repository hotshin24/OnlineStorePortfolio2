package com.shop.delivery.tracking;

import com.shop.delivery.carrier.CourierException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** 가짜 출고 추적 (출고 가짜 택배사와 같은 설정). 스스로 기록을 만들지 않고, 시험과 데모가 넣은 것만 돌려준다 */
@Component
@ConditionalOnProperty(name = "shop.delivery.courier.client", havingValue = "fake")
public class FakeShipmentTrackingClient implements ShipmentTrackingClient {

    private final Map<String, List<Event>> events = new ConcurrentHashMap<>();
    private final Set<String> failing = ConcurrentHashMap.newKeySet();

    @Override
    public List<Event> track(String trackingNo) {
        if (failing.remove(trackingNo)) throw new CourierException("조회하지 못했습니다.");
        return List.copyOf(events.getOrDefault(trackingNo, List.of()));
    }

    public void addEvent(String trackingNo, Event e) {
        events.computeIfAbsent(trackingNo, k -> new CopyOnWriteArrayList<>()).add(e);
    }

    /** 다음 조회 한 번이 실패한다 */
    public void failNext(String trackingNo) {
        failing.add(trackingNo);
    }
}
