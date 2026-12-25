package com.shop.delivery.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.DeliveryPolicy;
import com.shop.delivery.domain.*;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.inventory.service.StockCommitmentService;
import com.shop.inventory.service.StockCommitmentService.DirectLine;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.service.OrderShipmentSupport;
import com.shop.order.service.OrderShipmentSupport.DeliveryJudgment;
import com.shop.order.service.OrderShipmentSupport.ShortageBasis;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 1차 미수령·훼손 확정과 출고 누락 재발송 (IM-126 A). HTTP는 관리자 창고 API가 연다 (IM-137 A).
 * <ul>
 *   <li>확정은 배송 완료 운송장에만 (IM-127 A). 운송장 1개 = 요청 1개 = 트랜잭션 1개이고 여러 줄을 함께 고친다 (IM-132 A).
 *       잠금은 주문(ID 순) → 주문 상품 상세(ID 순) → 출고 → 운송장 → 운송장 상품 (DC-159 A, 주문 OC-301 A), 격리 수준 READ COMMITTED (IM-103 A와 같은 이유).</li>
 *   <li>다시 확정은 덮어쓰기, 고치기 전 값은 직전 확정 미수령 (DC-73 B, DC-162 A). 0개(누락 없음) 종결도 받는다.
 *       이미 재발송한 수량보다 작게 줄이면 409 (IM-129 A). 운송 중 원인도 받되 사고 연결은 2차라 비워 둔다 (IM-128 A).</li>
 *   <li>같은 트랜잭션에서 담긴 주문 상품을 다시 판정한다 (IM-130 A): 모자라면 배송 완료 → 출고 정정(RECEIPT_SHORTAGE),
 *       줄어 필요 수량을 채우면 출고 → 배송 완료(SHORTAGE_QTY_DECREASED). 처리 시각 하나를 운송장 상품 확정 일시·이력 기록 일시·확정 일시 사본에 넣는다 (DC-163 A).
 *       구매 확정된 주문 상품이면 상태를 두고 운송장을 예외 수동 처리 SHORTAGE_AFTER_PURCHASE_CONFIRM으로 올린다 (IM-131 A, DC-152 A).</li>
 *   <li>출고 누락 재발송은 확정과 따로 요청한다 (IM-133 A). 키 MISSING:{운송장 ID}:{순번}, 순번 = 그 운송장 원인 재발송 요청 수 + 1(운송장 행 잠금 뒤).
 *       재고는 출고 요청 상품 대상으로 출고 센터에서 바로 할당 (IM-134 A), 요청 값은 IM-135 A. 출발·배송 완료는 기존 창고 흐름 (IM-136 A).</li>
 * </ul>
 */
@Service
public class WaybillShortageService {

    private static final Set<String> SHORTAGE_CAUSES = Set.of("WAREHOUSE_OMISSION", "COURIER_PARTIAL_LOSS", "NO_SHORTAGE");
    private static final Set<String> DAMAGE_CAUSES = Set.of("COURIER_DAMAGE", "PACKING_DAMAGE", "OTHER");
    private static final Set<String> RESHIP_ITEM_STATES = Set.of("SHIPPED", "DELIVERED", "PURCHASE_CONFIRMED");
    private static final int DESC_MAX = 167;

    /** 확정할 줄: 요청 상품, 미수령 수량·원인, 훼손 수량·원인(0이면 NULL) */
    public record ShortageInput(long shipmentRequestItemId, int shortageQty, String shortageCauseCd, int confirmedDamagedQty, String damageCauseCd) {}

    public record LineResult(long shipmentRequestItemId, int previousConfirmedShortageQty, int confirmedShortageQty, int confirmedDamagedQty) {}

    /** outcomeCd: REVERTED(배송 완료 → 출고) / RESTORED(출고 → 배송 완료) / UNCHANGED / PURCHASE_CONFIRMED_FLAGGED */
    public record ItemOutcome(long orderItemId, String beforeStatusCd, String afterStatusCd, String outcomeCd) {}

    public record ConfirmResult(List<LineResult> lines, List<ItemOutcome> orderItems, boolean manualCheckFlagged) {}

    /** rowVer: 화면에서 본 운송장 상품의 행 버전. 같은 재발송 요청이 다시 오면 첫 요청이 버전을 올려 두어 거절된다 (STB-94). null이면 보지 않는다 */
    public record ReshipInput(long shipmentRequestItemId, int qty, Long rowVer) {
        public ReshipInput(long shipmentRequestItemId, int qty) { this(shipmentRequestItemId, qty, null); }
    }

    public record ReshipResult(long shipmentRequestId, String shipmentRequestKeyVal, String shipmentRequestStatusCd,
                               LocalDate internalShipTargetDt, List<Long> shipmentRequestItemIds) {}

    private final DeliveryMapper mapper;
    private final DeliveryHistory history;
    private final DeliveryJudge judge;
    private final OrderShipmentSupport orders;
    private final StockCommitmentService commitments;
    private final DeliveryPolicy policy;
    private final Clock clock;

    private final BusinessCalendar calendar;

    public WaybillShortageService(DeliveryMapper mapper, DeliveryHistory history, DeliveryJudge judge, OrderShipmentSupport orders,
                                  StockCommitmentService commitments, DeliveryPolicy policy, Clock clock,
                                  BusinessCalendar calendar) {
        this.calendar = calendar;
        this.mapper = mapper;
        this.history = history;
        this.judge = judge;
        this.orders = orders;
        this.commitments = commitments;
        this.policy = policy;
        this.clock = clock;
    }

    private static long requireAdmin() {
        Actor a = ActorContext.current();
        if (a.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "미수령 확정·재발송은 관리자만 할 수 있습니다.");
        return Long.parseLong(a.id());
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.SHORTAGE_INPUT_INVALID, m);
    }

    /** 운송장에 담긴 주문 행·주문 상품 상세 → 출고 → 운송장 → 운송장 상품 줄 순으로 잠근 결과 */
    private record Locked(TreeMap<Long, OrderShipmentOrder> orders, Map<Long, List<OrderShipmentItem>> items, ShipmentRow shipment,
                          ShipmentWaybillRow waybill, Map<Long, WaybillShortageLine> lines) {}

    private Locked lock(long waybillId) {
        ShipmentWaybillRow w0 = mapper.findWaybill(waybillId);
        if (w0 == null) throw new BusinessException(ErrorCode.WAYBILL_NOT_FOUND, "운송장이 없습니다. " + waybillId);
        TreeSet<Long> orderIds = new TreeSet<>(mapper.findWaybillOrderLines(waybillId).stream().map(l -> l.orderId).toList());
        TreeMap<Long, OrderShipmentOrder> os = new TreeMap<>();
        Map<Long, List<OrderShipmentItem>> items = new HashMap<>();
        for (Long id : orderIds) os.put(id, orders.lockOrder(id));
        for (Long id : orderIds) items.put(id, orders.lockItems(id));
        ShipmentRow s = mapper.lockShipment(w0.shipmentId);
        ShipmentWaybillRow w = mapper.lockWaybill(waybillId);
        Map<Long, WaybillShortageLine> lines = new LinkedHashMap<>();
        for (WaybillShortageLine l : mapper.lockWaybillShortageLines(waybillId)) lines.put(l.shipmentRequestItemId, l);
        return new Locked(os, items, s, w, lines);
    }

    // ---------------------------------------------------------------- 미수령·훼손 확정 (IM-127~IM-132)

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ConfirmResult confirm(long waybillId, List<ShortageInput> inputs, String basisDesc) {
        long adminId = requireAdmin();
        String basis = basisDesc == null ? "" : basisDesc.strip();
        if (basis.isEmpty() || basis.codePointCount(0, basis.length()) > DESC_MAX)
            throw invalid("확정 근거는 1~" + DESC_MAX + "자로 적어야 합니다.");
        if (inputs == null || inputs.isEmpty()) throw invalid("확정할 줄이 없습니다.");
        if (inputs.stream().map(ShortageInput::shipmentRequestItemId).distinct().count() != inputs.size()) throw invalid("같은 줄이 두 번 있습니다.");
        for (ShortageInput in : inputs) checkInput(in);
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);

        Locked k = lock(waybillId);
        ShipmentWaybillRow w = k.waybill();
        if (!"DELIVERED".equals(w.shipmentWaybillStatusCd))
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "배송 완료인 운송장에만 미수령을 확정합니다. 지금 " + w.shipmentWaybillStatusCd);

        // ① 운송장 상품 줄
        List<LineResult> lineResults = new ArrayList<>();
        Map<Long, Integer> deltaByLine = new LinkedHashMap<>();
        for (ShortageInput in : inputs) {
            WaybillShortageLine l = k.lines().get(in.shipmentRequestItemId());
            if (l == null) throw invalid("운송장 " + waybillId + "에 요청 상품 " + in.shipmentRequestItemId() + " 줄이 없습니다.");
            if (in.shortageQty() + in.confirmedDamagedQty() > l.packedQty)
                throw invalid("요청 상품 " + l.shipmentRequestItemId + "의 미수령 + 훼손이 담은 수량 " + l.packedQty + "을 넘습니다.");
            if (in.shortageQty() < l.shortageReshipmentRequestQty || in.shortageQty() < l.shipmentReversedQty || in.confirmedDamagedQty() < l.damageReshipmentRequestQty)
                throw new BusinessException(ErrorCode.SHORTAGE_BELOW_RESHIPPED, "요청 상품 " + l.shipmentRequestItemId + "은 이미 재발송한 수량(미수령 보충 "
                        + l.shortageReshipmentRequestQty + ", 훼손 대체 " + l.damageReshipmentRequestQty + ")보다 작게 확정할 수 없습니다.",
                        Map.of("shortageReshipmentRequestQty", l.shortageReshipmentRequestQty, "damageReshipmentRequestQty", l.damageReshipmentRequestQty));
            if (l.shortageReshipmentRequestQty > 0 && !"WAREHOUSE_OMISSION".equals(in.shortageCauseCd()))
                throw new BusinessException(ErrorCode.SHORTAGE_BELOW_RESHIPPED,
                        "출고 누락 재발송이 있는 줄의 원인은 창고 포장 누락으로 두어야 합니다. 요청 상품 " + l.shipmentRequestItemId);
            int prev = l.confirmedShortageQty;
            l.expectRowVer = l.rowVer;
            l.previousConfirmedShortageQty = prev;
            l.confirmedShortageQty = in.shortageQty();
            l.confirmedDamagedQty = in.confirmedDamagedQty();
            l.shortageCauseCd = in.shortageCauseCd();
            l.damageCauseCd = in.confirmedDamagedQty() == 0 ? null : in.damageCauseCd();
            l.shortageDamageConfirmedAt = now;
            l.shortageDamageConfirmedByAdminUserId = adminId;
            l.shortageDamageConfirmationBasisCn = basis;
            if (mapper.updateWaybillShortage(l) == 0)
                throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "운송장 상품 (" + waybillId + ", " + l.shipmentRequestItemId + ")이 다른 처리에서 바뀌었습니다.");
            l.rowVer++;
            deltaByLine.put(l.shipmentRequestItemId, in.shortageQty() - prev);
            lineResults.add(new LineResult(l.shipmentRequestItemId, prev, l.confirmedShortageQty, l.confirmedDamagedQty));
        }

        // ② 주문 상품 다시 판정 (IM-130 A, IM-131 A)
        List<ItemOutcome> outcomes = new ArrayList<>();
        boolean flag = false;
        for (Map.Entry<Long, OrderShipmentOrder> e : k.orders().entrySet()) {
            List<OrderShipmentItem> items = k.items().get(e.getKey());
            Map<Long, List<WaybillShortageLine>> byItem = new TreeMap<>();
            for (WaybillShortageLine l : k.lines().values())
                if (deltaByLine.containsKey(l.shipmentRequestItemId) && l.orderItemId != null && Objects.equals(l.orderId, e.getKey()))
                    byItem.computeIfAbsent(l.orderItemId, x -> new ArrayList<>()).add(l);
            for (Map.Entry<Long, List<WaybillShortageLine>> b : byItem.entrySet()) {
                long orderItemId = b.getKey();
                OrderShipmentItem it = items.stream().filter(i -> i.orderItemId == orderItemId).findFirst().orElseThrow();
                String before = it.orderItemStatusCd;
                // 근거 줄: 늘어난 줄 중 가장 많이 늘어난 줄 / 줄어든 줄 중 가장 많이 줄어든 줄 (같으면 요청 상품 ID 순)
                WaybillShortageLine up = b.getValue().stream().filter(l -> deltaByLine.get(l.shipmentRequestItemId) > 0)
                        .max(Comparator.comparingInt((WaybillShortageLine l) -> deltaByLine.get(l.shipmentRequestItemId))
                                .thenComparing(l -> -l.shipmentRequestItemId)).orElse(null);
                WaybillShortageLine down = b.getValue().stream().filter(l -> deltaByLine.get(l.shipmentRequestItemId) < 0)
                        .min(Comparator.comparingInt((WaybillShortageLine l) -> deltaByLine.get(l.shipmentRequestItemId))
                                .thenComparing(l -> l.shipmentRequestItemId)).orElse(null);
                String outcome = "UNCHANGED";
                switch (before) {
                    case "DELIVERED" -> {
                        if (up != null && judge.judge(orderItemId, OrderShipmentSupport.requiredQty(it), "ADMIN_ENTRY").isEmpty()) {
                            orders.revertForShortage(e.getValue(), items, orderItemId,
                                    new ShortageBasis(waybillId, up.shipmentRequestItemId, now, deltaByLine.get(up.shipmentRequestItemId)),
                                    "미수령 확정 (운송장 ID " + waybillId + "): " + basis);
                            outcome = "REVERTED";
                        }
                    }
                    case "SHIPPED" -> {
                        if (down != null) {
                            Optional<DeliveryJudgment> j = judge.judge(orderItemId, OrderShipmentSupport.requiredQty(it), "SHORTAGE_QTY_DECREASED");
                            if (j.isPresent()) {
                                orders.markDeliveredAfterShortageDecrease(e.getValue(), items, orderItemId, j.get(),
                                        new ShortageBasis(waybillId, down.shipmentRequestItemId, now, deltaByLine.get(down.shipmentRequestItemId)),
                                        "미수령 재확정으로 다시 판정 (운송장 ID " + waybillId + "): " + basis, now);
                                outcome = "RESTORED";
                            }
                        }
                    }
                    case "PURCHASE_CONFIRMED" -> {
                        if (up != null) {
                            flag = true;
                            outcome = "PURCHASE_CONFIRMED_FLAGGED";
                        }
                    }
                    default -> { }
                }
                outcomes.add(new ItemOutcome(orderItemId, before, it.orderItemStatusCd, outcome));
            }
        }

        // ③ 구매 확정 뒤 미수령: 운송장 예외 수동 처리 (이미 열려 있으면 그대로)
        if (flag && (w.manualCheckFlaggedAt == null || w.manualCheckResolvedAt != null)) {
            w.expectStatusCd = w.shipmentWaybillStatusCd;
            w.expectRowVer = w.rowVer;
            w.shipmentWaybillManualCheckReasonCd = "SHORTAGE_AFTER_PURCHASE_CONFIRM";
            w.manualCheckFlaggedAt = now;
            w.manualCheckResolvedAt = null;
            if (mapper.updateWaybillDelivery(w) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "운송장이 다른 처리에서 바뀌었습니다.");
        }
        orders.itemsChanged(outcomes.stream().map(ItemOutcome::orderItemId).toList(), now);
        return new ConfirmResult(lineResults, outcomes, flag);
    }

    private static void checkInput(ShortageInput in) {
        if (in.shortageQty() < 0 || in.confirmedDamagedQty() < 0) throw invalid("미수령·훼손 수량은 0 이상입니다.");
        if (in.shortageCauseCd() == null || !SHORTAGE_CAUSES.contains(in.shortageCauseCd())) throw invalid("미수령 원인 코드가 잘못됐습니다: " + in.shortageCauseCd());
        if ((in.shortageQty() == 0) != "NO_SHORTAGE".equals(in.shortageCauseCd()))
            throw invalid("미수령 0이면 누락 없음(NO_SHORTAGE), 1 이상이면 창고 포장 누락·운송 중 일부 분실입니다.");
        if (in.confirmedDamagedQty() >= 1 && (in.damageCauseCd() == null || !DAMAGE_CAUSES.contains(in.damageCauseCd())))
            throw invalid("훼손 수량이 있으면 훼손 원인(COURIER_DAMAGE, PACKING_DAMAGE, OTHER)이 필요합니다.");
        if (in.confirmedDamagedQty() == 0 && in.damageCauseCd() != null) throw invalid("훼손 수량이 0이면 훼손 원인을 비웁니다.");
    }

    // ---------------------------------------------------------------- 출고 누락 재발송 (IM-133~IM-136)

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReshipResult requestMissingReship(long waybillId, List<ReshipInput> inputs) {
        requireAdmin();
        if (inputs == null || inputs.isEmpty()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "재발송할 줄이 없습니다.");
        if (inputs.stream().map(ReshipInput::shipmentRequestItemId).distinct().count() != inputs.size())
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "같은 줄이 두 번 있습니다.");
        if (inputs.stream().anyMatch(i -> i.qty() < 1)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "재발송 수량은 1 이상입니다.");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);

        Locked k = lock(waybillId);
        if (!"DELIVERED".equals(k.waybill().shipmentWaybillStatusCd))
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "배송 완료 운송장의 미수령만 재발송합니다. 지금 " + k.waybill().shipmentWaybillStatusCd);
        Long orderId = null;
        List<WaybillShortageLine> picked = new ArrayList<>();
        for (ReshipInput in : inputs) {
            WaybillShortageLine l = k.lines().get(in.shipmentRequestItemId());
            if (l == null || l.orderItemId == null)
                throw new BusinessException(ErrorCode.INVALID_REQUEST, "운송장 " + waybillId + "에 주문 상품 줄 " + in.shipmentRequestItemId() + "이 없습니다.");
            if (in.rowVer() != null && in.rowVer() != l.rowVer)
                throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "화면을 연 뒤 이 상품의 수량이 바뀌었습니다. 이미 처리됐는지 다시 열어 확인하세요. 요청 상품 " + l.shipmentRequestItemId);
            if ("COURIER_PARTIAL_LOSS".equals(l.shortageCauseCd))
                throw new BusinessException(ErrorCode.RESHIP_CAUSE_NOT_ALLOWED, "운송 중 일부 분실 줄은 사고 재발송(2차)으로 보냅니다. 요청 상품 " + l.shipmentRequestItemId);
            int left = l.confirmedShortageQty - l.shortageReshipmentRequestQty;
            if (l.shortageDamageConfirmedAt == null || in.qty() > left)
                throw new BusinessException(ErrorCode.RESHIP_QTY_EXCEEDED, "요청 상품 " + l.shipmentRequestItemId + "의 재발송할 수 있는 수량은 " + Math.max(left, 0) + "입니다.",
                        Map.of("availableQty", Math.max(left, 0)));
            if (orderId != null && !orderId.equals(l.orderId))
                throw new BusinessException(ErrorCode.INVALID_REQUEST, "재발송 요청 하나에는 한 주문의 줄만 담습니다.");
            orderId = l.orderId;
            long oid = l.orderId;
            OrderShipmentItem it = k.items().get(oid).stream().filter(i -> i.orderItemId == l.orderItemId).findFirst().orElseThrow();
            if (!RESHIP_ITEM_STATES.contains(it.orderItemStatusCd))
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "주문 상품 " + it.orderItemId + "의 상태가 " + it.orderItemStatusCd + "라 재발송할 수 없습니다.");
            picked.add(l);
        }
        WarehouseRow wh = mapper.findFulfillmentWarehouse();
        if (wh == null) throw new IllegalStateException("사용 중인 출고 센터가 없습니다.");

        // 요청: 키 순번은 운송장 행을 잠근 뒤 센다 (IM-133 A)
        ShipmentRequestRow r = new ShipmentRequestRow();
        r.shipmentRequestReasonCd = "MISSING_ITEM_RESHIPMENT";
        r.shipmentRequestKeyVal = "MISSING:" + waybillId + ":" + (mapper.countMissingReships(waybillId) + 1);
        r.orderId = orderId;
        r.sourceShipmentWaybillId = waybillId;
        r.shipmentRequestStatusCd = "READY";
        r.requestedAt = now;
        r.statusChangedAt = now;
        r.internalShipTargetDt = calendar.plus(now.toLocalDate(), policy.missingReshipTargetDays(), BusinessCalendar.Kind.SHIPPING);   // 출고 작업일 (DC-54 A, IM-544 A)
        r.deliveryServiceTypeCd = "STANDARD";
        r.warehouseId = wh.warehouseId;
        mapper.insertRequest(r);

        List<ShipmentRequestItemRow> rows = new ArrayList<>();
        List<DirectLine> stockLines = new ArrayList<>();
        Map<Long, Integer> qtyOf = new HashMap<>();
        inputs.forEach(i -> qtyOf.put(i.shipmentRequestItemId(), i.qty()));
        for (WaybillShortageLine l : picked) {
            int q = qtyOf.get(l.shipmentRequestItemId);
            ShipmentRequestItemRow ri = new ShipmentRequestItemRow();
            ri.shipmentRequestId = r.shipmentRequestId;
            ri.shipmentRequestReasonCd = "MISSING_ITEM_RESHIPMENT";
            ri.orderItemId = l.orderItemId;
            ri.originalShipmentWaybillId = waybillId;
            ri.originalShipmentRequestItemId = l.shipmentRequestItemId;
            ri.reshipmentBasisCd = "SHORTAGE";
            ri.skuId = l.skuId;
            ri.bundleDeliveryYn = l.bundleDeliveryYn;
            ri.requestQty = q;
            mapper.insertRequestItem(ri);
            rows.add(ri);
            // 원래 줄의 미수령 보충 재발송 수량 캐시 (DC-123 A). 조건이 확정 미수령 이하라 동시 요청 중 하나만 통과한다
            if (mapper.addShortageReshippedQty(new ItemQtyChange(waybillId, l.shipmentRequestItemId, q, null)) == 0)
                throw new BusinessException(ErrorCode.RESHIP_QTY_EXCEEDED, "요청 상품 " + l.shipmentRequestItemId + "의 재발송 수량이 확정 미수령을 넘습니다.");
            stockLines.add(new DirectLine(ri.shipmentRequestItemId, l.skuId, q));
        }
        // 재고: 출고 요청 상품 대상, 출고 센터에서 바로 할당 (IM-134 A). 모자라면 요청 전체가 되돌아간다
        commitments.allocateDirect(stockLines);
        history.request(r, null, "REQUEST_CREATED", null, rows, now);
        return new ReshipResult(r.shipmentRequestId, r.shipmentRequestKeyVal, r.shipmentRequestStatusCd, r.internalShipTargetDt,
                rows.stream().map(x -> x.shipmentRequestItemId).toList());
    }
}
