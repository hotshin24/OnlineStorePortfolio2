package com.shop.payment.service;

import com.shop.common.persistence.AfterRelease;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.domain.CancelBalance;
import com.shop.payment.domain.OutOfStockBasis;
import com.shop.payment.domain.RefundRequestRow;
import com.shop.payment.mapper.RefundMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 환불 요청 만들기 (1-3 A, IM-81 A, IM-92 A). 호출자 트랜잭션 안에서 부르고(MANDATORY), 커밋 뒤 처리기를 한 번 부른다 (IM-89 A).
 * 처리기가 실패하거나 서버가 멈춰도 다음 처리 예정 일시(= 요청 일시)가 지나 있어 환불 요청 처리 배치가 집는다.
 * <ul>
 *   <li>결품 환불 (IM-85 A~IM-87 A): 금액 = 상품 결제 분담액 × 결품 수량 ÷ 주문 수량(버림). 이번 결품으로 주문 상품 남은 수량이 모두 취소되면
 *       분담액 − 그 주문 상품의 앞 결품 환불 합계. 주문이 모두 판매자 쪽 까닭으로 끝나면 순 배송비(기본 + 도서산간 − 배송비 할인)를, 앞 반품에서 뺀 면제 배송비가 있으면 그것을 한 번 더한다 (배송비-1 A, 배송비-2 B).
 *       기산일 = 결제 완료일(정상 승인 결제의 승인 일자), 기한 = 기산일 + 3영업일(토·일 제외). 키 OOS:{출고 요청 상품 ID}:{결품 처리 횟수}.</li>
 *   <li>이상 승인·승인 금액 불일치 자동 취소 (IM-92 A): 승인 금액 전액, 키 ABNORMAL:{결제 ID} / AMOUNT_MISMATCH:{결제 ID}, 기산일 = 승인 일자.</li>
 * </ul>
 * 같은 키가 다시 오면 기존 요청을 돌려준다 (PYC-138 A).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class RefundRequestService {

    /** 결품 반영 결과로 만드는 환불 (IM-81 A). eventCnt = 이번 결품을 더한 뒤 출고 요청 상품의 결품 처리 횟수 */
    public record OutOfStockRefund(long shipmentRequestItemId, int eventCnt, String shortageKey, int qty,
                                   boolean itemFullyCanceled, boolean refundDeliveryFee) {}

    private final RefundMapper mapper;
    private final RefundProcessor processor;

    private final BusinessCalendar calendar;
    private final com.shop.order.service.ReturnRefundBreakdown breakdown;
    private final com.shop.payment.point.PointLedgerService points;
    private final com.shop.payment.point.PurchasePoints earn;
    private final com.shop.order.discount.EmployeeLimits employees;

    public RefundRequestService(RefundMapper mapper, RefundProcessor processor, BusinessCalendar calendar, com.shop.payment.point.PointLedgerService points, com.shop.payment.point.PurchasePoints earn, com.shop.order.discount.EmployeeLimits employees, com.shop.order.service.ReturnRefundBreakdown breakdown) {
        this.employees = employees;
        this.points = points;
        this.earn = earn;
        this.breakdown = breakdown;
        this.calendar = calendar;
        this.mapper = mapper;
        this.processor = processor;
    }

    /** 되돌릴 적립금: 구매로 적립된 것과 그 밖의 것 (주문 OC-26 A) */
    public record PointShare(long purchaseAmt, long otherAmt) {
        public static final PointShare NONE = new PointShare(0, 0);
        public long total() { return purchaseAmt + otherAmt; }
    }

    /**
     * 주문 상품에서 이번에 끝나는 수량의 적립금 몫 (주문 6-4 A). 끝난 수량까지의 누계를 원 미만 버림으로 구해 앞 누계를 뺀다.
     * 그래서 여러 번에 나눠 취소하고 반품해도 합이 쓴 금액과 정확히 같고, 앞의 환불을 다시 읽지 않아도 된다.
     *
     * @param counted 이번 수량이 주문 상품의 취소·반품 수량에 이미 더해졌음
     */
    private PointShare pointShare(long orderItemId, int qty, boolean counted) {
        com.shop.payment.domain.ItemPointUse u = mapper.findItemPointUse(orderItemId);
        if (u.purchaseAmt == 0 && u.otherAmt == 0) return PointShare.NONE;
        int before = counted ? u.endedQty - qty : u.endedQty;
        return new PointShare(part(u.purchaseAmt, before + qty, u.orderQty) - part(u.purchaseAmt, before, u.orderQty),
                part(u.otherAmt, before + qty, u.orderQty) - part(u.otherAmt, before, u.orderQty));
    }

    private static long part(long amt, int qty, int orderQty) { return Math.floorDiv(amt * qty, (long) orderQty); }

    /** 주문에서 아직 되돌리지 않은 적립금. 주문 전체 취소가 주문 상품을 취소로 바꾸기 전에 읽는다 */
    public PointShare pointsLeft(long orderId) {
        long purchase = 0, other = 0;
        for (com.shop.payment.domain.ItemPointUse u : mapper.findOrderPointUses(orderId)) {
            purchase += u.purchaseAmt - part(u.purchaseAmt, u.endedQty, u.orderQty);
            other += u.otherAmt - part(u.otherAmt, u.endedQty, u.orderQty);
        }
        return new PointShare(purchase, other);
    }

    /** 결품 환불 요청. 환불할 금액이 0이면(분담액 0원 상품) 만들지 않고 null */
    public RefundRequestRow createOutOfStock(OutOfStockRefund in, LocalDateTime now) {
        String key = "OOS:" + in.shipmentRequestItemId() + ":" + in.eventCnt();
        RefundRequestRow same = mapper.findRefundByKey(key);
        if (same != null) return same;
        OutOfStockBasis b = mapper.findOutOfStockBasis(in.shipmentRequestItemId());
        if (b == null) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "출고 요청 상품 " + in.shipmentRequestItemId() + "의 주문 상품이 없습니다.");
        CancelBalance pay = mapper.findApprovedOrderPayment(b.orderId);
        if (pay == null) throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "주문 " + b.orderId + "의 승인된 결제가 없습니다.");
        // 앞 반품에서 뺀 면제 배송비는 판매자 잘못이 확정되면 돌려준다. 이미 돌려줬으면 0이고, 그 금액은 상품 값에서 뺀 것으로 세지 않는다 (배송비-2 B, 배송비-3 A)
        var before = breakdown.before(b.orderId, b.orderItemId, in.qty());
        long remaining = b.itemPaymentAmt - before.productRefundedAmt();
        long amount = in.itemFullyCanceled() ? remaining : Math.min(remaining, Math.floorDiv(b.itemPaymentAmt * in.qty(), (long) b.orderQty));
        // 배송비를 더해도 이 결제에서 더 돌려줄 수 있는 금액을 넘지 않게 한다: 이미 돌려준 배송비가 다시 나가지 않는다 (STB-141)
        long fee = (in.refundDeliveryFee() ? Math.max(0, b.netDeliveryFeeAmt) : 0) + before.waivedFeeToReturn();
        if (fee > 0) amount += Math.max(0, Math.min(fee, pay.approvedAmt - mapper.sumPaymentRefunds(pay.paymentId) - amount));
        PointShare back = pointShare(b.orderItemId, in.qty(), true);
        if (amount <= 0 && back.total() == 0) {
            employees.ended(b.orderItemId, in.qty());
            earn.ended(b.orderItemId, in.qty(), key, null);
            return null;
        }
        RefundRequestRow r = new RefundRequestRow();
        r.orderId = b.orderId;
        r.refundRequestKeyVal = key;
        r.paymentRefundReasonCd = "OUT_OF_STOCK_REFUND";
        r.sourceShipmentRequestItemId = in.shipmentRequestItemId();
        r.outOfStockProcessKeyVal = in.shortageKey();
        insert(r, pay, Math.max(0, amount), back, pay.approvedAt.toLocalDate(), now);
        employees.ended(b.orderItemId, in.qty());
        earn.ended(b.orderItemId, in.qty(), key, r.refundRequestId);
        return r;
    }

    /** 환불 요청 하나의 진행. holdReasonCd는 보류일 때만. refundAmt는 결제 수단으로 돌려주는 금액이고 적립금은 pointRestoreAmt */
    public record RefundState(long refundRequestId, String refundRequestKeyVal, long refundAmt, String stateCd, String holdReasonCd, LocalDateTime requestedAt, LocalDateTime completedAt, long pointRestoreAmt) {}

    @Transactional(readOnly = true)
    public java.util.List<RefundState> missingRefunds(long waybillId) { return mapper.findRefundStates("MISSING\\_REFUND:" + waybillId + ":%", null); }

    /** 요청 키로 확인한 처리 상태. stateCd: NONE 저장된 것이 없음 / NO_REFUND 저장됐고 돌려줄 금액이 0원 / 그 밖은 RefundState와 같음 */
    public record RefundStatus(String stateCd, boolean saved, Long refundRequestId, Long refundAmt, String holdReasonCd) {}

    /** saved = 환불 요청 행이 없을 때 원천(수량, 원장)으로 본 저장 여부 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public RefundStatus status(String requestKey, boolean saved) {
        RefundRequestRow r = mapper.findRefundByKey(requestKey);
        if (r == null) return new RefundStatus(saved ? "NO_REFUND" : "NONE", saved, null, null, null);
        RefundState s = state(r.refundRequestId);
        return new RefundStatus(s.stateCd(), true, s.refundRequestId(), s.refundAmt(), s.holdReasonCd());
    }

    @Transactional(readOnly = true)
    public RefundState state(long refundRequestId) { return mapper.findRefundStates(null, refundRequestId).stream().findFirst().orElse(null); }

    /** 받지 못한 수량의 환불 계산 (구현 IM-979). refundAmt = 상품 몫 + 배송비, 배송비는 주문이 모두 판매자 쪽 까닭으로 끝날 때만 (배송비-1 A). points = 함께 되돌리는 적립금 */
    public record MissingQuote(long refundAmt, long deliveryFeeAmt, PointShare points, int qty) {}

    /**
     * @param finished         이번 수량으로 주문 상품이 모두 끝남 (취소 + 반품 = 주문 수량)
     * @param refundDeliveryFee 처음 낸 배송비도 돌려줌 (DeliveryFeeRefundRule)
     */
    public MissingQuote quoteMissing(long orderItemId, int qty, boolean finished, boolean refundDeliveryFee) {
        OutOfStockBasis b = mapper.findItemRefundBasis(orderItemId);
        if (b == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문 상품이 없습니다. " + orderItemId);
        CancelBalance pay = mapper.findApprovedOrderPayment(b.orderId);
        if (pay == null) throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "주문 " + b.orderId + "의 승인된 결제가 없습니다.");
        var before = breakdown.before(b.orderId, orderItemId, 0);
        long remaining = b.itemPaymentAmt - before.productRefundedAmt();
        long item = Math.max(0, finished ? remaining : Math.min(remaining, Math.floorDiv(b.itemPaymentAmt * qty, (long) b.orderQty)));
        long fee = (refundDeliveryFee ? Math.max(0, b.netDeliveryFeeAmt) : 0) + before.waivedFeeToReturn();   // 못 받은 수량은 판매자 잘못이다 (배송비-3 A)
        long left = pay.approvedAmt - mapper.sumPaymentRefunds(pay.paymentId);
        if (item + fee > left)
            throw new BusinessException(ErrorCode.PAYMENT_BALANCE_SHORT, "환불할 금액 " + (item + fee) + "원이 이 결제에서 더 돌려줄 수 있는 " + left + "원을 넘습니다.");
        return new MissingQuote(item + fee, fee, pointShare(orderItemId, qty, false), qty);
    }

    /**
     * 받지 못한 수량의 환불 요청 (배송 DC-128 A, 구현 IM-979). 사유는 결품 환불이고 원인은 못 받은 상자의 출고 요청 상품이다. 처리 키와 환불 요청 키가 같다.
     * 기산일 = 결제 완료일(전자상거래법 15조 2항, 결품과 같음). 금액이 0이면 null.
     */
    public RefundRequestRow createMissing(long orderItemId, long shipmentRequestItemId, String processKey, MissingQuote quote, LocalDateTime now) {
        if (quote.refundAmt() <= 0 && quote.points().total() == 0) {
            employees.ended(orderItemId, quote.qty());
            earn.ended(orderItemId, quote.qty(), processKey, null);
            return null;
        }
        OutOfStockBasis b = mapper.findItemRefundBasis(orderItemId);
        CancelBalance pay = mapper.findApprovedOrderPayment(b.orderId);
        RefundRequestRow r = new RefundRequestRow();
        r.orderId = b.orderId;
        r.refundRequestKeyVal = processKey;
        r.paymentRefundReasonCd = "OUT_OF_STOCK_REFUND";
        r.sourceShipmentRequestItemId = shipmentRequestItemId;
        r.outOfStockProcessKeyVal = processKey;
        insert(r, pay, quote.refundAmt(), quote.points(), pay.approvedAt.toLocalDate(), now);
        employees.ended(orderItemId, quote.qty());
        earn.ended(orderItemId, quote.qty(), processKey, r.refundRequestId);   // 고객이 받지 못한 상품이라 거두지 못한 금액은 환불에서 빼지 않는다
        return r;
    }

    /**
     * 고객 출고 전 주문 전체 취소 환불 (주문 OC-370 A, 결제 PYC-218 A). 금액 = 정상 승인 결제의 승인 금액 − 그 결제에 이미 걸린 환불 요청 합계(결품 환불 등).
     * 키 CANCEL:{주문 ID}:{결제 ID}, 기산일 = 취소 트랜잭션 일자(청약철회를 한 날, 결제 PYC-219 B). 남은 금액이 0이면 만들지 않고 null.
     */
    public RefundRequestRow createCustomerCancel(long orderId, PointShare back, LocalDateTime now) {
        CancelBalance pay = mapper.findApprovedOrderPayment(orderId);
        if (pay == null) throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "주문 " + orderId + "의 승인된 결제가 없습니다.");
        String key = "CANCEL:" + orderId + ":" + pay.paymentId;
        RefundRequestRow same = mapper.findRefundByKey(key);
        if (same != null) return same;
        earn.canceled(orderId, key);
        long amount = pay.approvedAmt - mapper.sumPaymentRefunds(pay.paymentId);
        if (amount <= 0 && back.total() == 0) return null;
        RefundRequestRow r = new RefundRequestRow();
        r.orderId = orderId;
        r.refundRequestKeyVal = key;
        r.paymentRefundReasonCd = "CUSTOMER_WITHDRAWAL_REFUND";
        return insert(r, pay, Math.max(0, amount), back, now.toLocalDate(), now);
    }

    /** 반품 환불 계산. refundAmt = 상품 몫 − 뺀 면제 배송비 + 돌려주는 처음 배송비. 뒤의 둘은 이 결제의 승인 금액과 이미 걸린 환불 합계 */
    public record WithdrawalQuote(long productRefundAmt, long waivedDeliveryFeeDeductedAmt, long deliveryFeeRefundedAmt, long refundAmt, long paidAmt, long alreadyRefundedAmt,
                                  /* 고객이 부담하는 반품 배송비 (CL-217 A) */ long returnShippingFeeDeductedAmt, /* 함께 되돌리는 적립금. 차감은 결제 금액에서만 한다 */ PointShare points,
                                  /* 이미 써 버려 거두지 못한 구매 적립. 환불에서 뺀 금액 */ long pointShortageDeductedAmt, int qty, long freebieUnreturnedDeductedAmt) {
        public WithdrawalQuote(long productRefundAmt, long waivedDeliveryFeeDeductedAmt, long deliveryFeeRefundedAmt, long refundAmt, long paidAmt, long alreadyRefundedAmt,
                               long returnShippingFeeDeductedAmt, PointShare points, long pointShortageDeductedAmt, int qty) {
            this(productRefundAmt, waivedDeliveryFeeDeductedAmt, deliveryFeeRefundedAmt, refundAmt, paidAmt, alreadyRefundedAmt, returnShippingFeeDeductedAmt, points, pointShortageDeductedAmt, qty, 0);
        }
    }

    /**
     * 고객 철회 반품 환불 (주문 OC-371 A, 구현 IM-392 A). 금액 = 상품 결제 분담액 × 반품 수량 ÷ 주문 수량(버림), 이번 반품으로 주문 상품이 모두 끝나면
     * (취소 + 반품 = 주문 수량) 분담액 − 그 상품의 앞 환불(결품·반품) 합계. 처음 낸 배송비는 돌려주지 않는다(단순 변심 [확인 필요: 법무]). 주문 전체가 판매자 잘못이면 돌려준다.
     * 저장하기 전과 저장할 때 같은 계산을 쓴다 (IM-980).
     * sellerFault = 이번에 판매자 잘못으로 돌려받는 수량이 있음: 앞 반품에서 뺀 면제 배송비를 돌려준다 (배송비-3 A).
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY, noRollbackFor = BusinessException.class)   // 읽기만 한다. 분실 환불은 계산이 안 되면 기다리고 부른 처리는 저장한다
    public WithdrawalQuote quoteWithdrawal(long orderItemId, int seq, int qty, boolean itemFinished, long waivedDeliveryFeeAmt, boolean refundDeliveryFee, long returnShippingFeeAmt, boolean deductPointShortage, boolean sellerFault) {
        OutOfStockBasis b = mapper.findItemRefundBasis(orderItemId);
        if (b == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문 상품이 없습니다. " + orderItemId);
        CancelBalance pay = mapper.findApprovedOrderPayment(b.orderId);
        if (pay == null) throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "주문 " + b.orderId + "의 승인된 결제가 없습니다.");
        var before = breakdown.before(b.orderId, orderItemId, 0);
        long remaining = b.itemPaymentAmt - before.productRefundedAmt();
        long amount = Math.max(0, itemFinished ? remaining : Math.min(remaining, Math.floorDiv(b.itemPaymentAmt * qty, (long) b.orderQty)));
        // 면제 배송비는 이번 환불 금액을 넘지 않게 뺀다 (주문 OC-373 B, 구현 IM-460 A)
        long deducted = Math.min(Math.max(waivedDeliveryFeeAmt, 0), amount);
        // 주문 전체를 판매자 잘못으로 돌려받은 마지막 반품에만 처음 낸 배송비를 더한다 (결정 대기 34번 A). 이 뒤로는 환불할 상품이 없다
        long fee = (refundDeliveryFee ? Math.max(0, b.netDeliveryFeeAmt) : 0) + (sellerFault ? before.waivedFeeToReturn() : 0);
        long refunded = mapper.sumPaymentRefunds(pay.paymentId), returnFee = Math.min(Math.max(returnShippingFeeAmt, 0), amount - deducted);
        PointShare back = pointShare(orderItemId, qty, false);
        long shortage = deductPointShortage ? Math.min(earn.shortage(orderItemId, qty, false, back.total()), amount - deducted - returnFee) : 0, total = amount - deducted - returnFee - shortage + fee;
        if (total > pay.approvedAmt - refunded)
            throw new BusinessException(ErrorCode.PAYMENT_BALANCE_SHORT, "환불할 금액 " + total + "원이 이 결제에서 더 돌려줄 수 있는 " + (pay.approvedAmt - refunded) + "원을 넘습니다.");
        return new WithdrawalQuote(amount, deducted, fee, total, pay.approvedAmt, refunded, returnFee, back, shortage, qty);
    }

    /** 키 WITHDRAW:{주문 상품 ID}:{순번}, 기산일 = 관리자가 넣은 창고 도착 일자(재화를 반환받은 날, 결제 PYC-219 B). 금액이 0이면 null */
    public RefundRequestRow createWithdrawal(long orderItemId, int seq, WithdrawalQuote quote, LocalDate arrivedDt, LocalDateTime now) {
        // 화면이 본 뒤 회원이 적립금을 쓰거나 받았으면 환불 금액이 달라진다. 여기서는 회원이 잠겨 있어 더 바뀌지 않는다
        long most = quote.productRefundAmt() - quote.waivedDeliveryFeeDeductedAmt() - quote.returnShippingFeeDeductedAmt();
        if (Math.min(earn.shortage(orderItemId, quote.qty(), true, quote.points().total()), most) != quote.pointShortageDeductedAmt())
            throw new BusinessException(ErrorCode.REFUND_AMOUNT_CHANGED, "그사이 고객의 적립금이 바뀌어 환불할 금액이 달라졌습니다. 다시 확인하세요.");
        return withdrawal("WITHDRAW:" + orderItemId + ":" + seq, orderItemId, quote, arrivedDt, now);
    }

    /** 이미 차감한 사은품 가액 중 뒤늦게 분실로 확정된 부분만 반환한다. 주문 잠금과 같은 키로 중복을 막는다. */
    public RefundRequestRow createFreebieLossRefund(long orderId, String key, long amount, LocalDateTime now) {
        RefundRequestRow same = mapper.findRefundByKey(key);
        if (same != null) return same;
        if (amount <= 0) return null;
        var pay = mapper.findApprovedOrderPayment(orderId);
        if (pay == null) throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "주문의 승인된 결제가 없습니다.");
        if (amount > pay.approvedAmt - mapper.sumPaymentRefunds(pay.paymentId))
            throw new BusinessException(ErrorCode.PAYMENT_BALANCE_SHORT, "사은품 차감 반환액이 결제의 남은 환불 가능액을 넘습니다.");
        RefundRequestRow r = new RefundRequestRow(); r.orderId = orderId; r.refundRequestKeyVal = key;
        r.paymentRefundReasonCd = "CUSTOMER_WITHDRAWAL_REFUND";
        return insert(r, pay, amount, PointShare.NONE, now.toLocalDate(), now);
    }

    static final String LOST_KEY = "WITHDRAW_LOST:";

    /**
     * 회수 중 택배사가 잃어버린 수량의 환불 (클레임 CL-219 A). 심사로 받아들인 것은 신청 상품마다 한 번(reviewed, CL-220 A)이고, 택배사가 인정한 것은 인정할 때마다 한 번이다.
     * 키는 처음이 신청 상품 번호이고, 그 뒤는 끝에 앞서 환불한 수량을 붙인다(예: 두 벌을 한 벌씩 인정하면 WITHDRAW_LOST:7, WITHDRAW_LOST:7:1). 같은 수량을 두 번 환불하지 못하고, 회차마다의 수량을 키에서 읽는다.
     * 셈은 보통 반품과 같다(seq 0으로 계산). 기산일은 분실을 확정한 날(회사의 처리 기준, [확인 필요: 법무])
     *
     * @param refundedBefore 택배사가 인정해 앞서 환불한 수량
     */
    public RefundRequestRow createLostWithdrawal(long orderItemId, long claimItemId, boolean reviewed, int refundedBefore, WithdrawalQuote quote, LocalDateTime now) {
        return withdrawal(LOST_KEY + claimItemId + (reviewed ? ":REVIEW" : refundedBefore > 0 ? ":" + refundedBefore : ""), orderItemId, quote, now.toLocalDate(), now);
    }

    private RefundRequestRow withdrawal(String key, long orderItemId, WithdrawalQuote quote, LocalDate arrivedDt, LocalDateTime now) {
        RefundRequestRow same = mapper.findRefundByKey(key);
        if (same != null) return same;
        if (quote.refundAmt() <= 0 && quote.points().total() == 0) {
            employees.ended(orderItemId, quote.qty());
            earn.ended(orderItemId, quote.qty(), key, null);
            return null;
        }
        OutOfStockBasis b = mapper.findItemRefundBasis(orderItemId);
        RefundRequestRow r = new RefundRequestRow();
        r.orderId = b.orderId;
        r.refundRequestKeyVal = key;
        r.paymentRefundReasonCd = "CUSTOMER_WITHDRAWAL_REFUND";
        insert(r, mapper.findApprovedOrderPayment(b.orderId), quote.refundAmt(), quote.points(), arrivedDt, now);
        employees.ended(orderItemId, quote.qty());
        earn.ended(orderItemId, quote.qty(), key, r.refundRequestId);
        return r;
    }

    /** 이상 승인·승인 금액 불일치 자동 전액 취소 (IM-92 A). 호출자가 결제 행을 승인으로 쓴 같은 트랜잭션 */
    public RefundRequestRow createAutoCancel(long orderId, long paymentId, long approvedAmt, boolean amountMismatch,
                                             LocalDate approvedDt, LocalDateTime now) {
        String key = (amountMismatch ? "AMOUNT_MISMATCH:" : "ABNORMAL:") + paymentId;
        RefundRequestRow same = mapper.findRefundByKey(key);
        if (same != null) return same;
        if (approvedAmt <= 0) return null;
        RefundRequestRow r = new RefundRequestRow();
        r.orderId = orderId;
        r.refundRequestKeyVal = key;
        r.paymentRefundReasonCd = amountMismatch ? "AMOUNT_MISMATCH_AUTO_CANCEL" : "ABNORMAL_APPROVAL_AUTO_CANCEL";
        CancelBalance pay = new CancelBalance();
        pay.paymentId = paymentId;
        return insert(r, pay, approvedAmt, PointShare.NONE, approvedDt, now);   // 적립금은 확정되지 않았고 주문이 만료될 때 풀린다
    }

    /** PG의 답으로 확인한, 우리가 보내지 않은 취소 */
    public record PgCanceled(String transactionKey, long amount, LocalDateTime canceledAt, long cardDiscountAmt, long easyPayDiscountAmt, String receiptUrl) {}

    /**
     * PG에서 이미 끝난 전액 취소를 적는다 (사유 PG_CONSOLE_CANCEL, PYC-242). 호출자가 결제 행을 승인으로 쓴 같은 트랜잭션이고, PG에 아무것도 보내지 않는다.
     * 요청 일시와 이행 일시는 PG가 취소한 시각이다. 키 PG_CONSOLE:{결제 ID}
     */
    public RefundRequestRow importPgCancels(long orderId, long paymentId, long approvedAmt, LocalDate approvedDt, java.util.List<PgCanceled> cancels, LocalDateTime now) {
        String key = "PG_CONSOLE:" + paymentId;
        RefundRequestRow same = mapper.findRefundByKey(key);
        if (same != null) return same;
        RefundRequestRow r = new RefundRequestRow();
        r.orderId = orderId;
        r.refundRequestKeyVal = key;
        r.paymentRefundReasonCd = "PG_CONSOLE_CANCEL";
        r.targetPaymentId = paymentId;
        r.refundTotalAmt = approvedAmt;
        r.paymentRefundAmt = approvedAmt;
        r.refundRequestStatusCd = "PROCESSING";
        r.refundRequestStatusChangedAt = now;
        r.requestedAt = now;
        r.refundBaseDt = approvedDt;
        r.refundDueDt = calendar.plusBusinessDays(approvedDt, 3);
        mapper.insertRefund(r);
        processor.importCompleted(r, cancels, now);
        return r;
    }

    /** 적립금은 외부를 부르지 않으므로 같은 트랜잭션에서 바로 되돌린다. 결제 수단으로 돌려줄 것이 없으면 요청이 그 자리에서 끝난다 */
    private RefundRequestRow insert(RefundRequestRow r, CancelBalance pay, long amount, PointShare back, LocalDate baseDt, LocalDateTime now) {
        boolean pointsOnly = amount == 0;
        r.targetPaymentId = pointsOnly ? null : pay.paymentId;
        r.refundTotalAmt = amount + back.total();
        r.pointRestoreAmt = back.total();
        r.pointRestoreCompletedAmt = back.total();
        r.paymentRefundAmt = amount;
        r.refundRequestStatusCd = pointsOnly ? "COMPLETED" : "REQUESTED";
        r.completedAt = pointsOnly ? now : null;
        r.refundRequestStatusChangedAt = now;
        r.requestedAt = now;
        r.nextProcessAt = pointsOnly ? null : now;
        r.refundBaseDt = baseDt;
        r.refundDueDt = calendar.plusBusinessDays(baseDt, 3);   // 전자상거래법 18조 3영업일, 영업일 달력 (IM-87 A, IM-544 A)
        mapper.insertRefund(r);
        long id = r.refundRequestId;
        if (back.total() > 0) points.restoreUse(mapper.findOrderMember(r.orderId), r.orderId, id, null, back.purchaseAmt(), back.otherAmt());
        if (pointsOnly) {
            processor.refundCompletedNotice(r);
            return r;
        }
        // 커밋하고 연결을 돌려준 다음 바로 한 번 (STB-113). 그 사이 앱이 꺼지거나 실패하면 환불 요청 처리 배치가 이어받는다
        AfterRelease.run(() -> processor.processAfterCommit(id));
        return r;
    }
}
