package com.shop.pickup.service;

import com.shop.common.code.CodeCache;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.carrier.CourierException;
import com.shop.pickup.courier.ReturnCourierClient;
import com.shop.pickup.domain.PickupRows.CourierLog;
import com.shop.pickup.domain.PickupRows.Event;
import com.shop.pickup.domain.PickupRows.Request;
import com.shop.pickup.domain.PickupRows.Waybill;
import com.shop.pickup.mapper.PickupMapper;
import com.shop.pickup.rule.PickupWaybillState;
import com.shop.pickup.rule.TrackingReplay;
import com.shop.pickup.service.PickupLocks.Locked;
import com.shop.pickup.service.PickupSync.Cause;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 회수 추적 (배송 DC-263 A, 26-3). 택배사 이벤트는 그대로 저장하고, 그 박스의 이벤트 전부로 상태를 다시 정한다.
 * 주문·클레임·재고는 건드리지 않는다. 도착이나 분실로 끝난 결과는 택배사 이벤트로 뒤집지 않고 사람이 본다.
 */
@Service
public class PickupTrackingService {

    /** 가짜 택배사의 코드 → 우리 상태. 실제 택배사 코드표는 계약 뒤에 넣는다 [확인 필요: 택배사 계약] */
    static final Map<String, PickupWaybillState> CODES = Map.of("PICKUP_FAIL", PickupWaybillState.FAILED, "PICKUP", PickupWaybillState.PICKED_UP,
            "MOVE", PickupWaybillState.IN_TRANSIT, "ARRIVE", PickupWaybillState.ARRIVED, "LOST", PickupWaybillState.LOST);
    private static final Set<String> FAILURES = Set.of("CUSTOMER_ABSENT", "ITEM_NOT_READY", "ADDRESS_ERROR", "CUSTOMER_REFUSED", "COURIER_MISSED");
    private static final int MAX_FUTURE_MINUTES = 5;

    private final PickupMapper mapper;
    private final PickupLocks locks;
    private final PickupSync sync;
    private final CourierLogs logs;
    private final ReturnCourierClient courier;
    private final BusinessCalendar calendar;
    private final com.shop.delivery.DeliveryPolicy policy;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PickupTrackingService(PickupMapper mapper, PickupLocks locks, PickupSync sync, CourierLogs logs, ReturnCourierClient courier, BusinessCalendar calendar,
                                 com.shop.delivery.DeliveryPolicy policy, PlatformTransactionManager tm, Clock clock) {
        this.mapper = mapper;
        this.locks = locks;
        this.sync = sync;
        this.logs = logs;
        this.courier = courier;
        this.calendar = calendar;
        this.policy = policy;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    /** 택배사에 물어 새 이벤트를 받는다 */
    public PickupResult refresh(long waybillId) {
        Waybill w = tx.execute(t -> locks.byWaybill(waybillId, false).waybill(waybillId));
        CourierLog c = CourierLogs.row("TRACKING_INQUIRY", w.externalVendorId, null, w.pickupId);
        c.pickupWaybillId = waybillId;
        c.trackingNo = w.trackingNo;
        logs.start(c);
        List<ReturnCourierClient.Event> events;
        try {
            events = courier.track(w.trackingNo);
        } catch (CourierException e) {
            logs.finish(c, PickupBookingService.resultOf(e));
            throw new BusinessException(ErrorCode.CARRIER_ERROR, "택배사에서 배송 기록을 읽지 못했습니다. 잠시 뒤 다시 해 주세요.");
        }
        PickupResult r = receive(waybillId, events, "POLLING", c);
        logs.finish(c, "SUCCESS");
        return r;
    }

    /**
     * 받은 이벤트를 저장하고 상태를 다시 정한다. 같은 이벤트가 다시 와도 한 번만 저장된다.
     *
     * @param c 이 이벤트를 받은 연동 로그. 받은 수·저장 수·중복 수·버린 수를 채운다
     */
    PickupResult receive(long waybillId, List<ReturnCourierClient.Event> received, String channelCd, CourierLog c) {
        return tx.execute(t -> {
            LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
            Locked k = locks.byWaybill(waybillId, false);
            Waybill w = k.waybill(waybillId);
            List<Event> all = new ArrayList<>(mapper.findEvents(waybillId));
            Set<String> known = new HashSet<>();
            all.forEach(e -> known.add(e.eventDedupKeyVal + "|" + e.eventOccurredAt));
            List<Event> fresh = new ArrayList<>();
            int dup = 0, rejected = 0;
            for (ReturnCourierClient.Event x : received) {
                // 앞날의 이벤트는 순서를 망가뜨려 받지 않는다
                if (x.code() == null || x.occurredAt() == null || x.occurredAt().isAfter(now.plusMinutes(MAX_FUTURE_MINUTES))) {
                    rejected++;
                    continue;
                }
                Event e = row(waybillId, x, channelCd, c, now);
                if (!known.add(e.eventDedupKeyVal + "|" + e.eventOccurredAt)) {
                    mapper.countDuplicateEvent(e);
                    dup++;
                } else {
                    fresh.add(e);
                    all.add(e);
                }
            }
            c.receivedEventCnt = received.size();
            c.storedEventCnt = fresh.size();
            c.duplicateEventCnt = dup;
            c.rejectedEventCnt = rejected;
            // 전에 판단하지 못해 사람이 보기로 한 박스는 새 기록이 없어도 다시 판단한다
            boolean again = w.pickupWaybillManualCheckReasonCd != null && w.manualCheckResolvedAt == null && !all.isEmpty();
            if (!fresh.isEmpty() || again) decide(k, w, all, fresh, now);
            return PickupResult.of(k, w.pickupId);
        });
    }

    private static Event row(long waybillId, ReturnCourierClient.Event x, String channelCd, CourierLog c, LocalDateTime now) {
        Event e = new Event();
        e.pickupWaybillId = waybillId;
        e.eventOccurredAt = x.occurredAt().truncatedTo(ChronoUnit.MICROS);
        e.eventDedupKeyVal = x.eventId() != null ? "ID:" + x.eventId() : x.code() + ":" + (x.sequenceNo() == null ? "" : x.sequenceNo()) + ":" + (x.location() == null ? "" : x.location());
        e.eventSourceCd = "COURIER";
        e.courierEventCd = x.code();
        e.courierEventNm = x.name();
        PickupWaybillState s = CODES.get(x.code());
        e.pickupWaybillStatusCd = s == null ? null : PickupCodes.code(s);
        e.receivedAt = now;
        e.locationNm = x.location();
        e.courierIngestChannelCd = channelCd;
        e.courierEventIdVal = x.eventId();
        e.courierEventSequenceNo = x.sequenceNo();
        e.sourceInterfaceLogId = c.courierInterfaceLogId;
        e.sourceInterfaceRequestedAt = c.courierInterfaceLogId == null ? null : c.requestedAt;
        if (s == PickupWaybillState.FAILED) {
            e.courierFailureReasonCd = x.failureCode();
            e.pickupFailureReasonCd = x.failureCode() != null && FAILURES.contains(x.failureCode()) ? x.failureCode() : "OTHER";
            e.revisitScheduledDt = x.revisitDt();
        }
        return e;
    }

    private void decide(Locked k, Waybill w, List<Event> all, List<Event> fresh, LocalDateTime now) {
        PickupWaybillState current = Locked.state(w);
        String before = w.pickupWaybillStatusCd;
        List<TrackingReplay.Event> replay = all.stream().filter(e -> e.eventSourceCd.equals("COURIER") && e.invalidatedAt == null && e.pickupWaybillStatusCd != null)
                .map(e -> new TrackingReplay.Event(e.eventDedupKeyVal + "|" + e.eventOccurredAt, e.eventOccurredAt, e.courierEventSequenceNo, PickupCodes.waybill(e.pickupWaybillStatusCd))).toList();
        TrackingReplay.Outcome o = TrackingReplay.decide(current, replay);
        boolean uncertain = o.needsManualCheck();
        PickupWaybillState next = o.state();
        boolean revived = !Locked.live(w) && next != PickupWaybillState.FAILED && next != PickupWaybillState.CANCELED;
        if (revived && k.overbooked(w)) {   // 이미 다른 박스로 다시 접수한 상품이다. 기록만 저장하고 상태는 사람이 정리할 때까지 둔다 (구현 해석)
            next = current;
            uncertain = true;
        }
        boolean held = next != o.state();
        // 끝난 회수의 박스가 뒤늦게 움직였다. 박스의 상태는 따라가되 회수의 수량은 그대로 두고 사람이 본다
        boolean late = next != current && next != PickupWaybillState.FAILED && k.late(w);

        boolean changed = false;
        if (!held && o.pickedUpAt() != null && w.pickedUpAt == null) {
            if (w.deliveredAt != null && o.pickedUpAt().isAfter(w.deliveredAt)) uncertain = true;   // 창고 도착보다 늦은 집화는 넣지 않고 사람이 본다
            else {
                w.pickedUpAt = o.pickedUpAt();
                w.expectedDeliveryDt = expected(k, w, w.pickedUpAt.toLocalDate());
                changed = true;
            }
        }
        if (next != current && w.pickedUpAt == null && w.expectedDeliveryDt == null && (next == PickupWaybillState.IN_TRANSIT || next == PickupWaybillState.ARRIVED)) {
            // 가져간 시각을 모른다. 도착 예정일만 처음 받은 이동 소식의 날짜로 센다 (DC-269 A)
            LocalDateTime first = replay.stream().filter(e -> e.state() == PickupWaybillState.IN_TRANSIT || e.state() == PickupWaybillState.ARRIVED).map(TrackingReplay.Event::occurredAt).min(LocalDateTime::compareTo).orElseThrow();
            w.expectedDeliveryDt = expected(k, w, first.toLocalDate());
        }
        String code = PickupCodes.code(next);
        Event basis = null;
        if (next != current) {
            basis = basis(all, code, w.pickedUpAt, next);
            w.pickupWaybillStatusCd = code;
            w.statusEventOccurredAt = basis.eventOccurredAt;
            if (next == PickupWaybillState.ARRIVED) {
                w.deliveredAt = basis.eventOccurredAt;
                w.deliveryEvidenceCourierEventRawVal = basis.courierEventCd;
            }
            if (next == PickupWaybillState.FAILED) k.failureReason = basis.pickupFailureReasonCd;
            changed = true;
        }
        boolean unmapped = fresh.stream().anyMatch(e -> e.pickupWaybillStatusCd == null);
        if (unmapped || uncertain || late) {
            PickupSync.flag(w, unmapped ? "COURIER_CODE_UNMAPPED" : "OTHER", now);
            changed = true;
        } else if ("OTHER".equals(w.pickupWaybillManualCheckReasonCd) && w.manualCheckResolvedAt == null && next != current) {
            w.manualCheckResolvedAt = now;   // 빠졌던 집화 이벤트가 늦게 와서 저절로 풀림
        }
        for (Event e : fresh) {
            e.previousPickupWaybillStatusCd = before;
            e.statusDecidedAt = now;
            e.statusDecisionCd = judged(e, basis, current, uncertain, w);
            mapper.insertEvent(e);
        }
        Event cause = basis == null ? null : fresh.contains(basis) ? basis : redecided(w, basis, all.get(all.size() - 1), before, now);
        if (changed) sync.write(w);
        sync.apply(k, now, new Cause(null, w.pickupWaybillId, cause == null ? null : cause.pickupTrackingEventId));
        if (next == PickupWaybillState.FAILED && next != current) {   // 정한 횟수만큼 다시 접수했는데 또 실패했다. 더 접수할지 사람이 정한다 (DC-267 A)
            int max = policy.pickupRetryMax();
            for (Request r : k.requests.values())
                if (r.pickupRequestStatusCd.equals("PICKUP_FAILED") && r.pickupRetryCnt >= max && w.pickupId == r.currentPickupId) {
                    PickupSync.flag(r, "PICKUP_RETRY_LIMIT_EXCEEDED", now);
                    if (r.dirty) sync.write(r);
                }
        }
    }

    private static String judged(Event e, Event basis, PickupWaybillState current, boolean uncertain, Waybill w) {
        if (e.pickupWaybillStatusCd == null) return "UNMAPPED_CODE";
        if (e == basis) return "APPLIED";
        if (current == PickupWaybillState.CANCELED) return "CANCELED_WAYBILL";
        if (e.pickupWaybillStatusCd.equals(w.pickupWaybillStatusCd)) return "STATUS_UNCHANGED";
        if (uncertain) return current.isFinal() ? "INVALID_TRANSITION" : "ORDER_UNCERTAIN";
        return w.statusEventOccurredAt != null && e.eventOccurredAt.isBefore(w.statusEventOccurredAt) ? "STALE_EVENT" : "STATUS_UNCHANGED";
    }

    /** 새 상태의 근거 이벤트: 실패는 마지막 방문, 나머지는 집화 뒤 처음 온 것 */
    private static Event basis(List<Event> all, String code, LocalDateTime pickedUpAt, PickupWaybillState s) {
        List<Event> same = all.stream().filter(e -> code.equals(e.pickupWaybillStatusCd) && e.eventSourceCd.equals("COURIER") && e.invalidatedAt == null
                && (s == PickupWaybillState.FAILED || pickedUpAt == null || !e.eventOccurredAt.isBefore(pickedUpAt)))
                .sorted((a, b) -> a.eventOccurredAt.compareTo(b.eventOccurredAt)).toList();
        return s == PickupWaybillState.FAILED ? same.get(same.size() - 1) : same.get(0);
    }

    /** 전에 저장한 이벤트로 상태가 정해지면 "시스템" 재판정 행을 남긴다 (26-3) */
    private Event redecided(Waybill w, Event basis, Event trigger, String before, LocalDateTime now) {
        Event e = new Event();
        e.pickupWaybillId = w.pickupWaybillId;
        e.eventDedupKeyVal = "REDECIDE:" + trigger.pickupTrackingEventId;
        e.eventSourceCd = "SYSTEM";
        e.pickupWaybillStatusCd = w.pickupWaybillStatusCd;
        e.eventOccurredAt = basis.eventOccurredAt;
        e.receivedAt = now;
        e.statusDecisionCd = "APPLIED";
        e.statusDecidedAt = now;
        e.previousPickupWaybillStatusCd = before;
        mapper.insertEvent(e);
        return e;
    }

    /** 도착 예정일: 집화일 + 택배 집화일 2일(1차와 같음, DC-26 A) + 도서산간 추가 일수 */
    private LocalDate expected(Locked k, Waybill w, LocalDate pickedUp) {
        var p = k.pickup(w.pickupId);
        int extra = 0;
        if (p.remoteAreaPostcodeId != null) {
            Request r = k.request(k.requestsOfPickup.get(w.pickupId).get(0));
            var a = mapper.findArea(p.postalCodeVal, r.legalDongCd, pickedUp);
            extra = a == null || a.pickupAdditionalDayCnt == null ? 0 : a.pickupAdditionalDayCnt;
        }
        return calendar.plus(pickedUp, 2 + extra, BusinessCalendar.Kind.PICKUP);
    }
}
