package com.shop.pickup.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.code.CodeCache;
import com.shop.common.time.BusinessCalendar;
import com.shop.pickup.courier.ReturnCourierClient;
import com.shop.pickup.domain.PickupRows.*;
import com.shop.pickup.mapper.PickupMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 23번의 독립 시험 (DB 없음): 회수가 끝까지 갈 수 있는지. 16번의 서비스와 규칙은 진짜이고 매퍼만 메모리 저장소다.
 * MySQL의 잠금, CHECK, FK, HTTP는 보지 않는다. 이 파일은 com.shop.pickup.service 패키지에 두고 돌린다.
 * 원본은 23번의 docs/db/2-4차검증/시험이고, "다시 접수한 뒤" 시험 두 개는 16번이 더했다.
 */
class PickupEndingsTest {

    static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 25, 9, 0);
    LocalDateTime at = T0;
    final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId z) { return this; }
        @Override public Instant instant() { return at.atZone(getZone()).toInstant(); }
    };
    final Map<Long, Request> requests = new TreeMap<>();
    final Map<Long, Item> items = new TreeMap<>();
    final Map<Long, Pickup> pickups = new TreeMap<>();
    final Map<Long, Waybill> waybills = new TreeMap<>();
    final Map<String, Line> lines = new TreeMap<>();
    final List<Event> events = new ArrayList<>();
    final Map<Long, List<Long>> linked = new TreeMap<>();
    PickupCountService counts;
    PickupTrackingService tracking;
    PickupRequestService requestService;

    @BeforeEach
    void wire() {
        PickupMapper m = (PickupMapper) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PickupMapper.class}, (p, method, a) -> switch (method.getName()) {
            case "findPickupIdOfWaybill" -> waybills.get((Long) a[0]).pickupId;
            case "findRequestIdOfItem" -> items.get((Long) a[0]).pickupRequestId;
            case "findCurrentPickupId" -> requests.get((Long) a[0]).currentPickupId;
            case "findRequestIdsOfPickup" -> linked.getOrDefault((Long) a[0], List.of());
            case "findOrderIds", "lockOrders" -> List.of(1L);
            case "findPickupIds" -> linked.entrySet().stream().filter(e -> !Collections.disjoint(e.getValue(), (Collection<?>) a[0])).map(Map.Entry::getKey).toList();
            case "lockRequests" -> pick(requests.values(), r -> ((Collection<?>) a[0]).contains(r.pickupRequestId));
            case "lockItems" -> pick(items.values(), i -> ((Collection<?>) a[0]).contains(i.pickupRequestId));
            case "lockPickups" -> pick(pickups.values(), x -> ((Collection<?>) a[0]).contains(x.pickupId));
            case "lockWaybills" -> pick(waybills.values(), w -> ((Collection<?>) a[0]).contains(w.pickupId));
            case "lockLines" -> pick(lines.values(), l -> ((Collection<?>) a[0]).contains(l.pickupWaybillId));
            case "findEvents" -> pick(events, e -> e.pickupWaybillId == (Long) a[0]);
            case "updateRequest" -> { Request r = copy((Request) a[0]); r.rowVer++; requests.put(r.pickupRequestId, r); yield 1; }
            case "updateItem" -> { Item r = copy((Item) a[0]); r.rowVer++; items.put(r.pickupRequestItemId, r); yield 1; }
            case "updatePickup" -> { Pickup r = copy((Pickup) a[0]); r.rowVer++; pickups.put(r.pickupId, r); yield 1; }
            case "updateWaybill" -> { Waybill r = copy((Waybill) a[0]); r.rowVer++; waybills.put(r.pickupWaybillId, r); yield 1; }
            case "updateLine" -> { Line r = copy((Line) a[0]); r.rowVer++; lines.put(key(r.pickupWaybillId, r.pickupRequestItemId), r); yield 1; }
            case "insertEvent" -> { Event e = (Event) a[0]; e.pickupTrackingEventId = events.size() + 1L; events.add(copy(e)); yield 1; }
            case "insertHist", "countDuplicateEvent" -> 1;
            default -> throw new IllegalStateException("쓰지 않을 줄 알았던 매퍼: " + method.getName());
        });
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        BusinessCalendar cal = mock(BusinessCalendar.class);
        when(cal.plus(any(), anyInt(), any())).thenAnswer(i -> ((LocalDate) i.getArgument(0)).plusDays(2));
        PickupLocks locks = new PickupLocks(m);
        PickupSync sync = new PickupSync(m);
        CourierLogs logs = mock(CourierLogs.class);
        counts = new PickupCountService(locks, sync, m, mock(PickupLossRefund.class), clock);
        tracking = new PickupTrackingService(m, locks, sync, logs, mock(ReturnCourierClient.class), cal, mock(com.shop.delivery.DeliveryPolicy.class), tm, clock);
        requestService = new PickupRequestService(m, locks, sync, logs, mock(ReturnCourierClient.class), mock(FieldCipher.class), mock(CodeCache.class), cal, tm, clock, mock(com.shop.common.code.PolicyValues.class), true);
    }

    // ------------------------------------------------------------------ 시험

    @Test
    @DisplayName("한 박스에 두 반품: 한쪽이 맞게 오고 다른 쪽이 모자라도, 모자란 쪽의 원인을 나눠 끝낼 수 있다")
    void mergedBoxShortage() {
        booked(Map.of(1L, 1, 2L, 2), List.of(Map.of(1L, 1, 2L, 2)));
        arrive(1);
        counts.count(1, "BARCODE_SCAN", List.of(new PickupCountService.CountLine(1, 1, 0), new PickupCountService.CountLine(2, 1, 0)), waybills.get(1L).rowVer, 7);
        System.out.println("세고 난 뒤: 반품1 " + status(1) + ", 반품2 " + status(2));
        counts.resolve(1, 2, 0, 1, 0, null, line(1, 2).rowVer, 7);
        assertThat(status(1)).isEqualTo("PICKUP_COMPLETED");
        assertThat(status(2)).isEqualTo("PICKUP_COMPLETED");
        assertThat(items.get(2L).notArrivedQty).isEqualTo(1);
    }

    @Test
    @DisplayName("한 박스에 두 반품: 한쪽이 끝난 뒤에도 다른 쪽의 잘못 센 수량을 정정할 수 있다")
    void mergedBoxCorrection() {
        booked(Map.of(1L, 1, 2L, 2), List.of(Map.of(1L, 1, 2L, 2)));
        arrive(1);
        counts.count(1, "BARCODE_SCAN", List.of(new PickupCountService.CountLine(1, 1, 0), new PickupCountService.CountLine(2, 1, 0)), waybills.get(1L).rowVer, 7);
        counts.correct(1, 2, 2, "한 벌을 빠뜨림", line(1, 2).rowVer, 7);
        assertThat(status(2)).isEqualTo("PICKUP_COMPLETED");
    }

    @Test
    @DisplayName("방문 실패 뒤 요청을 취소했는데 기사가 다시 와서 가져감: 기록이 저장되고 사람이 보게 된다 (오류로 멈추지 않는다)")
    void collectedAfterCancel() {
        booked(Map.of(1L, 2), List.of(Map.of(1L, 2)));
        event(1, "PICKUP_FAIL", at.plusHours(5), "CUSTOMER_ABSENT");
        System.out.println("방문 실패 뒤: " + status(1));
        requestService.cancel(1, "OTHER", "고객이 철회", requests.get(1L).rowVer);
        assertThat(status(1)).isEqualTo("CANCELED");
        int before = events.size();
        event(1, "PICKUP", at.plusDays(1), null);
        assertThat(events.size()).as("가져간 기록").isGreaterThan(before);
        Waybill w = waybills.get(1L);
        assertThat(w.pickupWaybillManualCheckReasonCd != null || requests.get(1L).pickupManualCheckReasonCd != null).as("예외 처리함에 올라감").isTrue();
        assertThat(items.get(1L).pickupRequestItemStatusCd).isEqualTo("CANCELED");
    }

    @Test
    @DisplayName("다 와서 끝난 회수에, 방문 실패였던 다른 박스가 늦게 옴: 끝난 상품이 다시 진행 중이 되지 않는다")
    void lateBoxAfterCompleted() {
        booked(Map.of(1L, 2), List.of(Map.of(1L, 1), Map.of(1L, 1)));
        event(2, "PICKUP_FAIL", at.plusHours(5), "CUSTOMER_ABSENT");
        arrive(1);
        counts.count(1, "BARCODE_SCAN", List.of(new PickupCountService.CountLine(1, 2, 0)), waybills.get(1L).rowVer, 7);
        assertThat(status(1)).isEqualTo("PICKUP_COMPLETED");
        event(2, "PICKUP", at.plusDays(1), null);
        assertThat(items.get(1L).pickupRequestItemStatusCd).isEqualTo("COMPLETED");
        assertThat(items.get(1L).arrivedQty).isEqualTo(2);
        assertThat(waybills.get(2L).pickupWaybillManualCheckReasonCd != null || requests.get(1L).pickupManualCheckReasonCd != null).as("예외 처리함에 올라감").isTrue();
    }

    @Test
    @DisplayName("방문 실패 뒤 다시 접수했는데 옛 박스를 가져감: 기록만 저장하고, 새 접수를 정리한 뒤 다시 읽으면 따라간다")
    void oldBoxAfterRebooking() {
        booked(Map.of(1L, 2), List.of(Map.of(1L, 2), Map.of(1L, 2)));
        waybills.get(2L).pickupWaybillStatusCd = "INVOICE_CANCELED";
        event(1, "PICKUP_FAIL", at.plusHours(5), "CUSTOMER_ABSENT");
        waybills.get(2L).pickupWaybillStatusCd = "INVOICE_ISSUED";   // 다시 접수한 새 박스 자리
        int before = events.size();
        event(1, "PICKUP", at.plusDays(1), null);
        assertThat(events.size()).isGreaterThan(before);
        assertThat(waybills.get(1L).pickupWaybillStatusCd).isEqualTo("PICKUP_FAILED");
        assertThat(waybills.get(1L).pickupWaybillManualCheckReasonCd).isEqualTo("OTHER");
        assertThatThrownBy(() -> counts.arrive(1, at, "창고에서 확인", waybills.get(1L).rowVer, 7)).hasMessageContaining("다시 접수");
        waybills.get(2L).pickupWaybillStatusCd = "INVOICE_CANCELED";
        event(1, "PICKUP", at.minusDays(1).plusDays(1), null);   // 새 기록이 없어도 다시 판단한다
        assertThat(waybills.get(1L).pickupWaybillStatusCd).isEqualTo("PICKED_UP");
    }

    @Test
    @DisplayName("한 박스에 두 반품, 한쪽이 먼저 끝남: 남은 쪽을 셀 수 있고 끝난 쪽의 수량은 그대로다")
    void countMergedBoxAfterOneClosed() {
        booked(Map.of(1L, 1, 2L, 2), List.of(Map.of(1L, 1, 2L, 2)));
        arrive(1);
        requests.get(1L).pickupRequestStatusCd = "PICKUP_COMPLETED";
        items.get(1L).pickupRequestItemStatusCd = "COMPLETED";
        items.get(1L).arrivedQty = 1;
        counts.count(1, "BARCODE_SCAN", List.of(new PickupCountService.CountLine(1, 0, 0), new PickupCountService.CountLine(2, 2, 0)), waybills.get(1L).rowVer, 7);
        assertThat(status(2)).isEqualTo("PICKUP_COMPLETED");
        assertThat(items.get(1L).arrivedQty).isEqualTo(1);
    }

    // ------------------------------------------------------------------ 준비

    /** 반품마다 상품 1줄(번호는 반품과 같음). 접수 1건에 모두 묶고 박스마다 {상품: 수량} */
    void booked(Map<Long, Integer> qty, List<Map<Long, Integer>> boxes) {
        Pickup p = new Pickup();
        p.pickupId = 1L; p.pickupStatusCd = "PICKUP_REQUESTED"; p.courierBookingNo = "B1"; p.pickupBookedAt = at; p.statusChangedAt = at; p.pickupBookingKeyVal = "PICKUP:1:1";
        pickups.put(1L, p);
        linked.put(1L, new ArrayList<>(new TreeSet<>(qty.keySet())));
        qty.forEach((id, n) -> {
            Request r = new Request();
            r.pickupRequestId = id; r.orderId = 1; r.pickupRequestStatusCd = "PICKUP_BOOKED"; r.currentPickupId = 1L; r.claimStatusCd = "APPROVED"; r.requestedAt = at;
            requests.put(id, r);
            Item i = new Item();
            i.pickupRequestItemId = id; i.pickupRequestId = id; i.requestQty = n; i.bookedQty = boxes.stream().mapToInt(b -> b.getOrDefault(id, 0)).sum(); i.pickupRequestItemStatusCd = "IN_PROGRESS";
            items.put(id, i);
        });
        long w = 0;
        for (Map<Long, Integer> b : boxes) {
            Waybill x = new Waybill();
            x.pickupWaybillId = ++w; x.pickupId = 1; x.trackingNo = "68" + w; x.pickupWaybillStatusCd = "INVOICE_ISSUED"; x.waybillIssuedAt = at;
            waybills.put(w, x);
            for (var e : b.entrySet()) {
                Line l = new Line();
                l.pickupWaybillId = w; l.pickupRequestItemId = e.getKey(); l.bookedQty = e.getValue();
                lines.put(key(w, e.getKey()), l);
            }
        }
    }

    void arrive(long waybillId) {
        at = at.plusDays(2);
        counts.arrive(waybillId, at, "창고에서 직접 받음", waybills.get(waybillId).rowVer, 7);
    }

    void event(long waybillId, String code, LocalDateTime when, String failure) {
        at = when;
        tracking.receive(waybillId, List.of(new ReturnCourierClient.Event(code, code, when, null, "E" + (events.size() + 1), null, failure, null)), "POLLING", new CourierLog());
    }

    String status(long requestId) { return requests.get(requestId).pickupRequestStatusCd; }
    Line line(long w, long i) { return lines.get(key(w, i)); }
    static String key(long w, long i) { return w + "-" + i; }

    static <T> List<T> pick(Collection<T> all, java.util.function.Predicate<T> p) { return new ArrayList<>(all.stream().filter(p).map(PickupEndingsTest::copy).toList()); }

    @SuppressWarnings("unchecked")
    static <T> T copy(T t) {
        try {
            T c = (T) t.getClass().getDeclaredConstructor().newInstance();
            for (Class<?> k = t.getClass(); k != Object.class; k = k.getSuperclass())
                for (Field f : k.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers())) { f.setAccessible(true); f.set(c, f.get(t)); }
            return c;
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }
}
