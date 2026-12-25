package com.shop.pickup.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.pickup.domain.PickupRows.Item;
import com.shop.pickup.domain.PickupRows.Line;
import com.shop.pickup.domain.PickupRows.Pickup;
import com.shop.pickup.domain.PickupRows.Request;
import com.shop.pickup.domain.PickupRows.Waybill;
import com.shop.pickup.mapper.PickupMapper;
import com.shop.pickup.rule.PickupWaybillState;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 회수를 고치는 모든 처리의 잠금. 순서는 (주문 →) 회수 요청 → 요청 상품 → 접수 → 운송장 → 운송장 상품이고 표마다 번호 순이다.
 * 번호는 잠그지 않고 찾은 뒤, 잠그고 나서 다시 읽은 값만 쓴다. 한 접수에 묶인 요청은 늘 함께 잠근다.
 */
@Component
class PickupLocks {

    /** 잠근 행들. 고친 뒤 PickupSync가 이 안의 값으로 합계와 상태를 다시 구한다 */
    static final class Locked {
        final Map<Long, Request> requests = new TreeMap<>();
        final Map<Long, Item> items = new TreeMap<>();
        final Map<Long, Pickup> pickups = new TreeMap<>();
        final Map<Long, Waybill> waybills = new TreeMap<>();
        final List<Line> lines = new ArrayList<>();
        /** 접수마다 묶인 요청 */
        final Map<Long, List<Long>> requestsOfPickup = new HashMap<>();
        /** 이번 처리로 접수가 취소·실패로 끝나거나 요청이 취소될 때 적을 사유 */
        String cancelReason;
        String failureReason;
        String requestCancelReason;

        Request request(long id) { return found(requests.get(id)); }
        Item item(long id) { return found(items.get(id)); }
        Pickup pickup(long id) { return found(pickups.get(id)); }
        Waybill waybill(long id) { return found(waybills.get(id)); }

        List<Item> itemsOf(long requestId) { return items.values().stream().filter(i -> i.pickupRequestId == requestId).toList(); }
        List<Waybill> waybillsOf(long pickupId) { return waybills.values().stream().filter(w -> w.pickupId == pickupId).toList(); }
        List<Line> linesOf(long waybillId) { return lines.stream().filter(l -> l.pickupWaybillId == waybillId).toList(); }

        /** 이 요청의 상품이 든 박스 */
        List<Waybill> waybillsOfRequest(long requestId) {
            return waybills.values().stream().filter(w -> linesOf(w.pickupWaybillId).stream().anyMatch(l -> items.get(l.pickupRequestItemId) != null
                    && items.get(l.pickupRequestItemId).pickupRequestId == requestId)).toList();
        }

        /** 택배사 답을 아직 모르는 접수 (20-2): 접수 상태인데 접수 번호도 운송장도 없다 */
        boolean pending(Pickup p) {
            return p.pickupStatusCd.equals("PICKUP_REQUESTED") && p.courierBookingNo == null && waybillsOf(p.pickupId).isEmpty();
        }

        /** 끝난 회수(완료·취소)의 상품인지. 끝난 회수의 수량과 상태는 다시 바꾸지 않는다 */
        boolean closed(long itemId) {
            String s = requests.get(items.get(itemId).pickupRequestId).pickupRequestStatusCd;
            return s.equals("PICKUP_COMPLETED") || s.equals("CANCELED");
        }

        /** 철회했지만 다른 반품과 한 박스에 담기로 했던 상품인지. 박스가 오면 세고, 들어 있으면 더 온 상품으로 처리한다 (DC-271 A) */
        boolean withdrawn(long itemId) {
            return requests.get(items.get(itemId).pickupRequestId).pickupRequestStatusCd.equals("CANCELED");
        }

        /** 끝난 회수의 박스가 뒤늦게 움직인 것인지. 한 박스의 반품 가운데 하나만 철회된 박스는 아니다 */
        boolean late(Waybill w) {
            List<Line> ls = linesOf(w.pickupWaybillId);
            return ls.stream().allMatch(l -> closed(l.pickupRequestItemId)) || ls.stream().anyMatch(l -> closed(l.pickupRequestItemId) && !withdrawn(l.pickupRequestItemId));
        }

        /**
         * 회수 실패로 끝난 박스가 뒤늦게 움직이면 접수 수량이 요청 수량을 넘는지. 이미 다른 박스로 다시 접수한 상품이면 넘는다.
         * 끝난 회수의 상품은 다시 세지 않으므로 보지 않는다.
         */
        boolean overbooked(Waybill revived) {
            return linesOf(revived.pickupWaybillId).stream().map(l -> items.get(l.pickupRequestItemId)).filter(i -> !closed(i.pickupRequestItemId)).anyMatch(i -> {
                int booked = lines.stream().filter(l -> l.pickupRequestItemId == i.pickupRequestItemId && (l.pickupWaybillId == revived.pickupWaybillId || live(waybills.get(l.pickupWaybillId))))
                        .mapToInt(l -> l.bookedQty).sum();
                return booked + i.canceledQty > i.requestQty;
            });
        }

        /** 수량에 넣는 박스인지 (DC-154 A) */
        static boolean live(Waybill w) {
            PickupWaybillState s = state(w);
            return s != PickupWaybillState.FAILED && s != PickupWaybillState.CANCELED;
        }

        /** 아직 끝나지 않은 접수인지 */
        boolean alive(Pickup p) {
            return pending(p) || waybillsOf(p.pickupId).stream().anyMatch(w -> PickupCodes.waybill(w.pickupWaybillStatusCd).isOpen());
        }

        static PickupWaybillState state(Waybill w) { return PickupCodes.waybill(w.pickupWaybillStatusCd); }

        private static <T> T found(T t) {
            if (t == null) throw notFound();
            return t;
        }
    }

    private final PickupMapper mapper;

    PickupLocks(PickupMapper mapper) {
        this.mapper = mapper;
    }

    static BusinessException notFound() {
        return new BusinessException(ErrorCode.PICKUP_NOT_FOUND, "회수 정보를 찾을 수 없습니다.");
    }

    /** 창고에서 세는 처리처럼 반품 확인이 이어질 수 있는 것은 주문부터 잠근다 */
    @Transactional(propagation = Propagation.MANDATORY)
    Locked byPickup(long pickupId, boolean withOrder) {
        List<Long> ids = mapper.findRequestIdsOfPickup(pickupId);
        if (ids.isEmpty()) throw notFound();
        Locked k = lock(ids, withOrder);
        k.pickup(pickupId);
        return k;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    Locked byWaybill(long waybillId, boolean withOrder) {
        Long pickupId = mapper.findPickupIdOfWaybill(waybillId);
        if (pickupId == null) throw notFound();
        return byPickup(pickupId, withOrder);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    Locked byRequest(long requestId, boolean withOrder) {
        return byRequests(List.of(requestId), withOrder);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    Locked byRequests(Collection<Long> requestIds, boolean withOrder) {
        TreeSet<Long> all = new TreeSet<>(requestIds);
        Map<Long, Long> seen = new HashMap<>();
        for (Long id : requestIds) {
            Long current = mapper.findCurrentPickupId(id);
            seen.put(id, current);
            if (current != null) all.addAll(mapper.findRequestIdsOfPickup(current));
        }
        Locked k = lock(all, withOrder);
        for (Long id : requestIds)
            if (!java.util.Objects.equals(k.request(id).currentPickupId, seen.get(id)))
                throw new BusinessException(ErrorCode.PICKUP_STATE_CONFLICT, "다른 처리가 먼저 끝났습니다. 새로 고친 뒤 다시 해 주세요.");
        return k;
    }

    private Locked lock(Collection<Long> requestIds, boolean withOrder) {
        return read(requestIds, withOrder, true);
    }

    /** 화면 조회용: 같은 모양을 잠그지 않고 읽는다. 할 수 있는 처리와 막힌 까닭을 쓰기와 같은 코드로 구하려고 둔다 */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    Locked peek(long requestId) {
        TreeSet<Long> all = new TreeSet<>(List.of(requestId));
        Long current = mapper.findCurrentPickupId(requestId);
        if (current != null) all.addAll(mapper.findRequestIdsOfPickup(current));
        return read(all, false, false);
    }

    private Locked read(Collection<Long> requestIds, boolean withOrder, boolean lock) {
        if (withOrder) {
            List<Long> orders = mapper.findOrderIds(requestIds);
            if (!orders.isEmpty()) mapper.lockOrders(orders);
        }
        Locked k = new Locked();
        mapper.lockRequests(requestIds, lock).forEach(r -> k.requests.put(r.pickupRequestId, r));
        if (k.requests.isEmpty()) throw notFound();
        mapper.lockItems(k.requests.keySet(), lock).forEach(i -> k.items.put(i.pickupRequestItemId, i));
        List<Long> pickupIds = mapper.findPickupIds(k.requests.keySet());
        if (!pickupIds.isEmpty()) {
            mapper.lockPickups(pickupIds, lock).forEach(p -> k.pickups.put(p.pickupId, p));
            mapper.lockWaybills(pickupIds, lock).forEach(w -> k.waybills.put(w.pickupWaybillId, w));
            for (Long p : pickupIds) k.requestsOfPickup.put(p, mapper.findRequestIdsOfPickup(p));
        }
        if (!k.waybills.isEmpty()) k.lines.addAll(mapper.lockLines(k.waybills.keySet(), lock));
        return k;
    }
}
