package com.shop.pickup.service;

import com.shop.common.persistence.RowVersions;
import com.shop.pickup.domain.PickupRows.Hist;
import com.shop.pickup.domain.PickupRows.Item;
import com.shop.pickup.domain.PickupRows.Line;
import com.shop.pickup.domain.PickupRows.Pickup;
import com.shop.pickup.domain.PickupRows.Request;
import com.shop.pickup.domain.PickupRows.Waybill;
import com.shop.pickup.mapper.PickupMapper;
import com.shop.pickup.rule.PickupItemTally;
import com.shop.pickup.rule.PickupStateRules;
import com.shop.pickup.rule.PickupStateRules.Booking;
import com.shop.pickup.rule.PickupWaybillState;
import com.shop.pickup.service.PickupLocks.Locked;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 박스나 박스 안 상품을 고친 뒤 같은 트랜잭션에서 요청 상품의 합계, 접수 상태, 회수 요청 상태를 다시 구해 바뀐 것만 쓴다.
 * 합계를 더하고 빼지 않고 늘 처음부터 다시 센다. 그래서 같은 처리가 두 번 와도 결과가 같다.
 */
@Component
class PickupSync {

    /** 이력에 남길 계기 */
    record Cause(String desc, Long waybillId, Long eventId) {
        static final Cause NONE = new Cause(null, null, null);
        static Cause admin(String desc, Long waybillId) { return new Cause(desc, waybillId, null); }
    }

    private final PickupMapper mapper;

    PickupSync(PickupMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void apply(Locked k, LocalDateTime now, Cause cause) {
        // 끝난 회수는 뒤늦게 온 박스가 있어도 그대로 둔다. 그런 박스는 부르는 쪽이 예외 처리함에 올린다
        List<Request> open = k.requests.values().stream().filter(r -> !r.pickupRequestStatusCd.equals("PICKUP_COMPLETED") && !r.pickupRequestStatusCd.equals("CANCELED")).toList();
        open.forEach(r -> k.itemsOf(r.pickupRequestId).forEach(i -> item(k, i, now)));
        k.requests.values().stream().filter(r -> r.pickupRequestStatusCd.equals("CANCELED")).forEach(r -> withdrawn(k, r, now));
        k.pickups.values().forEach(p -> pickup(k, p, now, cause));
        open.forEach(r -> request(k, r, now, cause));
    }

    /** 철회한 반품의 상품이 함께 담은 박스에 들어 있으면 정상 반품으로 세지 않고 예외 처리함에 올린다 (DC-271 A) */
    private void withdrawn(Locked k, Request r, LocalDateTime now) {
        k.itemsOf(r.pickupRequestId).forEach(i -> item(k, i, now));
        if (withdrawnOpen(k, r)) flag(r, "OTHER", now);
        if (r.dirty) write(r);
    }

    /** 철회한 상품에 사람이 정할 일이 남았는가: 박스에 들어 있었거나, 박스가 통째로 분실되어 들어 있었는지 모른다 */
    static boolean withdrawnOpen(Locked k, Request r) {
        List<Item> items = k.itemsOf(r.pickupRequestId);
        return items.stream().anyMatch(PickupSync::excessOpen) || k.lines.stream().anyMatch(l -> l.countedQty != null && l.shortageQty() > 0 && l.differenceResolvedAt == null
                && items.stream().anyMatch(i -> i.pickupRequestItemId == l.pickupRequestItemId));
    }

    static boolean excessOpen(Item i) {
        return i.excessArrivedQty > 0 && i.excessHandlingCd == null;
    }

    private void item(Locked k, Item i, LocalDateTime now) {
        List<Line> lines = k.lines.stream().filter(l -> l.pickupRequestItemId == i.pickupRequestItemId).toList();
        List<PickupItemTally.Box> boxes = new ArrayList<>();
        int pickedUp = 0;
        LocalDateTime first = null, last = null;
        for (Line l : lines) {
            Waybill w = k.waybill(l.pickupWaybillId);
            PickupWaybillState s = Locked.state(w);
            boolean live = Locked.live(w);
            boxes.add(new PickupItemTally.Box(live, l.bookedQty, l.countedQty, l.courierLostQty, l.notPackedQty, l.otherBoxQty, l.courierDamagedQty, l.differenceResolvedAt != null));
            if (live && s != PickupWaybillState.ISSUED && i.canceledQty < i.requestQty) pickedUp += l.bookedQty;
            if (live && l.countedQty != null && l.countedQty > 0 && w.deliveredAt != null) {
                if (first == null || w.deliveredAt.isBefore(first)) first = w.deliveredAt;
                if (last == null || w.deliveredAt.isAfter(last)) last = w.deliveredAt;
            }
        }
        boolean started = !lines.isEmpty() || !i.pickupRequestItemStatusCd.equals("WAITING");
        PickupItemTally.Result t = PickupItemTally.tally(i.requestQty, i.canceledQty, started, i.excessHandlingCd != null, boxes);
        String status = PickupCodes.code(t.state());
        boolean clearHandling = t.excessQty() == 0 && i.excessHandlingCd != null;
        if (status.equals(i.pickupRequestItemStatusCd) && t.bookedQty() == i.bookedQty && pickedUp == i.pickedUpQty && t.arrivedQty() == i.arrivedQty
                && t.notArrivedQty() == i.notArrivedQty && t.excessQty() == i.excessArrivedQty && t.courierLostQty() == i.courierLostQty
                && t.courierDamagedQty() == i.courierDamagedQty && Objects.equals(first, i.firstArrivedAt) && Objects.equals(last, i.lastArrivedAt) && !clearHandling && !i.dirty) return;
        if (!status.equals(i.pickupRequestItemStatusCd)) i.statusChangedAt = now;
        i.pickupRequestItemStatusCd = status;
        i.bookedQty = t.bookedQty();
        i.pickedUpQty = pickedUp;
        i.arrivedQty = t.arrivedQty();
        i.notArrivedQty = t.notArrivedQty();
        i.excessArrivedQty = t.excessQty();
        i.courierLostQty = t.courierLostQty();
        i.courierDamagedQty = t.courierDamagedQty();
        i.firstArrivedAt = first;
        i.lastArrivedAt = last;
        if (clearHandling) {
            i.excessHandlingCd = null;
            i.excessHandledAt = null;
            i.excessHandledByAdminUserId = null;
        }
        RowVersions.requireUpdated(mapper.updateItem(i), "DLV_PICKUP_REQUEST_ITEM", i.pickupRequestItemId);
        i.rowVer++;
        i.dirty = false;
    }

    private void pickup(Locked k, Pickup p, LocalDateTime now, Cause cause) {
        List<Waybill> boxes = k.waybillsOf(p.pickupId);
        if (boxes.isEmpty()) return;   // 결과 확인 중이거나 접수되지 않고 끝난 접수
        List<PickupWaybillState> states = boxes.stream().map(Locked::state).toList();
        Booking b = PickupStateRules.booking(states);
        String status = PickupCodes.code(b);
        if (status.equals(p.pickupStatusCd)) return;
        String before = p.pickupStatusCd;
        p.pickupStatusCd = status;
        p.statusChangedAt = now;
        p.deliveredAt = b == Booking.ARRIVED ? boxes.stream().map(w -> w.deliveredAt).filter(Objects::nonNull).max(LocalDateTime::compareTo).orElseThrow() : null;
        p.pickupFailureReasonCd = b == Booking.FAILED ? (p.pickupFailureReasonCd != null ? p.pickupFailureReasonCd : k.failureReason == null ? "OTHER" : k.failureReason) : null;
        p.pickupCancelReasonCd = b == Booking.CANCELED ? (k.cancelReason == null ? "ADDRESS_CHANGED" : k.cancelReason) : null;
        if (b != Booking.REQUESTED && b != Booking.IN_TRANSIT) p.pickupRequestEnc = null;   // 방문이 끝나면 요청 사항을 지운다
        RowVersions.requireUpdated(mapper.updatePickup(p), "DLV_PICKUP", p.pickupId);
        p.rowVer++;
        Hist h = hist(before, status, pickupReason(b, states), now, cause);
        h.pickupId = p.pickupId;
        h.targetRowVer = p.rowVer;
        h.validWaybillCnt = (int) states.stream().filter(s -> s != PickupWaybillState.CANCELED).count();
        h.arrivedWaybillCnt = Collections.frequency(states, PickupWaybillState.ARRIVED);
        h.lostWaybillCnt = Collections.frequency(states, PickupWaybillState.LOST);
        h.failedWaybillCnt = Collections.frequency(states, PickupWaybillState.FAILED);
        mapper.insertHist(h);
    }

    private static String pickupReason(Booking b, List<PickupWaybillState> states) {
        return switch (b) {
            case REQUESTED -> "PICKUP_BOOKED";
            case IN_TRANSIT -> "PICKUP_DEPARTED";
            case FAILED -> "VISIT_FAILED";
            case ARRIVED -> "WAREHOUSE_ARRIVED";
            case LOST -> "LOSS_CONFIRMED";
            case CANCELED -> "PICKUP_CANCELED";
            case MIXED_CLOSED -> states.contains(PickupWaybillState.ARRIVED) ? "WAREHOUSE_ARRIVED" : "VISIT_FAILED";
        };
    }

    private void request(Locked k, Request r, LocalDateTime now, Cause cause) {
        LocalDateTime first = null, last = null;
        for (Waybill w : k.waybillsOfRequest(r.pickupRequestId))
            if (w.deliveredAt != null) {
                if (first == null || w.deliveredAt.isBefore(first)) first = w.deliveredAt;
                if (last == null || w.deliveredAt.isAfter(last)) last = w.deliveredAt;
            }
        boolean changed = r.dirty || !Objects.equals(first, r.firstBoxArrivedAt) || !Objects.equals(last, r.lastBoxArrivedAt);
        r.firstBoxArrivedAt = first;
        r.lastBoxArrivedAt = last;

        PickupStateRules.Request from = PickupCodes.request(r.pickupRequestStatusCd);
        PickupStateRules.Request to = target(k, r);
        List<PickupStateRules.Request> path = to == null || to == from ? List.of() : path(from, to);
        if (path == null) {   // 표에 없는 변경: 상태를 두고 사람이 본다
            flag(r, "OTHER", now);
            changed = true;
            path = List.of();
        }
        if (path.isEmpty() && changed) {
            write(r);
            return;
        }
        for (PickupStateRules.Request next : path) {
            String before = r.pickupRequestStatusCd;
            r.pickupRequestStatusCd = PickupCodes.code(next);
            r.statusChangedAt = now;
            if (next == PickupStateRules.Request.FAILED) {
                String reason = k.failureReason != null ? k.failureReason : k.pickup(r.currentPickupId).pickupFailureReasonCd;
                r.lastPickupFailureReasonCd = reason == null ? "OTHER" : reason;   // 합친 접수는 다른 박스가 남아 접수에 사유가 아직 없을 수 있다
            }
            if (next == PickupStateRules.Request.CANCELED) r.pickupRequestCancelReasonCd = k.requestCancelReason == null ? "OTHER" : k.requestCancelReason;
            if (next == PickupStateRules.Request.COMPLETED || next == PickupStateRules.Request.CANCELED) r.pickupRequestEnc = null;
            write(r);
            Hist h = hist(before, r.pickupRequestStatusCd, requestReason(next, k), now, cause);
            h.pickupRequestId = r.pickupRequestId;
            h.targetRowVer = r.rowVer;
            h.sourcePickupId = r.currentPickupId;
            mapper.insertHist(h);
        }
    }

    /** null이면 바꾸지 않는다 */
    private static PickupStateRules.Request target(Locked k, Request r) {
        List<Item> items = k.itemsOf(r.pickupRequestId);
        boolean allCanceled = items.stream().allMatch(i -> i.pickupRequestItemStatusCd.equals("CANCELED"));
        if (allCanceled) return PickupStateRules.Request.CANCELED;
        boolean allClosed = items.stream().allMatch(i -> i.pickupRequestItemStatusCd.equals("CANCELED") || i.pickupRequestItemStatusCd.equals("COMPLETED"));
        if (r.currentPickupId == null) return null;
        List<PickupWaybillState> boxes = k.waybillsOf(r.currentPickupId).stream()
                .filter(w -> k.waybillsOfRequest(r.pickupRequestId).contains(w)).map(Locked::state).toList();
        if (boxes.isEmpty()) return null;
        // 합친 접수에서도 내 상품이 든 박스만 본다. 다른 요청의 박스가 늦어도 내 수량 확인은 시작한다 (구현 해석)
        Booking b = PickupStateRules.booking(boxes);
        // 앞 접수에서 도착한 상품이 있으면 새 접수를 취소해도 접수 대기로 되돌아가지 않고 수량 확인에 머문다 (구현 해석)
        if (b == Booking.CANCELED && r.firstBoxArrivedAt != null) return allClosed ? PickupStateRules.Request.COMPLETED : PickupStateRules.Request.ARRIVAL_CHECKING;
        return PickupStateRules.request(b, false, allClosed);
    }

    /** 표에 있는 전이만 이어서 간다. 예: 접수 완료 → 수량 확인 중 → 회수 완료. 길이 없으면 null */
    static List<PickupStateRules.Request> path(PickupStateRules.Request from, PickupStateRules.Request to) {
        Map<PickupStateRules.Request, PickupStateRules.Request> prev = new EnumMap<>(PickupStateRules.Request.class);
        Deque<PickupStateRules.Request> q = new ArrayDeque<>(List.of(from));
        while (!q.isEmpty() && !prev.containsKey(to)) {
            PickupStateRules.Request c = q.poll();
            for (PickupStateRules.Request n : PickupStateRules.Request.values())
                if (n != from && c.canMoveTo(n) && prev.putIfAbsent(n, c) == null) q.add(n);
        }
        if (!prev.containsKey(to)) return null;
        List<PickupStateRules.Request> out = new ArrayList<>();
        for (PickupStateRules.Request s = to; s != from; s = prev.get(s)) out.add(0, s);
        return out;
    }

    private static String requestReason(PickupStateRules.Request to, Locked k) {
        return switch (to) {
            case READY -> "PICKUP_CANCELED";
            case BOOKED -> "PICKUP_BOOKED";
            case FAILED -> "VISIT_FAILED";
            case ARRIVAL_CHECKING -> "WAREHOUSE_ARRIVED";
            case COMPLETED -> "COUNT_COMPLETED";
            case CANCELED -> "CLAIM_WITHDRAWN".equals(k.requestCancelReason) ? "CLAIM_WITHDRAWN" : "ADMIN_ACTION";
        };
    }

    /** 요청 행만 고침 (이력 없음) */
    void write(Request r) {
        RowVersions.requireUpdated(mapper.updateRequest(r), "DLV_PICKUP_REQUEST", r.pickupRequestId);
        r.rowVer++;
        r.dirty = false;
    }

    void write(Waybill w) {
        RowVersions.requireUpdated(mapper.updateWaybill(w), "DLV_PICKUP_WAYBILL", w.pickupWaybillId);
        w.rowVer++;
    }

    void write(Line l) {
        RowVersions.requireUpdated(mapper.updateLine(l), "DLV_PICKUP_WAYBILL_ITEM", l.pickupWaybillId + "-" + l.pickupRequestItemId);
        l.rowVer++;
    }

    /** 예외 처리함에 올림. 이미 열려 있으면 처음 사유와 시각을 둔다 */
    static void flag(Request r, String reasonCd, LocalDateTime now) {
        if (r.pickupManualCheckReasonCd != null && r.manualCheckResolvedAt == null) return;
        r.pickupManualCheckReasonCd = reasonCd;
        r.manualCheckFlaggedAt = now;
        r.manualCheckResolvedAt = null;
        r.dirty = true;
    }

    static void flag(Waybill w, String reasonCd, LocalDateTime now) {
        if (w.pickupWaybillManualCheckReasonCd != null && w.manualCheckResolvedAt == null) return;
        w.pickupWaybillManualCheckReasonCd = reasonCd;
        w.manualCheckFlaggedAt = now;
        w.manualCheckResolvedAt = null;
    }

    static Hist hist(String before, String after, String reasonCd, LocalDateTime now, Cause cause) {
        Hist h = new Hist();
        h.historyEventTypeCd = before == null ? "CREATED" : "STATUS_CHANGED";
        h.beforeStatusCd = before;
        h.afterStatusCd = after;
        h.pickupStatusChangeReasonCd = reasonCd;
        h.changeReasonCn = cause.desc();
        h.changedAt = now;
        h.sourcePickupWaybillId = cause.waybillId();
        h.sourcePickupTrackingEventId = cause.eventId();
        return h;
    }
}
