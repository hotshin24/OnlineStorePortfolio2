package com.shop.delivery.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.domain.ShipmentLine;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.domain.ShipmentWaybillRow;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.service.OrderShipmentSupport;
import com.shop.order.service.OrderShipmentSupport.DeliveryJudgment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 1차 배송 완료 (IM-101 A). 택배사 추적 이벤트가 없는 1차에는 관리자가 운송장 배송 완료를 직접 넣는다 (DC-70 A, 전이표 WAYBILL_ISSUED → DELIVERED).
 * 관리자 인증 전이라 HTTP API 없이 서비스만 두고, 행위자가 관리자가 아니면 403 (IM-102 A). 운송장 1건 = 호출 1번 = 트랜잭션 1개 (IM-103 A).
 * <ul>
 *   <li>잠그는 순서: 운송장에 담긴 주문 행(ID 순) → 주문 상품 상세(주문마다 ID 순) → 출고 → 운송장 (주문 → 주문 상품 상세 → 배송, DC-159 A).
 *       격리 수준은 READ COMMITTED: 같은 출고의 다른 박스를 앞 트랜잭션이 넣고 커밋했으면, 잠금 뒤의 판정 조회(잠그지 않는 읽기)가 그 결과를 봐야 한다
 *       (REPEATABLE READ면 첫 읽기 때 스냅샷이라 못 봄, 결품 처리와 같은 이유).</li>
 *   <li>출고: 운송장 수 캐시와 상태(일부 배송 완료 / 배송 완료, 1차는 반송·분실 없음)를 같은 트랜잭션에서 다시 계산하고,
 *       상태가 바뀔 때만 출고 이력 1행(ADMIN_ACTION, 문구 = 수기 확인 근거, 원인 운송장) (DC-116 A, IM-107 A).</li>
 *   <li>주문: 담긴 주문 상품마다 배송 완료를 판정해 닿으면 배송 완료, 이력 계기 ADMIN_ENTRY (IM-105 A, IM-108 A).</li>
 *   <li>되돌림: 직전 상태(1차 송장 발번)로만. 담긴 주문 상품 중 구매 확정이 있으면 되돌리지 않고 운송장 예외 수동 처리 OTHER로 올린다
 *       (DC-188 A, IM-109 A).</li>
 * </ul>
 */
@Service
public class DeliveryCompletionService {

    /** 처리 결과. done = false이면 blockedReasonCd = PURCHASE_CONFIRMED (되돌리지 않고 예외 수동 처리로 올림) */
    public record CompletionResult(boolean done, String blockedReasonCd, String shipmentWaybillStatusCd, String shipmentStatusCd,
                                   List<Long> changedOrderItemIds) {}

    /** 확인 근거·사유 문구 최대 글자 수 (MANUAL_DELIVERY_BASIS_CN·STATUS_CHANGE_REASON_CN VARCHAR(167)) */
    private static final int DESC_MAX = 167;

    private final DeliveryNotices notices;
    private final DeliveryMapper mapper;
    private final DeliveryHistory history;
    private final DeliveryJudge judge;
    private final OrderShipmentSupport orders;
    private final Clock clock;

    public DeliveryCompletionService(DeliveryMapper mapper, DeliveryHistory history, DeliveryJudge judge, OrderShipmentSupport orders, Clock clock, DeliveryNotices notices) {
        this.notices = notices;
        this.mapper = mapper;
        this.history = history;
        this.judge = judge;
        this.orders = orders;
        this.clock = clock;
    }

    private static long requireAdmin() {
        Actor a = ActorContext.current();
        if (a.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "배송 완료 입력은 관리자만 할 수 있습니다.");
        return Long.parseLong(a.id());
    }

    private static String desc(String s, String what) {
        String t = s == null ? "" : s.strip();
        if (t.isEmpty()) throw new BusinessException(ErrorCode.DELIVERY_INPUT_INVALID, what + "을 적어야 합니다.");
        if (t.codePointCount(0, t.length()) > DESC_MAX)
            throw new BusinessException(ErrorCode.DELIVERY_INPUT_INVALID, what + "은 " + DESC_MAX + "자 이하입니다.");
        return t;
    }

    /** 운송장에 담긴 주문들과 그 주문 상품을 잠근다. 결과는 주문 ID 순 */
    private record Locked(TreeMap<Long, OrderShipmentOrder> orders, Map<Long, List<OrderShipmentItem>> items, ShipmentRow shipment,
                          ShipmentWaybillRow waybill, List<ShipmentLine> lines) {}

    private Locked lock(long waybillId) {
        ShipmentWaybillRow w0 = mapper.findWaybill(waybillId);
        if (w0 == null) throw new BusinessException(ErrorCode.WAYBILL_NOT_FOUND, "운송장이 없습니다. " + waybillId);
        List<ShipmentLine> lines = mapper.findWaybillOrderLines(waybillId);
        TreeMap<Long, OrderShipmentOrder> os = new TreeMap<>();
        Map<Long, List<OrderShipmentItem>> items = new HashMap<>();
        for (Long orderId : new TreeSet<>(lines.stream().map(l -> l.orderId).toList())) os.put(orderId, orders.lockOrder(orderId));
        for (Long orderId : os.keySet()) items.put(orderId, orders.lockItems(orderId));
        ShipmentRow s = mapper.lockShipment(w0.shipmentId);
        ShipmentWaybillRow w = mapper.lockWaybill(waybillId);
        return new Locked(os, items, s, w, lines);
    }

    // ---------------------------------------------------------------- 수기 배송 완료 입력

    /**
     * @param deliveredAt 실제 배달 시각. 그 출고의 출고 일시 이상, 입력 시각 이하 (IM-104 A)
     * @param basisDesc   무엇을 보고 확인했는지 (예: 택배사 조회 화면 10:00 문 앞 배달)
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CompletionResult markDelivered(long waybillId, LocalDateTime deliveredAt, String basisDesc) {
        long adminId = requireAdmin();
        String basis = desc(basisDesc, "수기 배송 완료 확인 근거");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (deliveredAt == null) throw new BusinessException(ErrorCode.DELIVERY_INPUT_INVALID, "배송 완료 일시를 넣어야 합니다.");
        LocalDateTime at = deliveredAt.truncatedTo(ChronoUnit.MICROS);
        Locked k = lock(waybillId);
        ShipmentRow s = k.shipment();
        ShipmentWaybillRow w = k.waybill();
        if (!"WAYBILL_ISSUED".equals(w.shipmentWaybillStatusCd))
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "송장 발번 상태인 운송장만 배송 완료로 넣을 수 있습니다. 지금 " + w.shipmentWaybillStatusCd);
        if (!Set.of("SHIPPED", "PARTIALLY_DELIVERED").contains(s.shipmentStatusCd))
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "출발한 출고의 운송장만 배송 완료로 넣을 수 있습니다. 출고 상태 " + s.shipmentStatusCd);
        if (at.isBefore(s.shippedAt) || at.isAfter(now))
            throw new BusinessException(ErrorCode.DELIVERY_INPUT_INVALID, "배송 완료 일시는 출고 일시 " + s.shippedAt + " 이후, 지금 이전이어야 합니다.");

        // 운송장
        w.expectStatusCd = w.shipmentWaybillStatusCd;
        w.expectRowVer = w.rowVer;
        w.shipmentWaybillStatusCd = "DELIVERED";
        // 출고 확정 무효를 하다 끝내지 못한 송장이라도 실제로 배달됐으면 그 예외는 풀린 것이다 (구현 IM-822 A)
        if (w.carrierCancelOpen()) w.manualCheckResolvedAt = now;
        w.deliveredAt = at;
        w.manualDeliveryBasisCn = basis;
        w.manualDeliveryInputAt = now;
        w.manualDeliveryInputByAdminUserId = adminId;
        if (mapper.updateWaybillDelivery(w) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "운송장이 다른 처리에서 바뀌었습니다.");

        // 출고
        String before = s.shipmentStatusCd;
        s.deliveredWaybillCnt++;
        recompute(s, now);
        writeShipment(s, before);
        if (!before.equals(s.shipmentStatusCd)) history.shipmentByAdmin(s, before, basis, waybillId, now);

        // 주문 상품 (IM-105 A)
        List<Long> changed = new ArrayList<>();
        for (Map.Entry<Long, OrderShipmentOrder> e : k.orders().entrySet()) {
            List<OrderShipmentItem> items = k.items().get(e.getKey());
            for (Long orderItemId : orderItemIds(k.lines(), e.getKey())) {
                OrderShipmentItem it = items.stream().filter(i -> i.orderItemId == orderItemId).findFirst().orElseThrow();
                if (!"SHIPPED".equals(it.orderItemStatusCd)) continue;   // 이미 배송 완료(다른 박스로 다 받음)·취소 등
                Optional<DeliveryJudgment> j = judge.judge(orderItemId, OrderShipmentSupport.requiredQty(it), "ADMIN_ENTRY");
                if (j.isEmpty()) continue;   // 다른 박스가 아직 남음
                orders.markDelivered(e.getValue(), items, orderItemId, j.get(), null, null, null,
                        "관리자 배송 완료 입력 (운송장 ID " + waybillId + ")", now);
                changed.add(orderItemId);
            }
        }
        // 배송 완료 안내 (구현 IM-260 A): 운송장마다 1건, 되돌린 뒤 다시 넣어도 같은 키라 다시 보내지 않음
        notices.delivered(waybillId, k.orders().values(), w.trackingNo, at);
        orders.itemsChanged(k.lines().stream().map(l -> l.orderItemId).filter(java.util.Objects::nonNull).toList(), now);
        return new CompletionResult(true, null, w.shipmentWaybillStatusCd, s.shipmentStatusCd, changed);
    }

    // ---------------------------------------------------------------- 배송 완료 되돌림 (IM-109 A)

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CompletionResult revertDelivered(long waybillId, String reasonDesc) {
        requireAdmin();
        String reason = desc(reasonDesc, "되돌림 사유");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        Locked k = lock(waybillId);
        ShipmentRow s = k.shipment();
        ShipmentWaybillRow w = k.waybill();
        if (!"DELIVERED".equals(w.shipmentWaybillStatusCd))
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "배송 완료인 운송장만 되돌릴 수 있습니다. 지금 " + w.shipmentWaybillStatusCd);

        // ① 구매 확정된 주문 상품이 있으면 되돌리지 않고 운송장 예외 수동 처리로 올린다
        boolean confirmed = k.orders().keySet().stream().anyMatch(orderId -> {
            Set<Long> ids = new HashSet<>(orderItemIds(k.lines(), orderId));
            return k.items().get(orderId).stream().anyMatch(i -> ids.contains(i.orderItemId) && "PURCHASE_CONFIRMED".equals(i.orderItemStatusCd));
        });
        if (confirmed) {
            if (w.manualCheckFlaggedAt == null || w.manualCheckResolvedAt != null) {
                w.expectStatusCd = w.shipmentWaybillStatusCd;
                w.expectRowVer = w.rowVer;
                w.shipmentWaybillManualCheckReasonCd = "OTHER";
                w.manualCheckFlaggedAt = now;
                w.manualCheckResolvedAt = null;
                if (mapper.updateWaybillDelivery(w) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "운송장이 다른 처리에서 바뀌었습니다.");
            }
            return new CompletionResult(false, "PURCHASE_CONFIRMED", w.shipmentWaybillStatusCd, s.shipmentStatusCd, List.of());
        }

        // ② 운송장: 직전 상태(1차 송장 발번), 배송 완료 일시·수기 3칸 비움
        w.expectStatusCd = w.shipmentWaybillStatusCd;
        w.expectRowVer = w.rowVer;
        w.shipmentWaybillStatusCd = "WAYBILL_ISSUED";
        w.deliveredAt = null;
        w.manualDeliveryBasisCn = null;
        w.manualDeliveryInputAt = null;
        w.manualDeliveryInputByAdminUserId = null;
        if (mapper.updateWaybillDelivery(w) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "운송장이 다른 처리에서 바뀌었습니다.");

        // ③ 출고: 수·상태 다시 계산, 정정 행
        String before = s.shipmentStatusCd;
        Long lastHist = mapper.findLastShipmentHistId(s.shipmentId);
        s.deliveredWaybillCnt--;
        recompute(s, now);
        writeShipment(s, before);
        history.shipmentCorrection(s, before, lastHist, reason, waybillId, now);

        // ④ 주문 상품: 다시 판정해 필요 수량에 못 미치면 배송 완료 → 출고 정정
        List<Long> changed = new ArrayList<>();
        for (Map.Entry<Long, OrderShipmentOrder> e : k.orders().entrySet()) {
            List<OrderShipmentItem> items = k.items().get(e.getKey());
            for (Long orderItemId : orderItemIds(k.lines(), e.getKey())) {
                OrderShipmentItem it = items.stream().filter(i -> i.orderItemId == orderItemId).findFirst().orElseThrow();
                if (!"DELIVERED".equals(it.orderItemStatusCd)) continue;
                if (judge.judge(orderItemId, OrderShipmentSupport.requiredQty(it), "ADMIN_ENTRY").isPresent()) continue;   // 다른 박스로 여전히 다 받음
                orders.revertDelivered(e.getValue(), items, orderItemId, "배송 완료 입력 오류 정정 (운송장 ID " + waybillId + "): " + reason, now);
                changed.add(orderItemId);
            }
        }
        orders.itemsChanged(k.lines().stream().map(l -> l.orderItemId).filter(java.util.Objects::nonNull).toList(), now);
        return new CompletionResult(true, null, w.shipmentWaybillStatusCd, s.shipmentStatusCd, changed);
    }

    // ----------------------------------------------------------------

    /** 1차 출고 상태: 유효 운송장이 모두 배송 완료 → 배송 완료(종결), 일부 → 일부 배송 완료, 없으면 출고 (DC-116 A) */
    void recompute(ShipmentRow s, LocalDateTime now) {
        String next = s.deliveredWaybillCnt == s.validWaybillCnt && s.validWaybillCnt > 0 ? "DELIVERED"
                : s.deliveredWaybillCnt > 0 ? "PARTIALLY_DELIVERED" : "SHIPPED";
        if (!next.equals(s.shipmentStatusCd)) s.statusChangedAt = now;
        s.shipmentStatusCd = next;
        if ("DELIVERED".equals(next)) {
            s.deliveredAt = mapper.findMaxDeliveredAt(s.shipmentId);   // 마지막 운송장의 배송 완료 일시 (같은 트랜잭션에서 고친 운송장 포함)
            if (s.closedAt == null) s.closedAt = now;
        } else {
            s.deliveredAt = null;
            s.closedAt = null;
        }
    }

    private void writeShipment(ShipmentRow s, String before) {
        s.expectStatusCd = before;
        s.expectRowVer = s.rowVer;
        if (mapper.updateShipment(s) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고가 다른 처리에서 바뀌었습니다.");
        s.rowVer++;
        mapper.setNonOrderRetention(s.shipmentId);   // 비주문 출고만: 배송 완료일 + 1년 (DC-41 A)
    }

    private static List<Long> orderItemIds(List<ShipmentLine> lines, long orderId) {
        return lines.stream().filter(l -> l.orderId == orderId).map(l -> l.orderItemId).distinct().sorted().toList();
    }
}
