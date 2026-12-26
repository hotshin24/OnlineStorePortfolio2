package com.shop.order.service;

import com.shop.claim.service.ReturnRequestService;
import com.shop.claim.service.ReturnShippingFee;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.service.StockConsumerWithdrawalReturnService;
import com.shop.order.domain.OrderItemShortageChange;
import com.shop.order.domain.OrderItemStatusHistRow;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.mapper.OrderMapper;
import com.shop.payment.domain.RefundRequestRow;
import com.shop.payment.service.RefundRequestService;
import com.shop.payment.service.RefundRequestService.WithdrawalQuote;
import com.shop.pickup.mapper.PickupReturnMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 1차 고객 철회 반품 확인 (주문 OC-371 A·OC-372 A, 재고 IC-544 A, 결제 PYC-218 A·PYC-219 B, 구현 IM-390 A~IM-392 A).
 * 한 트랜잭션에서 주문 행 → 주문 상품 상세 잠금 → 검사 → 주문 상품 반품 수량(전량이면 RETURNED, 이력 ADMIN_ACTION) → 회원 행 공유 잠금
 * → 재고 원장 고객 철회 반품(정상·불량 +, 출고 창고) → 환불 요청(WITHDRAW:{주문 상품 ID}:{순번}, 기산일 = 창고 도착 일자).
 * <ul>
 *   <li>받는 주문 상품: 배송 완료 또는 구매 확정(OC-372 A, 접수가 7일 안이면 구매 확정 뒤에도 받고 구매 확정 → 반품 완료).</li>
 *   <li>철회 기한은 고객센터 접수 일시로 본다: 접수 일자 ≤ 배송 완료 일자 + 7일, 배송 완료 일시 ≤ 접수 일시 ≤ 지금 (OC-372 A).</li>
 *   <li>관리자가 대신 접수한 판매자 잘못 반품은 배송 완료 뒤 3개월까지 (결정 대기 35번 A, 전자상거래법 17조 3항).</li>
 *   <li>창고 도착 일자: 배송 완료 일자 ≤ 도착 일자 ≤ 오늘 (결제 PYC-219 B).</li>
 *   <li>화면에서 본 주문 상품 상세 행 버전이 다르면 409 (두 번 눌러도 반품·환불 1건, IM-390 A). 순번 = 그 상품의 앞 반품 원장 수 + 1.</li>
 *   <li>면제 배송비 (주문 OC-373 B, 구현 IM-460 A): 무료배송 기준 충족으로 배송비를 면제받은 주문(사유 FREE_THRESHOLD)에서
 *       이번 반품 전 남은 금액 ≥ 주문 당시 기준 > 이번 반품 뒤 남은 금액이면 기본 배송비를 이번 환불에서 한 번 뺀다(이번 환불 금액이 상한).
 *       판매자 잘못(결품, 못 받은 수량, 불량 등의 반품)이 섞인 주문이면 빼지 않는다. 먼저 뺐으면 그 잘못이 확정될 때 한 번 돌려준다 (배송비-2 B, 배송비-3 A).
 *       불량·오배송·설명과 다름으로 신청한 반품이면 빼지 않고, 주문 전체를 그 사유로 돌려받으면 처음 낸 배송비도 돌려준다 (결정 대기 34번 A, STB-73).
 *       남은 금액 = Σ (상품 금액 − 상품 할인) × (주문 − 취소 − 반품) ÷ 주문 수량 버림. 등급·쿠폰 무료배송은 빼지 않는다.</li>
 *   <li>접수 경로·일시·도착 일자·메모는 재고 원장 사유 설명과 (상태가 바뀌면) 주문 상품 상태 이력 상세 사유에 남긴다(1차에는 문의 테이블이 없음, 반영 해석).</li>
 * </ul>
 */
@Service
public class ConsumerWithdrawalReturnService {
    @org.springframework.beans.factory.annotation.Autowired private com.shop.freebie.FreebieReturnService freebies;
    @org.springframework.beans.factory.annotation.Autowired private com.shop.freebie.FreebieFulfillmentService giftReservations;

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ConsumerWithdrawalReturnService.class);
    public static final int CONSUMER_WITHDRAWAL_DAYS = 7;   // 전자상거래법 17조 1항 (OC-371 A)
    private static final Set<String> CHANNELS = Set.of("PHONE", "EMAIL");
    private static final DateTimeFormatter MD_HM = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    /** @param sentByCustomer 택배 회수로 온 것이 아니라 고객이 직접 부쳐 온 상품이다. 같은 상품의 회수가 있으면 꼭 고른다(서버는 어느 상자의 상품인지 알 수 없다). 회수가 없으면 비워도 된다 */
    public record ReturnRequest(int qty, int normalQty, int defectiveQty, String receiptChannelCd, LocalDateTime receivedAt,
                                LocalDate arrivedDt, String memo, long rowVersion, Long expectedRefundAmt, String requestKey,
                                Boolean sentByCustomer, Integer lostRefundedQty, ReturnRequestService.Decision decision, Integer freebieNormalQty, Integer freebieDefectiveQty) {
        public ReturnRequest(int qty, int normalQty, int defectiveQty, String receiptChannelCd, LocalDateTime receivedAt,
                             LocalDate arrivedDt, String memo, long rowVersion, Long expectedRefundAmt, String requestKey,
                             Boolean sentByCustomer, Integer lostRefundedQty, ReturnRequestService.Decision decision) {
            this(qty, normalQty, defectiveQty, receiptChannelCd, receivedAt, arrivedDt, memo, rowVersion, expectedRefundAmt, requestKey, sentByCustomer, lostRefundedQty, decision, null, null);
        }
        public ReturnRequest(int qty, int normalQty, int defectiveQty, String receiptChannelCd, LocalDateTime receivedAt, LocalDate arrivedDt, String memo, long rowVersion) {
            this(qty, normalQty, defectiveQty, receiptChannelCd, receivedAt, arrivedDt, memo, rowVersion, null, null, null, null, null);
        }

        public ReturnRequest(int qty, int normalQty, int defectiveQty, String receiptChannelCd, LocalDateTime receivedAt, LocalDate arrivedDt, String memo, long rowVersion, Long expectedRefundAmt) {
            this(qty, normalQty, defectiveQty, receiptChannelCd, receivedAt, arrivedDt, memo, rowVersion, expectedRefundAmt, null, null, null, null);
        }
    }

    /** 저장하기 전에 보여 줄 값 (IM-980). refundableLeftAmt = 이번 환불 뒤 이 결제에서 더 돌려줄 수 있는 금액 */
    public record ReturnPreview(String itemNm, String colorNm, String sizeNm, int orderQty, int canceledQty, int previousReturnedQty, int qty, int normalQty, int defectiveQty, int remainAfterQty, long productRefundAmt, long waivedDeliveryFeeDeductedAmt,
                                long deliveryFeeRefundedAmt, long refundAmt, long paidAmt, long alreadyRefundedAmt, long refundableLeftAmt,
                                boolean sellerFault, long rowVersion, String requestKey, int lostRefundedQty,
                                /* 신청 사유 그대로 환불할 때의 금액. 확정 사유를 고르지 않았으면 refundAmt와 같다 */ long refundAmtByRequestedReason,
                                long returnShippingFeeDeductedAmt, /* 함께 되돌리는 적립금. refundAmt에는 들어 있지 않다 */ long pointRestoreAmt, /* 이미 써 버려 거두지 못한 구매 적립. refundAmt에서 이미 뺐다 */ long pointShortageDeductedAmt, long freebieUnreturnedDeductedAmt) {}

    private record Plan(long orderId, long skuId, long shipmentId, OrderShipmentOrder order, List<OrderShipmentItem> items, OrderShipmentItem item,
                        int left, int seq, boolean allSeller, WithdrawalQuote quote, long refundAmtByRequestedReason, ReturnShippingFee.Due fee, com.shop.freebie.FreebieReturnService.Plan gift) {}

    public record ReturnResult(long orderItemId, String orderItemStatusCd, int returnedQty, long rowVersion, int seq,
                               long stockLedgerId, Long refundRequestId, Long refundAmt, long waivedDeliveryFeeDeductedAmt,
                               long deliveryFeeRefundedAmt, long returnShippingFeeDeductedAmt, long pointRestoreAmt, long pointShortageDeductedAmt, long freebieUnreturnedDeductedAmt) {}

    private final OrderMapper mapper;
    private final OrderSummaryWriter summary;
    private final StockConsumerWithdrawalReturnService stock;
    private final com.shop.payment.service.PostSaleRefundDetails refundDetails;
    private final RefundRequestService refunds;
    private final Clock clock;
    private final ReturnRequestService claims;
    private final com.shop.member.service.MemberLockSupport memberLocks;
    private final DeliveryFeeRefundRule feeRule;
    private final com.shop.order.discount.OrderPoints points;
    private final OrderShipmentSupport shipments;

    private final com.shop.order.discount.OrderCoupons coupons;
    private final ReturnShippingFee fees;
    private final ReturnReasonNotice reasonNotice;

    public ConsumerWithdrawalReturnService(OrderMapper mapper, OrderSummaryWriter summary, StockConsumerWithdrawalReturnService stock,
                                   RefundRequestService refunds, Clock clock, ReturnRequestService claims,
                                    com.shop.order.discount.OrderPoints points, OrderShipmentSupport shipments,
                                    com.shop.order.discount.OrderCoupons coupons, ReturnShippingFee fees, ReturnReasonNotice reasonNotice, com.shop.member.service.MemberLockSupport memberLocks, DeliveryFeeRefundRule feeRule, com.shop.payment.service.PostSaleRefundDetails refundDetails) {
        this.refundDetails = refundDetails;
        this.reasonNotice = reasonNotice;
        this.fees = fees;
        this.shipments = shipments;
        this.coupons = coupons;
        this.points = points;
        this.memberLocks = memberLocks;
        this.feeRule = feeRule;
        this.claims = claims;
        this.mapper = mapper;
        this.summary = summary;
        this.stock = stock;
        this.refunds = refunds;
        this.clock = clock;
    }

    /** 반품을 받을 창고 (그 주문 상품을 내보낸 출고의 창고, IM-391 A). 출고가 없으면 null */
    public Long shipmentOf(long orderItemId) {
        Map<String, Object> t = mapper.findWithdrawalTarget(orderItemId);
        if (t == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문 상품이 없습니다. " + orderItemId);
        Object s = t.get("SHIPMENT_ID");
        return s == null ? null : ((Number) s).longValue();
    }

    public long orderOf(long orderItemId) {
        Map<String, Object> t = mapper.findWithdrawalTarget(orderItemId);
        if (t == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문 상품이 없습니다. " + orderItemId);
        return ((Number) t.get("ORDER_ID")).longValue();
    }

    /** 저장하면 얼마가 환불되는지. 저장할 때와 같은 검사와 계산이고 아무것도 바꾸지 않는다 */
    @Transactional
    public ReturnPreview preview(long orderItemId, ReturnRequest in) {
        Plan p = plan(orderItemId, in, LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
        WithdrawalQuote q = p.quote();
        Map<String, Object> nm = mapper.findItemNames(orderItemId);
        return new ReturnPreview((String) nm.get("STYLE_NM"), (String) nm.get("COLOR_DISPLAY_NM"), (String) nm.get("SIZE_NM"), p.item().orderQty, p.item().canceledQty, p.item().returnedQty, in.qty(), in.normalQty(), in.defectiveQty(), p.left() - in.qty(), q.productRefundAmt(), q.waivedDeliveryFeeDeductedAmt(),
                q.deliveryFeeRefundedAmt(), q.refundAmt(), q.paidAmt(), q.alreadyRefundedAmt(), q.paidAmt() - q.alreadyRefundedAmt() - q.refundAmt(), p.allSeller(), p.item().rowVer, withdrawKey(orderItemId, p.seq()), claims.lostRefundedQty(orderItemId), p.refundAmtByRequestedReason(), q.returnShippingFeeDeductedAmt(), q.points().total(), q.pointShortageDeductedAmt(), q.freebieUnreturnedDeductedAmt());
    }

    private static String withdrawKey(long orderItemId, int seq) { return "WITHDRAW:" + orderItemId + ":" + seq; }

    /** 저장의 답을 받지 못했을 때 요청 키로 확인한다 (환불 화면 조건 5). 저장이 먼저 잡는 주문 행을 잠가, 저장이 도는 중이면 끝난 다음의 답을 준다 */
    @Transactional
    public RefundRequestService.RefundStatus withdrawalRefundStatus(long orderItemId, int seq) {
        Map<String, Object> t = mapper.findWithdrawalTarget(orderItemId);
        if (t == null) return new RefundRequestService.RefundStatus("NONE", false, null, null, null);
        mapper.lockForShipment(((Number) t.get("ORDER_ID")).longValue());
        return refunds.status(withdrawKey(orderItemId, seq), stock.nextSeq(orderItemId) > seq);
    }

    /** 고객이 신청했고 아직 도착하지 않은 수량 */
    @Transactional
    public int requestedQty(long orderItemId) { return claims.openQty(orderItemId); }

    /** 잠그고 검사하고 금액을 계산한다. 쓰기는 하지 않는다 */
    private Plan plan(long orderItemId, ReturnRequest in, LocalDateTime now) {
        validate(in, now);
        Map<String, Object> t = mapper.findWithdrawalTarget(orderItemId);
        if (t == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문 상품이 없습니다. " + orderItemId);
        long orderId = ((Number) t.get("ORDER_ID")).longValue();
        long skuId = ((Number) t.get("SKU_ID")).longValue();
        Object sh = t.get("SHIPMENT_ID");
        if (sh == null) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "출고되지 않은 주문 상품입니다.");
        long shipmentId = ((Number) sh).longValue();
        OrderShipmentOrder o = mapper.lockForShipment(orderId);
        List<OrderShipmentItem> items = mapper.lockShipmentItems(orderId);
        OrderShipmentItem it = items.stream().filter(i -> i.orderItemId == orderItemId).findFirst().orElseThrow();
        if (it.rowVer != in.rowVersion())
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품이 다른 처리에서 바뀌었습니다. 화면을 다시 읽어 주세요.");
        if (!Set.of("DELIVERED", "PURCHASE_CONFIRMED").contains(it.orderItemStatusCd) || it.deliveredAt == null)
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "배송 완료·구매 확정 주문 상품만 반품 확인을 받습니다. 지금 " + it.orderItemStatusCd);
        LocalDate deliveredDt = it.deliveredAt.toLocalDate();
        claims.checkDecision(orderItemId, in.qty(), in.sentByCustomer(), in.decision());
        int sellerQty = claims.sellerFaultQty(orderItemId, in.qty(), in.sentByCustomer(), in.decision());   // 불량·오배송·설명과 다름으로 신청한 수량 (STB-73)
        boolean allSeller = sellerQty == in.qty();
        if (in.receivedAt().isBefore(it.deliveredAt) || in.receivedAt().toLocalDate().isAfter(ReturnRequestService.lastDay(it.deliveredAt, allSeller)))
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "청약철회 접수는 배송 완료(" + deliveredDt + ")부터 "
                    + (allSeller ? ReturnRequestService.SELLER_FAULT_MONTHS + "개월" : CONSUMER_WITHDRAWAL_DAYS + "일") + " 안이어야 합니다."
                    + (allSeller ? "" : " 불량·오배송·설명과 다른 상품이면 그 사유로 반품을 대신 접수한 뒤 확인하세요."));
        if (in.arrivedDt().isBefore(deliveredDt))
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "창고 도착 일자는 배송 완료 일자(" + deliveredDt + ") 이후입니다.");
        int left = it.orderQty - it.canceledQty - it.returnedQty;
        if (in.qty() > left)
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "반품 수량 " + in.qty() + "이 남은 수량 " + left + "을 넘습니다.", Map.of("availableQty", left));
        int seq = stock.nextSeq(orderItemId);
        ReturnShippingFee.Due due = fee(orderItemId, in, in.decision());
        WithdrawalQuote q = quote(o, items, it, seq, in.qty(), sellerQty, due.due());
        int requested = in.decision() == null ? sellerQty : claims.sellerFaultQty(orderItemId, in.qty(), in.sentByCustomer(), null);
        long byRequested = in.decision() == null ? q.refundAmt() : quote(o, items, it, seq, in.qty(), requested, fee(orderItemId, in, null).due()).refundAmt();
        var gift = freebies == null ? new com.shop.freebie.FreebieReturnService.Plan(0, 0, 0, 0) : freebies.plan(orderId, items, orderItemId, in.qty(), in.freebieNormalQty(), in.freebieDefectiveQty());
        if (freebies != null) q = freebies.deduct(q, gift);
        byRequested -= gift.deduction();
        return new Plan(orderId, skuId, shipmentId, o, items, it, left, seq, allSeller, q, byRequested, due, gift);
    }

    private ReturnShippingFee.Due fee(long orderItemId, ReturnRequest in, ReturnRequestService.Decision d) {
        return fees.due(claims.feeClaims(orderItemId, in.qty(), in.sentByCustomer(), d), ReturnRequestService.freeCountReason(d));
    }

    /** 이번 수량의 환불 계산. items와 it은 이번 반품 반영 전 */
    private WithdrawalQuote quote(OrderShipmentOrder o, List<OrderShipmentItem> items, OrderShipmentItem it, int seq, int qty, int sellerQty, long returnShippingFee) {
        boolean finished = qty == it.orderQty - it.canceledQty - it.returnedQty;
        // 남은 상품이 없고 돌려받은 것이 모두 판매자 잘못이면 처음 낸 배송비도 돌려준다 (결정 대기 34번 A)
        boolean feeBack = feeRule.refundable(o.orderId, items, it.orderItemId, 0, qty, sellerQty);
        return refunds.quoteWithdrawal(it.orderItemId, seq, qty, finished, waivedFee(o.orderId, items, it.orderItemId, qty, sellerQty), feeBack, returnShippingFee, seq > 0, sellerQty > 0);   // 회수 중 분실(seq 0)은 거두지 못한 적립을 환불에서 빼지 않는다
    }

    @Transactional
    public ReturnResult confirm(long orderItemId, long warehouseId, ReturnRequest in) {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        Plan p = plan(orderItemId, in, now);
        OrderShipmentOrder o = p.order();
        List<OrderShipmentItem> items = p.items();
        int seq = p.seq();
        WithdrawalQuote q = p.quote();
        // 분실로 환불한 상품을 되찾아 다시 확인하면 같은 상품을 두 번 환불한다. 화면이 본 수량이 지금과 같을 때만 다른 상품이라는 확인으로 본다 (D23-40)
        int lost = claims.lostRefundedQty(orderItemId);
        if (lost > 0 && !Integer.valueOf(lost).equals(in.lostRefundedQty()))
            throw new BusinessException(ErrorCode.RETURN_LOST_REFUNDED, "회수 중 분실로 " + lost + "개를 이미 환불한 상품입니다. 되찾은 상품이면 여기서 확인하지 말고 재고 화면의 현장 발견으로 넣으세요. 고객이 따로 보낸 다른 상품이면 그렇다고 표시하고 다시 저장하세요.",
                    Map.of("lostRefundedQty", lost));
        if (in.requestKey() != null && !in.requestKey().equals(withdrawKey(orderItemId, p.seq())))
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "확인한 뒤 이 상품이 다른 처리에서 바뀌었습니다. 다시 확인하세요.");
        if (in.expectedRefundAmt() != null && in.expectedRefundAmt() != q.refundAmt())
            throw new BusinessException(ErrorCode.REFUND_AMOUNT_CHANGED, "환불할 금액이 " + q.refundAmt() + "원으로 바뀌었습니다. 확인하고 다시 저장하세요.", Map.of("refundAmt", q.refundAmt()));
        String how = "고객 철회 반품 확인 " + seq + "회차 (접수 " + in.receiptChannelCd() + " " + in.receivedAt().format(MD_HM)
                + ", 창고 도착 " + in.arrivedDt() + ", 수량 " + in.qty() + ")";
        String note = apply(o, items, p.item(), in.qty(), q, how, in.memo() == null || in.memo().isBlank() ? "" : " " + in.memo().strip(), now);
        // 재고
        long ledgerId = stock.returnWithdrawal(orderItemId, seq, p.skuId(), warehouseId, p.shipmentId(), in.normalQty(), in.defectiveQty(), cut(note, 167), now);
        summary.resummarize(o, items);
        // 반품 신청 (클레임 CL-115 A): 진행 중 신청 상품에 도착 수량을 채우고, 없으면 관리자 대리 신청(CL-114 A)
        ReturnRequestService.Arrival arrival = claims.onArrival(p.orderId(), o.memberId, orderItemId, in.qty(), in.sentByCustomer(), p.left(), in.receivedAt(), in.decision(), new ReturnRequestService.Refunded(seq, q.refundAmt(), p.refundAmtByRequestedReason()), now);
        ReturnRequestService.ReasonChange change = arrival.reasonChange();
        if (freebies != null) freebies.record(p.orderId(), orderItemId, warehouseId, p.gift(), withdrawKey(orderItemId, seq), now);
        if (giftReservations != null) giftReservations.releaseIfAllEnded(p.orderId(), now);
        // 환불
        RefundRequestRow r = refunds.createWithdrawal(orderItemId, seq, q, in.arrivedDt(), now);
        fees.record(p.fee(), q.returnShippingFeeDeductedAmt(), withdrawKey(orderItemId, seq), now);
        if (q.pointShortageDeductedAmt() > 0) fees.recordPointShortage(orderItemId, q.pointShortageDeductedAmt(), withdrawKey(orderItemId, seq), now);
        refundDetails.arrival(orderItemId, seq, arrival.firstClaimItemId(), q, r, in.arrivedDt(), now);
        shipments.itemsChanged(List.of(orderItemId), now);
        if (change != null && o.memberId != null) reasonNotice.request(o, orderItemId, seq, change, in.decision(), q);
        settleLosses(orderItemId);   // 택배사가 잃어버린 수량이 이 확인을 기다리고 있었으면 이어서 환불한다 (CL-219 A)
        OrderShipmentItem last = mapper.lockShipmentItems(p.orderId()).stream().filter(x -> x.orderItemId == orderItemId).findFirst().orElseThrow();
        return new ReturnResult(orderItemId, last.orderItemStatusCd, last.returnedQty, last.rowVer, seq, ledgerId,
                r == null ? null : r.refundRequestId, r == null ? null : r.paymentRefundAmt, q.waivedDeliveryFeeDeductedAmt(), q.deliveryFeeRefundedAmt(), q.returnShippingFeeDeductedAmt(), q.points().total(), q.pointShortageDeductedAmt(), q.freebieUnreturnedDeductedAmt());
    }

    /**
     * 회수하다 택배사가 잃어버린 수량을 환불한다 (클레임 CL-219 A). 회수를 끝냈을 때, 도착한 상품을 확인했을 때, 택배사가 배상을 인정했을 때 같은 트랜잭션에서 부른다.
     * 심사에서 거절한 뒤 택배사가 인정해도 부른다. 다음이 모두 맞을 때만 한다. 하나라도 아니면 아무것도 하지 않고 다음에 불릴 때 다시 본다.
     * <ul>
     *   <li>회수가 끝났다. 끝나기 전에는 잃어버린 줄 안 상품이 다른 상자에서 나올 수 있다.</li>
     *   <li>창고에 온 수량의 반품 확인이 끝났다. 신청 상품의 검수 수량은 한꺼번에 정해지기 때문이다.</li>
     *   <li>택배사가 인정했고(분실 통보, 또는 이어진 사고의 전부·일부 승인) 아직 환불하지 않은 수량이 있다. 우리가 사고를 등록한 것만으로는 아니다.</li>
     *   <li>주문 상품이 배송 완료나 구매 확정이다. 다른 수량이 미수령이라 출고로 돌아가 있으면 기다렸다가, 다시 배송 완료가 될 때 환불한다({@link PendingLossRefund}).</li>
     * </ul>
     * 일부만 인정했으면 그 수량만 환불하고 나머지는 심사한다. 나머지를 나중에 인정하면 그때 이어서 환불한다.
     * 고객 환불과 택배사 배상은 따로다: 환불할 수 없어도 예외를 던지지 않아 분실 확정과 배상 결정은 저장된다.
     * 재고에는 적지 않는다. 환불 금액은 보통 반품과 같은 셈이고, 배상을 얼마 받았는지와 상관없다.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void settleLosses(long orderItemId) {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        // 환불 끝에 부르는 연결(PendingLossRefund)이 이 메서드를 다시 부르므로 하나를 끝낼 때마다 새로 읽는다. 읽어 둔 목록으로 이어 가면 같은 분실을 두 번 환불한다
        for (Set<Long> tried = new java.util.HashSet<>(); ; ) {
            PickupReturnMapper.Loss loss = claims.lossesToSettle(orderItemId).stream().filter(l -> !tried.contains(l.claimItemId)).findFirst().orElse(null);
            if (loss == null) return;
            tried.add(loss.claimItemId);
            refundLoss(orderItemId, loss.claimItemId, loss.dueQty(), loss, false, null, now);
        }
    }

    /** 철회한 반품의 상품이 분실된 박스에 들어 있었다고 담당자가 정했을 때 (DC-271 A에 이은 답). 앞 신청은 철회로 끝났으므로 대리 신청을 새로 만들어 환불한다 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void refundWithdrawnLoss(long claimItemId, int qty, String basis) {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        long orderItemId = claims.orderItemOf(claimItemId);
        long orderId = ((Number) mapper.findWithdrawalTarget(orderItemId).get("ORDER_ID")).longValue();
        OrderShipmentOrder o = mapper.lockForShipment(orderId);
        long proxy = claims.requestForLoss(orderId, o.memberId, orderItemId, qty, now);
        refundLoss(orderItemId, proxy, qty, null, false, basis, now);
    }

    /** 택배사가 부인했지만 심사에서 받아들인 분실의 환불 (CL-220 A). 주문과 신청을 잠근 뒤 부른다 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void refundReviewedLoss(long orderItemId, long claimItemId, int qty, LocalDateTime now) { refundLoss(orderItemId, claimItemId, qty, null, true, null, now); }

    /** @param loss 택배사가 인정한 분실이면 그 수량들. 이때만 환불할 수 없으면 조용히 기다린다. 사람이 시킨 환불(심사, 철회한 상품)이면 null이고 까닭을 알린다 */
    private void refundLoss(long orderItemId, long claimItemId, int qty, PickupReturnMapper.Loss loss, boolean reviewed, String basis, LocalDateTime now) {
        long orderId = ((Number) mapper.findWithdrawalTarget(orderItemId).get("ORDER_ID")).longValue();
        OrderShipmentOrder o = mapper.lockForShipment(orderId);
        List<OrderShipmentItem> items = mapper.lockShipmentItems(orderId);
        OrderShipmentItem it = items.stream().filter(x -> x.orderItemId == orderItemId).findFirst().orElseThrow();
        if (!Set.of("DELIVERED", "PURCHASE_CONFIRMED").contains(it.orderItemStatusCd) || qty > it.orderQty - it.canceledQty - it.returnedQty) {
            if (loss != null) return;
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "분실한 " + qty + "개를 환불할 수 없는 주문 상품입니다. 이미 반품되었는지 확인해 주세요.");
        }
        WithdrawalQuote q;
        com.shop.freebie.FreebieReturnService.Plan giftPlan;
        try {
            giftPlan = freebies == null ? new com.shop.freebie.FreebieReturnService.Plan(0, 0, 0, 0) : freebies.planLost(orderId, items, orderItemId, qty, claimItemId);
            q = quote(o, items, it, 0, qty, claims.sellerFault(claimItemId) ? qty : 0, 0);
            if (freebies != null) q = freebies.deduct(q, giftPlan);
        } catch (BusinessException e) {   // 결제에 남은 금액이 모자라는 등. 아직 아무것도 쓰지 않았다
            if (loss == null) throw e;
            log.warn("분실 환불을 하지 못해 기다림: 신청 상품 {}, {}", claimItemId, e.getMessage());
            return;
        }
        apply(o, items, it, qty, q, (reviewed ? "오지 않은 반품 상품을 심사에서 받아들여 환불 (수량 " : "회수 중 택배사 분실 환불 (수량 ") + qty + ")", basis == null ? "" : " 판단 근거: " + basis.strip(), now);
        summary.resummarize(o, items);
        int refundedBefore = loss == null ? 0 : loss.refundedLostQty;
        RefundRequestRow refund = refunds.createLostWithdrawal(orderItemId, claimItemId, reviewed, refundedBefore, q, now);
        if (freebies != null) freebies.record(orderId, orderItemId, 0, giftPlan, "WITHDRAW_LOST:" + claimItemId + (reviewed ? ":REVIEW" : loss != null && loss.refundedLostQty > 0 ? ":" + loss.refundedLostQty : ""), now, claimItemId);
        // 사은품 심사 대기 행을 먼저 남겨 본품 처리만으로 신청 전체가 종료되지 않게 한다.
        claims.recordLoss(claimItemId, qty, loss == null ? null : loss.resolvedByAdminUserId, now);
        if (giftReservations != null) giftReservations.releaseIfAllEnded(orderId, now);   // 환불 금액이 앞 회차를 이 표에서도 읽으므로 환불 뒤에 적는다
        refundDetails.loss(orderItemId, claimItemId, reviewed, refundedBefore, q, refund, now);
        shipments.itemsChanged(List.of(orderItemId), now);   // 클레임에 적은 뒤에: 상품평 적립이 회사 잘못의 반품인지를 클레임에서 읽는다 (D23-61)
    }

    /** 반품 수량을 주문 상품에 반영하고 쿠폰과 예산을 돌려준다. 재고를 잡기 전에 부른다. @return 재고 원장에도 적을 설명 */
    private String apply(OrderShipmentOrder o, List<OrderShipmentItem> items, OrderShipmentItem it, int qty, WithdrawalQuote q, String how, String memo, LocalDateTime now) {
        boolean finished = qty == it.orderQty - it.canceledQty - it.returnedQty;
        long waived = q.waivedDeliveryFeeDeductedAmt();
        String note = how + (waived > 0 ? " 면제 배송비 " + String.format("%,d", waived) + "원 차감" : "") + memo;
        OrderItemShortageChange c = new OrderItemShortageChange();
        c.orderItemId = it.orderItemId;
        c.qty = qty;
        c.beforeStatusCd = it.orderItemStatusCd;
        c.afterStatusCd = finished ? "RETURNED" : it.orderItemStatusCd;
        c.rowVer = it.rowVer;
        if (mapper.returnItemByAdmin(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품이 다른 처리에서 바뀌었습니다.");
        it.rowVer++;
        it.returnedQty += qty;
        if (finished) {
            OrderItemStatusHistRow h = new OrderItemStatusHistRow();
            h.orderItemId = it.orderItemId;
            h.afterOrderItemRowVer = it.rowVer;
            h.beforeStatusCd = it.orderItemStatusCd;
            h.afterStatusCd = "RETURNED";
            h.statusChangeReasonCd = "ADMIN_ACTION";
            h.statusChangedAt = now;
            h.statusChangeReasonCn = cut(note, 334);
            mapper.insertStatusHist(h);
            it.orderItemStatusCd = "RETURNED";
        }
        // 재고 뒤의 반품 신청 행(CLM_CLAIM)이 회원 FK로 회원 행을 공유 잠금하므로 회원 → 재고 순서로 먼저 잡는다 (구현 IM-971 A와 같은 규칙, STB-43)
        points.lockMember(o.memberId);   // 적립금도 되돌리므로 배타
        coupons.ended(o.orderId, o.memberId, items, true, now);   // 쿠폰이 걸린 상품이 모두 끝났으면 쿠폰을 돌려준다 (PM-13 A)
        return note;
    }

    /**
     * 이번 반품으로 무료배송 기준 아래가 되면 기본 배송비, 아니면 0 (IM-460 A). items는 이번 반품 반영 전 수량.
     * 판매자 잘못으로 돌려받는 수량(sellerQty)은 먼저 뺀 것으로 본다: 그 수량 때문에 기준 아래로 내려가면 빼지 않는다 (결정 대기 34번 A)
     */
    private long waivedFee(long orderId, List<OrderShipmentItem> items, long orderItemId, int qty, int sellerQty) {
        Map<String, Object> o = mapper.findFreeShippingBasis(orderId);
        if (!"FREE_THRESHOLD".equals(o.get("DELIVERY_FEE_DISCOUNT_REASON_CD")) || o.get("FREE_DELIVERY_THRESHOLD_AMT") == null) return 0;
        // 판매자 잘못이 섞인 주문은 빼지 않는다 (배송비-2 B, 배송비-3 A)
        if (sellerQty > 0 || feeRule.sellerFault(orderId, items.stream().mapToLong(i -> i.canceledQty).sum())) return 0;
        long threshold = ((Number) o.get("FREE_DELIVERY_THRESHOLD_AMT")).longValue();
        long base = ((Number) o.get("BASE_DELIVERY_FEE_AMT")).longValue();
        long before = 0, after = 0;
        for (Map<String, Object> a : mapper.findFreeShippingItems(orderId)) {
            long id = ((Number) a.get("ORDER_ITEM_ID")).longValue();
            OrderShipmentItem i = items.stream().filter(x -> x.orderItemId == id).findFirst().orElseThrow();
            long net = ((Number) a.get("PRODUCT_AMT")).longValue() - ((Number) a.get("ITEM_DISCOUNT_AMT")).longValue();
            int live = i.orderQty - i.canceledQty - i.returnedQty;
            before += Math.floorDiv(net * (live - (id == orderItemId ? sellerQty : 0)), (long) i.orderQty);
            after += Math.floorDiv(net * (live - (id == orderItemId ? qty : 0)), (long) i.orderQty);
        }
        return before >= threshold && threshold > after ? base : 0;
    }

    private static void validate(ReturnRequest in, LocalDateTime now) {
        if (in.qty() < 1 || in.normalQty() < 0 || in.defectiveQty() < 0 || in.normalQty() + in.defectiveQty() != in.qty())
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "반품 수량은 1 이상이고 정상 + 불량 = 수량입니다.");
        if (in.receiptChannelCd() == null || !CHANNELS.contains(in.receiptChannelCd()))
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "접수 경로는 PHONE·EMAIL입니다.");
        if (in.receivedAt() == null || in.receivedAt().isAfter(now))
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "접수 일시가 없거나 지금보다 늦습니다.");
        if (in.arrivedDt() == null || in.arrivedDt().isAfter(now.toLocalDate()))
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "창고 도착 일자가 없거나 오늘보다 늦습니다.");
        if (in.memo() != null && in.memo().length() > 100)
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "메모는 100자까지입니다.");
    }

    private static String cut(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n);
    }
}
