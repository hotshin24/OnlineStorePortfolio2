package com.shop.delivery.service;

import com.shop.common.time.BusinessCalendar;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.domain.ItemShortageChange;
import com.shop.delivery.domain.ShipmentRequestItemRow;
import com.shop.delivery.domain.ShipmentRequestRow;
import com.shop.delivery.domain.WarehouseRow;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.inventory.domain.CommitmentPlace;
import com.shop.inventory.service.StockShipmentService;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.service.OrderShipmentSupport;
import com.shop.product.service.ProductOrderService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 결제 완료 주문의 출고 요청 생성 (IM-62 B, IM-63 A). 결제 승인 반영 트랜잭션 안에서 부른다(MANDATORY): 출고 요청 일시와
 * 주문 상품 출고 요청 일시를 같은 값으로 같은 트랜잭션에서 쓴다 (정책명세 출고 요청 생성 조, 1-5 A).
 * <ul>
 *   <li>요청 단위: 주문 1건에 1건, 배송 서비스 유형·약정 공급 일자가 다르면 나눈다 (DC-23 A). 생성 중복 방지 키
 *       ORDER:{주문 ID}:{배송 서비스 유형}:{약정 공급 일자 yyyyMMdd 또는 NONE} (IM-64 B, DC-31 A). 같은 키가 있으면 다시 만들지 않는다.</li>
 *   <li>상태: 줄 중 하나라도 확보가 보관 센터 행이면 재고 입고 대기, 아니면 출고 대기 (DC-65 C, DC-170 A, IM-65 A).</li>
 *   <li>기한: 기산일 = 결제 완료일, 법정 출고 기한 = 기산일 + 3영업일 (DC-3 A, IM-69 A). 창고는 사용 중인 출고 센터 (DC-66 A).</li>
 *   <li>요청 상품: 주문 상품 1줄씩, 묶음 배송 가능 여부는 판매 상세에서 복사 (DC-176 A), 수량 = 주문 수량 − 취소 수량.</li>
 * </ul>
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ShipmentRequestService {

    private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("yyyyMMdd");

    @org.springframework.beans.factory.annotation.Autowired
    private com.shop.freebie.FreebieFulfillmentService freebies;
    private final DeliveryMapper mapper;
    private final DeliveryHistory history;
    private final OrderShipmentSupport orders;
    private final StockShipmentService stock;
    private final ProductOrderService products;

    private final BusinessCalendar calendar;

    public ShipmentRequestService(DeliveryMapper mapper, DeliveryHistory history, OrderShipmentSupport orders,
                                  StockShipmentService stock, ProductOrderService products, BusinessCalendar calendar) {
        this.calendar = calendar;
        this.mapper = mapper;
        this.history = history;
        this.orders = orders;
        this.stock = stock;
        this.products = products;
    }

    /** 결제 완료된 주문 상품의 출고 요청을 만들고 주문 상품을 출고 요청으로 바꾼다. 만든 요청 ID 목록 */
    public List<Long> createForPaidOrder(long orderId, LocalDateTime now) {
        OrderShipmentOrder o = orders.lockOrder(orderId);
        List<OrderShipmentItem> items = orders.lockItems(orderId);
        List<OrderShipmentItem> paid = items.stream().filter(i -> "PAID".equals(i.orderItemStatusCd)).toList();
        if (paid.isEmpty()) return List.of();
        for (OrderShipmentItem it : paid) {
            if (!"STANDARD".equals(it.deliveryServiceTypeCd))   // 주문 생성이 일반 배송만 받는다. 출고 마감 일시 정책(DC-55 A)은 도착 보장을 열 때
                throw new IllegalStateException("도착 보장 주문 상품 " + it.orderItemId + "의 출고 요청은 아직 만들지 않습니다.");
            if (it.currentPromisedSupplyDt != null)              // 예약 판매는 주문 생성이 거부한다 (IM-46 A)
                throw new IllegalStateException("약정 공급일이 있는 주문 상품 " + it.orderItemId + "의 출고 요청은 아직 만들지 않습니다.");
        }
        Map<Long, CommitmentPlace> places = stock.places(paid.stream().map(i -> i.orderItemId).toList());
        Map<Long, String> bundle = products.bundleDeliveryYn(paid.stream().map(i -> i.skuId).distinct().toList());
        WarehouseRow wh = mapper.findFulfillmentWarehouse();
        if (wh == null) throw new IllegalStateException("사용 중인 출고 센터가 없습니다.");

        Map<String, List<OrderShipmentItem>> groups = new LinkedHashMap<>();
        for (OrderShipmentItem it : paid) groups.computeIfAbsent(key(orderId, it), k -> new ArrayList<>()).add(it);

        LocalDate base = now.toLocalDate();
        Map<Long, Long> requestByItem = new LinkedHashMap<>();
        List<Long> created = new ArrayList<>();
        for (var g : groups.entrySet()) {
            if (mapper.findRequestByKey(g.getKey()) != null) continue;   // 재시도: 같은 키의 요청이 이미 있음 (DC-31 A)
            boolean storage = false;
            for (OrderShipmentItem it : g.getValue()) {
                CommitmentPlace p = places.get(it.orderItemId);
                if (p == null) throw new BusinessException(ErrorCode.COMMITMENT_NOT_FOUND, "주문 상품 " + it.orderItemId + "의 재고 확보가 없습니다.");
                storage |= waiting(p);
            }
            ShipmentRequestRow r = new ShipmentRequestRow();
            r.shipmentRequestReasonCd = "ORDER";
            r.shipmentRequestKeyVal = g.getKey();
            r.orderId = orderId;
            r.shipmentRequestStatusCd = storage ? "WAITING_STOCK" : "READY";
            r.requestedAt = now;
            r.statusChangedAt = now;
            r.legalShipDueBaseDt = base;
            r.legalShipDueDt = calendar.plusBusinessDays(base, 3);   // 법정 영업일 (IM-544 A)
            r.deliveryServiceTypeCd = g.getValue().get(0).deliveryServiceTypeCd;
            r.warehouseId = wh.warehouseId;
            mapper.insertRequest(r);
            List<ShipmentRequestItemRow> rows = new ArrayList<>();
            for (OrderShipmentItem it : g.getValue()) {
                ShipmentRequestItemRow ri = new ShipmentRequestItemRow();
                ri.shipmentRequestId = r.shipmentRequestId;
                ri.shipmentRequestReasonCd = "ORDER";
                ri.orderItemId = it.orderItemId;
                ri.skuId = it.skuId;
                ri.bundleDeliveryYn = bundle.get(it.skuId);
                ri.requestQty = it.orderQty - it.canceledQty;
                mapper.insertRequestItem(ri);
                rows.add(ri);
                requestByItem.put(it.orderItemId, r.shipmentRequestId);
            }
            if (freebies != null && created.isEmpty()) {
                freebies.attach(orderId, r.shipmentRequestId);
                rows = mapper.findRequestItems(List.of(r.shipmentRequestId));
            }
            history.request(r, null, "REQUEST_CREATED", null, rows, now);
            created.add(r.shipmentRequestId);
        }
        orders.markShipmentRequested(o, items, requestByItem, now);
        return created;
    }

    /** 고객 주문 취소로 푼 출고 요청 상품 줄: 주문 상품, 재고 해제 요청 키 DLV_REQ:{출고 요청 상품 ID}:{취소 뒤 누적 취소 수량} (IC-538 A) */
    public record CanceledLine(long orderItemId, String releaseKey) {}

    /** 주문들의 출고 요청을 번호 순으로 한 번에 잠근다. 주문 행을 먼저 잠근 뒤 부른다 (STB-146) */
    public void lockForOrders(java.util.Collection<Long> orderIds) {
        java.util.TreeSet<Long> ids = new java.util.TreeSet<>();
        for (Long id : orderIds) ids.addAll(mapper.findRequestIdsByOrder(id));
        if (!ids.isEmpty()) mapper.lockRequests(ids);
    }

    /**
     * 고객 출고 전 주문 취소 (주문 OC-370 A, 구현 IM-389 B). 호출자가 주문 행 → 주문 상품 상세를 잠근 뒤 부른다.
     * 그 주문의 출고 요청을 ID 순으로 잠그고, 취소되지 않은 요청이 모두 출고 대기·재고 입고 대기(작업 지시 전, 보류 여부와 관계없이)일 때만
     * 요청 상품 남은 수량을 줄 취소(ORDER_CANCELED)하고 요청을 취소(ORDER_CANCELED, 이력 사유 ORDER_CANCELED)한다. 아니면 409 ORDER_NOT_CANCELABLE.
     */
    public List<CanceledLine> cancelForOrder(long orderId, LocalDateTime now) {
        List<Long> ids = mapper.findRequestIdsByOrder(orderId);
        List<CanceledLine> out = new ArrayList<>();
        if (ids.isEmpty()) return out;
        List<ShipmentRequestRow> reqs = mapper.lockRequests(ids);
        for (ShipmentRequestRow r : reqs) {
            if ("CANCELED".equals(r.shipmentRequestStatusCd)) continue;
            if (!CustomerShipmentQuery.CANCELABLE.contains(r.shipmentRequestStatusCd))
                throw new BusinessException(ErrorCode.ORDER_NOT_CANCELABLE, "창고 작업이 시작된 주문은 취소할 수 없습니다. 출고 요청 " + r.shipmentRequestId + " " + r.shipmentRequestStatusCd);
        }
        for (ShipmentRequestRow r : reqs) {
            if ("CANCELED".equals(r.shipmentRequestStatusCd)) continue;
            for (ShipmentRequestItemRow it : mapper.findRequestItems(List.of(r.shipmentRequestId))) {
                int q = it.packableQty();
                if (q < 1) continue;
                if (mapper.cancelRequestItem(new ItemShortageChange(it.shipmentRequestItemId, q, "ORDER_CANCELED", now, it.rowVer)) == 0)
                    throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청 상품 " + it.shipmentRequestItemId + "이 다른 처리에서 바뀌었습니다.");
                if (it.orderItemId != null)
                    out.add(new CanceledLine(it.orderItemId, "DLV_REQ:" + it.shipmentRequestItemId + ":" + (it.canceledQty + q)));
            }
            String before = r.shipmentRequestStatusCd;
            r.expectStatusCd = before;
            r.expectRowVer = r.rowVer;
            r.shipmentRequestStatusCd = "CANCELED";
            r.statusChangedAt = now;
            r.requestCompletedAt = null;
            r.canceledAt = now;
            r.shipmentRequestCancelReasonCd = "ORDER_CANCELED";
            if (mapper.updateRequest(r) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청이 다른 처리에서 바뀌었습니다.");
            r.rowVer++;
            history.request(r, before, "ORDER_CANCELED", null, mapper.findRequestItems(List.of(r.shipmentRequestId)), now);
        }
        return out;
    }

    static String key(long orderId, OrderShipmentItem it) {
        return "ORDER:" + orderId + ":" + it.deliveryServiceTypeCd + ":"
                + (it.currentPromisedSupplyDt == null ? "NONE" : it.currentPromisedSupplyDt.format(YMD));
    }

    /** 재고 입고 대기로 둘 확보: 보관 센터 확보, 또는 이동 입고 대기 확보 (DC-170 A, 구현 IM-286 A) */
    public static boolean waiting(CommitmentPlace p) {
        return "STORAGE".equals(p.warehouseRoleCd) || "WAITING_INBOUND".equals(p.stockCommitmentStatusCd) || "RESERVED_INBOUND".equals(p.stockCommitmentStatusCd);
    }
}
