package com.shop.payment.service;

import com.shop.member.service.GuardianRevocationListener;
import com.shop.order.domain.OrderPaymentState;
import com.shop.order.service.OrderPaymentSupport;
import com.shop.payment.domain.PaymentRow;
import com.shop.payment.mapper.PaymentMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * 법정대리인이 동의를 거둔 뒤 그 회원의 결제하지 않은 주문을 만료시킨다 (C-321 A). 주문 1건 = 트랜잭션 1개, 잠금은 결제 만료 배치와 같은 주문 → 결제 순.
 * 승인 요청이 이미 나갔거나 결과를 모르는 결제가 있는 주문은 남긴다. 만료시키면 돈만 나가고 주문이 없는 일이 생긴다.
 */
@Component
class GuardianRevocationExpiry implements GuardianRevocationListener {

    private static final Logger log = LoggerFactory.getLogger(GuardianRevocationExpiry.class);

    private enum Result { EXPIRED, WAITING, SKIPPED }

    private final OrderPaymentSupport orders;
    private final PaymentMapper mapper;
    private final PaymentService payments;
    private final TransactionTemplate tx;

    GuardianRevocationExpiry(OrderPaymentSupport orders, PaymentMapper mapper, PaymentService payments, PlatformTransactionManager tm) {
        this.orders = orders;
        this.mapper = mapper;
        this.payments = payments;
        this.tx = new TransactionTemplate(tm);
    }

    @Override
    public Closed onConsentRevoked(long memberId) {
        int expired = 0, waiting = 0;
        for (Long id : orders.findPaymentPendingOrderIds(memberId)) {
            try {
                Result r = com.shop.common.persistence.LockConflictRetry.run("동의 철회 주문 만료 " + id, () -> tx.execute(s -> one(id)));
                if (r == Result.EXPIRED) expired++;
                if (r == Result.WAITING) waiting++;
            } catch (RuntimeException e) {   // 한 주문의 실패가 다른 주문을 막지 않는다. 남은 주문은 결제 승인이 막고 만료 배치가 정리한다
                log.error("동의 철회 뒤 주문 만료 실패: order={}", id, e);
            }
        }
        return new Closed(expired, waiting);
    }

    private Result one(long orderId) {
        LocalDateTime now = payments.now();
        OrderPaymentState o = orders.lockById(orderId);
        if (!"PAYMENT_PENDING".equals(o.orderStatusCd) || !orders.guardianConsentEnded(o, now)) return Result.SKIPPED;   // 그사이 결제됐거나 다시 동의함
        var ps = mapper.lockOrderPayments(orderId);
        if (ps.stream().anyMatch(PaymentService::inProgress)) return Result.WAITING;
        for (PaymentRow p : ps) {
            if (!Set.of("READY", "AUTHENTICATED").contains(p.paymentStatusCd)) continue;
            p.expectStatus = p.paymentStatusCd;
            p.expectApprovalRequested = false;
            PaymentService.expireRow(p, "ORDER_EXPIRED", now);
            if (payments.write(p) == 0) throw new IllegalStateException("결제 " + p.paymentNo + " 상태가 바뀜");
        }
        orders.expireForGuardian(o, now);
        return Result.EXPIRED;
    }
}
