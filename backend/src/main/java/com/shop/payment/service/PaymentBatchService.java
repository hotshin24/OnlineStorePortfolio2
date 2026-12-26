package com.shop.payment.service;

import com.shop.common.persistence.DbErrors;
import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.order.domain.OrderPaymentState;
import com.shop.order.service.OrderPaymentSupport;
import com.shop.payment.PaymentPolicy;
import com.shop.payment.domain.PaymentProcessingRow;
import com.shop.payment.domain.PaymentRow;
import com.shop.payment.mapper.PaymentMapper;
import com.shop.payment.pg.PgNotFoundException;
import com.shop.payment.pg.PgPayment;
import com.shop.payment.pg.PgUnknownResultException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 결제 마무리 배치 (IM-71 B, IM-74 A, IM-76 A). 대상 하나 = 트랜잭션 하나, PG 호출은 트랜잭션 밖이다.
 * <ul>
 *   <li>ORD_PAYMENT_EXPIRY: 결제 기한이 지난 결제 대기 주문을 주문 행 잠금 뒤 다시 확인하고, 결과 불명·승인 요청 중 결제가 있으면 건너뛴다(3-7 A).
 *       아니면 준비·인증 완료 결제 행을 만료(ORDER_EXPIRED, 우리 판정)하고 주문·주문 상품을 결제 기한 경과(PAYMENT_TIMEOUT, 계기 EXPIRY_BATCH,
 *       배치 실행 ID, OC-285 A)로 바꾸며 재고 예약을 해제한다 (한 트랜잭션).</li>
 *   <li>PAY_APPROVAL_INQUIRY: ① 승인 요청 뒤 정책값 시간이 지나도록 인증 완료에 머문 행을 결과 불명으로(3-6 A)
 *       ② 조회 예정이 된 결과 불명 행을 T1(조회 횟수 +1, 다음 조회 일시 = 지금 + 간격으로 선점) → PG 조회 → T2(적용, 3-7 A).
 *       조회 횟수가 정책값에 닿도록 결과가 없으면 예외 수동 처리(조회 한도 초과)로 올리고 조회를 멈춘다 (IM-77 A).</li>
 * </ul>
 */
@Service
public class PaymentBatchService {

    public static final String EXPIRY_JOB = "ORD_PAYMENT_EXPIRY";
    public static final String INQUIRY_JOB = "PAY_APPROVAL_INQUIRY";
    /** 결제 기한 뒤 이 시간까지 결과를 모르면 주문을 끝내고 재고를 푼다. 결제는 실패로 정하지 않고 결과 불명으로 둔다 (재고풀기 A, 2026-12-25) */
    static final Duration UNKNOWN_HOLD = Duration.ofHours(24);
    /** 조회 한도에 닿아 사람에게 넘긴 뒤에도 이 간격으로 계속 조회한다. 재고를 푼 뒤의 늦은 승인을 찾아 전액 취소하려면 조회가 멈추면 안 된다 */
    static final Duration AFTER_LIMIT_INTERVAL = Duration.ofHours(1);
    /** 담당자가 확인을 끝낸 취소 결제를 다시 묻는 간격 (PYC-243 조건부 A) */
    static final Duration AFTER_CLOSED_INTERVAL = Duration.ofHours(24);
    private static final Logger log = LoggerFactory.getLogger(PaymentBatchService.class);

    private final BatchRunner runner;
    private final PaymentService payments;
    private final PaymentMapper mapper;
    private final OrderPaymentSupport orders;
    private final PaymentPolicy props;
    private final TransactionTemplate tx;

    public PaymentBatchService(BatchRunner runner, PaymentService payments, PaymentMapper mapper, OrderPaymentSupport orders,
                               PaymentPolicy props, PlatformTransactionManager tm) {
        this.runner = runner;
        this.payments = payments;
        this.mapper = mapper;
        this.orders = orders;
        this.props = props;
        this.tx = new TransactionTemplate(tm);
    }

    // ================================================================ 결제 기한 경과 주문 만료

    @Scheduled(fixedDelayString = "${shop.batch.schedule.ord-payment-expiry:PT5M}", initialDelayString = "PT30S")
    @BatchJob(EXPIRY_JOB)
    public BatchRunRow expireOverdueOrders() {
        return runner.run(EXPIRY_JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = orders.findOverdueOrderIds(ctx.now(), after, ctx.pageSize());   // 건너뛴 주문은 주문 ID 순 다음 묶음으로 넘어간다
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "ORDER:" + id, id -> tx.execute(s -> expireOne(ctx, id)));
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
        });
    }

    private Outcome expireOne(BatchContext ctx, long orderId) {
        LocalDateTime now = ctx.now();
        OrderPaymentState o = orders.lockById(orderId);
        if (!"PAYMENT_PENDING".equals(o.orderStatusCd) || now.isBefore(o.paymentDueAt)) return Outcome.SKIPPED;   // 다른 경로가 먼저 처리
        List<PaymentRow> ps = mapper.lockOrderPayments(orderId);
        boolean unknown = ps.stream().anyMatch(p -> "ORDER".equals(p.paymentPurposeCd) && "UNKNOWN".equals(p.paymentStatusCd));
        boolean requested = ps.stream().anyMatch(p -> "ORDER".equals(p.paymentPurposeCd) && "AUTHENTICATED".equals(p.paymentStatusCd) && p.approvalRequestedAt != null);
        // 승인 요청 중이면 만료하지 않는다(2분 뒤 결과 불명이 된다). 결과 불명이면 기한 뒤 24시간까지만 기다린다 (3-7 A, PYC-102 B, 재고풀기 A)
        if (requested || (unknown && now.isBefore(o.paymentDueAt.plus(UNKNOWN_HOLD)))) {
            ctx.count("skipped_waiting_result");
            return Outcome.SKIPPED;
        }
        for (PaymentRow p : ps) {
            if (!Set.of("READY", "AUTHENTICATED").contains(p.paymentStatusCd)) continue;
            p.expectStatus = p.paymentStatusCd;
            p.expectApprovalRequested = false;
            PaymentService.expireRow(p, "ORDER_EXPIRED", now);
            if (payments.write(p) == 0) throw new IllegalStateException("결제 " + p.paymentNo + " 상태가 바뀜");
        }
        orders.expireByBatch(o, ctx.runId(), now);
        ctx.count("expired_orders");
        if (unknown) ctx.count("released_unknown_orders");   // 결제 행은 결과 불명 그대로. 나중에 승인으로 확인되면 전액 자동 취소 (applyPgResult ORDER_EXPIRED)
        return Outcome.SUCCESS;
    }

    public enum Unpaid { CLOSED, WAITING_RESULT, NOT_UNPAID }

    /** 여러 주문을 함께 고칠 때 번호 순으로 먼저 잡는다 */
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void lockOrder(long orderId) { orders.lockById(orderId); }

    /** 관리자의 결정으로 결제 전 주문을 닫는다 (C-335 조건부 A). 결제 결과를 아직 모르면 그대로 둔다 */
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Unpaid closeUnpaid(long orderId, LocalDateTime now) {
        OrderPaymentState o = orders.lockById(orderId);
        if (!"PAYMENT_PENDING".equals(o.orderStatusCd)) return Unpaid.NOT_UNPAID;
        if (!closePayments(orderId, now)) return Unpaid.WAITING_RESULT;
        orders.expireByAdmin(o, now);
        return Unpaid.CLOSED;
    }

    /** 주문을 잠근 뒤 끝나지 않은 결제를 만료한다. 결과를 기다리는 결제가 있으면 아무것도 바꾸지 않고 거짓 */
    private boolean closePayments(long orderId, LocalDateTime now) {
        List<PaymentRow> ps = mapper.lockOrderPayments(orderId);
        boolean waiting = ps.stream().anyMatch(p -> "ORDER".equals(p.paymentPurposeCd)
                && ("UNKNOWN".equals(p.paymentStatusCd) || ("AUTHENTICATED".equals(p.paymentStatusCd) && p.approvalRequestedAt != null)));
        if (waiting) return false;
        for (PaymentRow p : ps) {
            if (!Set.of("READY", "AUTHENTICATED").contains(p.paymentStatusCd)) continue;
            p.expectStatus = p.paymentStatusCd;
            p.expectApprovalRequested = false;
            PaymentService.expireRow(p, "ORDER_EXPIRED", now);
            if (payments.write(p) == 0) throw new IllegalStateException("결제 " + p.paymentNo + " 상태가 바뀜");
        }
        return true;
    }

    // ================================================================ 결과 불명 승인 조회

    @Scheduled(fixedDelayString = "${shop.batch.schedule.pay-approval-inquiry:PT1M}", initialDelayString = "PT40S")
    @BatchJob(INQUIRY_JOB)
    public BatchRunRow inquireUnknownApprovals() {
        return runner.run(INQUIRY_JOB, ctx -> {
            // ① 승인 요청 뒤 멈춘 인증 완료 → 결과 불명 (3-6 A)
            long after = 0;
            while (true) {
                LocalDateTime before = ctx.now().minus(props.approvalPendingTimeout());
                long a = after;
                List<PaymentRow> stuck = mapper.findStuckAuthenticated(before, a, ctx.pageSize());
                if (stuck.isEmpty()) break;
                ctx.each(stuck, p -> "PAYMENT:" + p.paymentNo, p -> tx.execute(s -> toUnknown(ctx, p.orderId, p.paymentId)));
                after = stuck.getLast().paymentId;
                if (stuck.size() < ctx.pageSize()) break;
            }
            // ② 결과 불명 조회
            after = 0;
            while (true) {
                long a = after;
                List<PaymentRow> due = mapper.findInquiryDue(ctx.now(), a, ctx.pageSize());
                if (due.isEmpty()) break;
                ctx.each(due, p -> "PAYMENT:" + p.paymentNo, p -> inquireOne(ctx, p));
                after = due.getLast().paymentId;
                if (due.size() < ctx.pageSize()) break;
            }
        });
    }

    private Outcome toUnknown(BatchContext ctx, long orderId, long paymentId) {
        LocalDateTime now = ctx.now();
        orders.lockById(orderId);
        PaymentRow p = PaymentService.pick(mapper.lockOrderPayments(orderId), paymentId);
        if (!"AUTHENTICATED".equals(p.paymentStatusCd) || p.approvalRequestedAt == null
                || p.approvalRequestedAt.isAfter(now.minus(props.approvalPendingTimeout()))) return Outcome.SKIPPED;   // 그사이 T2가 반영
        p.expectStatus = "AUTHENTICATED";
        p.expectApprovalRequested = true;
        p.paymentStatusCd = "UNKNOWN";
        p.unknownOccurredAt = now;
        p.nextInquiryAt = now;
        if (payments.write(p) == 0) return Outcome.SKIPPED;
        ctx.count("to_unknown");
        return Outcome.SUCCESS;
    }

    private record Claimed(PaymentRow payment, String pgCd, String paymentKey, String paymentNo) {}

    private Outcome inquireOne(BatchContext ctx, PaymentRow p0) {
        // T1: 조회 선점 (다음 조회 일시를 미뤄 다른 실행이 같은 행을 잡지 않게)
        Claimed c = tx.execute(s -> {
            LocalDateTime now = ctx.now();
            orders.lockById(p0.orderId);
            PaymentRow p = PaymentService.pick(mapper.lockOrderPayments(p0.orderId), p0.paymentId);
            if (!"UNKNOWN".equals(p.paymentStatusCd) || p.nextInquiryAt == null || p.nextInquiryAt.isAfter(now)) return null;
            p.expectStatus = "UNKNOWN";
            p.expectApprovalRequested = p.approvalRequestedAt != null;
            p.inquiryCnt++;
            p.nextInquiryAt = now.plus(props.inquiryInterval());
            if (payments.write(p) == 0) return null;
            return new Claimed(p, p.pgCd, p.pgTransactionNo, p.paymentNo);
        });
        if (c == null) return Outcome.SKIPPED;
        PgPayment result = null;
        String error = null;
        try {
            result = payments.inquirePg(c.pgCd(), c.paymentKey(), c.paymentNo());
        } catch (PgNotFoundException e) {
            // 거래 없음: 승인 요청이 PG에 닿지 않음 → 실패 (3-7 A)
        } catch (PgUnknownResultException e) {
            error = "PG_NO_RESPONSE";
        } catch (RuntimeException e) {
            log.warn("PG 조회 오류: payment={}", c.paymentNo(), e);
            error = e.getClass().getSimpleName();
        }
        PgPayment r = result;
        String err = error;
        // T2: 적용. 반영하다 난 오류는 모두 되돌려지고, 조회한 횟수(T1)는 남는다. 되풀이되어 한도에 닿으면 예외 수동 처리로 올린다 (정책명세 50조 5항과 같은 기준)
        try {
            return applyInquiry(ctx, p0, r, err);
        } catch (RuntimeException e) {
            log.warn("PG 조회 결과 반영 오류: payment={}", c.paymentNo(), DbErrors.forLog(e));
            return applyInquiry(ctx, p0, null, "APPLY_" + e.getClass().getSimpleName());
        }
    }

    /** 조회 결과를 결제에 적용한다. err가 있으면(응답 없음, 반영 오류) 결과는 보지 않고 한도만 본다 */
    private Outcome applyInquiry(BatchContext ctx, PaymentRow p0, PgPayment r, String err) {
        return tx.execute(s -> {
            LocalDateTime now = ctx.now();
            OrderPaymentState o = orders.lockById(p0.orderId);
            List<PaymentRow> ps = mapper.lockOrderPayments(p0.orderId);
            PaymentRow p = PaymentService.pick(ps, p0.paymentId);
            PaymentProcessingRow pr = mapper.lockProcessing(p.paymentId);
            if (!"UNKNOWN".equals(p.paymentStatusCd)) return Outcome.SKIPPED;   // 다른 경로(웹훅 등)가 먼저 확정
            if (err == null) {
                payments.applyPgResult(o, ps, p, pr, r, "PG_INQUIRY", now);
                if ("UNKNOWN".equals(p.paymentStatusCd) && (p.inquiryCnt >= props.inquiryMaxCount() || PaymentService.canceledCheckClosed(pr))) limitExceeded(p, pr, "PG 상태 " + pr.pgPaymentStatusRawVal, now);
                ctx.count("UNKNOWN".equals(p.paymentStatusCd) ? "still_unknown" : "confirmed_" + p.paymentStatusCd.toLowerCase());
                return Outcome.SUCCESS;
            }
            if (p.inquiryCnt >= props.inquiryMaxCount() || PaymentService.canceledCheckClosed(pr)) limitExceeded(p, pr, "마지막 오류 " + err, now);
            return Outcome.failed(err);
        });
    }

    /** 조회 한도 초과 (3-7 A): 예외 수동 처리로 올리고, 그 뒤로는 1시간마다 조회한다 (재고풀기 A) */
    private void limitExceeded(PaymentRow p, PaymentProcessingRow pr, String text, LocalDateTime now) {
        p.expectStatus = "UNKNOWN";
        p.expectApprovalRequested = p.approvalRequestedAt != null;
        p.nextInquiryAt = now.plus(AFTER_LIMIT_INTERVAL);
        if (PaymentService.canceledCheckClosed(pr)) {   // 담당자가 확인을 끝낸 취소: 하루 한 번만 다시 물어 답이 달라졌는지 본다. 응답이 없는 것은 새 불일치가 아니다 (PYC-243)
            p.nextInquiryAt = now.plus(AFTER_CLOSED_INTERVAL);
            payments.write(p);
            return;
        }
        payments.write(p);
        // PG가 취소됐다고 답했으면 무엇을 확인하지 못했는지 적은 글을 덮지 않는다 (PYC-242)
        boolean canceled = pr.pgResultCodeRawVal != null && pr.pgResultCodeRawVal.startsWith("CANCELED_") && pr.resultConfirmReasonCn != null;
        PaymentService.manual(pr, canceled ? "STATUS_MISMATCH" : "INQUIRY_LIMIT_EXCEEDED", canceled ? pr.resultConfirmReasonCn : "조회 " + p.inquiryCnt + "회에도 결과 없음, " + text);
        mapper.updateProcessing(pr);
    }
}
