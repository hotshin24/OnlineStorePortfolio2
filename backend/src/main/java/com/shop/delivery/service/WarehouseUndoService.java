package com.shop.delivery.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.vendor.ExternalVendors;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.DeliveryProperties;
import com.shop.delivery.carrier.CourierClient;
import com.shop.delivery.carrier.CourierException;
import com.shop.delivery.carrier.WaybillIssueRequest;
import com.shop.delivery.domain.*;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.order.service.OrderShipmentSupport;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 출발 전 창고 작업 되돌리기 (구현 IM-795 A~IM-802 A): 창고 작업 취소(DC-184 A), 출고의 출발 전 취소 요청·확정·철회(DC-115 A), 송장 재발번(DC-8 A).
 * <ul>
 *   <li>잠그는 순서는 WarehouseWorkService와 같다: 주문 → 출고 요청(ID 순) → 출고 → 운송장 (DC-148 A).</li>
 *   <li>택배사 호출은 트랜잭션 밖이고 모두 성공한 뒤에만 우리 상태를 바꾼다 (IM-797 A). 부르기 전에 운송장에 택배사 연동 실패 예외를 표시해 커밋하고
 *       반영할 때 푼다. 중간에 실패하면 표시가 남아 출발과 취소 요청 철회를 막는다(택배사에서는 이미 죽은 송장일 수 있음). 같은 요청을 다시 보내면 이어진다.</li>
 *   <li>취소한 박스의 상품 줄은 남긴다. 출고는 이 줄로만 주문과 이어져 개인정보 파기와 10년 삭제가 이것으로 대상을 찾는다 (IM-798 A).</li>
 * </ul>
 */
@Service
public class WarehouseUndoService {

    /** 출발 전 취소 확정 결과: 출고 대기로 되돌린 요청과, 다른 박스·출고 수량이 남아 창고 작업에 둔 요청 */
    public record CancelResult(long shipmentId, String shipmentStatusCd, int canceledWaybillCnt, List<Long> readyRequestIds, List<Long> keptRequestIds) {}

    private static final Set<String> CANCEL_REASONS = Set.of("ORDER_CANCELED", "ADDRESS_CHANGED", "SHIPMENT_REBUILT", "OTHER");
    private static final Set<String> BOX_SIZES = Set.of("SMALL", "MEDIUM", "LARGE", "EXTRA_LARGE");
    private static final int REASON_MAX = 167;

    private final DeliveryMapper mapper;
    private final DeliveryHistory history;
    private final WarehouseWorkService work;
    private final OrderShipmentSupport orders;
    private final CourierClient carrier;
    private final ExternalVendors vendors;
    private final DeliveryProperties props;
    private final TransactionTemplate tx;
    private final DeclaredValues declaredValues;
    private final Clock clock;

    public WarehouseUndoService(DeliveryMapper mapper, DeliveryHistory history, WarehouseWorkService work, OrderShipmentSupport orders, CourierClient carrier,
                                ExternalVendors vendors, DeliveryProperties props, PlatformTransactionManager tm, Clock clock, DeclaredValues declaredValues) {
        this.declaredValues = declaredValues;
        this.mapper = mapper;
        this.history = history;
        this.work = work;
        this.orders = orders;
        this.carrier = carrier;
        this.vendors = vendors;
        this.props = props;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 창고 작업 취소

    /** 창고 작업 중 → 출고 대기 (DC-184 A). 출고 수량 0이고 유효 송장에 담긴 상품이 없을 때만. 걸려 있는 보류는 그대로 둔다 */
    @Transactional
    public void cancelWork(long shipmentRequestId, String reason) {
        requireAdmin();
        String desc = reason(reason);
        ShipmentRequestRow r0 = mapper.findRequest(shipmentRequestId);
        if (r0 == null) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "출고 요청이 없습니다. " + shipmentRequestId);
        if (r0.orderId != null) orders.lockOrder(r0.orderId);
        ShipmentRequestRow r = mapper.lockRequests(List.of(shipmentRequestId)).get(0);
        if (!"WAREHOUSE_WORKING".equals(r.shipmentRequestStatusCd))
            throw conflict("창고 작업 중인 출고 요청만 작업을 취소할 수 있습니다. 지금 " + r.shipmentRequestStatusCd);
        if (!untouched(r)) throw conflict("송장을 받은 박스가 있습니다. 출고를 먼저 출발 전 취소하세요.");
        work.transition(r, "READY", "WAREHOUSE_WORK_CANCELED", desc, null, now());
    }

    /** 출고 수량이 없고 유효 송장에 담긴 수량도 없음 (포장 수량 합계는 유효 송장의 담은 수량 합계, DC-111 A) */
    private boolean untouched(ShipmentRequestRow r) {
        return mapper.findRequestItems(List.of(r.shipmentRequestId)).stream().allMatch(i -> i.shippedQty == 0 && i.packedTotalQty == 0);
    }

    // ---------------------------------------------------------------- 출발 전 취소

    /** 취소 요청: 이 순간부터 출발 확정·박스 추가·재발번을 막는다 (DC-115 A) */
    @Transactional
    public void requestCancel(long shipmentId, String reasonCd, String reason) {
        requireAdmin();
        String desc = reason(reason);
        if (!CANCEL_REASONS.contains(reasonCd)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "출발 전 취소 사유 코드가 잘못됐습니다: " + reasonCd);
        ShipmentRow s = lockAwaiting(shipmentId);
        if (s.cancelRequestedAt != null) throw conflict("이미 출발 전 취소를 요청한 출고입니다.");
        LocalDateTime now = now();
        s.cancelRequestedAt = now;
        s.shipmentCancelReasonCd = reasonCd;
        update(s);
        history.dispatchCancelEvent(s, "DISPATCH_CANCEL_REQUESTED", desc, now);
    }

    /** 취소 요청 철회. 택배사에 송장 취소를 보내기 시작했으면 되돌릴 수 없다 (IM-797 A) */
    @Transactional
    public void withdrawCancel(long shipmentId, String reason) {
        requireAdmin();
        String desc = reason(reason);
        ShipmentRow s = lockAwaiting(shipmentId);
        if (s.cancelRequestedAt == null) throw conflict("출발 전 취소를 요청하지 않은 출고입니다.");
        if (mapper.findValidWaybills(shipmentId).stream().anyMatch(ShipmentWaybillRow::carrierCancelOpen))
            throw conflict("택배사에 송장 취소를 보낸 출고라 철회할 수 없습니다. 취소 확정을 다시 하세요.");
        s.cancelRequestedAt = null;
        s.shipmentCancelReasonCd = null;
        update(s);
        history.dispatchCancelEvent(s, "DISPATCH_CANCEL_REVOKED", desc, now());
    }

    /**
     * 취소 확정: 창고가 박스를 푼 뒤 부른다. 유효 송장을 모두 택배사에 취소하고, 다 성공하면 운송장 송장 취소·포장 수량 감소·출고 출발 전 취소를 함께 반영한다.
     *
     * @param cancelWork 창고 작업도 취소: 다른 유효 송장과 출고 수량이 없는 요청을 같은 트랜잭션에서 출고 대기로 (IM-796 A)
     */
    public CancelResult confirmCancel(long shipmentId, boolean cancelWork, String reason) {
        requireAdmin();
        String desc = reason(reason);
        List<ShipmentWaybillRow> targets = tx.execute(st -> {
            requireRequested(lockAwaiting(shipmentId));
            List<ShipmentWaybillRow> ws = mapper.findValidWaybills(shipmentId);
            ws.forEach(this::markCarrierCancel);
            return ws;
        });
        for (ShipmentWaybillRow w : targets) cancelAtCarrier(w.trackingNo);
        return tx.execute(st -> {
            LocalDateTime now = now();
            List<Long> requestIds = mapper.findShipmentRequestIds(shipmentId);
            List<ShipmentRequestRow> reqs = List.of();
            if (!requestIds.isEmpty()) {
                work.lockOrdersOf(requestIds);
                reqs = mapper.lockRequests(requestIds);
            }
            ShipmentRow s = lockAwaiting(shipmentId);
            requireRequested(s);
            List<ShipmentWaybillRow> ws = mapper.findValidWaybills(shipmentId);
            if (!ids(ws).equals(ids(targets))) throw conflict("취소하는 동안 박스가 바뀌었습니다. 다시 확정하세요.");
            Map<Long, Integer> packed = new TreeMap<>();
            for (ShipmentLine l : mapper.findShipmentLines(shipmentId)) packed.merge(l.shipmentRequestItemId, l.packedQty, Integer::sum);
            packed.forEach(this::unpack);
            for (ShipmentWaybillRow w : ws) cancelInvoice(w, now);
            s.validWaybillCnt -= ws.size();
            s.shipmentStatusCd = "CANCELED_BEFORE_DISPATCH";
            s.statusChangedAt = now;
            s.canceledAt = now;
            s.closedAt = now;
            if (s.manualCheckFlaggedAt != null && s.manualCheckResolvedAt == null) s.manualCheckResolvedAt = now;
            update(s);
            history.dispatchCanceled(s, "AWAITING_DISPATCH", desc, now);
            List<Long> ready = new ArrayList<>(), kept = new ArrayList<>();
            for (ShipmentRequestRow r : reqs) {
                if (cancelWork && "WAREHOUSE_WORKING".equals(r.shipmentRequestStatusCd) && untouched(r)) {
                    work.transition(r, "READY", "WAREHOUSE_WORK_CANCELED", desc, shipmentId, now);
                    ready.add(r.shipmentRequestId);
                } else kept.add(r.shipmentRequestId);
            }
            return new CancelResult(shipmentId, s.shipmentStatusCd, ws.size(), ready, kept);
        });
    }

    // ---------------------------------------------------------------- 송장 재발번

    /**
     * 송장을 다시 받는다 (DC-8 A): 새 송장(요청 키 REISSUE:{이전 운송장 ID}) → 이전 송장 취소 → 새 운송장 행·상품 줄 이동·이전 행 송장 취소.
     * 같은 요청 키라 중간에 실패하고 다시 보내도 같은 새 송장번호다. 상자 규격이 같으면 포장 확인을 이어 쓰고, 바뀌면 비운다 (IM-799 A, DC-155 A).
     *
     * @param boxSizeCd 새 상자 규격. NULL이면 그대로
     */
    public IssuedWaybill reissue(long waybillId, String boxSizeCd, String reason) {
        requireAdmin();
        reason(reason);
        if (boxSizeCd != null && !BOX_SIZES.contains(boxSizeCd))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "상자 규격 코드가 잘못됐습니다: " + boxSizeCd);
        record Prep(String oldTrackingNo, WaybillIssueRequest request) {}
        Prep p = tx.execute(st -> {
            ShipmentWaybillRow found = mapper.findWaybill(waybillId);
            if (found == null) throw new BusinessException(ErrorCode.WAYBILL_NOT_FOUND, "운송장이 없습니다. " + waybillId);
            ShipmentRow s = lockAwaiting(found.shipmentId);
            ShipmentWaybillRow w = lockReissuable(s, waybillId);
            List<ShipmentLine> lines = mapper.findShipmentLines(s.shipmentId).stream().filter(l -> l.shipmentWaybillId == waybillId).toList();
            Long declared = declaredValues.forReissue(lines.stream().filter(l -> l.freebieOrderId == null).map(l -> new DeclaredValues.Line(l.orderItemId, l.skuId, l.packedQty)).toList());
            WaybillIssueRequest request = work.issueRequest(s, "REISSUE:" + waybillId, boxSizeCd == null ? w.boxSizeCd : boxSizeCd,
                    lines.stream().mapToInt(l -> l.packedQty).sum(), declared, lines.stream().map(l -> l.orderId).toList());
            return new Prep(w.trackingNo, request);
        });
        String trackingNo;
        try {
            trackingNo = carrier.issue(p.request());
        } catch (CourierException e) {
            throw new BusinessException(ErrorCode.CARRIER_ERROR, "택배사 송장 재발번에 실패했습니다: " + e.getMessage());
        }
        // 새 송장을 받은 뒤에야 이전 송장을 건드린다. 발번만 실패했으면 이전 송장 그대로 출발할 수 있다
        tx.executeWithoutResult(st -> markCarrierCancel(lockReissuable(lockAwaiting(mapper.findWaybill(waybillId).shipmentId), waybillId)));
        cancelAtCarrier(p.oldTrackingNo());
        return tx.execute(st -> {
            LocalDateTime now = now();
            ShipmentRow s = lockAwaiting(mapper.findWaybill(waybillId).shipmentId);
            ShipmentWaybillRow old = lockReissuable(s, waybillId);
            ShipmentWaybillRow n = new ShipmentWaybillRow();
            n.shipmentId = old.shipmentId;
            n.labelAddressVer = s.deliveryAddressVer;
            n.trackingNo = trackingNo;
            n.externalVendorId = vendors.id(props.carrierVendorCd());
            n.courierCustomerCd = p.request().customerCd();
            n.waybillIssuedAt = now;
            n.boxSizeCd = p.request().boxSizeCd();
            n.declaredValueAmt = p.request().declaredValueAmt();
            n.reissuedFromShipmentWaybillId = waybillId;
            if (n.boxSizeCd.equals(old.boxSizeCd)) {
                n.packVerifiedAt = old.packVerifiedAt;
                n.packVerifiedByAdminUserId = old.packVerifiedByAdminUserId;
                n.packVerificationMethodCd = old.packVerificationMethodCd;
                n.weightGramVal = old.weightGramVal;   // 같은 상자라 운임도 그대로다
                n.courierRateId = old.courierRateId;
                n.baseFreightAmt = old.baseFreightAmt;
                n.surchargeFreightAmt = old.surchargeFreightAmt;
                n.freightBearerCd = old.freightBearerCd;
            }
            mapper.insertWaybill(n);
            mapper.moveWaybillItems(new ItemQtyChange(n.shipmentWaybillId, waybillId, 0, null));
            cancelInvoice(old, now);
            return new IssuedWaybill(n.shipmentWaybillId, trackingNo);
        });
    }

    private ShipmentWaybillRow lockReissuable(ShipmentRow s, long waybillId) {
        if (s.cancelRequestedAt != null) throw conflict("출발 전 취소를 요청한 출고라 송장을 다시 받을 수 없습니다.");
        ShipmentWaybillRow w = mapper.lockWaybill(waybillId);
        if (!"WAYBILL_ISSUED".equals(w.shipmentWaybillStatusCd)) throw conflict("송장 발번 상태의 운송장만 다시 받을 수 있습니다. 지금 " + w.shipmentWaybillStatusCd);
        return w;
    }

    // ---------------------------------------------------------------- 공통

    private ShipmentRow lockAwaiting(long shipmentId) {
        ShipmentRow s = mapper.lockShipment(shipmentId);
        if (s == null) throw new BusinessException(ErrorCode.SHIPMENT_NOT_FOUND, "출고가 없습니다. " + shipmentId);
        if (!"AWAITING_DISPATCH".equals(s.shipmentStatusCd)) throw conflict("출발 대기 출고만 되돌릴 수 있습니다. 지금 " + s.shipmentStatusCd);
        s.expectStatusCd = s.shipmentStatusCd;
        s.expectRowVer = s.rowVer;
        return s;
    }

    private static void requireRequested(ShipmentRow s) {
        if (s.cancelRequestedAt == null) throw conflict("출발 전 취소를 먼저 요청하세요.");
    }

    private void update(ShipmentRow s) {
        if (mapper.updateShipment(s) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고가 다른 처리에서 바뀌었습니다.");
        s.rowVer++;
    }

    private void markCarrierCancel(ShipmentWaybillRow w) {
        w.shipmentWaybillManualCheckReasonCd = "COURIER_INTERFACE_FAILED";
        w.manualCheckFlaggedAt = now();
        w.manualCheckResolvedAt = null;
        update(w, w.shipmentWaybillStatusCd);
    }

    private void cancelInvoice(ShipmentWaybillRow w, LocalDateTime now) {
        w.manualCheckResolvedAt = now;
        update(w, "WAYBILL_CANCELED");
    }

    private void update(ShipmentWaybillRow w, String status) {
        w.expectStatusCd = w.shipmentWaybillStatusCd;
        w.expectRowVer = w.rowVer;
        w.shipmentWaybillStatusCd = status;
        if (mapper.updateWaybillDelivery(w) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "운송장이 다른 처리에서 바뀌었습니다.");
        w.rowVer++;
    }

    private void unpack(long requestItemId, int qty) {
        if (mapper.addPackedQty(new ItemQtyChange(requestItemId, 0, -qty, null)) == 0)
            throw conflict("요청 상품 " + requestItemId + "의 포장 수량을 줄일 수 없습니다.");
    }

    private void cancelAtCarrier(String trackingNo) {
        try {
            carrier.cancel(trackingNo);
        } catch (CourierException e) {
            throw new BusinessException(ErrorCode.CARRIER_ERROR, "택배사 송장 취소에 실패했습니다. 다시 시도하세요. " + trackingNo + ": " + e.getMessage());
        }
    }

    private static Set<Long> ids(List<ShipmentWaybillRow> ws) {
        return ws.stream().map(w -> w.shipmentWaybillId).collect(Collectors.toSet());
    }

    static String reason(String v) {
        String t = v == null ? "" : v.strip();
        if (t.isEmpty() || t.length() > REASON_MAX) throw new BusinessException(ErrorCode.INVALID_REQUEST, "사유는 1~" + REASON_MAX + "자입니다.");
        return t;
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
