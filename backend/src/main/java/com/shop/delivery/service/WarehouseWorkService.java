package com.shop.delivery.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.DeliveryProperties;
import com.shop.delivery.carrier.CarrierClient;
import com.shop.delivery.carrier.CarrierException;
import com.shop.delivery.carrier.WaybillIssueRequest;
import com.shop.delivery.domain.*;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.inventory.service.StockShipmentService;
import com.shop.inventory.service.StockShipmentService.ShipLine;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.service.OrderShipmentSupport;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 창고 작업 (IM-62 B): 작업 지시 → 출고 생성 → 운송장 발번(박스마다) → 포장 확인 → 출발 확정. 관리자 인증 전이라 HTTP API 없이
 * 서비스만 두고, 행위자는 관리자(창고 역할 작업자, DC-83 A)여야 한다 (IM-66 A).
 * <ul>
 *   <li>잠그는 순서: 주문(ID 순) → 출고 요청(ID 순) → 출고 (DC-148 A, 주문 보류·작업 지시와 같은 순서). 주문 상품 상세는 그 뒤.</li>
 *   <li>상태 전이는 이전 상태·행 버전 조건부 UPDATE이고 0행이면 거절, 이력은 같은 트랜잭션 (DC-174 A, DC-141 A).</li>
 *   <li>출발을 막는 조건(보류, 포장 확인 누락, 송장 배송지 버전, 재고 확보 불일치)은 출고를 예외 수동 처리로 표시하고 커밋한 뒤
 *       결과로 알린다 (DC-118 B, DC-76 B, DC-77 B, DC-142 A).</li>
 * </ul>
 */
@Service
public class WarehouseWorkService {

    /** 처리 결과. done = false이면 blockedReasonCd(출고 예외 사유 또는 ORDER_HOLD·REQUEST_HELD·CANCEL_REQUESTED·ALREADY_DISPATCHED) */
    public record WorkResult(boolean done, String blockedReasonCd, String message) {
        static WorkResult ok() { return new WorkResult(true, null, null); }
        static WorkResult blocked(String reason, String message) { return new WorkResult(false, reason, message); }
    }

    /** 박스에 담을 요청 상품과 수량 */
    public record PackLine(long shipmentRequestItemId, int qty) {}

    public record IssuedWaybill(long waybillId, String trackingNo) {}

    private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final char[] NO_CHARS = "23456789ABCDEFGHJKMNPQRSTUVWXYZ".toCharArray();   // 주문번호와 같은 31자 (DC-172 A)
    private static final int NO_RETRY = 5;
    private static final Set<String> BOX_SIZES = Set.of("SMALL", "MEDIUM", "LARGE", "EXTRA_LARGE");
    private static final Set<String> PACK_METHODS = Set.of("BARCODE_SCAN", "MANUAL_COUNT");

    private final DeliveryMapper mapper;
    private final DeliveryHistory history;
    private final OrderShipmentSupport orders;
    private final StockShipmentService stock;
    private final CarrierClient carrier;
    private final FieldCipher cipher;
    private final DeliveryProperties props;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public WarehouseWorkService(DeliveryMapper mapper, DeliveryHistory history, OrderShipmentSupport orders, StockShipmentService stock,
                                CarrierClient carrier, FieldCipher cipher, DeliveryProperties props, PlatformTransactionManager tm, Clock clock) {
        this.mapper = mapper;
        this.history = history;
        this.orders = orders;
        this.stock = stock;
        this.carrier = carrier;
        this.cipher = cipher;
        this.props = props;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static long requireAdmin() {
        Actor a = ActorContext.current();
        if (a.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "창고 작업은 관리자만 할 수 있습니다.");
        return Long.parseLong(a.id());
    }

    // ---------------------------------------------------------------- 작업 지시

    /**
     * 출고 대기 → 창고 작업 중 (DC-2 A, DC-49 A). 주문 행 → 출고 요청 순서로 잠근 뒤 계약 서면 교부와 주문 보류를 다시 확인한다 (DC-69 A):
     * 교부 전이면 거절, 주문 보류 중이면 요청을 주문 보류 사유로 보류하고 커밋한다.
     */
    @Transactional
    public WorkResult release(long shipmentRequestId) {
        requireAdmin();
        LocalDateTime now = now();
        ShipmentRequestRow r0 = mapper.findRequest(shipmentRequestId);
        if (r0 == null) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "출고 요청이 없습니다. " + shipmentRequestId);
        OrderShipmentOrder o = orders.lockOrder(r0.orderId);
        ShipmentRequestRow r = mapper.lockRequests(List.of(shipmentRequestId)).get(0);
        if (!"READY".equals(r.shipmentRequestStatusCd))
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "출고 대기 요청만 작업 지시할 수 있습니다. 지금 " + r.shipmentRequestStatusCd);
        if (r.activeHoldCnt > 0) return WorkResult.blocked("REQUEST_HELD", "보류 중인 출고 요청입니다.");
        if (o.contractDocumentIssuedAt == null)
            throw new BusinessException(ErrorCode.CONTRACT_DOCUMENT_NOT_ISSUED, "계약 내용 서면을 교부하기 전이라 작업을 지시할 수 없습니다.");
        if (o.holdActive) {
            applyHold(r, "ORDER_HOLD", now);
            return WorkResult.blocked("ORDER_HOLD", "주문 보류 중이라 출고 요청을 보류했습니다.");
        }
        transition(r, "WAREHOUSE_WORKING", "WAREHOUSE_RELEASED", null, now);
        return WorkResult.ok();
    }

    /** 출고 요청 보류 적용 (T-4 A, DC-142 A). 주문 보류 처리와 같은 잠금 순서 주문 → 출고 요청. 돌려주는 값은 보류 적용 이력 ID */
    @Transactional
    public long hold(long shipmentRequestId, String holdReasonCd) {
        LocalDateTime now = now();
        ShipmentRequestRow r0 = mapper.findRequest(shipmentRequestId);
        if (r0 == null) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "출고 요청이 없습니다. " + shipmentRequestId);
        orders.lockOrder(r0.orderId);
        ShipmentRequestRow r = mapper.lockRequests(List.of(shipmentRequestId)).get(0);
        return applyHold(r, holdReasonCd, now);
    }

    private long applyHold(ShipmentRequestRow r, String reasonCd, LocalDateTime now) {
        r.expectStatusCd = r.shipmentRequestStatusCd;
        r.expectRowVer = r.rowVer;
        r.activeHoldCnt++;
        r.shipmentHoldReasonCd = reasonCd;
        r.heldAt = now;
        r.holdReleasedAt = null;
        if (mapper.updateRequest(r) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청이 다른 처리에서 바뀌었습니다.");
        r.rowVer++;
        return history.hold(r, reasonCd, now);
    }

    private void transition(ShipmentRequestRow r, String newStatus, String reasonCd, Long sourceShipmentId, LocalDateTime now) {
        String before = r.shipmentRequestStatusCd;
        r.expectStatusCd = before;
        r.expectRowVer = r.rowVer;
        r.shipmentRequestStatusCd = newStatus;
        r.statusChangedAt = now;
        if ("WAREHOUSE_WORKING".equals(newStatus) && r.warehouseReleasedAt == null) r.warehouseReleasedAt = now;
        r.requestCompletedAt = "SHIPPED".equals(newStatus) ? now : null;
        if (mapper.updateRequest(r) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청이 다른 처리에서 바뀌었습니다.");
        r.rowVer++;
        history.request(r, before, reasonCd, sourceShipmentId, mapper.findRequestItems(List.of(r.shipmentRequestId)), now);
    }

    // ---------------------------------------------------------------- 출고 생성

    /**
     * 창고 작업 중인 요청들로 출고(출발 대기)를 만든다. 수령인·주소·서비스 유형·창고가 같아야 합친다 (DC-24 B, 합포장).
     * 받는 사람과 주소는 첫 주문에서 복사한다 (DC-6 A). 출고 번호 = 생성일 8자리 + '-' + 무작위 6자리, 충돌이면 다시 (DC-172 A).
     * 첫 박스 송장을 받기 전에 출고 행을 만들어 두어 발번 요청 키(출고 번호 + 박스 순번)를 재시도 때 같게 쓴다 (세부 3-10).
     */
    @Transactional
    public ShipmentRow createShipment(Collection<Long> shipmentRequestIds) {
        requireAdmin();
        LocalDateTime now = now();
        TreeSet<Long> ids = new TreeSet<>(shipmentRequestIds);
        if (ids.isEmpty()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "출고 요청이 없습니다.");
        TreeMap<Long, OrderShipmentOrder> byOrder = lockOrdersOf(ids);
        List<ShipmentRequestRow> reqs = mapper.lockRequests(ids);
        if (reqs.size() != ids.size()) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "없는 출고 요청이 있습니다.");
        ShipmentRequestRow first = reqs.get(0);
        OrderShipmentOrder o = byOrder.get(first.orderId);
        for (ShipmentRequestRow r : reqs) {
            if (!"WAREHOUSE_WORKING".equals(r.shipmentRequestStatusCd))
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "창고 작업 중인 요청만 출고로 만들 수 있습니다. 요청 " + r.shipmentRequestId);
            if (r.warehouseId != first.warehouseId || !r.deliveryServiceTypeCd.equals(first.deliveryServiceTypeCd)
                    || !sameAddress(o, byOrder.get(r.orderId)))
                throw new BusinessException(ErrorCode.SHIPMENT_MERGE_NOT_ALLOWED, "수령인·주소·서비스 유형·창고가 같은 요청만 한 출고로 합칩니다.");
        }
        ShipmentRow s = new ShipmentRow();
        s.shipmentStatusCd = "AWAITING_DISPATCH";
        s.statusChangedAt = now;
        s.recipientNm = o.recipientNm;
        s.recipientMobilePhoneNumberEnc = o.recipientMobilePhoneNumberEnc;
        s.postalCodeVal = o.postalCodeVal;
        s.roadAddr = o.roadAddr;
        s.lotNumberAddr = o.lotNumberAddr;
        s.detailAddressEnc = o.detailAddressEnc;
        s.deliveryPlaceCd = o.deliveryPlaceCd;
        s.deliveryRequestEnc = o.deliveryRequestEnc;
        s.remoteAreaCd = o.remoteAreaCd;
        s.warehouseId = first.warehouseId;
        for (int i = 0; ; i++) {
            s.shipmentNo = now.format(YMD) + "-" + randomPart();
            try {
                mapper.insertShipment(s);
                break;
            } catch (DuplicateKeyException e) {
                if (!String.valueOf(e.getMostSpecificCause().getMessage()).contains("UK_DLV_SHIPMENT_SHIPMENT_NO") || i + 1 >= NO_RETRY) throw e;
            }
        }
        history.shipment(s, null, "INVOICE_ISSUED", now);
        return s;
    }

    private TreeMap<Long, OrderShipmentOrder> lockOrdersOf(Collection<Long> requestIds) {
        TreeSet<Long> orderIds = new TreeSet<>();
        for (Long id : requestIds) {
            ShipmentRequestRow r = mapper.findRequest(id);
            if (r == null) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "출고 요청이 없습니다. " + id);
            orderIds.add(r.orderId);
        }
        TreeMap<Long, OrderShipmentOrder> out = new TreeMap<>();
        for (Long orderId : orderIds) out.put(orderId, orders.lockOrder(orderId));
        return out;
    }

    /** 같은 주문이거나 배송지 해시·수령인·휴대폰 해시가 같으면 같은 주소 (주문 OC-102 A 배송지 해시) */
    private static boolean sameAddress(OrderShipmentOrder a, OrderShipmentOrder b) {
        return a.orderId == b.orderId || (Objects.equals(a.recipientNm, b.recipientNm)
                && Arrays.equals(a.deliveryAddressHash, b.deliveryAddressHash)
                && Arrays.equals(a.recipientMobilePhoneNumberHash, b.recipientMobilePhoneNumberHash));
    }

    private String randomPart() {
        char[] c = new char[6];
        for (int i = 0; i < c.length; i++) c[i] = NO_CHARS[random.nextInt(NO_CHARS.length)];
        return new String(c);
    }

    // ---------------------------------------------------------------- 운송장 발번

    /**
     * 박스 하나의 송장을 받는다 (T-6 A). 확인 → 택배사 호출(트랜잭션 밖, 요청 키 ISSUE:{출고 번호}:{박스 순번}) → 반영.
     * 묶음 배송 불가 줄은 그 줄 하나만 담는다 (DC-175 A, DC-177 A). 담은 수량은 요청 상품 담은 수량 합계에 더한다.
     */
    public IssuedWaybill issueWaybill(long shipmentId, List<PackLine> lines, String boxSizeCd) {
        long adminId = requireAdmin();
        if (!BOX_SIZES.contains(boxSizeCd)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "상자 규격 코드가 잘못됐습니다: " + boxSizeCd);
        if (lines.isEmpty() || lines.stream().anyMatch(l -> l.qty() < 1))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "박스에 담을 상품과 수량(1 이상)이 필요합니다.");
        if (lines.stream().map(PackLine::shipmentRequestItemId).distinct().count() != lines.size())
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "같은 요청 상품이 두 번 있습니다.");

        record Prep(String key, WaybillIssueRequest request) {}
        Prep p = tx.execute(st -> {
            ShipmentRow s = mapper.findShipment(shipmentId);
            if (s == null) throw new BusinessException(ErrorCode.SHIPMENT_NOT_FOUND, "출고가 없습니다. " + shipmentId);
            checkPackable(s, lines, mapper.findRequestItemsByIds(lines.stream().map(PackLine::shipmentRequestItemId).toList()));
            WarehouseRow w = mapper.findWarehouse(s.warehouseId);
            String key = "ISSUE:" + s.shipmentNo + ":" + (mapper.countWaybills(shipmentId) + 1);
            return new Prep(key, new WaybillIssueRequest(key, w.carrierCustomerCd, w.carrierPickupBranchCd, w.waybillSenderNm, w.postalCodeVal,
                    w.roadAddr + (w.detailAddr == null ? "" : " " + w.detailAddr), w.representativePhoneNumberVal,
                    s.recipientNm, cipher.decryptToString(s.recipientMobilePhoneNumberEnc), s.postalCodeVal,
                    s.roadAddr + " " + cipher.decryptToString(s.detailAddressEnc), boxSizeCd, lines.stream().mapToInt(PackLine::qty).sum()));
        });
        String trackingNo;
        try {
            trackingNo = carrier.issue(p.request());
        } catch (CarrierException e) {
            throw new BusinessException(ErrorCode.CARRIER_ERROR, "택배사 송장 발번에 실패했습니다: " + e.getMessage());
        }
        return tx.execute(st -> {
            LocalDateTime now = now();
            List<ShipmentRequestItemRow> items = mapper.findRequestItemsByIds(lines.stream().map(PackLine::shipmentRequestItemId).toList());
            mapper.lockRequests(new TreeSet<>(items.stream().map(i -> i.shipmentRequestId).toList()));
            ShipmentRow s = mapper.lockShipment(shipmentId);
            items = mapper.findRequestItemsByIds(lines.stream().map(PackLine::shipmentRequestItemId).toList());
            checkPackable(s, lines, items);
            WarehouseRow w = mapper.findWarehouse(s.warehouseId);
            WaybillRow wb = new WaybillRow();
            wb.shipmentId = shipmentId;
            wb.labelAddressVer = s.deliveryAddressVer;
            wb.trackingNo = trackingNo;
            wb.externalVendorId = props.carrierVendorId();
            wb.carrierCustomerCd = w.carrierCustomerCd;
            wb.invoiceIssuedAt = now;
            wb.boxSizeCd = boxSizeCd;
            try {
                mapper.insertWaybill(wb);
            } catch (DuplicateKeyException e) {
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "같은 박스 송장이 이미 등록됐습니다: " + trackingNo);
            }
            for (PackLine l : lines) {
                if (mapper.addPackedQty(new ItemQtyChange(l.shipmentRequestItemId(), 0, l.qty(), null)) == 0)
                    throw new BusinessException(ErrorCode.PACK_QTY_EXCEEDED, "요청 상품 " + l.shipmentRequestItemId() + "에 담을 수 있는 수량을 넘습니다.");
                WaybillItemRow wi = new WaybillItemRow();
                wi.waybillId = wb.waybillId;
                wi.shipmentRequestItemId = l.shipmentRequestItemId();
                wi.packedQty = l.qty();
                mapper.insertWaybillItem(wi);
            }
            s.expectStatusCd = s.shipmentStatusCd;
            s.expectRowVer = s.rowVer;
            s.validWaybillCnt++;
            if (mapper.updateShipment(s) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고가 다른 처리에서 바뀌었습니다.");
            return new IssuedWaybill(wb.waybillId, trackingNo);
        });
    }

    private void checkPackable(ShipmentRow s, List<PackLine> lines, List<ShipmentRequestItemRow> items) {
        if (!"AWAITING_DISPATCH".equals(s.shipmentStatusCd) || s.cancelRequestedAt != null)
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "출발 대기 출고에만 박스를 더할 수 있습니다.");
        if (items.size() != lines.size()) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "없는 요청 상품이 있습니다.");
        Map<Long, ShipmentRequestItemRow> byId = new HashMap<>();
        items.forEach(i -> byId.put(i.shipmentRequestItemId, i));
        for (PackLine l : lines) {
            ShipmentRequestItemRow i = byId.get(l.shipmentRequestItemId());
            if (!"WAREHOUSE_WORKING".equals(i.shipmentRequestStatusCd) && !"PARTIALLY_SHIPPED".equals(i.shipmentRequestStatusCd))
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "창고 작업 중인 요청의 상품만 담을 수 있습니다. 요청 상품 " + i.shipmentRequestItemId);
            if (i.warehouseId != s.warehouseId)
                throw new BusinessException(ErrorCode.SHIPMENT_MERGE_NOT_ALLOWED, "출고 창고와 요청 창고가 다릅니다.");
            if (i.packableQty() < l.qty())
                throw new BusinessException(ErrorCode.PACK_QTY_EXCEEDED, "요청 상품 " + i.shipmentRequestItemId + "에 담을 수 있는 수량은 " + i.packableQty() + "입니다.");
            if ("N".equals(i.bundleDeliveryYn) && lines.size() > 1)
                throw new BusinessException(ErrorCode.BUNDLE_DELIVERY_VIOLATED, "묶음 배송 불가 상품은 운송장에 그 상품 하나만 담습니다. 요청 상품 " + i.shipmentRequestItemId);
        }
    }

    // ---------------------------------------------------------------- 포장 확인

    /** 박스 포장 확인 (DC-77 B): 일시·확인 작업자(관리자)·방식(바코드 검수 / 수기 실물 확인) */
    @Transactional
    public void verifyPack(long waybillId, String methodCd) {
        long adminId = requireAdmin();
        if (!PACK_METHODS.contains(methodCd)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "포장 확인 방식이 잘못됐습니다: " + methodCd);
        WaybillRow w = mapper.lockWaybill(waybillId);
        if (w == null) throw new BusinessException(ErrorCode.WAYBILL_NOT_FOUND, "운송장이 없습니다. " + waybillId);
        if (!"INVOICE_ISSUED".equals(w.waybillStatusCd))
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "송장 발번 상태의 운송장만 포장 확인합니다. 지금 " + w.waybillStatusCd);
        w.packVerifiedAt = now();
        w.packVerifiedAdminId = adminId;
        w.packVerificationMethodCd = methodCd;
        if (mapper.updatePackVerified(w) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "운송장이 다른 처리에서 바뀌었습니다.");
    }

    // ---------------------------------------------------------------- 출발 확정

    /**
     * 박스가 창고를 떠남 (DC-64 A). 한 트랜잭션에서 출고 상태·출고 일시, 요청 상품 출고 수량과 요청 상태, 재고 확보 출고·현재고·원장,
     * 운송장 상품의 확보 ID, 주문 상품 출고(첫 출고 일시)를 함께 반영한다. 같은 출고를 다시 확정하면 아무것도 하지 않는다 (DC-121 A).
     */
    @Transactional
    public WorkResult dispatch(long shipmentId) {
        requireAdmin();
        LocalDateTime now = now();
        if (mapper.findShipment(shipmentId) == null) throw new BusinessException(ErrorCode.SHIPMENT_NOT_FOUND, "출고가 없습니다. " + shipmentId);
        List<Long> requestIds = mapper.findShipmentRequestIds(shipmentId);
        if (requestIds.isEmpty()) throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "담긴 박스가 없는 출고입니다.");
        TreeMap<Long, OrderShipmentOrder> byOrder = lockOrdersOf(requestIds);
        List<ShipmentRequestRow> reqs = mapper.lockRequests(requestIds);
        ShipmentRow s = mapper.lockShipment(shipmentId);
        if (!"AWAITING_DISPATCH".equals(s.shipmentStatusCd)) {
            if ("CANCELED_BEFORE_DISPATCH".equals(s.shipmentStatusCd) || "DISPATCH_VOIDED".equals(s.shipmentStatusCd))
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "출발할 수 없는 출고 상태입니다: " + s.shipmentStatusCd);
            return WorkResult.blocked("ALREADY_DISPATCHED", "이미 출발한 출고입니다.");
        }
        if (s.cancelRequestedAt != null) return WorkResult.blocked("CANCEL_REQUESTED", "출발 전 취소가 요청된 출고입니다.");
        for (ShipmentRequestRow r : reqs)
            if (!"WAREHOUSE_WORKING".equals(r.shipmentRequestStatusCd) && !"PARTIALLY_SHIPPED".equals(r.shipmentRequestStatusCd))
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "출고 요청 " + r.shipmentRequestId + "의 상태가 " + r.shipmentRequestStatusCd + "입니다.");

        List<ShipmentLine> lines = mapper.findShipmentLines(shipmentId);
        List<WaybillRow> waybills = mapper.findValidWaybills(shipmentId);
        Map<String, ShipLine> ship = new LinkedHashMap<>();
        for (ShipmentLine l : lines)
            ship.merge(l.shipmentRequestId + ":" + l.orderItemId, new ShipLine(l.shipmentRequestId, l.orderItemId, l.skuId, l.packedQty),
                    (a, b) -> new ShipLine(a.shipmentRequestId(), a.orderItemId(), a.skuId(), a.qty() + b.qty()));
        List<ShipLine> shipLines = new ArrayList<>(ship.values());

        String reason = null, message = null;
        if (reqs.stream().anyMatch(r -> r.activeHoldCnt > 0)) { reason = "REQUEST_HELD"; message = "보류 중인 출고 요청이 있습니다."; }
        else if (waybills.stream().anyMatch(w -> w.packVerifiedAt == null)) { reason = "PACK_NOT_VERIFIED"; message = "포장 확인을 마치지 않은 박스가 있습니다."; }
        else if (waybills.stream().anyMatch(w -> w.labelAddressVer != s.deliveryAddressVer)) { reason = "LABEL_ADDRESS_MISMATCH"; message = "송장 배송지 버전이 출고 배송지 버전과 다른 박스가 있습니다."; }
        else if ((message = stock.mismatch(s.warehouseId, shipLines)) != null) reason = "STOCK_MISMATCH";
        if (reason != null) {
            s.expectStatusCd = s.shipmentStatusCd;
            s.expectRowVer = s.rowVer;
            s.shipmentManualCheckReasonCd = reason;
            s.manualCheckFlaggedAt = now;
            s.manualCheckResolvedAt = null;
            if (mapper.updateShipment(s) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고가 다른 처리에서 바뀌었습니다.");
            return WorkResult.blocked(reason, message);
        }

        // 재고 출고 차감 (IM-68 A) → 운송장 상품의 확보 ID (DC-75 A)
        Map<Long, Long> commitments = stock.ship(shipmentId, s.warehouseId, shipLines, now);
        Map<Long, Integer> qtyByRequestItem = new TreeMap<>();
        for (ShipmentLine l : lines) {
            mapper.setWaybillItemCommitment(new ItemQtyChange(l.waybillId, l.shipmentRequestItemId, 0, commitments.get(l.orderItemId)));
            qtyByRequestItem.merge(l.shipmentRequestItemId, l.packedQty, Integer::sum);
        }
        qtyByRequestItem.forEach((id, q) -> {
            if (mapper.addShippedQty(new ItemQtyChange(id, 0, q, null)) == 0)
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "요청 상품 " + id + "의 출고 수량이 담은 수량을 넘습니다.");
        });

        // 출고: 출발 대기 → 출고. 예외 표시가 남아 있으면 이 출발로 풀린 것으로 기록
        s.expectStatusCd = s.shipmentStatusCd;
        s.expectRowVer = s.rowVer;
        s.shipmentStatusCd = "SHIPPED";
        s.statusChangedAt = now;
        s.shippedAt = now;
        if (s.manualCheckFlaggedAt != null && s.manualCheckResolvedAt == null) s.manualCheckResolvedAt = now;
        if (mapper.updateShipment(s) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고가 다른 처리에서 바뀌었습니다.");
        s.rowVer++;
        history.shipment(s, "AWAITING_DISPATCH", "DISPATCHED", now);

        // 요청: 완료 = 모든 줄 출고 + 결품 + 확정 취소 = 요청 수량, 취소 대기 없음, 출고 합계 1 이상 (DC-50 A, DC-150 A)
        Map<Long, List<ShipmentRequestItemRow>> itemsByRequest = new TreeMap<>();
        for (ShipmentRequestItemRow i : mapper.findRequestItems(requestIds))
            itemsByRequest.computeIfAbsent(i.shipmentRequestId, k -> new ArrayList<>()).add(i);
        for (ShipmentRequestRow r : reqs) {
            List<ShipmentRequestItemRow> its = itemsByRequest.get(r.shipmentRequestId);
            boolean complete = its.stream().allMatch(i -> i.shippedQty + i.outOfStockQty + i.canceledQty == i.requestQty && i.cancelPendingQty == 0)
                    && its.stream().mapToInt(i -> i.shippedQty).sum() >= 1;
            String next = complete ? "SHIPPED" : "PARTIALLY_SHIPPED";
            if (!next.equals(r.shipmentRequestStatusCd)) transition(r, next, "SHIPPED", shipmentId, now);
        }

        // 주문: 주문 상품 출고 요청 → 출고, 첫 출고 일시 (1-7 A, OC-257 A)
        Map<Long, Map<Long, Integer>> qtyByOrder = new TreeMap<>();
        for (ShipmentLine l : lines) qtyByOrder.computeIfAbsent(l.orderId, k -> new HashMap<>()).merge(l.orderItemId, l.packedQty, Integer::sum);
        qtyByOrder.forEach((orderId, q) -> {
            List<OrderShipmentItem> items = orders.lockItems(orderId);
            orders.markShipped(byOrder.get(orderId), items, q, shipmentId, now);
        });
        return WorkResult.ok();
    }
}
