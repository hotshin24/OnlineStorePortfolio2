package com.shop.order.service;

import com.shop.claim.service.ReturnRequestService;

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
 *       결품(피킹, 창고 이동 검수 부족)이 섞인 주문이면 빼지 않는다. 먼저 뺐으면 결품이 확정될 때 한 번 돌려준다 (배송비-2 B).
 *       불량·오배송·설명과 다름으로 신청한 반품이면 빼지 않고, 주문 전체를 그 사유로 돌려받으면 처음 낸 배송비도 돌려준다 (결정 대기 34번 A, STB-73).
 *       남은 금액 = Σ (상품 금액 − 상품 할인) × (주문 − 취소 − 반품) ÷ 주문 수량 버림. 등급·쿠폰 무료배송은 빼지 않는다.</li>
 *   <li>접수 경로·일시·도착 일자·메모는 재고 원장 사유 설명과 (상태가 바뀌면) 주문 상품 상태 이력 상세 사유에 남긴다(1차에는 문의 테이블이 없음, 반영 해석).</li>
 * </ul>
 */
@Service
public class ConsumerWithdrawalReturnService {

    public static final int CONSUMER_WITHDRAWAL_DAYS = 7;   // 전자상거래법 17조 1항 (OC-371 A)
    private static final Set<String> CHANNELS = Set.of("PHONE", "EMAIL");
    private static final DateTimeFormatter MD_HM = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    public record ReturnRequest(int qty, int normalQty, int defectiveQty, String receiptChannelCd, LocalDateTime receivedAt,
                                LocalDate arrivedDt, String memo, long rowVersion, Long expectedRefundAmt, String requestKey) {
        public ReturnRequest(int qty, int normalQty, int defectiveQty, String receiptChannelCd, LocalDateTime receivedAt, LocalDate arrivedDt, String memo, long rowVersion) {
            this(qty, normalQty, defectiveQty, receiptChannelCd, receivedAt, arrivedDt, memo, rowVersion, null, null);
        }

        public ReturnRequest(int qty, int normalQty, int defectiveQty, String receiptChannelCd, LocalDateTime receivedAt, LocalDate arrivedDt, String memo, long rowVersion, Long expectedRefundAmt) {
            this(qty, normalQty, defectiveQty, receiptChannelCd, receivedAt, arrivedDt, memo, rowVersion, expectedRefundAmt, null);
        }
    }

    /** 저장하기 전에 보여 줄 값 (IM-980). refundableLeftAmt = 이번 환불 뒤 이 결제에서 더 돌려줄 수 있는 금액 */
    public record ReturnPreview(String itemNm, String colorNm, String sizeNm, int orderQty, int canceledQty, int previousReturnedQty, int qty, int normalQty, int defectiveQty, int remainAfterQty, long productRefundAmt, long waivedDeliveryFeeDeductedAmt,
                                long deliveryFeeRefundedAmt, long refundAmt, long paidAmt, long alreadyRefundedAmt, long refundableLeftAmt,
                                boolean sellerFault, long rowVersion, String requestKey) {}

    private record Plan(long orderId, long skuId, long shipmentId, OrderShipmentOrder order, List<OrderShipmentItem> items, OrderShipmentItem item,
                        int left, int seq, boolean allSeller, WithdrawalQuote quote) {}

    public record ReturnResult(long orderItemId, String orderItemStatusCd, int returnedQty, long rowVersion, int seq,
                               long stockLedgerId, Long refundRequestId, Long refundAmt, long waivedDeliveryFeeDeductedAmt,
                               long deliveryFeeRefundedAmt) {}

    private final OrderMapper mapper;
    private final OrderSummaryWriter summary;
    private final StockConsumerWithdrawalReturnService stock;
    private final RefundRequestService refunds;
    private final Clock clock;
    private final ReturnRequestService claims;
    private final com.shop.member.service.MemberLockSupport memberLocks;
    private final DeliveryFeeRefundRule feeRule;
    private final ReturnRefundBreakdown breakdown;

    public ConsumerWithdrawalReturnService(OrderMapper mapper, OrderSummaryWriter summary, StockConsumerWithdrawalReturnService stock,
                                   RefundRequestService refunds, Clock clock, ReturnRequestService claims,
                                   com.shop.member.service.MemberLockSupport memberLocks, DeliveryFeeRefundRule feeRule, ReturnRefundBreakdown breakdown) {
        this.breakdown = breakdown;
        this.feeRule = feeRule;
        this.memberLocks = memberLocks;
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
                q.deliveryFeeRefundedAmt(), q.refundAmt(), q.paidAmt(), q.alreadyRefundedAmt(), q.paidAmt() - q.alreadyRefundedAmt() - q.refundAmt(), p.allSeller(), p.item().rowVer, withdrawKey(orderItemId, p.seq()));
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
        int sellerQty = claims.sellerFaultQty(orderItemId, in.qty());   // 불량·오배송·설명과 다름으로 신청한 수량 (STB-73)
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
        boolean finished = in.qty() == left;
        long waived = waivedFee(orderId, items, orderItemId, in.qty(), sellerQty);
        int seq = stock.nextSeq(orderItemId);
        // 남은 상품이 없고 돌려받은 것이 모두 판매자 잘못이면 처음 낸 배송비도 돌려준다 (결정 대기 34번 A)
        boolean feeBack = feeRule.refundable(orderId, items, orderItemId, 0, in.qty(), sellerQty);
        return new Plan(orderId, skuId, shipmentId, o, items, it, left, seq, allSeller, refunds.quoteWithdrawal(orderItemId, seq, in.qty(), finished, waived, feeBack));
    }

    @Transactional
    public ReturnResult confirm(long orderItemId, long warehouseId, ReturnRequest in) {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        Plan p = plan(orderItemId, in, now);
        OrderShipmentOrder o = p.order();
        List<OrderShipmentItem> items = p.items();
        OrderShipmentItem it = p.item();
        int seq = p.seq();
        WithdrawalQuote q = p.quote();
        long waived = q.waivedDeliveryFeeDeductedAmt();
        if (in.requestKey() != null && !in.requestKey().equals(withdrawKey(orderItemId, p.seq())))
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "확인한 뒤 이 상품이 다른 처리에서 바뀌었습니다. 다시 확인하세요.");
        if (in.expectedRefundAmt() != null && in.expectedRefundAmt() != q.refundAmt())
            throw new BusinessException(ErrorCode.REFUND_AMOUNT_CHANGED, "환불할 금액이 " + q.refundAmt() + "원으로 바뀌었습니다. 확인하고 다시 저장하세요.", Map.of("refundAmt", q.refundAmt()));
        boolean finished = in.qty() == p.left();
        String newStatus = finished ? "RETURNED" : it.orderItemStatusCd;
        String note = "고객 철회 반품 확인 " + seq + "회차 (접수 " + in.receiptChannelCd() + " " + in.receivedAt().format(MD_HM)
                + ", 창고 도착 " + in.arrivedDt() + ", 수량 " + in.qty() + ")"
                + (waived > 0 ? " 면제 배송비 " + String.format("%,d", waived) + "원 차감" : "") + (in.memo() == null || in.memo().isBlank() ? "" : " " + in.memo().strip());
        // 주문 상품
        OrderItemShortageChange c = new OrderItemShortageChange();
        c.orderItemId = orderItemId;
        c.qty = in.qty();
        c.beforeStatusCd = it.orderItemStatusCd;
        c.afterStatusCd = newStatus;
        c.rowVer = it.rowVer;
        if (mapper.returnItemByAdmin(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품이 다른 처리에서 바뀌었습니다.");
        it.rowVer++;
        it.returnedQty += in.qty();
        if (finished) {
            OrderItemStatusHistRow h = new OrderItemStatusHistRow();
            h.orderItemId = orderItemId;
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
        memberLocks.lockSharedBeforeStock(o.memberId);
        // 재고
        long ledgerId = stock.returnWithdrawal(orderItemId, seq, p.skuId(), warehouseId, p.shipmentId(), in.normalQty(), in.defectiveQty(), cut(note, 167), now);
        summary.resummarize(o, items);
        // 반품 신청 (클레임 CL-115 A): 진행 중 신청 상품에 도착 수량을 채우고, 없으면 관리자 대리 신청(CL-114 A)
        claims.onArrival(p.orderId(), o.memberId, orderItemId, in.qty(), in.receivedAt(), now);
        // 환불
        RefundRequestRow r = refunds.createWithdrawal(orderItemId, seq, q, in.arrivedDt(), now);
        return new ReturnResult(orderItemId, it.orderItemStatusCd, it.returnedQty, it.rowVer, seq, ledgerId,
                r == null ? null : r.refundRequestId, r == null ? null : r.refundTotalAmt, waived, q.deliveryFeeRefundedAmt());
    }

    /**
     * 이번 반품으로 무료배송 기준 아래가 되면 기본 배송비, 아니면 0 (IM-460 A). items는 이번 반품 반영 전 수량.
     * 판매자 잘못으로 돌려받는 수량(sellerQty)은 먼저 뺀 것으로 본다: 그 수량 때문에 기준 아래로 내려가면 빼지 않는다 (결정 대기 34번 A)
     */
    private long waivedFee(long orderId, List<OrderShipmentItem> items, long orderItemId, int qty, int sellerQty) {
        Map<String, Object> o = mapper.findFreeShippingBasis(orderId);
        if (!"FREE_THRESHOLD".equals(o.get("DELIVERY_FEE_DISCOUNT_REASON_CD")) || o.get("FREE_DELIVERY_THRESHOLD_AMT") == null) return 0;
        if (breakdown.waivedFee(orderId).hasShortage()) return 0;   // 결품이 섞인 주문은 빼지 않는다 (배송비-2 B)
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
