package com.shop.delivery.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.carrier.CourierClient;
import com.shop.delivery.carrier.CourierException;
import com.shop.delivery.domain.*;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.inventory.service.StockShipmentService;
import com.shop.inventory.service.StockShipmentService.ReverseLine;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.service.OrderShipmentSupport;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 출고 확정을 바로잡는다 (배송 DC-119 A, 구현 IM-821~IM-828).
 * <ul>
 *   <li>출고 확정 무효: 출발로 확정했지만 실제로 떠나지 않은 박스를 되돌린다. 송장 취소, 재고 되돌림과 다시 할당(IM-825 A), 요청 상태 다시 판정(DC-185 A),
 *       주문 상품 출고 일시·상태 정정, 고객 안내(NT-65 A)를 한 트랜잭션에서 한다. 박스가 하나도 남지 않으면 출고를 무효로 닫고, 남으면 출고는 그대로다.</li>
 *   <li>출고 일시 정정: 다음 집화에 그대로 떠났으면 무효가 아니라 출고 일시만 고친다 (IM-828 A). 재고 원장의 업무 일자는 그대로 둔다.</li>
 *   <li>잠그는 순서는 출발 확정과 같다: 주문 → 출고 요청(ID 순) → 출고 → 현재고 → 주문 상품 (DC-148 A). 택배사 호출은 WarehouseUndoService처럼 트랜잭션 밖이다.</li>
 * </ul>
 */
@Service
public class DispatchVoidService {
    @org.springframework.beans.factory.annotation.Autowired private com.shop.freebie.FreebieFulfillmentService freebies;

    /** 무효 결과. workCanceledRequestIds = 창고 작업까지 취소해 출고 대기로 돌아간 요청 */
    public record VoidResult(long shipmentId, String shipmentStatusCd, List<Long> voidedWaybillIds, List<Long> workCanceledRequestIds) {}

    private static final Set<String> REASONS = Set.of("NOT_LOADED", "WRONG_CONFIRM", "OTHER");

    private final DeliveryMapper mapper;
    private final DeliveryHistory history;
    private final WarehouseWorkService work;
    private final DeliveryCompletionService completion;
    private final OrderShipmentSupport orders;
    private final StockShipmentService stock;
    private final DeliveryNotices notices;
    private final CourierClient carrier;
    private final TransactionTemplate tx;
    private final Clock clock;

    public DispatchVoidService(DeliveryMapper mapper, DeliveryHistory history, WarehouseWorkService work, DeliveryCompletionService completion,
                               OrderShipmentSupport orders, StockShipmentService stock, DeliveryNotices notices, CourierClient carrier,
                               PlatformTransactionManager tm, Clock clock) {
        this.mapper = mapper;
        this.history = history;
        this.work = work;
        this.completion = completion;
        this.orders = orders;
        this.stock = stock;
        this.notices = notices;
        this.carrier = carrier;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 출고 확정 무효

    /**
     * @param waybillIds     되돌릴 박스. 비우면 그 출고의 유효 송장 전부 (IM-826 A)
     * @param notPickedUp    택배사 조회에서 집화 전임을 확인했다는 표시. 추적 기록이 아직 오지 않았을 수 있어 사람이 확인한다 (IM-822 A)
     * @param cancelWork     창고 작업도 취소: 남은 송장·출고 수량이 없는 요청을 출고 대기로 (IM-823 A)
     */
    public VoidResult voidDispatch(long shipmentId, Collection<Long> waybillIds, String reasonCd, String reasonDesc, boolean notPickedUp, boolean cancelWork) {
        requireAdmin();
        String desc = WarehouseUndoService.reason(reasonDesc);
        if (!REASONS.contains(reasonCd)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "출고 확정 무효 사유 코드가 잘못됐습니다: " + reasonCd);
        if (!notPickedUp) throw new BusinessException(ErrorCode.INVALID_REQUEST, "택배사 조회에서 집화 전인지 먼저 확인하세요.");
        Set<Long> chosen = waybillIds == null ? Set.of() : new TreeSet<>(waybillIds);

        // 택배사에 보내기 전에 표시를 커밋한다. 중간에 실패하면 남아 있고, 같은 요청을 다시 보내면 이어진다 (IM-797 A와 같음)
        List<ShipmentWaybillRow> targets = tx.execute(st -> {
            ShipmentRow s = lockShipped(shipmentId);
            List<ShipmentWaybillRow> ws = targets(s, chosen);
            for (ShipmentWaybillRow w : ws) {
                w.shipmentWaybillManualCheckReasonCd = "COURIER_INTERFACE_FAILED";
                w.manualCheckFlaggedAt = now();
                w.manualCheckResolvedAt = null;
                update(w, w.shipmentWaybillStatusCd);
            }
            return ws;
        });
        for (ShipmentWaybillRow w : targets) {
            try {
                carrier.cancel(w.trackingNo);
            } catch (CourierException e) {
                throw new BusinessException(ErrorCode.CARRIER_ERROR,
                        "택배사 송장 취소에 실패했습니다. 이미 집화됐으면 무효로 할 수 없습니다. " + w.trackingNo + ": " + e.getMessage());
            }
        }
        Set<Long> ids = new TreeSet<>(targets.stream().map(w -> w.shipmentWaybillId).toList());
        return tx.execute(st -> apply(shipmentId, ids, reasonCd, desc, cancelWork));
    }

    private VoidResult apply(long shipmentId, Set<Long> ids, String reasonCd, String desc, boolean cancelWork) {
        LocalDateTime now = now();
        List<Long> requestIds = mapper.findShipmentRequestIds(shipmentId);
        TreeMap<Long, OrderShipmentOrder> byOrder = work.lockOrdersOf(requestIds);
        List<ShipmentRequestRow> reqs = mapper.lockRequests(requestIds);
        ShipmentRow s = lockShipped(shipmentId);
        List<ShipmentWaybillRow> targets = targets(s, ids);
        List<ShipmentLine> all = mapper.findShipmentLines(shipmentId);   // 되돌리기 전 유효 송장의 줄
        List<ShipmentLine> lines = all.stream().filter(l -> ids.contains(l.shipmentWaybillId)).toList();
        List<String> remaining = mapper.findValidWaybills(shipmentId).stream().filter(w -> !ids.contains(w.shipmentWaybillId)).map(w -> w.trackingNo).toList();

        // 재고: 실물은 정상으로 돌아오고 같은 주문에 다시 할당 (IM-825 A). 재고 행보다 회원 행을 먼저 (뒤의 출고 취소 안내, 구현 IM-971 A)
        work.lockMembersBeforeStock(byOrder);
        stock.reverse(shipmentId, lines.stream().filter(l -> l.freebieOrderId == null).map(l -> new ReverseLine(l.shipmentWaybillId, l.shipmentRequestId, l.shipmentRequestItemId, l.packedQty,
                WarehouseWorkService.ledgerReason(l.shipmentRequestReasonCd), l.stockCommitmentId)).toList(), desc, now);

        var giftLines = lines.stream().filter(l -> l.freebieOrderId != null).collect(java.util.stream.Collectors.groupingBy(l -> l.freebieOrderId));
        giftLines.entrySet().stream().sorted(java.util.Comparator.comparingLong(e -> freebies.stockId(e.getKey())))
            .forEach(e -> freebies.reverse(e.getKey(), shipmentId, e.getValue().stream().mapToInt(l -> l.packedQty).sum(), now));
        // 요청 상품: 출고 수량을 먼저 줄인 뒤 담은 수량 (출고 ≤ 담은 수량)
        Map<Long, Integer> qtyByItem = new TreeMap<>();
        for (ShipmentLine l : lines) qtyByItem.merge(l.shipmentRequestItemId, l.packedQty, Integer::sum);
        qtyByItem.forEach((id, q) -> {
            if (mapper.addShippedQty(new ItemQtyChange(id, 0, -q, null)) == 0 || mapper.addPackedQty(new ItemQtyChange(id, 0, -q, null)) == 0)
                throw conflict("요청 상품 " + id + "의 출고 수량을 줄일 수 없습니다.");
        });

        // 운송장·출고
        for (ShipmentWaybillRow w : targets) {
            w.manualCheckResolvedAt = now;
            update(w, "WAYBILL_CANCELED");
        }
        String before = s.shipmentStatusCd;
        s.validWaybillCnt -= targets.size();
        boolean whole = s.validWaybillCnt == 0;
        if (whole) {
            s.shipmentStatusCd = "DISPATCH_VOIDED";
            s.statusChangedAt = now;
            s.dispatchVoidedAt = now;
            s.dispatchVoidReasonCd = reasonCd;
            s.closedAt = now;
        } else {
            completion.recompute(s, now);   // 남은 박스가 모두 배송 완료면 출고도 배송 완료
        }
        update(s, before);
        if (whole) history.dispatchVoided(s, before, desc, now);
        else history.dispatchCorrection(s, before, "DISPATCH_VOIDED", mapper.findDispatchedHistId(shipmentId), desc, targets.getFirst().shipmentWaybillId, now);

        // 요청 다시 판정 (DC-185 A)
        Set<Long> touched = new TreeSet<>(lines.stream().map(l -> l.shipmentRequestId).toList());
        List<Long> ready = new ArrayList<>();
        for (ShipmentRequestRow r : reqs) {
            if (!touched.contains(r.shipmentRequestId)) continue;
            List<ShipmentRequestItemRow> its = mapper.findRequestItems(List.of(r.shipmentRequestId));
            String next = its.stream().anyMatch(i -> i.shippedQty > 0) ? "PARTIALLY_SHIPPED" : "WAREHOUSE_WORKING";
            if (!next.equals(r.shipmentRequestStatusCd)) work.transition(r, next, "DISPATCH_VOIDED", desc, shipmentId, now);
            if (cancelWork && "WAREHOUSE_WORKING".equals(next) && its.stream().allMatch(i -> i.packedTotalQty == 0)) {
                work.transition(r, "READY", "WAREHOUSE_WORK_CANCELED", desc, shipmentId, now);
                ready.add(r.shipmentRequestId);
            }
        }

        // 주문: 재발송 줄은 주문 상품 상태·일시를 건드리지 않는다 (IM-136 A)
        correctOrders(byOrder, lines, desc, now);
        notices.dispatchVoided(shipmentId, orderOf(byOrder, all), ids.iterator().next(), targets.stream().map(w -> w.trackingNo).toList(), remaining);
        return new VoidResult(shipmentId, s.shipmentStatusCd, List.copyOf(ids), ready);
    }

    /** 되돌릴 박스를 잠그고 확인한다: 배송 완료 입력·미수령 확정·재발송이 없는 송장만 (IM-822 A) */
    private List<ShipmentWaybillRow> targets(ShipmentRow s, Set<Long> chosen) {
        List<ShipmentWaybillRow> valid = mapper.findValidWaybills(s.shipmentId);
        Set<Long> validIds = new TreeSet<>(valid.stream().map(w -> w.shipmentWaybillId).toList());
        if (!validIds.containsAll(chosen)) throw conflict("이 출고의 유효한 송장이 아닌 박스가 있습니다.");
        List<ShipmentWaybillRow> out = new ArrayList<>();
        for (Long id : chosen.isEmpty() ? validIds : chosen) {
            ShipmentWaybillRow w = mapper.lockWaybill(id);
            if (!"WAYBILL_ISSUED".equals(w.shipmentWaybillStatusCd))
                throw conflict("배송 완료로 넣었거나 이미 움직인 박스는 되돌릴 수 없습니다. 운송장 " + w.trackingNo + " (" + w.shipmentWaybillStatusCd + ")");
            if (mapper.lockWaybillShortageLines(id).stream().anyMatch(l -> l.confirmedShortageQty > 0 || l.confirmedDamagedQty > 0) || mapper.countMissingReships(id) > 0)
                throw conflict("미수령 확정이나 재발송이 있는 박스는 되돌릴 수 없습니다. 운송장 " + w.trackingNo);
            out.add(w);
        }
        return out;
    }

    // ---------------------------------------------------------------- 출고 일시 정정 (IM-828 A)

    /** 실제로 떠난 시각으로 고친다. 송장 발급 뒤부터 지금까지, 배송 완료된 박스가 없을 때만 */
    @Transactional
    public void correctShippedAt(long shipmentId, LocalDateTime shippedAt, String reasonDesc) {
        requireAdmin();
        String desc = WarehouseUndoService.reason(reasonDesc);
        LocalDateTime now = now();
        if (shippedAt == null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "출고 일시를 넣어야 합니다.");
        LocalDateTime at = shippedAt.truncatedTo(ChronoUnit.MICROS);
        if (mapper.findShipment(shipmentId) == null) throw new BusinessException(ErrorCode.SHIPMENT_NOT_FOUND, "출고가 없습니다. " + shipmentId);
        List<Long> requestIds = mapper.findShipmentRequestIds(shipmentId);
        TreeMap<Long, OrderShipmentOrder> byOrder = work.lockOrdersOf(requestIds);
        mapper.lockRequests(requestIds);
        ShipmentRow s = lockShipped(shipmentId);
        if (s.deliveredWaybillCnt > 0) throw conflict("배송 완료된 박스가 있는 출고는 출고 일시를 고칠 수 없습니다.");
        LocalDateTime issued = mapper.findValidWaybills(shipmentId).stream().map(w -> w.waybillIssuedAt).max(Comparator.naturalOrder()).orElseThrow();
        if (at.isBefore(issued) || at.isAfter(now))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "출고 일시는 송장 발급 " + issued + " 이후, 지금 이전이어야 합니다.");
        LocalDateTime firstEvent = mapper.findFirstCourierEventAt(shipmentId);
        if (firstEvent != null && at.isAfter(firstEvent))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "출고 일시는 택배사의 첫 기록 " + firstEvent + "보다 늦을 수 없습니다.");
        if (at.equals(s.shippedAt)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "지금 출고 일시와 같습니다.");
        s.shippedAt = at;
        update(s, s.shipmentStatusCd);
        history.dispatchCorrection(s, s.shipmentStatusCd, "CORRECTION", mapper.findDispatchedHistId(shipmentId), desc, null, at);
        mapper.setExpectedDeliveryDt(shipmentId, work.expectedDeliveryDt(at.toLocalDate(), s.remoteAreaCd), new ShipmentRow());
        correctOrders(byOrder, mapper.findShipmentLines(shipmentId), desc, now);
    }

    // ---------------------------------------------------------------- 공통

    private void correctOrders(Map<Long, OrderShipmentOrder> byOrder, List<ShipmentLine> lines, String desc, LocalDateTime now) {
        Map<Long, Map<Long, LocalDateTime>> first = new TreeMap<>();
        for (ShipmentLine l : lines)
            if ("ORDER".equals(l.shipmentRequestReasonCd) && l.orderItemId != null)
                first.computeIfAbsent(l.orderId, k -> new TreeMap<>()).put(l.orderItemId, mapper.findFirstShippedAt(l.orderItemId));
        first.forEach((orderId, m) -> orders.correctShippedAt(byOrder.get(orderId), orders.lockItems(orderId), m, desc, now));
    }

    private static List<OrderShipmentOrder> orderOf(Map<Long, OrderShipmentOrder> byOrder, List<ShipmentLine> lines) {
        return new TreeSet<>(lines.stream().map(l -> l.orderId).filter(Objects::nonNull).toList()).stream().map(byOrder::get).toList();
    }

    private ShipmentRow lockShipped(long shipmentId) {
        ShipmentRow s = mapper.lockShipment(shipmentId);
        if (s == null) throw new BusinessException(ErrorCode.SHIPMENT_NOT_FOUND, "출고가 없습니다. " + shipmentId);
        // 배송 중(IN_TRANSIT)도 받는다: 한 박스만 집화된 출고에서 남은 박스는 되돌릴 수 있다 (DC-119 A). 집화된 박스는 targets()가 막는다
        if (!Set.of("SHIPPED", "IN_TRANSIT", "PARTIALLY_DELIVERED").contains(s.shipmentStatusCd))
            throw conflict("출발한 출고만 고칠 수 있습니다. 지금 " + s.shipmentStatusCd);
        return s;
    }

    private void update(ShipmentRow s, String before) {
        s.expectStatusCd = before;
        s.expectRowVer = s.rowVer;
        if (mapper.updateShipment(s) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고가 다른 처리에서 바뀌었습니다.");
        s.rowVer++;
    }

    private void update(ShipmentWaybillRow w, String status) {
        w.expectStatusCd = w.shipmentWaybillStatusCd;
        w.expectRowVer = w.rowVer;
        w.shipmentWaybillStatusCd = status;
        if (mapper.updateWaybillDelivery(w) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "운송장이 다른 처리에서 바뀌었습니다.");
        w.rowVer++;
    }

    private static BusinessException conflict(String message) {
        return new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, message);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static void requireAdmin() {
        Actor a = ActorContext.current();
        if (a.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "창고 작업은 관리자만 할 수 있습니다.");
    }
}
