package com.shop.order.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.service.ShipmentRequestService;
import com.shop.delivery.service.ShipmentRequestService.CanceledLine;
import com.shop.inventory.service.StockCommitmentService;
import com.shop.inventory.service.StockCommitmentService.ReleaseLine;
import com.shop.inventory.service.StockCommitmentService.ReleaseReason;
import com.shop.order.domain.OrderItemShortageChange;
import com.shop.order.domain.OrderItemStatusHistRow;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.mapper.OrderMapper;
import com.shop.payment.service.RefundRequestService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1차 고객 출고 전 주문 전체 취소 (주문 OC-370 A, 결제 PYC-218 A, 구현 IM-388 A·IM-389 B). 한 트랜잭션에서:
 * 주문 행 → 주문 상품 상세 → 출고 요청(ID 순) 잠금 → 출고 요청 취소(ORDER_CANCELED) → 재고 확보 해제(ORDER_CANCELED, 키 DLV_REQ:, IC-538 A)
 * → 주문 상품 취소(CUSTOMER_ACTION) → 주문 상태 다시 요약 → 환불 요청(CANCEL:{주문 ID}:{결제 ID}). PG 취소는 커밋 뒤 환불 처리기가 보낸다.
 * <ul>
 *   <li>받는 상태: 취소되지 않은 주문 상품이 모두 출고 요청이고, 출고 요청이 모두 출고 대기·재고 입고 대기(보류 여부와 관계없이). 결제 대기 주문은 받지 않는다(만료 경로, IM-389 B).</li>
 *   <li>이미 고객 취소로 전체 취소된 주문이면 아무것도 바꾸지 않는다(두 번 누름 200, IM-388 A). 다른 이유로 끝난 주문은 409.</li>
 * </ul>
 */
@Service
public class OrderCancelService {

    private final OrderMapper mapper;
    private final OrderSummaryWriter summary;
    private final ShipmentRequestService requests;
    private final StockCommitmentService commitments;
    private final RefundRequestService refunds;
    private final Clock clock;

    private final com.shop.order.discount.OrderCoupons coupons;
    private final com.shop.order.discount.OrderPoints points;
    private final com.shop.order.discount.EmployeeLimits employees;

    public OrderCancelService(OrderMapper mapper, OrderSummaryWriter summary, ShipmentRequestService requests,
                              StockCommitmentService commitments, RefundRequestService refunds, Clock clock,
            com.shop.order.discount.OrderCoupons coupons, com.shop.order.discount.OrderPoints points, com.shop.order.discount.EmployeeLimits employees) {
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

    @Transactional
    public void cancelByCustomer(long memberId, String orderNo) {
        Long orderId = mapper.findMemberOrderId(memberId, orderNo);
        if (orderId == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다.");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        OrderShipmentOrder o = mapper.lockForShipment(orderId);
        List<OrderShipmentItem> items = mapper.lockShipmentItems(orderId);
        List<OrderShipmentItem> open = items.stream().filter(i -> !"CANCELED".equals(i.orderItemStatusCd)).toList();
        if (open.isEmpty()) {
            if (mapper.existsCustomerCancel(orderId)) return;
            throw new BusinessException(ErrorCode.ORDER_NOT_CANCELABLE, "이미 취소된 주문입니다.");
        }
        for (OrderShipmentItem it : open)
            if (!"SHIPMENT_REQUESTED".equals(it.orderItemStatusCd))
                throw new BusinessException(ErrorCode.ORDER_NOT_CANCELABLE, "출고 전 결제 완료 주문만 취소할 수 있습니다. 주문 상품 " + it.orderItemNo + " " + it.orderItemStatusCd);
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
        coupons.ended(orderId, o.memberId, items, false, now);   // 이 주문에 쓴 쿠폰을 돌려준다 (PM-13 A). 회원 공유 잠금은 재고 앞에서 잡았다
        summary.resummarize(o, items);
        refunds.createCustomerCancel(orderId, back, now);
    }
}
