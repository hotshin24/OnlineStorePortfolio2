package com.shop.payment.service;

import com.shop.common.persistence.Audited;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.order.domain.OrderPaymentState;
import com.shop.order.service.OrderPaymentSupport;
import com.shop.payment.domain.PaymentProcessingRow;
import com.shop.payment.domain.PaymentRow;
import com.shop.payment.mapper.PaymentMapper;
import com.shop.payment.pg.PgNotFoundException;
import com.shop.payment.pg.PgPayment;
import com.shop.payment.pg.PgUnknownResultException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/**
 * 관리자 결제 행 예외 처리 (결제 3-2 C·3-7 A·PYC-19 A·PYC-48 A, 구현 IM-497 A).
 * <ul>
 *   <li>PG 재조회: 결과 불명·승인 요청 중인 결제를 PG에 한 번 조회해 자동 흐름과 같은 적용(applyPgResult, 경로 PG_INQUIRY)을 한다.
 *       확정되고 예외가 열려 있으면 같은 트랜잭션에서 완료 정보(처리자 = 조회한 관리자)를 남긴다.</li>
 *   <li>수동 확정: 예외가 열린 결과 불명·승인 요청 중 결제만. 승인은 PG 결과처럼 만든 값으로 같은 적용(경로 MANUAL, 이상 승인·자동 취소 포함),
 *       실패는 사유 PG_DECLINED·PG_ERROR·OTHER와 마지막 시도면 주문 만료. 확정 없이 완료는 완료 정보만.
 *       카드·간편결제의 만료 사유는 모두 우리 판정(INTERNAL_DECISION) 전용이라 수동 확정 결과는 승인·실패 둘이다 (반영 해석).</li>
 * </ul>
 * 잠금 순서는 자동 흐름과 같다: 주문 행 → 그 주문 결제 행 전부 → 처리 정보.
 */
@Service
public class PaymentExceptionService {

    private static final Logger log = LoggerFactory.getLogger(PaymentExceptionService.class);
    public static final Set<String> MANUAL_RESULTS = Set.of("APPROVED", "FAILED", "NONE");
    public static final Set<String> MANUAL_FAILURE_REASONS = Set.of("PG_DECLINED", "PG_ERROR", "OTHER");

    /** 수동 확정 입력 (IM-497 A). result = APPROVED·FAILED·NONE(확정 없이 완료) */
    public record ManualConfirm(String resultCd, String failureReasonCd, Long approvedAmt, LocalDateTime approvedAt, String pgTransactionNo,
                                String memo, String seenStatusCd) {}

    /** 처리 결과: 결제 상태와 예외 완료 여부 */
    public record Done(long paymentId, String paymentNo, long orderId, String paymentStatusCd, String abnormalApprovalYn, boolean resolved,
                       String note) {}

    private final PaymentMapper mapper;
    private final PaymentService payments;
    private final OrderPaymentSupport orders;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PaymentExceptionService(PaymentMapper mapper, PaymentService payments, OrderPaymentSupport orders, PlatformTransactionManager tm, Clock clock) {
        this.mapper = mapper;
        this.payments = payments;
        this.orders = orders;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    /** PG 재조회 (IM-497 A, IM-502 A). PG가 응답하지 않으면 아무것도 바꾸지 않는다 */
    public Done inquire(long adminId, String paymentNo) {
        PaymentRow p0 = find(paymentNo);
        if (!undecided(p0)) throw new BusinessException(ErrorCode.PAYMENT_EXCEPTION_NOT_OPEN, "결과 불명·승인 요청 중인 결제만 PG에 다시 조회합니다. 지금 " + p0.paymentStatusCd);
        PgPayment result = null;
        String error = null;
        try {
            result = payments.pg(p0.pgCd).inquire(p0.pgCd, p0.pgTransactionNo, p0.paymentNo);
        } catch (PgNotFoundException e) {
            // 거래 없음: 자동 흐름과 같이 실패로 (3-7 A)
        } catch (PgUnknownResultException e) {
            error = "PG가 응답하지 않습니다";
        } catch (RuntimeException e) {
            log.warn("관리자 PG 재조회 오류: payment={}", paymentNo, e);
            error = "PG 조회 오류 " + e.getClass().getSimpleName();
        }
        if (error != null) return view(p0, false, error);
        PgPayment r = result;
        return tx.execute(st -> {
            LocalDateTime now = now();
            OrderPaymentState o = orders.lockById(p0.orderId);
            List<PaymentRow> ps = mapper.lockOrderPayments(p0.orderId);
            PaymentRow p = PaymentService.pick(ps, p0.paymentId);
            PaymentProcessingRow pr = mapper.lockProcessing(p.paymentId);
            if (!undecided(p)) return view(p, false, "다른 처리가 먼저 확정했습니다");
            boolean changed = payments.applyPgResult(o, ps, p, pr, r, "PG_INQUIRY", now);
            boolean resolved = false;
            // 이 조회가 새 예외(금액·상태 불일치)를 열었으면 끝낸 것으로 두지 않는다
            if (changed && open(pr) && !pr.manualCheckOpened) resolved = mapper.resolveProcessing(p.paymentId, now, adminId, null, new Audited() {}) == 1;
            return view(p, resolved, changed ? "PG 결과로 확정" : "PG 상태 " + pr.pgPaymentStatusRawVal + ", 그대로");
        });
    }

    /** 수동 확정 (IM-497 A). 메모는 확정 사유 칸(1~167자)에 남는다 */
    public Done manualConfirm(long adminId, String paymentNo, ManualConfirm in) {
        validate(in);
        PaymentRow p0 = find(paymentNo);
        return tx.execute(st -> {
            LocalDateTime now = now();
            OrderPaymentState o = orders.lockById(p0.orderId);
            List<PaymentRow> ps = mapper.lockOrderPayments(p0.orderId);
            PaymentRow p = PaymentService.pick(ps, p0.paymentId);
            PaymentProcessingRow pr = mapper.lockProcessing(p.paymentId);
            if (in.seenStatusCd() != null && !in.seenStatusCd().equals(p.paymentStatusCd))
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CHANGED, "결제가 다른 처리에서 바뀌었습니다. 지금 " + p.paymentStatusCd);
            if (!open(pr)) throw new BusinessException(ErrorCode.PAYMENT_EXCEPTION_NOT_OPEN, "예외 처리를 기다리는 결제가 아닙니다.");
            String memo = in.memo().strip();
            if (!"NONE".equals(in.resultCd())) {
                if (!undecided(p))
                    throw new BusinessException(ErrorCode.PAYMENT_EXCEPTION_NOT_OPEN, "결과 불명·승인 요청 중인 결제만 수동 확정합니다. 지금 " + p.paymentStatusCd);
                if ("APPROVED".equals(in.resultCd())) {
                    PgPayment r = new PgPayment("DONE", in.pgTransactionNo().strip(), null, null, in.approvedAt().atZone(clock.getZone()).toOffsetDateTime(),
                            in.approvedAmt(), in.approvedAmt(), null, null, null, null, null);
                    payments.applyPgResult(o, ps, p, pr, r, "MANUAL", now);
                } else {
                    p.expectStatus = p.paymentStatusCd;
                    p.expectApprovalRequested = p.approvalRequestedAt != null;
                    PaymentService.failRow(p, in.failureReasonCd(), "MANUAL", now);
                    p.nextInquiryAt = null;
                    payments.finish(o, p, pr, now);
                }
            }
            String reason = "NONE".equals(in.resultCd()) ? null : PaymentService.cut(memo, 167);
            if (mapper.resolveProcessing(p.paymentId, now, adminId, reason, new Audited() {}) == 0)
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CHANGED, "예외가 다른 처리에서 끝났습니다.");
            return view(p, true, "NONE".equals(in.resultCd()) ? "확정 없이 완료" : "수동 확정 " + p.paymentStatusCd);
        });
    }

    private void validate(ManualConfirm in) {
        if (in == null || in.resultCd() == null || !MANUAL_RESULTS.contains(in.resultCd()))
            throw new BusinessException(ErrorCode.PAYMENT_MANUAL_INPUT_INVALID, "확정 결과는 APPROVED·FAILED·NONE입니다.");
        if (in.memo() == null || in.memo().isBlank() || in.memo().strip().length() > 167)
            throw new BusinessException(ErrorCode.PAYMENT_MANUAL_INPUT_INVALID, "처리 메모(1~167자)가 필요합니다.");
        if ("FAILED".equals(in.resultCd()) && !MANUAL_FAILURE_REASONS.contains(String.valueOf(in.failureReasonCd())))
            throw new BusinessException(ErrorCode.PAYMENT_MANUAL_INPUT_INVALID, "실패 사유는 PG_DECLINED·PG_ERROR·OTHER입니다.");
        if ("APPROVED".equals(in.resultCd())) {
            if (in.approvedAmt() == null || in.approvedAmt() <= 0 || in.approvedAt() == null || in.approvedAt().isAfter(now())
                    || in.pgTransactionNo() == null || in.pgTransactionNo().isBlank() || in.pgTransactionNo().strip().length() > 200)
                throw new BusinessException(ErrorCode.PAYMENT_MANUAL_INPUT_INVALID, "승인 확정에는 승인 금액(1 이상)·승인 일시(지금 이전)·PG 거래 번호가 필요합니다.");
        }
    }

    private PaymentRow find(String paymentNo) {
        PaymentRow p = mapper.findByNo(paymentNo);
        if (p == null) throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "결제가 없습니다.");
        return p;
    }

    private static boolean undecided(PaymentRow p) {
        return "UNKNOWN".equals(p.paymentStatusCd) || ("AUTHENTICATED".equals(p.paymentStatusCd) && p.approvalRequestedAt != null);
    }

    private static boolean open(PaymentProcessingRow pr) {
        return "Y".equals(pr.manualCheckRequiredYn) && pr.manualCheckResolvedAt == null;
    }

    private static Done view(PaymentRow p, boolean resolved, String note) {
        return new Done(p.paymentId, p.paymentNo, p.orderId, p.paymentStatusCd, p.abnormalApprovalYn, resolved, note);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
