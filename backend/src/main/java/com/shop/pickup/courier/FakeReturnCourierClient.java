package com.shop.pickup.courier;

import com.shop.delivery.carrier.CourierException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** 가짜 회수 택배사 (출고 가짜와 같은 설정). 번호는 68로 시작하고 실행마다 다르다. 시험은 다음 호출의 결과를 정할 수 있다 */
@Component
@ConditionalOnProperty(name = "shop.delivery.courier.client", havingValue = "fake")
public class FakeReturnCourierClient implements ReturnCourierClient {

    public enum Trouble { REJECT, LOST_REQUEST, LOST_RESPONSE }

    private final AtomicLong seq = new AtomicLong(680_000_000_000L + (System.currentTimeMillis() / 1000 % 1_000_000) * 1_000L);
    private final Map<String, Booked> booked = new ConcurrentHashMap<>();
    private final Map<String, Trouble> troubles = new ConcurrentHashMap<>();
    private final Map<String, List<Event>> events = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> calls = new ConcurrentHashMap<>();
    private final Set<String> canceled = ConcurrentHashMap.newKeySet();
    private final Clock clock;

    public FakeReturnCourierClient(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Booked book(Booking b) {
        count("BOOK:" + b.key());
        Trouble t = troubles.remove("BOOK:" + b.key());
        if (t == Trouble.REJECT) throw new CourierException("접수할 수 없습니다.");
        if (t == Trouble.LOST_REQUEST) throw new CourierUnknownException("응답이 없습니다.");
        Booked r = booked.computeIfAbsent(b.key(), k -> {
            List<BookedBox> boxes = new ArrayList<>();
            for (Box x : b.boxes()) boxes.add(new BookedBox(Long.toString(seq.incrementAndGet()), x.boxSizeCd(), x.ref()));
            LocalDate visit = LocalDate.now(clock).plusDays(1);
            return new Booked("B" + seq.incrementAndGet(), b.desiredDt() != null && b.desiredDt().isAfter(visit) ? b.desiredDt() : visit, List.copyOf(boxes));
        });
        if (t == Trouble.LOST_RESPONSE) throw new CourierUnknownException("응답이 없습니다.");
        return r;
    }

    @Override
    public Optional<Booked> findBooking(String key) {
        count("FIND:" + key);
        if (troubles.remove("FIND:" + key) != null) throw new CourierException("조회하지 못했습니다.");
        return Optional.ofNullable(booked.get(key));
    }

    @Override
    public void cancel(String trackingNo) {
        count("CANCEL:" + trackingNo);
        if (troubles.remove("CANCEL:" + trackingNo) != null) throw new CourierException("송장을 취소하지 못했습니다.");
        canceled.add(trackingNo);
    }

    @Override
    public List<Event> track(String trackingNo) {
        return List.copyOf(events.getOrDefault(trackingNo, List.of()));
    }

    /** key는 BOOK:{접수 키}, FIND:{접수 키}, CANCEL:{송장번호} */
    public void prepare(String key, Trouble t) {
        troubles.put(key, t);
    }

    public void addEvent(String trackingNo, Event e) {
        events.computeIfAbsent(trackingNo, k -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(e);
    }

    public int calls(String key) {
        AtomicInteger c = calls.get(key);
        return c == null ? 0 : c.get();
    }

    public boolean isCanceled(String trackingNo) {
        return canceled.contains(trackingNo);
    }

    /** 택배사에 실제로 만들어진 접수 수 (두 번 방문하지 않는지 시험) */
    public long bookings(String keyPrefix) {
        return booked.keySet().stream().filter(k -> k.startsWith(keyPrefix)).count();
    }

    private void count(String key) {
        calls.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
    }
}
