package com.shop.order.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.service.ShipmentRequestService;
import com.shop.delivery.service.ShipmentRequestService.CanceledLine;
import com.shop.inventory.service.StockCommitmentService;
import com.shop.inventory.service.StockCommitmentService.ReleaseLine;
import com.shop.inventory.service.StockCommitmentService.ReleaseReason;
import com.shop.inventory.service.StockTransferService;
import com.shop.inventory.service.StockTransferService.Waiting;
import com.shop.order.domain.OrderItemShortageChange;
import com.shop.order.domain.OrderItemStatusHistRow;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.mapper.OrderMapper;
import com.shop.payment.service.RefundRequestService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 1차 고객 출고 전 주문 전체 취소 (주문 OC-370 A, 결제 PYC-218 A, 구현 IM-388 A·IM-389 B). 한 트랜잭션에서:
 * 주문 행 → 주문 상품 상세 → 출고 요청(ID 순) 잠금 → 출고 요청 취소(ORDER_CANCELED) → 재고 확보 해제(ORDER_CANCELED, 키 DLV_REQ:, IC-538 A)
 * → 주문 상품 취소(CUSTOMER_ACTION) → 주문 상태 다시 요약 → 환불 요청(CANCEL:{주문 ID}:{결제 ID}). PG 취소는 커밋 뒤 환불 처리기가 보낸다.
 * <ul>
 *   <li>받는 상태: 취소되지 않은 주문 상품이 모두 출고 요청이고, 출고 요청이 모두 출고 대기·재고 입고 대기(보류 여부와 관계없이). 결제 대기 주문은 받지 않는다(만료 경로, IM-389 B).</li>
 *   <li>이미 고객 취소로 전체 취소된 주문이면 아무것도 바꾸지 않는다(두 번 누름 200, IM-388 A). 다른 이유로 끝난 주문은 409.</li>
 *   <li>창고 이동을 함께 기다리던 다른 주문이 이 취소로 채워지면 같은 트랜잭션에서 할당하고 재고 대기를 푼다 (IC-471 A, STB-146).
 *       그 주문들도 재고보다 먼저, 자기 주문과 함께 번호 순으로 잠근다: 주문 → 주문 상품 → 출고 요청 → 현재고 → 입고 예정.</li>
 * </ul>
 */
@Service
public class OrderCancelService {
    @org.springframework.beans.factory.annotation.Autowired
    private com.shop.freebie.FreebieFulfillmentService freebies;

    private final OrderMapper mapper;
    private final OrderSummaryWriter summary;
    private final ShipmentRequestService requests;
    private final StockCommitmentService commitments;
    private final RefundRequestService refunds;
    private final Clock clock;
    private final StockTransferService transfers;
    private final TransactionTemplate tx;

    private final com.shop.order.discount.OrderCoupons coupons;
    private final com.shop.order.discount.OrderPoints points;
    private final com.shop.order.discount.EmployeeLimits employees;

    public OrderCancelService(OrderMapper mapper, OrderSummaryWriter summary, ShipmentRequestService requests,
                              StockCommitmentService commitments, RefundRequestService refunds, Clock clock,
                              StockTransferService transfers, PlatformTransactionManager tm, com.shop.order.discount.OrderCoupons coupons, com.shop.order.discount.OrderPoints points, com.shop.order.discount.EmployeeLimits employees) {
        this.transfers = transfers;
        this.tx = new TransactionTemplate(tm);
        this.employees = employees;
        this.points = points;
        this.coupons = coupons;
        this.mapper = mapper;
        this.summary = summary;
        this.requests = requests;
        this.commitments = commitments;
        this.refunds = refunds;
        this.clock = clock;
    }

    /** 잠그는 사이 함께 기다리는 주문이 늘었으면 아무것도 바꾸지 않은 채 잠금을 놓고 처음부터 다시 한다 (모두 세 번, 끝내 안 되면 409 LOCK_CONFLICT_RETRY) */
    public void cancelByCustomer(long memberId, String orderNo) {
        boolean joined = TransactionSynchronizationManager.isActualTransactionActive();
        for (int attempt = 1; !Boolean.TRUE.equals(tx.execute(st -> cancel(memberId, orderNo))); attempt++)
            if (joined || attempt == 3) throw new BusinessException(ErrorCode.LOCK_CONFLICT_RETRY, "다른 처리와 겹쳤습니다. 잠시 뒤 다시 시도해 주세요.");
    }

    /** 끝났으면 true. 잠그지 않은 주문이 함께 기다리면 아무것도 바꾸지 않고 false */
    private boolean cancel(long memberId, String orderNo) {
        Long orderId = mapper.findMemberOrderId(memberId, orderNo);
        if (orderId == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다.");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        List<Long> itemIds = mapper.findOrderItemIds(orderId);
        TreeSet<Long> orderIds = ordersWaitingWith(orderId, transfers.waitingWith(itemIds));
        OrderShipmentOrder o = null;
        for (Long id : orderIds) {
            OrderShipmentOrder locked = mapper.lockForShipment(id);
            if (id == orderId.longValue()) o = locked;
        }
        List<OrderShipmentItem> items = mapper.lockShipmentItems(orderId);
        List<OrderShipmentItem> open = items.stream().filter(i -> !"CANCELED".equals(i.orderItemStatusCd)).toList();
        if (open.isEmpty()) {
            if (mapper.existsCustomerCancel(orderId)) return true;
            throw new BusinessException(ErrorCode.ORDER_NOT_CANCELABLE, "이미 취소된 주문입니다.");
        }
        for (OrderShipmentItem it : open)
            if (!"SHIPMENT_REQUESTED".equals(it.orderItemStatusCd))
                throw new BusinessException(ErrorCode.ORDER_NOT_CANCELABLE, "출고 전 결제 완료 주문만 취소할 수 있습니다. 주문 상품 " + it.orderItemNo + " " + it.orderItemStatusCd);
        // 자기 주문을 잠갔으므로 이제 이 이동의 도착·취소 확정은 끼어들지 못한다. 기다리던 사이 바뀌었는지 다시 읽는다
        List<Waiting> waiting = transfers.waitingWith(itemIds);
        if (!orderIds.containsAll(ordersWaitingWith(orderId, waiting))) return false;
        requests.lockForOrders(orderIds);
        // 출고 요청 (작업 지시 뒤면 409)
        List<CanceledLine> lines = requests.cancelForOrder(orderId, now);
        points.lockMember(o.memberId);   // 회원 → 재고 순서. 적립금을 되돌리므로 배타
        coupons.lockBeforeStock(List.of(orderId));
        // 재고 확보 해제: 주문 상품마다 남은 확보 전부
        Map<Long, String> keyByItem = new LinkedHashMap<>();
        for (CanceledLine l : lines) keyByItem.putIfAbsent(l.orderItemId(), l.releaseKey());
        List<ReleaseLine> release = new ArrayList<>();
        keyByItem.forEach((id, key) -> release.add(new ReleaseLine(id, null, key)));
        if (!release.isEmpty()) commitments.release(release, ReleaseReason.ORDER_CANCELED);
        transfers.reassignAfterCancel(waiting.stream().map(Waiting::inboundPlanId).toList());
        RefundRequestService.PointShare back = refunds.pointsLeft(orderId);   // 취소 수량을 바꾸기 전에
        long employeeBack = employees.left(orderId);
        // 주문 상품
        for (OrderShipmentItem it : open) {
            OrderItemShortageChange c = new OrderItemShortageChange();
            c.orderItemId = it.orderItemId;
            c.qty = it.orderQty - it.canceledQty;
            c.beforeStatusCd = it.orderItemStatusCd;
            c.afterStatusCd = "CANCELED";
            c.rowVer = it.rowVer;
            if (mapper.cancelItemByCustomer(c) == 0)
                throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품 " + it.orderItemId + "이 다른 처리에서 바뀌었습니다.");
            it.rowVer++;
            OrderItemStatusHistRow h = new OrderItemStatusHistRow();
            h.orderItemId = it.orderItemId;
            h.afterOrderItemRowVer = it.rowVer;
            h.beforeStatusCd = it.orderItemStatusCd;
            h.afterStatusCd = "CANCELED";
            h.statusChangeReasonCd = "CUSTOMER_ACTION";
            h.statusChangedAt = now;
            mapper.insertStatusHist(h);
            it.orderItemStatusCd = "CANCELED";
            it.canceledQty = it.orderQty;
        }
        employees.canceled(orderId, employeeBack);
        coupons.ended(orderId, o.memberId, items, false, now);   // 쿠폰과 사은품 행사 예산을 돌린 뒤 예약 상태를 해제한다.
        if (freebies != null) freebies.releaseIfAllEnded(orderId, now);
        summary.resummarize(o, items);
        refunds.createCustomerCancel(orderId, back, now);
        return true;
    }

    /** 자기 주문과 같은 이동을 기다리는 주문 ID (작은 번호부터) */
    private TreeSet<Long> ordersWaitingWith(long orderId, List<Waiting> waiting) {
        TreeSet<Long> ids = new TreeSet<>(List.of(orderId));
        if (!waiting.isEmpty()) ids.addAll(mapper.findOrderIdsOfItems(waiting.stream().map(Waiting::orderItemId).toList()));
        return ids;
    }
}
