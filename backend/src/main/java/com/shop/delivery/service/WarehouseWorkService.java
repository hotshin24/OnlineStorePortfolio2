package com.shop.delivery.service;

import com.shop.common.vendor.ExternalVendors;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.courier.service.CourierRateService;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.DeliveryProperties;
import com.shop.delivery.carrier.CourierClient;
import com.shop.delivery.carrier.CourierException;
import com.shop.delivery.carrier.WaybillIssueRequest;
import com.shop.delivery.domain.*;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.inventory.service.StockCommitmentService;
import com.shop.inventory.service.StockCommitmentService.ReleaseLine;
import com.shop.inventory.service.StockCommitmentService.ReleaseReason;
import com.shop.inventory.service.StockShipmentService;
import com.shop.inventory.service.StockShipmentService.ShipLine;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.service.OrderShipmentSupport;
import com.shop.order.service.OrderShipmentSupport.ShortageApplied;
import com.shop.payment.domain.RefundRequestRow;
import com.shop.payment.service.RefundRequestService;
import com.shop.payment.service.RefundRequestService.OutOfStockRefund;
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
import java.util.regex.Pattern;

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
    @org.springframework.beans.factory.annotation.Autowired
    private com.shop.freebie.FreebieFulfillmentService freebies;

    /** 처리 결과. done = false이면 blockedReasonCd(출고 예외 사유 또는 ORDER_HOLD·REQUEST_HELD·CANCEL_REQUESTED·ALREADY_DISPATCHED) */
    public record WorkResult(boolean done, String blockedReasonCd, String message) {
        static WorkResult ok() { return new WorkResult(true, null, null); }
        static WorkResult blocked(String reason, String message) { return new WorkResult(false, reason, message); }
    }

    /** 박스에 담을 요청 상품과 수량 */
    /** rowVer: 화면에서 본 요청 상품의 행 버전. 같은 발번 요청이 다시 오면 첫 박스가 버전을 올려 두어 거절된다 (STB-94). null이면 보지 않는다(서버 안에서 부를 때) */
    public record PackLine(long shipmentRequestItemId, int qty, Long rowVer) {
        public PackLine(long shipmentRequestItemId, int qty) { this(shipmentRequestItemId, qty, null); }
    }

    public record IssuedWaybill(long waybillId, String trackingNo) {}

    /** 결품 처리 결과. done = false이면 같은 결품 통지를 이미 처리함(ALREADY_PROCESSED). refundRequestId는 환불 금액이 0이면 null */
    public record ShortageResult(boolean done, String blockedReasonCd, String shortageKey, String requestStatusCd, Long refundRequestId) {}

    private static final Pattern NOTICE_NO = Pattern.compile("[A-Za-z0-9]{8,40}");
    private static final Set<String> SHORTAGE_STATES = Set.of("READY", "WAREHOUSE_WORKING", "PARTIALLY_SHIPPED");

    private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final char[] NO_CHARS = "23456789ABCDEFGHJKMNPQRSTUVWXYZ".toCharArray();   // 주문번호와 같은 31자 (DC-172 A)
    private static final int NO_RETRY = 5;
    private static final Set<String> BOX_SIZES = Set.of("SMALL", "MEDIUM", "LARGE", "EXTRA_LARGE");
    private static final Set<String> PACK_METHODS = Set.of("BARCODE_SCAN", "MANUAL_COUNT");

    private final DeliveryMapper mapper;
    private final DeliveryHistory history;
    private final OrderShipmentSupport orders;
    private final StockShipmentService stock;
    private final StockCommitmentService commitments;
    private final RefundRequestService refunds;
    private final DeliveryJudge judge;
    private final DeliveryNotices notices;
    private final CourierClient carrier;
    private final FieldCipher cipher;
    private final DeliveryProperties props;
    private final TransactionTemplate tx;
    /** 결품 트랜잭션: 주문 행을 잠그기 전 읽기로 스냅샷이 잡혀도 잠금 뒤 읽기가 최신 커밋을 보도록 READ COMMITTED (IM-82 A 동시 통지) */
    private final TransactionTemplate shortageTx;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    private final BusinessCalendar calendar;

    private final ExternalVendors vendors;
    private final DeclaredValues declaredValues;
    private final CourierRateService rates;

    public WarehouseWorkService(DeliveryMapper mapper, DeliveryHistory history, OrderShipmentSupport orders, StockShipmentService stock,
                                StockCommitmentService commitments, RefundRequestService refunds, DeliveryJudge judge,
                                CourierClient carrier, FieldCipher cipher, DeliveryProperties props, PlatformTransactionManager tm, Clock clock, DeliveryNotices notices,
                                BusinessCalendar calendar, ExternalVendors vendors, DeclaredValues declaredValues, CourierRateService rates) {
        this.rates = rates;
        this.declaredValues = declaredValues;
        this.vendors = vendors;
        this.calendar = calendar;
        this.notices = notices;
        this.mapper = mapper;
        this.history = history;
        this.orders = orders;
        this.stock = stock;
        this.commitments = commitments;
        this.refunds = refunds;
        this.judge = judge;
        this.carrier = carrier;
        this.cipher = cipher;
        this.props = props;
        this.tx = new TransactionTemplate(tm);
        this.shortageTx = new TransactionTemplate(tm);
        this.shortageTx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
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
        OrderShipmentOrder o = r0.orderId == null ? null : orders.lockOrder(r0.orderId);   // 비주문 출고는 주문이 없다
        ShipmentRequestRow r = mapper.lockRequests(List.of(shipmentRequestId)).get(0);
        if (!"READY".equals(r.shipmentRequestStatusCd))
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "출고 대기 요청만 작업 지시할 수 있습니다. 지금 " + r.shipmentRequestStatusCd);
        if (r.activeHoldCnt > 0) return WorkResult.blocked("REQUEST_HELD", "보류 중인 출고 요청입니다.");
        if (o != null && o.contractDocumentIssuedAt == null)
            throw new BusinessException(ErrorCode.CONTRACT_DOCUMENT_NOT_ISSUED, "계약 내용 서면을 교부하기 전이라 작업을 지시할 수 없습니다.");
        if (o != null && o.holdActive) {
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
        if (r0.orderId != null) orders.lockOrder(r0.orderId);
        ShipmentRequestRow r = mapper.lockRequests(List.of(shipmentRequestId)).get(0);
        return applyHold(r, holdReasonCd, now);
    }

    // ---------------------------------------------------------------- 주문 보류·배송지 변경 (구현 IM-400 A, IM-404 A)

    private static final Set<String> CLOSED_REQUEST = Set.of("SHIPPED", "CANCELED");
    private static final Set<String> BEFORE_WORK = Set.of("READY", "WAITING_STOCK", "WAITING_AVAILABLE_DATE", "WAITING_PICKUP_ARRIVAL");

    /**
     * 주문 보류 (주문 7-6 A, OC-74 B, 구현 IM-400 A): 아직 출발하지 않은 출고 요청 모두(출고 대기, 재고 입고 대기, 창고 작업 중, 일부 출고)에
     * ORDER_HOLD 보류를 건다. 이미 풀리지 않은 ORDER_HOLD가 있는 요청은 건너뛴다. 호출자가 주문 행을 잠근 트랜잭션 안에서 부른다
     * (잠금 순서 주문 → 출고 요청, DC-148 A). 돌려주는 값은 보류를 건 요청 수
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public int holdForOrder(long orderId) {
        LocalDateTime now = now();
        int n = 0;
        for (ShipmentRequestRow r : lockOpenRequests(orderId)) {
            if (!mapper.findActiveHoldHists(r.shipmentRequestId, "ORDER_HOLD").isEmpty()) continue;
            applyHold(r, "ORDER_HOLD", now);
            n++;
        }
        return n;
    }

    /** 주문 보류 해제 (구현 IM-400 A): 풀리지 않은 ORDER_HOLD 보류를 같은 해제 사유로 푼다. 남은 보류가 0이 되면 요청의 해제 일시를 채운다 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public int releaseOrderHold(long orderId, String releaseReasonCd) {
        LocalDateTime now = now();
        int n = 0;
        for (ShipmentRequestRow r : lockOpenRequests(orderId)) {
            for (long appliedId : mapper.findActiveHoldHists(r.shipmentRequestId, "ORDER_HOLD")) {
                r.expectStatusCd = r.shipmentRequestStatusCd;
                r.expectRowVer = r.rowVer;
                r.activeHoldCnt = Math.max(0, r.activeHoldCnt - 1);
                if (r.activeHoldCnt == 0) r.holdReleasedAt = now;
                if (mapper.updateRequest(r) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청이 다른 처리에서 바뀌었습니다.");
                r.rowVer++;
                history.holdReleased(r, appliedId, releaseReasonCd, now);
                n++;
            }
        }
        return n;
    }

    /**
     * 배송지 변경을 받을 수 있는지 (구현 IM-404 A): 끝나지 않은 출고 요청이 하나 이상 있고 모두 창고 작업 지시 전이어야 한다.
     * 출고 행은 송장을 받을 때에야 요청과 이어져, 작업 지시 뒤에는 출고가 만들어졌는지 알 수 없어 작업 지시 전까지만 받는다(반영 해석).
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void requireBeforeWarehouseWork(long orderId) {
        List<ShipmentRequestRow> open = lockOpenRequests(orderId);
        if (open.isEmpty()) throw new BusinessException(ErrorCode.ADDRESS_CHANGE_NOT_ALLOWED, "출고 전 출고 요청이 없어 배송지를 바꿀 수 없습니다.");
        for (ShipmentRequestRow r : open)
            if (!BEFORE_WORK.contains(r.shipmentRequestStatusCd))
                throw new BusinessException(ErrorCode.ADDRESS_CHANGE_NOT_ALLOWED,
                        "창고 작업이 시작된 출고 요청이 있어 배송지를 바꿀 수 없습니다. 창고에 연락해 주세요. 요청 " + r.shipmentRequestId + " " + r.shipmentRequestStatusCd);
    }

    private List<ShipmentRequestRow> lockOpenRequests(long orderId) {
        List<Long> ids = mapper.findRequestIdsByOrder(orderId);
        if (ids.isEmpty()) return List.of();
        return mapper.lockRequests(ids).stream().filter(r -> !CLOSED_REQUEST.contains(r.shipmentRequestStatusCd)).toList();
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

    /** 출발 일자에서 일반 2일, 도서산간(제주·도서산간) 3일 뒤 택배 집화일 (택배 표준약관 14조, DC-26 A, 달력 구분 IM-544 A) */
    java.time.LocalDate expectedDeliveryDt(java.time.LocalDate shippedDt, String remoteAreaCd) {
        return calendar.plus(shippedDt, "NONE".equals(remoteAreaCd) ? 2 : 3, BusinessCalendar.Kind.PICKUP);
    }

    private void transition(ShipmentRequestRow r, String newStatus, String reasonCd, Long sourceShipmentId, LocalDateTime now) {
        transition(r, newStatus, reasonCd, null, sourceShipmentId, now);
    }

    /** 출고 요청 상태 전이 + 이력 1행. desc = 관리자가 적은 사유(되돌리기, IM-801 A). 작업 지시 일시는 다시 지시할 때 덮어쓴다 (DC-184 A) */
    public void transition(ShipmentRequestRow r, String newStatus, String reasonCd, String desc, Long sourceShipmentId, LocalDateTime now) {
        String before = r.shipmentRequestStatusCd;
        r.expectStatusCd = before;
        r.expectRowVer = r.rowVer;
        r.shipmentRequestStatusCd = newStatus;
        r.statusChangedAt = now;
        if ("WAREHOUSE_RELEASED".equals(reasonCd)) r.warehouseReleasedAt = now;
        r.requestCompletedAt = "SHIPPED".equals(newStatus) ? now : null;
        if (mapper.updateRequest(r) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청이 다른 처리에서 바뀌었습니다.");
        r.rowVer++;
        history.request(r, before, reasonCd, desc, sourceShipmentId, mapper.findRequestItems(List.of(r.shipmentRequestId)), now);
    }

    // ---------------------------------------------------------------- 피킹 결품 (IM-81 A~IM-89 A)

    /**
     * WMS 피킹 결품 통지를 받는다 (DC-107 A, 8-4 A). 결품 처리 키 = DLV_PICK:{출고 요청 상품 ID}:{결품 통지 번호} (IC-432 A).
     * 한 트랜잭션에서 주문 → 출고 요청 → 주문 상품 상세 순으로 잠그고(DC-148 A, DC-159 A):
     * ① 출고 요청 상품 결품 수량·횟수 ② 재고 확보 해제(사유 결품, 같은 키) + 현장 발견 재고 예외(IM-84 A)
     * ③ 주문 상품 취소 수량·공급 곤란 사유(IM-88 A), 전량이면 결품 취소, 남은 수량이 배송 완료 박스로 채워지면 배송 완료 다시 판정(IM-106 A) ④ 요청이 다 끝났으면 출고 완료 또는 취소(DC-50 A)
     * ⑤ 결품 환불 요청(IM-85 A~IM-87 A). 커밋 뒤 환불 처리기가 PG 취소를 보낸다 (IM-89 A).
     * 같은 통지가 다시 오면 재고 해제 이력 UK에서 전체가 되돌아가고 이미 처리됨을 돌려준다 (IM-82 A).
     *
     * @param noticeNo WMS 결품 통지 번호. 1차는 WMS가 없어 부르는 쪽이 정한다 (영문·숫자 8~40자, IM-82 A)
     */
    public ShortageResult reportPickShortage(long shipmentRequestItemId, int qty, String noticeNo) {
        requireAdmin();
        if (noticeNo == null || !NOTICE_NO.matcher(noticeNo).matches())
            throw new BusinessException(ErrorCode.SHORTAGE_NOTICE_NO_INVALID, "결품 통지 번호는 영문·숫자 8~40자입니다.");
        if (qty < 1) throw new BusinessException(ErrorCode.INVALID_REQUEST, "결품 수량은 1 이상입니다.");
        String key = "DLV_PICK:" + shipmentRequestItemId + ":" + noticeNo;
        try {
            return shortageTx.execute(s -> shortage(shipmentRequestItemId, qty, key));
        } catch (DuplicateKeyException e) {
            String m = String.valueOf(e.getMostSpecificCause().getMessage());
            if (!m.contains("UK_INV_STOCK_COMMITMENT_EVENT_COMMITMENT_KEY") && !m.contains("UK_PAY_REFUND_REQUEST")) throw e;
            return new ShortageResult(false, "ALREADY_PROCESSED", key, null, null);
        }
    }

    private ShortageResult shortage(long itemId, int qty, String key) {
        LocalDateTime now = now();
        List<ShipmentRequestItemRow> found = mapper.findRequestItemsByIds(List.of(itemId));
        if (found.isEmpty()) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "출고 요청 상품이 없습니다. " + itemId);
        ShipmentRequestItemRow it0 = found.get(0);
        if (it0.freebieOrderId != null) {
            orders.lockOrder(it0.freebieOrderId);
            var request = mapper.lockRequests(List.of(it0.shipmentRequestId)).getFirst();
            var giftLine = mapper.findRequestItemsByIds(List.of(itemId)).getFirst();
            if (giftLine.outOfStockQty == giftLine.requestQty) return new ShortageResult(false, "ALREADY_PROCESSED", key, request.shipmentRequestStatusCd, null);
            if (!SHORTAGE_STATES.contains(request.shipmentRequestStatusCd) || giftLine.packableQty() != giftLine.requestQty)
                throw new BusinessException(ErrorCode.SHORTAGE_QTY_EXCEEDED, "포장 전 사은품 전량만 결품 처리할 수 있습니다.");
            if (mapper.addOutOfStock(new ItemShortageChange(itemId, giftLine.requestQty, "PICKING_SHORTAGE", now, giftLine.rowVer)) != 1)
                throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "사은품 결품 처리 중 수량이 바뀌었습니다.");
            freebies.ensureFollowUp(it0.freebieOrderId, now);
            return new ShortageResult(true, null, key, request.shipmentRequestStatusCd, null);
        }
        if (it0.orderItemId == null)
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "비주문 출고의 결품은 여기서 받지 않습니다. 창고 작업을 취소한 뒤 요청을 취소하고 다시 등록하세요.");
        OrderShipmentOrder o = orders.lockOrder(it0.orderId);
        ShipmentRequestRow r = mapper.lockRequests(List.of(it0.shipmentRequestId)).get(0);
        ShipmentRequestItemRow it = mapper.findRequestItemsByIds(List.of(itemId)).get(0);   // 요청 잠금 뒤 다시 읽음
        if (!SHORTAGE_STATES.contains(r.shipmentRequestStatusCd))
            throw new BusinessException(ErrorCode.SHORTAGE_QTY_EXCEEDED, "결품을 받지 않는 출고 요청 상태입니다: " + r.shipmentRequestStatusCd);
        boolean reship = "MISSING_ITEM_RESHIPMENT".equals(r.shipmentRequestReasonCd);   // 1차의 재발송은 출고 누락뿐이다
        if (!reship && !"ORDER".equals(r.shipmentRequestReasonCd))
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "이 원인의 출고는 결품을 받지 않습니다: " + r.shipmentRequestReasonCd);
        int available = it.packableQty();
        if (qty > available)
            throw new BusinessException(ErrorCode.SHORTAGE_QTY_EXCEEDED, "결품 수량 " + qty + "이 결품으로 받을 수 있는 수량 " + available + "을 넘습니다.",
                    Map.of("availableQty", available));
        // ① 출고 요청 상품
        if (mapper.addOutOfStock(new ItemShortageChange(itemId, qty, "PICKING_SHORTAGE", now, it.rowVer)) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청 상품 " + itemId + "이 다른 처리에서 바뀌었습니다.");
        if (reship) return reshipShortage(r, it, qty, key, now);
        int eventCnt = it.outOfStockEventCnt + 1;
        // ② 재고 확보 해제 + 현장 발견 예외. 일반 주문 확보는 주문 상품으로 찾는다 (IC-483 A ②)
        //    재고 행보다 회원 행을 먼저: 뒤의 공급 곤란 통지가 회원 행을 공유 잠금으로 확인한다 (구현 IM-971 A)
        orders.lockDiscountsBeforeStock(List.of(o));
        commitments.release(List.of(new ReleaseLine(it.orderItemId, qty, key)), ReleaseReason.OUT_OF_STOCK);
        // ③ 주문 상품
        List<OrderShipmentItem> oItems = orders.lockItems(o.orderId);
        ShortageApplied applied = orders.applyShortage(o, oItems, it.orderItemId, qty, r.shipmentRequestId, itemId, key, now);
        // ③-2 남은 수량을 이미 배송 완료된 박스가 채우면 배송 완료로 다시 판정 (OC-256 A, IM-106 A). 배송 완료 일시는 결품 일시가 아니라 판정 근거 박스의 날
        if (!applied.itemCanceled()) {
            OrderShipmentItem oi = oItems.stream().filter(x -> x.orderItemId == it.orderItemId).findFirst().orElseThrow();
            if ("SHIPPED".equals(oi.orderItemStatusCd))
                judge.judge(oi.orderItemId, OrderShipmentSupport.requiredQty(oi), "CANCEL_QTY_INCREASED")
                        .ifPresent(j -> orders.markDelivered(o, oItems, oi.orderItemId, j, itemId, key, qty,
                                "피킹 결품으로 다시 판정 (출고 요청 상품 ID " + itemId + ")", now));
        }
        closeIfFinished(r, itemId, key, now);
        // ⑤ 결품 환불 요청
        RefundRequestRow refund = refunds.createOutOfStock(new OutOfStockRefund(itemId, eventCnt, key, qty, applied.itemCanceled(), applied.deliveryFeeRefundable()), now);
        return new ShortageResult(true, null, key, r.shipmentRequestStatusCd, refund == null ? null : refund.refundRequestId);
    }

    /**
     * 재발송할 상품이 창고에 없음 (STB-78). 재발송에 잡은 재고만 풀고 실물 수량을 맞추며, 원래 박스의 재발송 수량을 되돌려(DC-125 A) 재고가 생기면 다시 재발송할 수 있게 한다.
     * 주문 상품은 이미 보낸 것이라 취소하지 않고 환불과 고객 통지도 만들지 않는다. 못 보낸 수량의 환불은 정하지 않았다(결정 대기 28번).
     */
    private ShortageResult reshipShortage(ShipmentRequestRow r, ShipmentRequestItemRow it, int qty, String key, LocalDateTime now) {
        if (mapper.addShortageReshippedQty(new ItemQtyChange(it.originalShipmentWaybillId, it.originalShipmentRequestItemId, -qty, null)) == 0)
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "원래 박스의 재발송 수량을 되돌릴 수 없습니다. 운송장 " + it.originalShipmentWaybillId);
        commitments.release(List.of(new ReleaseLine(it.orderItemId, qty, key, it.shipmentRequestItemId)), ReleaseReason.OUT_OF_STOCK);
        closeIfFinished(r, it.shipmentRequestItemId, key, now);
        return new ShortageResult(true, null, key, r.shipmentRequestStatusCd, null);
    }

    /** 요청이 다 끝났으면 닫는다 (출고 + 결품 + 취소 = 요청, 취소 대기 없음, DC-50 A) */
    private void closeIfFinished(ShipmentRequestRow r, long itemId, String key, LocalDateTime now) {
        List<ShipmentRequestItemRow> items = mapper.findRequestItems(List.of(r.shipmentRequestId));
        boolean finished = items.stream().allMatch(i -> i.shippedQty + i.outOfStockQty + i.canceledQty == i.requestQty && i.cancelPendingQty == 0);
        if (finished) {
            boolean anyShipped = items.stream().anyMatch(i -> i.shippedQty > 0);
            String before = r.shipmentRequestStatusCd;
            r.expectStatusCd = before;
            r.expectRowVer = r.rowVer;
            r.shipmentRequestStatusCd = anyShipped ? "SHIPPED" : "CANCELED";
            r.statusChangedAt = now;
            r.requestCompletedAt = anyShipped ? now : null;
            if (!anyShipped) {
                r.canceledAt = now;
                r.shipmentRequestCancelReasonCd = "OUT_OF_STOCK";
            }
            if (mapper.updateRequest(r) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청이 다른 처리에서 바뀌었습니다.");
            r.rowVer++;
            history.request(r, before, "OUT_OF_STOCK", null, itemId, key, items, now);
        }
    }

    // ---------------------------------------------------------------- 출고 생성

    /**
     * 창고 작업 중이거나 일부만 출고된 요청들로 출고(출발 대기)를 만든다(나눠 보내기, 박스 일부만 출고 확정 무효로 되돌린 뒤 다시 보내기). 수령인·주소·서비스 유형·창고가 같아야 합친다 (DC-24 B, 합포장).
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
        OrderShipmentOrder o = first.orderId == null ? null : byOrder.get(first.orderId);
        if (reqs.size() > 1 && reqs.stream().anyMatch(ShipmentRequestRow::nonOrder))
            throw new BusinessException(ErrorCode.SHIPMENT_MERGE_NOT_ALLOWED, "비주문 출고는 다른 요청과 한 출고로 합치지 않습니다.");   // IM-869 A
        for (ShipmentRequestRow r : reqs) {
            if (!"WAREHOUSE_WORKING".equals(r.shipmentRequestStatusCd) && !"PARTIALLY_SHIPPED".equals(r.shipmentRequestStatusCd))
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "창고 작업 중이거나 일부만 출고된 요청만 출고로 만들 수 있습니다. 요청 " + r.shipmentRequestId);
            if (r.warehouseId != first.warehouseId || !r.deliveryServiceTypeCd.equals(first.deliveryServiceTypeCd)
                    || o != null && !sameAddress(o, byOrder.get(r.orderId)))
                throw new BusinessException(ErrorCode.SHIPMENT_MERGE_NOT_ALLOWED, "수령인·주소·서비스 유형·창고가 같은 요청만 한 출고로 합칩니다.");
        }
        ShipmentRow s = new ShipmentRow();
        s.shipmentStatusCd = "AWAITING_DISPATCH";
        s.statusChangedAt = now;
        if (o == null) fillNonOrderRecipient(s, first);
        else fillRecipient(s, o);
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
        history.shipment(s, null, "WAYBILL_ISSUED", now);
        return s;
    }

    private static void fillRecipient(ShipmentRow s, OrderShipmentOrder o) {
        s.recipientNm = o.recipientNm;
        s.recipientMobilePhoneNumberEnc = o.recipientMobilePhoneNumberEnc;
        s.postalCodeVal = o.postalCodeVal;
        s.roadAddr = o.roadAddr;
        s.lotNumberAddr = o.lotNumberAddr;
        s.detailAddressEnc = o.detailAddressEnc;
        s.deliveryPlaceCd = o.deliveryPlaceCd;
        s.deliveryRequestEnc = o.deliveryRequestEnc;
        s.remoteAreaCd = o.remoteAreaCd;
    }

    /** 비주문 출고의 받는 사람: 요청에 둔 암호문, 이미 비웠으면(출고 취소·무효 뒤, 나눠 보내기) 마지막 출고 행 (DC-234 A) */
    private void fillNonOrderRecipient(ShipmentRow s, ShipmentRequestRow r) {
        s.piiRetentionReasonCd = "NON_ORDER_DELIVERY";
        if (r.nonOrderRecipientJsonEnc != null) {
            NonOrderRecipient.decrypt(cipher, r.nonOrderRecipientJsonEnc).fill(s, cipher);
            return;
        }
        ShipmentRow last = mapper.findLastShipmentOfRequest(r.shipmentRequestId);
        if (last == null || last.detailAddressEnc == null)
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "받는 사람 정보가 남아 있지 않습니다. 요청을 취소하고 다시 등록하세요.");
        s.recipientNm = last.recipientNm;
        s.recipientMobilePhoneNumberEnc = last.recipientMobilePhoneNumberEnc;
        s.postalCodeVal = last.postalCodeVal;
        s.roadAddr = last.roadAddr;
        s.lotNumberAddr = last.lotNumberAddr;
        s.detailAddressEnc = last.detailAddressEnc;
        s.deliveryPlaceCd = last.deliveryPlaceCd;
        s.deliveryRequestEnc = last.deliveryRequestEnc;
        s.remoteAreaCd = last.remoteAreaCd;
    }

    /** 출고 요청 원인 → 재고 원장 사유 (7-1 A) */
    static String ledgerReason(String shipmentRequestReasonCd) {
        return switch (shipmentRequestReasonCd) {
            case "ORDER" -> "SALES_SHIPMENT";
            case "NON_ORDER" -> "NON_ORDER_SHIPMENT";
            default -> "RESHIP_SHIPMENT";
        };
    }

    /** 요청들의 주문 행을 ID 순으로 잠근다 (되돌리기 WarehouseUndoService도 쓴다) */
    public TreeMap<Long, OrderShipmentOrder> lockOrdersOf(Collection<Long> requestIds) {
        TreeSet<Long> orderIds = new TreeSet<>();
        for (Long id : requestIds) {
            ShipmentRequestRow r = mapper.findRequest(id);
            if (r == null) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "출고 요청이 없습니다. " + id);
            if (r.orderId != null) orderIds.add(r.orderId);   // 비주문 출고는 주문이 없다
        }
        TreeMap<Long, OrderShipmentOrder> out = new TreeMap<>();
        for (Long orderId : orderIds) out.put(orderId, orders.lockOrder(orderId));
        return out;
    }

    /** 잠근 주문들의 회원 행 공유 잠금 (재고 잠금 전, 구현 IM-971 A). 출고 확정 무효가 부른다 */
    public void lockMembersBeforeStock(TreeMap<Long, OrderShipmentOrder> byOrder) {
        orders.lockMembersBeforeStock(byOrder.values());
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
            int boxNo = mapper.countWaybills(shipmentId) + 1;   // 요청 상품보다 먼저 센다: 겹친 같은 요청이 새 키로 택배사 송장을 하나 더 받지 않게 (STB-94)
            List<ShipmentRequestItemRow> its = mapper.findRequestItemsByIds(lines.stream().map(PackLine::shipmentRequestItemId).toList());
            checkPackable(s, lines, its);
            Map<Long, ShipmentRequestItemRow> byId = new HashMap<>();
            its.forEach(i -> byId.put(i.shipmentRequestItemId, i));
            Long declared = declaredValues.forNewBox(lines.stream().map(l -> new DeclaredValues.Line(byId.get(l.shipmentRequestItemId()).orderItemId,
                    byId.get(l.shipmentRequestItemId()).skuId, l.qty(), byId.get(l.shipmentRequestItemId()).freebieOrderId)).toList());
            String key = "ISSUE:" + s.shipmentNo + ":" + boxNo;
            return new Prep(key, issueRequest(s, key, boxSizeCd, lines.stream().mapToInt(PackLine::qty).sum(), declared, its.stream().map(i -> i.orderId).toList()));
        });
        String trackingNo;
        try {
            trackingNo = carrier.issue(p.request());
        } catch (CourierException e) {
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
            ShipmentWaybillRow wb = new ShipmentWaybillRow();
            wb.shipmentId = shipmentId;
            wb.labelAddressVer = s.deliveryAddressVer;
            wb.trackingNo = trackingNo;
            wb.externalVendorId = vendors.id(props.carrierVendorCd());   // 업체 코드 → 행 (IM-549 A)
            wb.courierCustomerCd = w.courierCustomerCd;
            wb.waybillIssuedAt = now;
            wb.boxSizeCd = boxSizeCd;
            wb.declaredValueAmt = p.request().declaredValueAmt();
            try {
                mapper.insertWaybill(wb);
            } catch (DuplicateKeyException e) {
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "같은 박스 송장이 이미 등록됐습니다: " + trackingNo);
            }
            for (PackLine l : lines) {
                if (mapper.addPackedQty(new ItemQtyChange(l.shipmentRequestItemId(), 0, l.qty(), null)) == 0)
                    throw new BusinessException(ErrorCode.PACK_QTY_EXCEEDED, "요청 상품 " + l.shipmentRequestItemId() + "에 담을 수 있는 수량을 넘습니다.");
                WaybillItemRow wi = new WaybillItemRow();
                wi.shipmentWaybillId = wb.shipmentWaybillId;
                wi.shipmentRequestItemId = l.shipmentRequestItemId();
                wi.packedQty = l.qty();
                mapper.insertWaybillItem(wi);
            }
            // 출고와 요청이 이어진 지금부터 받는 사람은 출고 행에만 둔다 (DC-234 A)
            for (Long id : new TreeSet<>(items.stream().filter(i -> "NON_ORDER".equals(i.shipmentRequestReasonCd)).map(i -> i.shipmentRequestId).toList()))
                mapper.clearNonOrderRecipient(id, new ShipmentRow());
            s.expectStatusCd = s.shipmentStatusCd;
            s.expectRowVer = s.rowVer;
            s.validWaybillCnt++;
            if (mapper.updateShipment(s) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고가 다른 처리에서 바뀌었습니다.");
            return new IssuedWaybill(wb.shipmentWaybillId, trackingNo);
        });
    }

    /** 택배사에 보낼 발번 요청. 보내는 곳·고객 코드는 창고 행, 받는 곳은 출고 행 (재발번도 같은 모양, DC-8 A) */
    public WaybillIssueRequest issueRequest(ShipmentRow s, String key, String boxSizeCd, int itemQty, Long declaredValueAmt, Collection<Long> orderIds) {
        // 공동현관 출입 방법은 출고에 두지 않고 보낼 때 주문에서 읽는다 (DC-7 A). 합포장은 받는 곳이 같으므로 가장 나중 주문의 것
        var entrance = orders.entranceAccess(orderIds);
        WarehouseRow w = mapper.findWarehouse(s.warehouseId);
        return new WaybillIssueRequest(key, w.courierCustomerCd, w.courierPickupBranchCd, w.waybillDisplayNm, w.postalCodeVal,
                w.roadAddr + (w.detailAddr == null ? "" : " " + w.detailAddr), w.representativePhoneNo,
                s.recipientNm, cipher.decryptToString(s.recipientMobilePhoneNumberEnc), s.postalCodeVal,
                s.roadAddr + " " + cipher.decryptToString(s.detailAddressEnc), boxSizeCd, itemQty, declaredValueAmt,
                s.deliveryPlaceCd, s.deliveryRequestEnc == null ? null : cipher.decryptToString(s.deliveryRequestEnc),
                entrance == null ? null : entrance.entranceAccessMethodCd,
                entrance == null || entrance.entranceAccessEnc == null ? null : cipher.decryptToString(entrance.entranceAccessEnc));
    }

    private void checkPackable(ShipmentRow s, List<PackLine> lines, List<ShipmentRequestItemRow> items) {
        if (!"AWAITING_DISPATCH".equals(s.shipmentStatusCd) || s.cancelRequestedAt != null)
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "출발 대기 출고에만 박스를 더할 수 있습니다.");
        if (s.detailAddressEnc == null)   // 송장 없이 7일이 지나 받는 사람 정보를 비운 출고 (V36)
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "송장을 받지 않은 채 7일이 지나 받는 사람 정보를 지운 출고입니다. 출고를 새로 만드세요.");
        if (items.size() != lines.size()) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "없는 요청 상품이 있습니다.");
        Map<Long, ShipmentRequestItemRow> byId = new HashMap<>();
        items.forEach(i -> byId.put(i.shipmentRequestItemId, i));
        for (PackLine l : lines) {
            ShipmentRequestItemRow i = byId.get(l.shipmentRequestItemId());
            if (l.rowVer() != null && l.rowVer() != i.rowVer)
                throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "화면을 연 뒤 이 상품의 수량이 바뀌었습니다. 이미 처리됐는지 다시 열어 확인하세요. 요청 상품 " + i.shipmentRequestItemId);
            if (!"WAREHOUSE_WORKING".equals(i.shipmentRequestStatusCd) && !"PARTIALLY_SHIPPED".equals(i.shipmentRequestStatusCd))
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "창고 작업 중인 요청의 상품만 담을 수 있습니다. 요청 상품 " + i.shipmentRequestItemId);
            if (i.warehouseId != s.warehouseId)
                throw new BusinessException(ErrorCode.SHIPMENT_MERGE_NOT_ALLOWED, "출고 창고와 요청 창고가 다릅니다.");
            if (i.freebieOrderId != null && "ORDER".equals(i.shipmentRequestReasonCd)
                    && items.stream().noneMatch(x -> x.orderItemId != null && java.util.Objects.equals(x.orderId, i.orderId)))
                throw new BusinessException(ErrorCode.PACK_QTY_EXCEEDED, "첫 사은품은 구매 상품과 같은 박스에 담으세요. 결품이면 사은품 후속 발송으로 처리하세요.");
            if (i.freebieOrderId != null && l.qty() != i.requestQty)
                throw new BusinessException(ErrorCode.PACK_QTY_EXCEEDED, "사은품은 전량을 한 박스에 함께 담으세요.");
            if (i.packableQty() < l.qty())
                throw new BusinessException(ErrorCode.PACK_QTY_EXCEEDED, "요청 상품 " + i.shipmentRequestItemId + "에 담을 수 있는 수량은 " + i.packableQty() + "입니다.");
            if ("N".equals(i.bundleDeliveryYn) && lines.size() > 1)
                throw new BusinessException(ErrorCode.BUNDLE_DELIVERY_VIOLATED, "묶음 배송 불가 상품은 운송장에 그 상품 하나만 담습니다. 요청 상품 " + i.shipmentRequestItemId);
        }
    }

    // ---------------------------------------------------------------- 포장 확인

    @Transactional
    public void verifyPack(long waybillId, String methodCd) { verifyPack(waybillId, methodCd, null); }

    /**
     * 박스 포장 확인 (DC-77 B): 일시·확인 작업자(관리자)·방식(바코드 검수 / 수기 실물 확인). 그날의 운임표에서 택배사에 낼 운임을 복사한다 (DC-11 A, DC-252 A).
     *
     * @param weightGram 잰 무게. 비우면 무게와 상관없이 정해지는 운임만 고른다. 맞는 운임이 없어도 출고는 막지 않는다
     */
    @Transactional
    public void verifyPack(long waybillId, String methodCd, Integer weightGram) {
        long adminId = requireAdmin();
        if (!PACK_METHODS.contains(methodCd)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "포장 확인 방식이 잘못됐습니다: " + methodCd);
        ShipmentWaybillRow w = mapper.lockWaybill(waybillId);
        if (w == null) throw new BusinessException(ErrorCode.WAYBILL_NOT_FOUND, "운송장이 없습니다. " + waybillId);
        if (!"WAYBILL_ISSUED".equals(w.shipmentWaybillStatusCd))
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "송장 발번 상태의 운송장만 포장 확인합니다. 지금 " + w.shipmentWaybillStatusCd);
        if ("BARCODE_SCAN".equals(methodCd) && freebies != null && freebies.manualPackRequired(waybillId))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "바코드가 없는 사은품은 수기 실물 확인으로 확인하세요.");
        w.packVerifiedAt = now();
        w.packVerifiedByAdminUserId = adminId;
        w.packVerificationMethodCd = methodCd;
        w.weightGramVal = weightGram;
        // 도착 보장 배송은 아직 팔지 않아 출고는 모두 일반 배송이다
        CourierRateService.Applied a = rates.apply("SHIP", "STANDARD", w.boxSizeCd, mapper.findShipment(w.shipmentId).remoteAreaCd, weightGram, w.packVerifiedAt.toLocalDate()).orElse(null);
        w.courierRateId = a == null ? null : a.courierRateId();
        w.baseFreightAmt = a == null ? null : a.baseFreightAmt();
        w.surchargeFreightAmt = a == null ? null : a.surchargeFreightAmt();
        w.freightBearerCd = a == null ? null : "COMPANY";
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
        List<ShipmentWaybillRow> waybills = mapper.findValidWaybills(shipmentId);
        // 요청 상품마다 한 줄. 원장 사유는 요청 원인으로 고른다: 주문 → 판매 출고, 출고 누락 재발송 → 재발송 출고 (7-1 A, IC-169 A)
        Map<Long, ShipLine> ship = new LinkedHashMap<>();
        for (ShipmentLine l : lines)
            if (l.freebieOrderId == null) ship.merge(l.shipmentRequestItemId, new ShipLine(l.shipmentRequestId, l.shipmentRequestItemId, l.orderItemId, l.skuId, l.packedQty,
                            ledgerReason(l.shipmentRequestReasonCd)),
                    (a, b) -> new ShipLine(a.shipmentRequestId(), a.shipmentRequestItemId(), a.orderItemId(), a.skuId(), a.qty() + b.qty(),
                            a.ledgerReasonCd()));
        List<ShipLine> shipLines = new ArrayList<>(ship.values());

        String reason = null, message = null;
        if (reqs.stream().anyMatch(r -> r.activeHoldCnt > 0)) { reason = "REQUEST_HELD"; message = "보류 중인 출고 요청이 있습니다."; }
        else if (waybills.stream().anyMatch(ShipmentWaybillRow::carrierCancelOpen)) { reason = "OTHER"; message = "택배사 송장 취소를 끝내지 못한 박스가 있습니다. 재발번이나 출발 전 취소를 다시 하세요."; }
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

        // 재고 출고 차감 (IM-68 A) → 운송장 상품의 확보 ID (DC-75 A). 재고 행보다 회원 행을 먼저 (뒤의 출고 안내, 구현 IM-971 A)
        orders.lockMembersBeforeStock(byOrder.values());
        Map<Long, Long> commitments = stock.ship(shipmentId, s.warehouseId, shipLines, now);
        Map<Long, List<ShipmentLine>> giftLines = lines.stream().filter(l -> l.freebieOrderId != null)
                .collect(java.util.stream.Collectors.groupingBy(l -> l.freebieOrderId, TreeMap::new, java.util.stream.Collectors.toList()));
        for (var entry : giftLines.entrySet().stream().sorted(java.util.Comparator.comparingLong(e -> freebies.stockId(e.getKey()))).toList()) {
            var firstGift = entry.getValue().getFirst();
            if (entry.getValue().stream().anyMatch(l -> l.shipmentWaybillId != firstGift.shipmentWaybillId))
                throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "사은품 부분 출고는 허용하지 않습니다.");
            freebies.ship(entry.getKey(), s.warehouseId, shipmentId, firstGift.shipmentWaybillId, entry.getValue().stream().mapToInt(l -> l.packedQty).sum(), now);
        }
        Map<Long, Integer> qtyByRequestItem = new TreeMap<>();
        for (ShipmentLine l : lines) {
            if (l.freebieOrderId == null) mapper.setWaybillItemCommitment(new ItemQtyChange(l.shipmentWaybillId, l.shipmentRequestItemId, 0, commitments.get(l.shipmentRequestItemId)));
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
        // 도착 예정일 (DC-231 A, 구현 IM-393 A): 1차는 집화 이벤트가 없어 출발 일자 + 일반 2·도서산간 3영업일(토·일만 뺌, 영업일 달력 전 [확인 필요])
        mapper.setExpectedDeliveryDt(shipmentId, expectedDeliveryDt(now.toLocalDate(), s.remoteAreaCd), new ShipmentRow());

        lines.stream().filter(l -> l.orderItemId != null && "ORDER".equals(l.shipmentRequestReasonCd)).map(l -> l.orderId).distinct()
                .forEach(id -> { if (freebies != null) freebies.markMissingAtProductDispatch(id, now); });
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

        // 주문: 주문 상품 출고 요청 → 출고, 첫 출고 일시 (1-7 A, OC-257 A). 재발송 줄은 주문 상품 상태·이력을 그대로 둔다 (IM-136 A, 출고 조 11항)
        Map<Long, Map<Long, Integer>> qtyByOrder = new TreeMap<>();
        for (ShipmentLine l : lines)
            if ("ORDER".equals(l.shipmentRequestReasonCd) && l.orderItemId != null)
                qtyByOrder.computeIfAbsent(l.orderId, k -> new HashMap<>()).merge(l.orderItemId, l.packedQty, Integer::sum);
        qtyByOrder.forEach((orderId, q) -> {
            List<OrderShipmentItem> items = orders.lockItems(orderId);
            orders.markShipped(byOrder.get(orderId), items, q, shipmentId, now);
        });
        qtyByOrder.keySet().forEach(id -> { if (freebies != null) freebies.ensureFollowUp(id, now); });
        // 출고 안내 (구현 IM-259 A): 같은 트랜잭션에서 대기 행
        notices.shipped(shipmentId, byOrder.values(), waybills.stream().map(w -> w.trackingNo).toList());
        return WorkResult.ok();
    }
}
