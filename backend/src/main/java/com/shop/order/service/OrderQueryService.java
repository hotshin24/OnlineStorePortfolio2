package com.shop.order.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.service.CustomerShipmentQuery;
import com.shop.order.OrderPolicy;
import com.shop.order.domain.OrderSummary;
import com.shop.order.domain.OrderView;
import com.shop.order.mapper.OrderMapper;
import com.shop.payment.service.RefundQueryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/** 고객 주문 목록·상세 (IM-44 B). 회원은 토큰의 회원 ID로만 찾는다. */
@Service
@Transactional(readOnly = true)
public class OrderQueryService {

    static final int MAX_LIST = 100;

    private final OrderMapper mapper;
    private final FieldCipher cipher;
    private final OrderPolicy props;
    private final RefundQueryService refunds;
    private final CustomerShipmentQuery shipments;
    private final Clock clock;
    private final com.shop.freebie.FreebieOrderQuery freebies;

    public OrderQueryService(OrderMapper mapper, FieldCipher cipher, OrderPolicy props, RefundQueryService refunds,
                             CustomerShipmentQuery shipments, Clock clock, com.shop.freebie.FreebieOrderQuery freebies) {
        this.freebies = freebies;
        this.mapper = mapper;
        this.shipments = shipments;
        this.refunds = refunds;
        this.cipher = cipher;
        this.props = props;
        this.clock = clock;
    }

    /** from·to는 주문 일자(포함). 비우면 최근 n개월(OC-90 A 기본 3개월)부터 오늘까지. 최대 12개월·시작일 최근 5년 (CM-45 A) */
    public List<OrderSummary> list(long memberId, LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(clock);
        LocalDate t = to == null ? today : to;
        LocalDate f = from == null ? t.minusMonths(props.listDefaultMonths()) : from;
        if (f.isAfter(t)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "조회 시작일이 종료일보다 늦습니다.");
        // 한 번에 12개월, 시작일은 최근 5년 안 (CM-45 A). 넘으면 잘라 주지 않고 400 (구현 IM-328 A)
        if (t.isAfter(f.plusMonths(props.listMaxMonths())))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "주문 목록은 한 번에 " + props.listMaxMonths() + "개월까지 조회할 수 있습니다.");
        if (f.isBefore(today.minusYears(props.listMaxStartYears())))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "조회 시작일은 최근 " + props.listMaxStartYears() + "년 안이어야 합니다.");
        return mapper.findMemberOrders(memberId, f.atStartOfDay(), t.plusDays(1).atStartOfDay(), MAX_LIST);
    }

    public OrderView detail(long memberId, String orderNo) {
        OrderView v = mapper.findMemberOrder(memberId, orderNo);
        if (v == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문을 찾을 수 없습니다.");
        if (v.recipientMobilePhoneNumberEnc != null)
            v.recipientMobilePhoneMasked = maskPhone(cipher.decryptToString(v.recipientMobilePhoneNumberEnc));
        if (v.detailAddressEnc != null) v.detailAddress = cipher.decryptToString(v.detailAddressEnc);
        v.items = mapper.findOrderItems(v.orderId);
        v.freebie = freebies.ofOrder(v.orderId);
        v.paymentCondition = mapper.findPaymentCondition(v.orderId);
        if (v.paymentCondition != null) v.cancelingPaymentNo = refunds.cancelingPaymentNo(v.orderId);
        v.refunds = refunds.ofOrder(v.orderId, LocalDate.now(clock));
        v.paymentUnconfirmed = refunds.hasUnconfirmedPayment(v.orderId);
        v.paymentRetryBlocked = refunds.retryBlocked(v.orderId);
        v.paymentCanceledNoCharge = refunds.canceledWithoutCharge(v.orderId);
        v.waybills = waybills(v.orderId, v.items);
        // 취소 가능 (IM-512 A): 취소 서비스(OrderCancelService)와 같은 조건을 잠그지 않고 읽는다
        List<OrderView.Item> open = v.items.stream().filter(i -> !"CANCELED".equals(i.orderItemStatusCd)).toList();
        v.cancelable = !open.isEmpty() && open.stream().allMatch(i -> "SHIPMENT_REQUESTED".equals(i.orderItemStatusCd))
                && shipments.requestsCancelable(v.orderId);
        return v;
    }

    /** 운송장 (IM-511 A): 주문 상품 ID를 고객에게 보이는 주문 상품 번호로. 로그인 없는 주문 조회(IM-954 A)도 같이 쓴다 */
    List<OrderView.Waybill> waybills(long orderId, List<OrderView.Item> items) {
        java.util.Map<Long, String> noById = new java.util.HashMap<>();
        for (OrderView.Item it : items) noById.put(it.orderItemId, it.orderItemNo);
        List<OrderView.Waybill> out = new java.util.ArrayList<>();
        for (CustomerShipmentQuery.Waybill w : shipments.waybillsOfOrder(orderId)) {
            OrderView.Waybill o = new OrderView.Waybill();
            o.trackingNo = w.trackingNo();
            o.carrierNm = w.carrierNm();
            o.trackingUrl = w.trackingUrl();
            o.shipmentWaybillStatusCd = w.shipmentWaybillStatusCd();
            o.shippedAt = w.shippedAt();
            o.expectedDeliveryDt = w.expectedDeliveryDt();
            o.deliveredAt = w.deliveredAt();
            o.receiptMethodCd = w.receiptMethodCd();
            o.failureReasonCd = w.failureReasonCd();
            o.redeliveryDt = w.redeliveryDt();
            o.hasHistory = w.hasHistory();
            for (Long id : w.orderItemIds()) if (noById.containsKey(id)) o.orderItemNos.add(noById.get(id));
            out.add(o);
        }
        return out;
    }

    public CustomerShipmentQuery.EventPage waybillEvents(long memberId, String orderNo, String trackingNo, int size, Long cursor) {
        CustomerShipmentQuery.EventPage p = shipments.events(memberId, orderNo, trackingNo, size, cursor);
        if (p == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "배송 기록을 찾을 수 없습니다.");
        return p;
    }

    static String maskPhone(String phone) {
        if (phone == null || phone.length() < 8) return phone == null ? null : "***";
        return phone.substring(0, 3) + "-****-" + phone.substring(phone.length() - 4);
    }
}
