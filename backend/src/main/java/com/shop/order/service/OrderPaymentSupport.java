package com.shop.order.service;

import com.shop.common.time.BusinessCalendar;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.service.StockCommitmentService;
import com.shop.inventory.service.StockCommitmentService.ReleaseLine;
import com.shop.inventory.service.StockCommitmentService.ReleaseReason;
import com.shop.order.domain.*;
import com.shop.order.mapper.OrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 결제 결과를 주문에 반영한다 (IM-58 A). 결제 모듈이 자기 트랜잭션 안에서 주문 행 → 결제 행 순으로 잠근 뒤 부른다 (3-6 A, MANDATORY).
 * <ul>
 *   <li>결제 완료: 주문 결제 대기 → 결제 완료, 주문 상품 결제 대기 → 결제 완료(이력 PAYMENT_APPROVED, 결제 ID), 재고 예약 → 할당 (4-5 A).</li>
 *   <li>결제 만료: 주문·주문 상품 → 결제 기한 경과, 이력은 승인 직전 기한 경과면 PAYMENT_TIMEOUT(계기 APPROVAL_GATE, OC-258 A·OC-285 A),
 *       시도 상한 도달이면 PAYMENT_FAILED(결제 ID, OC-246 A), 만료 배치면 PAYMENT_TIMEOUT(계기 EXPIRY_BATCH, 배치 실행 ID, IM-71 B),
 *       재고 예약 해제(해제 요청 키 ORD_HIST:{이력 ID}:, IC-220 B).</li>
 * </ul>
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OrderPaymentSupport {
    @org.springframework.beans.factory.annotation.Autowired
    private com.shop.freebie.FreebieFulfillmentService freebies;

    private final OrderMapper mapper;
    private final StockCommitmentService stock;
    private final OrderNotices notices;
    private final OrderRecords records;

    private final BusinessCalendar calendar;
    private final com.shop.order.discount.OrderPoints points;
    private final com.shop.payment.point.PurchasePoints earn;
    private final com.shop.order.discount.EmployeeLimits employees;
    private final com.shop.order.OrderPolicy policy;

    private final com.shop.order.discount.OrderCoupons coupons;
    private final com.shop.cart.CartService carts;

    public OrderPaymentSupport(OrderMapper mapper, StockCommitmentService stock, OrderNotices notices, OrderRecords records, BusinessCalendar calendar,
                               com.shop.order.OrderPolicy policy,
            com.shop.order.discount.OrderCoupons coupons, com.shop.order.discount.OrderPoints points, com.shop.payment.point.PurchasePoints earn, com.shop.order.discount.EmployeeLimits employees,
            com.shop.cart.CartService carts) {
        this.employees = employees;
        this.carts = carts;
        this.points = points;
        this.earn = earn;
        this.coupons = coupons;
        this.policy = policy;
        this.calendar = calendar;
        this.mapper = mapper;
        this.stock = stock;
        this.notices = notices;
        this.records = records;
    }

    /** 주문 행을 잠근다. 없으면 null */
    public OrderPaymentState lockByNo(String orderNo) {
        return mapper.lockForPaymentByNo(orderNo);
    }

    /** 주문 상품 줄과 주문 때 복사한 값 (결제 시작 때 판매 조건 다시 확인, 구현 IM-268 A, STB-69) */
    public List<com.shop.product.domain.OrderedLine> lines(long orderId) {
        return mapper.findOrderedLines(orderId);
    }

    /** 결제 시작 때 배송할 수 있는 지역인지 다시 확인 (구현 IM-993) */
    public void requireDeliverable(long orderId, com.shop.delivery.service.DeliveryAreas areas) {
        var d = mapper.findDeliveryAddress(orderId);
        areas.requireDeliverable(d.postalCodeVal, d.roadAddr, d.lotNumberAddr, d.legalDongCd);
    }

    public OrderPaymentState lockById(long orderId) {
        OrderPaymentState o = mapper.lockForPaymentById(orderId);
        if (o == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다. " + orderId);
        return o;
    }

    /** 결제 수단 할인의 조건 (PYC-254 A). 받지 않은 주문이면 null */
    public com.shop.order.domain.PaymentCondition paymentCondition(long orderId) { return mapper.findPaymentCondition(orderId); }

    /** 고른 결제 수단의 결제 기한 = 주문 일시 + 수단별 정책값 (주문 3-4 A, CM-41 A, 구현 IM-963 A) */
    public LocalDateTime paymentDueAt(OrderPaymentState o, String paymentMethodCd) {
        return o.orderedAt.plus(policy.paymentDue(paymentMethodCd));
    }

    /** 결제 기한을 고른 수단의 기한으로 바꾼다. 같으면 쓰지 않는다. 임직원 자격이 끝난 사람의 임직원 할인 주문은 늘리지 않는다 (OC-395 A). 주문 행을 잠근 트랜잭션에서만 부른다 (만료 배치도 같은 행을 잠그고 다시 읽는다) */
    public void changePaymentDue(OrderPaymentState o, LocalDateTime due, LocalDateTime now) {
        if (due.equals(o.paymentDueAt) || due.isAfter(o.paymentDueAt) && !employees.mayExtendDue(o.orderId, now)) return;
        o.paymentDueAt = due;
        if (mapper.updatePaymentDue(o) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 " + o.orderNo + "이 다른 처리에서 바뀌었습니다.");
        o.rowVer++;
    }

    /** 결제 완료 반영. 공급 조치 기한 = 결제 완료일 + 3영업일 (8-4 A, IM-69 A 공통 영업일 계산) */
    public void markPaid(OrderPaymentState o, long paymentId, LocalDateTime now) {
        changeOrder(o, "PAID", now, null);
        LocalDate due = calendar.plusBusinessDays(now.toLocalDate(), 3);   // 법정 영업일 (IM-544 A)
        List<Long> ids = new ArrayList<>();
        for (OrderItemState it : mapper.lockItemDetails(o.orderId)) {
            if (!"PAYMENT_PENDING".equals(it.orderItemStatusCd)) continue;
            changeItem(it, "PAID", due);
            hist(it, "PAID", "PAYMENT_APPROVED", paymentId, null, now);
            ids.add(it.orderItemId);
        }
        // 재고 행보다 회원 행을 먼저 잡는다: 아래 알림 행 INSERT가 회원 행을 공유 잠금으로 확인하므로, 같은 회원의 주문 생성(회원 → 재고)과
        // 순서를 맞춰 교착을 막는다 (구현 IM-970 B). 알림 요청은 같은 트랜잭션 그대로 (IM-230 A)
        // 적립금 원장이 회원을 배타로 잡으므로 여기서부터 배타다. 공유로 잡은 뒤 올리면 같은 회원의 두 결제가 서로를 기다린다
        points.lockMember(o.memberId);
        points.paid(o.orderId);   // 잡아 둔 적립금 → 사용
        earn.paid(o.orderId);     // 구매 적립 예정
        employees.paid(o.orderId, now);   // 잡아 둔 임직원 할인 한도 → 사용
        coupons.paid(o.orderId, o.memberId, paymentId, now);   // 예약한 쿠폰 → 사용
        stock.allocate(ids);
        carts.ordered(o.orderId, o.memberId);   // 장바구니에서 산 줄 지우기. 주문한 뒤 담은 것은 남김 (OC-389 A)
        notices.requestPaidNotices(o.orderId, o.orderNo, o.memberId, o.representativeProductNm, o.paymentAmt);   // 청약 수신 확인·계약 서면 교부 (IM-230 A)
    }

    /**
     * 결제 만료 반영. reasonCd = PAYMENT_TIMEOUT(승인 직전 기한 경과, paymentId 없음) 또는 PAYMENT_FAILED(시도 상한 도달, paymentId 필수).
     */
    public void expire(OrderPaymentState o, String reasonCd, Long paymentId, LocalDateTime now) {
        expire(o, reasonCd, paymentId, "PAYMENT_TIMEOUT".equals(reasonCd) ? "APPROVAL_GATE" : null, null, now);
    }

    /** 결제 만료 배치가 기한 지난 주문을 만료 (사유 PAYMENT_TIMEOUT, 계기 EXPIRY_BATCH, 배치 실행 ID, OC-285 A, IM-71 B) */
    public void expireByBatch(OrderPaymentState o, long batchRunId, LocalDateTime now) {
        expire(o, "PAYMENT_TIMEOUT", null, "EXPIRY_BATCH", batchRunId, now);
    }

    /** 결제 기한이 지난 결제 대기 주문 ID (주문 ID 순, afterId 다음부터). 잠그지 않고 읽고, 처리할 때 주문 행을 잠가 다시 확인한다 */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public List<Long> findOverdueOrderIds(LocalDateTime now, long afterId, int limit) {
        return mapper.findOverduePaymentOrderIds(now, afterId, limit);
    }

    /** 관리자가 결제 전 주문을 닫음 (사유 ADMIN_ACTION, C-335 조건부 A) */
    public void expireByAdmin(OrderPaymentState o, LocalDateTime now) {
        expire(o, "ADMIN_ACTION", null, null, null, now);
    }

    private void expire(OrderPaymentState o, String reasonCd, Long paymentId, String triggerCd, Long batchRunId, LocalDateTime now) {
        boolean failed = "PAYMENT_FAILED".equals(reasonCd);
        changeOrder(o, "PAYMENT_EXPIRED", null, now);
        List<ReleaseLine> release = new ArrayList<>();
        for (OrderItemState it : mapper.lockItemDetails(o.orderId)) {
            if (!"PAYMENT_PENDING".equals(it.orderItemStatusCd)) continue;
            changeItem(it, "PAYMENT_EXPIRED", null);
            long histId = hist(it, "PAYMENT_EXPIRED", reasonCd, failed ? paymentId : null, triggerCd, batchRunId, now);
            release.add(new ReleaseLine(it.orderItemId, null, "ORD_HIST:" + histId + ":"));
        }
        points.lockMember(o.memberId);
        points.expired(o.orderId);   // 잡아 둔 적립금을 원래 적립 건에 되돌린다
        employees.expired(o.orderId);
        coupons.expired(o.orderId, o.memberId, failed, now);   // 예약한 쿠폰을 돌려준다. 재고보다 먼저
        stock.release(release, failed ? ReleaseReason.PAYMENT_FAILED : ReleaseReason.PAYMENT_EXPIRED);
        if (freebies != null) freebies.release(o.orderId, now);
        records.retainExpired(o.orderId, now);   // 만료일 + 30일 (주문 3-5 A, 구현 IM-457 A)
    }

    private void changeOrder(OrderPaymentState o, String newStatus, LocalDateTime completedAt, LocalDateTime expiredAt) {
        OrderStatusChange c = new OrderStatusChange();
        c.orderId = o.orderId;
        c.beforeStatusCd = o.orderStatusCd;
        c.afterStatusCd = newStatus;
        c.rowVer = o.rowVer;
        c.paymentCompletedAt = completedAt;
        c.paymentExpiredAt = expiredAt;
        if (mapper.updateOrderStatus(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 " + o.orderNo + "이 다른 처리에서 바뀌었습니다.");
        o.orderStatusCd = newStatus;
        o.rowVer++;
    }

    private void changeItem(OrderItemState it, String newStatus, LocalDate supplyDue) {
        OrderItemStatusChange c = new OrderItemStatusChange();
        c.orderItemId = it.orderItemId;
        c.beforeStatusCd = it.orderItemStatusCd;
        c.afterStatusCd = newStatus;
        c.rowVer = it.rowVer;
        c.supplyActionDueDt = supplyDue;
        if (mapper.updateItemStatus(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품 " + it.orderItemId + "이 다른 처리에서 바뀌었습니다.");
        it.rowVer++;
    }

    private long hist(OrderItemState it, String newStatus, String reasonCd, Long paymentId, String triggerCd, LocalDateTime now) {
        return hist(it, newStatus, reasonCd, paymentId, triggerCd, null, now);
    }

    private long hist(OrderItemState it, String newStatus, String reasonCd, Long paymentId, String triggerCd, Long batchRunId, LocalDateTime now) {
        OrderItemStatusHistRow h = new OrderItemStatusHistRow();
        h.orderItemId = it.orderItemId;
        h.afterOrderItemRowVer = it.rowVer;
        h.beforeStatusCd = it.orderItemStatusCd;
        h.afterStatusCd = newStatus;
        h.statusChangeReasonCd = reasonCd;
        h.statusChangedAt = now;
        h.paymentId = paymentId;
        h.paymentExpiryTriggerCd = triggerCd;
        h.batchRunId = batchRunId;
        mapper.insertStatusHist(h);
        it.orderItemStatusCd = newStatus;
        return h.orderItemStatusHistId;
    }
}
