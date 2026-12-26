package com.shop.payment.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.persistence.Audited;
import com.shop.order.service.ReturnRefundBreakdown;
import com.shop.payment.domain.RefundRequestRow;
import com.shop.payment.mapper.PostSaleRefundDetailMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** WC-466 A: 고객에게 돌려주는 금액은 바꾸지 않고, 승인된 식으로 설명되는 판매 후 환불만 함께 적는다. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class PostSaleRefundDetails {
    private static final Logger log = LoggerFactory.getLogger(PostSaleRefundDetails.class);
    private final PostSaleRefundDetailMapper mapper;
    private final ReturnRefundBreakdown breakdown;

    public PostSaleRefundDetails(PostSaleRefundDetailMapper mapper, ReturnRefundBreakdown breakdown) {
        this.mapper = mapper;
        this.breakdown = breakdown;
    }

    public static class Basis {
        public long orderId, unitPriceAmt, couponAmt, otherAmt;
        public int orderQty, endedQty;
    }

    public static class ClaimBasis {
        public String reasonCd;
        public Long adminId;
    }

    public static class Detail extends Audited {
        public String key, type, reason;
        public long orderItemId, gross, coupon, other, points, rounding, item, waived, returnFee, remoteFee, shortage, originalFee, payment;
        public Long claimItemId, waybillId, requestItemId, refundId, adminId;
        public int seq, qty;
        public LocalDate arrived;
        public LocalDateTime confirmed;
    }

    public void arrival(long itemId, int seq, long claimId, RefundRequestService.WithdrawalQuote q,
                        RefundRequestRow refund, LocalDate arrived, LocalDateTime now) {
        Detail d = withdrawal(itemId, claimId, q, refund, now);
        d.key = "WITHDRAW:" + itemId + ":" + seq;
        d.type = "ARRIVAL";
        d.seq = seq;
        d.arrived = arrived;
        d.adminId = admin();
        save(d, q.freebieUnreturnedDeductedAmt(), refund);
    }

    public void loss(long itemId, long claimId, boolean reviewed, int refundedBefore, RefundRequestService.WithdrawalQuote q,
                     RefundRequestRow refund, LocalDateTime now) {
        // 현행 DB의 분실 키는 첫 회차와 심사만 허용한다. 추가 회차를 다른 사건으로 바꾸지 않는다.
        if (refundedBefore > 0 && !reviewed) {
            log.warn("판매 후 환불 상세 보류: 분실 추가 회차 키 미지원, 신청 상품 {}", claimId);
            return;
        }
        Detail d = withdrawal(itemId, claimId, q, refund, now);
        d.key = "WITHDRAW_LOST:" + claimId + (reviewed ? ":REVIEW" : "");
        d.type = reviewed ? "LOSS_REVIEWED" : "COURIER_LOST";
        save(d, q.freebieUnreturnedDeductedAmt(), refund);
    }

    public void missing(long itemId, long waybillId, long requestItemId, String key, RefundRequestService.MissingQuote q,
                        RefundRequestRow refund, LocalDateTime now) {
        Detail d = base(itemId, q.qty(), q.refundAmt() - q.deliveryFeeAmt(), q.points().total(), refund, now);
        d.key = key;
        d.type = "MISSING_AFTER_PURCHASE_CONFIRM";
        d.waybillId = waybillId;
        d.requestItemId = requestItemId;
        d.originalFee = q.deliveryFeeAmt();
        d.payment = q.refundAmt();
        d.adminId = admin();
        save(d, 0, refund);
    }

    private Detail withdrawal(long itemId, long claimId, RefundRequestService.WithdrawalQuote q, RefundRequestRow refund, LocalDateTime now) {
        Detail d = base(itemId, q.qty(), q.productRefundAmt(), q.points().total(), refund, now);
        ClaimBasis c = mapper.findClaim(claimId, itemId);
        if (c == null) throw new IllegalStateException("판매 후 환불의 신청 상품이 없습니다.");
        d.claimItemId = claimId;
        d.reason = c.reasonCd;
        d.adminId = ActorContext.current().type() == ActorType.ADMIN ? admin() : c.adminId;
        d.waived = q.waivedDeliveryFeeDeductedAmt();
        d.returnFee = q.returnShippingFeeDeductedAmt();
        d.shortage = q.pointShortageDeductedAmt();
        d.originalFee = q.deliveryFeeRefundedAmt();
        d.payment = q.refundAmt();
        return d;
    }

    private Detail base(long itemId, int qty, long item, long points, RefundRequestRow refund, LocalDateTime now) {
        Basis b = mapper.findBasis(itemId);
        Detail d = new Detail();
        d.orderItemId = itemId;
        d.qty = qty;
        d.gross = Math.multiplyExact(b.unitPriceAmt, qty);
        d.coupon = share(b.couponAmt, b, qty);
        d.other = share(b.otherAmt, b, qty);
        d.points = points;
        d.item = item;
        // 예치금 사용·반환은 현재 환불 생성 경로에 없다. 끝수는 승인된 항목을 모두 뺀 차이만이다.
        d.rounding = d.gross - d.coupon - d.other - points - item;
        d.refundId = refund == null ? null : refund.refundRequestId;
        d.confirmed = now;
        return d;
    }

    private static long share(long amount, Basis b, int qty) {
        return Math.floorDiv(Math.multiplyExact(amount, b.endedQty), b.orderQty)
                - Math.floorDiv(Math.multiplyExact(amount, b.endedQty - qty), b.orderQty);
    }

    private void save(Detail d, long freebie, RefundRequestRow refund) {
        if (mapper.exists(d.key)) return; // 지난 환불의 누락분을 다시 계산해 채우지 않는다.
        Basis b = mapper.findBasis(d.orderItemId);
        boolean returnedWaived = d.originalFee > 0 && breakdown.ofOrder(b.orderId).stream()
                .anyMatch(l -> l.waivedDeliveryFeeReturnedAmt() > 0);
        if (freebie > 0 || returnedWaived) {
            log.warn("판매 후 환불 상세 보류: 처리 키 {}, 사은품 차감 {}, 면제 배송비 반환 {}", d.key, freebie, returnedWaived);
            return;
        }
        if ((d.payment > 0 || d.points > 0) != (refund != null)
                || refund != null && (refund.paymentRefundAmt != d.payment || refund.pointRestoreAmt != d.points))
            throw new IllegalStateException("판매 후 환불 상세와 실제 환불 요청의 금액이 다릅니다: " + d.key);
        if ("ARRIVAL".equals(d.type)) {
            d.remoteFee = mapper.remoteFee(d.key);
            d.returnFee -= d.remoteFee;
        }
        long minRounding = b.endedQty == b.orderQty ? -(b.orderQty + 5L) : -5;
        if (d.rounding < minRounding || d.rounding > 5 || d.returnFee < 0
                || d.item - d.waived - d.returnFee - d.remoteFee - d.shortage + d.originalFee != d.payment)
            throw new IllegalStateException("판매 후 환불 상세의 승인된 합계 식이 맞지 않습니다: " + d.key);
        mapper.insert(d);
    }

    private static Long admin() {
        if (ActorContext.current().type() != ActorType.ADMIN)
            throw new IllegalStateException("판매 후 환불을 확정한 관리자가 필요합니다.");
        return Long.valueOf(ActorContext.current().id());
    }
}
