package com.shop.payment.service;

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
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 환불 요청 만들기 (1-3 A, IM-81 A, IM-92 A). 호출자 트랜잭션 안에서 부르고(MANDATORY), 커밋 뒤 처리기를 한 번 부른다 (IM-89 A).
 * 처리기가 실패하거나 서버가 멈춰도 다음 처리 예정 일시(= 요청 일시)가 지나 있어 환불 요청 처리 배치가 집는다.
 * <ul>
 *   <li>결품 환불 (IM-85 A~IM-87 A): 금액 = 상품 결제 분담액 × 결품 수량 ÷ 주문 수량(버림). 이번 결품으로 주문 상품 남은 수량이 모두 취소되면
 *       분담액 − 그 주문 상품의 앞 결품 환불 합계. 주문 상품이 모두 취소되면 순 배송비(기본 + 도서산간 − 배송비 할인)를 더한다.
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
                                   boolean itemFullyCanceled, boolean orderAllCanceled) {}

    private final RefundMapper mapper;
    private final RefundProcessor processor;

    private final BusinessCalendar calendar;

    public RefundRequestService(RefundMapper mapper, RefundProcessor processor, BusinessCalendar calendar) {
        this.calendar = calendar;
        this.mapper = mapper;
        this.processor = processor;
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
        long remaining = b.itemPaymentAmt - mapper.sumItemOutOfStockRefunds(b.orderItemId, null);
        long amount = in.itemFullyCanceled() ? remaining : Math.min(remaining, Math.floorDiv(b.itemPaymentAmt * in.qty(), (long) b.orderQty));
        if (in.orderAllCanceled()) amount += Math.max(0, b.netDeliveryFeeAmt);
        if (amount <= 0) return null;
        RefundRequestRow r = new RefundRequestRow();
        r.orderId = b.orderId;
        r.refundRequestKeyVal = key;
        r.paymentRefundReasonCd = "OUT_OF_STOCK_REFUND";
        r.sourceShipmentRequestItemId = in.shipmentRequestItemId();
        r.outOfStockProcessKeyVal = in.shortageKey();
        return insert(r, pay, amount, pay.approvedAt.toLocalDate(), now);
    }

    /**
     * 고객 출고 전 주문 전체 취소 환불 (주문 OC-370 A, 결제 PYC-218 A). 금액 = 정상 승인 결제의 승인 금액 − 그 결제에 이미 걸린 환불 요청 합계(결품 환불 등).
     * 키 CANCEL:{주문 ID}:{결제 ID}, 기산일 = 취소 트랜잭션 일자(청약철회를 한 날, 결제 PYC-219 B). 남은 금액이 0이면 만들지 않고 null.
     */
    public RefundRequestRow createCustomerCancel(long orderId, LocalDateTime now) {
        CancelBalance pay = mapper.findApprovedOrderPayment(orderId);
        if (pay == null) throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "주문 " + orderId + "의 승인된 결제가 없습니다.");
        String key = "CANCEL:" + orderId + ":" + pay.paymentId;
        RefundRequestRow same = mapper.findRefundByKey(key);
        if (same != null) return same;
        long amount = pay.approvedAmt - mapper.sumPaymentRefunds(pay.paymentId);
        if (amount <= 0) return null;
        RefundRequestRow r = new RefundRequestRow();
        r.orderId = orderId;
        r.refundRequestKeyVal = key;
        r.paymentRefundReasonCd = "CUSTOMER_WITHDRAWAL_REFUND";
        return insert(r, pay, amount, now.toLocalDate(), now);
    }

    /**
     * 고객 철회 반품 환불 (주문 OC-371 A, 구현 IM-392 A). 금액 = 상품 결제 분담액 × 반품 수량 ÷ 주문 수량(버림), 이번 반품으로 주문 상품이 모두 끝나면
     * (취소 + 반품 = 주문 수량) 분담액 − 그 상품의 앞 환불(결품·반품) 합계. 처음 낸 배송비는 돌려주지 않는다(단순 변심 [확인 필요: 법무]). 주문 전체가 판매자 잘못이면 돌려준다.
     * 키 WITHDRAW:{주문 상품 ID}:{순번}, 기산일 = 관리자가 넣은 창고 도착 일자(재화를 반환받은 날, 결제 PYC-219 B). 금액이 0이면 null.
     */
    public RefundRequestRow createWithdrawal(long orderItemId, int seq, int qty, boolean itemFinished, long waivedDeliveryFeeAmt, boolean refundDeliveryFee,
                                             LocalDate arrivedDt, LocalDateTime now) {
        String key = "WITHDRAW:" + orderItemId + ":" + seq;
        RefundRequestRow same = mapper.findRefundByKey(key);
        if (same != null) return same;
        OutOfStockBasis b = mapper.findItemRefundBasis(orderItemId);
        if (b == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문 상품이 없습니다. " + orderItemId);
        CancelBalance pay = mapper.findApprovedOrderPayment(b.orderId);
        if (pay == null) throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "주문 " + b.orderId + "의 승인된 결제가 없습니다.");
        long remaining = b.itemPaymentAmt - mapper.sumItemOutOfStockRefunds(orderItemId, null);
        if (itemFinished) {
            // 앞 회차에서 뺀 면제 배송비가 마지막 회차 보정으로 되돌아오지 않게 (IM-460 A): 앞 회차 원래 금액 − 실제 환불
            long gross = 0;
            for (int q : mapper.findPriorWithdrawalQtys(orderItemId, seq)) gross += Math.floorDiv(b.itemPaymentAmt * q, (long) b.orderQty);
            remaining -= Math.max(0, gross - mapper.sumItemWithdrawalRefunds(orderItemId));
        }
        long amount = itemFinished ? remaining : Math.min(remaining, Math.floorDiv(b.itemPaymentAmt * qty, (long) b.orderQty));
        // 면제 배송비는 이번 환불 금액을 넘지 않게 뺀다 (주문 OC-373 B, 구현 IM-460 A)
        long deducted = Math.min(Math.max(waivedDeliveryFeeAmt, 0), Math.max(amount, 0));
        amount -= deducted;
        // 주문 전체를 판매자 잘못으로 돌려받은 마지막 반품에만 처음 낸 배송비를 더한다 (결정 대기 34번 A). 이 뒤로는 환불할 상품이 없다
        long fee = refundDeliveryFee ? Math.max(0, b.netDeliveryFeeAmt) : 0;
        amount += fee;
        if (amount <= 0) return null;
        RefundRequestRow r = new RefundRequestRow();
        r.waivedDeliveryFeeDeductedAmt = deducted;
        r.deliveryFeeRefundedAmt = fee;
        r.orderId = b.orderId;
        r.refundRequestKeyVal = key;
        r.paymentRefundReasonCd = "CUSTOMER_WITHDRAWAL_REFUND";
        return insert(r, pay, amount, arrivedDt, now);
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
        return insert(r, pay, approvedAmt, approvedDt, now);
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

    private RefundRequestRow insert(RefundRequestRow r, CancelBalance pay, long amount, LocalDate baseDt, LocalDateTime now) {
        r.targetPaymentId = pay.paymentId;
        r.refundTotalAmt = amount;
        r.paymentRefundAmt = amount;
        r.refundRequestStatusCd = "REQUESTED";
        r.refundRequestStatusChangedAt = now;
        r.requestedAt = now;
        r.nextProcessAt = now;
        r.refundBaseDt = baseDt;
        r.refundDueDt = calendar.plusBusinessDays(baseDt, 3);   // 전자상거래법 18조 3영업일, 영업일 달력 (IM-87 A, IM-544 A)
        mapper.insertRefund(r);
        long id = r.refundRequestId;
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    processor.processAfterCommit(id);
                }
            });
        return r;
    }
}
