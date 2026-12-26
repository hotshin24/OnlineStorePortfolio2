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
import com.shop.payment.pg.PgOrderMismatchException;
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

/**
 * 관리자 결제 행 예외 처리 (결제 3-2 C·3-7 A·PYC-19 A·PYC-48 A, 구현 IM-497 A).
 * <ul>
 *   <li>PG 재조회: 결과 불명·승인 요청 중인 결제를 PG에 한 번 조회해 자동 흐름과 같은 적용(applyPgResult, 경로 PG_INQUIRY)을 한다.
 *       확정되고 예외가 열려 있으면 같은 트랜잭션에서 완료 정보(처리자 = 조회한 관리자)를 남긴다.</li>
 *   <li>결과를 모르는 결제는 이 조회(또는 배치, 웹훅)가 받은 PG의 답으로만 승인·실패가 된다. 관리자가 결과를 고르거나 모르는 채로 닫을 수 없다
 *       (대기-27 A, STB-105. 전에는 입력값으로 승인·실패를 정하고 "확정 없이 완료"로 닫을 수 있었다).</li>
 *   <li>예외 완료: 이미 승인·실패로 정해진 결제에 남은 예외(PG 코드 대응 없음, 상태 불일치 등)를 확인했다고 닫는다. 결제 상태는 바꾸지 않는다.</li>
 * </ul>
 * 잠금 순서는 자동 흐름과 같다: 주문 행 → 그 주문 결제 행 전부 → 처리 정보.
 */
@Service
public class PaymentExceptionService {

    private static final Logger log = LoggerFactory.getLogger(PaymentExceptionService.class);

    /** 예외 완료 입력. resultCd는 NONE(결제 상태를 바꾸지 않음)만 받는다. APPROVED·FAILED는 증거 없이 결과를 정하는 것이라 거절한다 */
    public record ManualConfirm(String resultCd, String memo, String seenStatusCd) {}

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
            result = payments.inquirePg(p0.pgCd, p0.pgTransactionNo, p0.paymentNo);
        } catch (PgNotFoundException e) {
            // 거래 없음: 자동 흐름과 같이 실패로 (3-7 A)
        } catch (PgUnknownResultException e) {
            error = "PG가 응답하지 않습니다";
        } catch (PgOrderMismatchException e) {
            error = "PG가 알려 준 거래가 이 결제의 것이 아닙니다";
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
            if (PaymentService.CANCELED_CONTRADICTED.equals(pr.pgResultCodeRawVal)) pr.pgResultCodeRawVal = null;   // 담당자가 확인하고 다시 조회했으므로 지금 답을 따른다 (PYC-243)
            boolean changed = payments.applyPgResult(o, ps, p, pr, r, "PG_INQUIRY", now);
            boolean resolved = false;
            // 이 조회가 새 예외(금액·상태 불일치)를 열었으면 끝낸 것으로 두지 않는다
            if (changed && open(pr) && !pr.manualCheckOpened) resolved = mapper.resolveProcessing(p.paymentId, now, adminId, null, new Audited() {}) == 1;
            return view(p, resolved, changed ? "PG 결과로 확정" : r == null ? "승인 요청이 아직 가는 중일 수 있습니다. 조금 뒤 다시 조회해 주세요" : "PG 상태 " + pr.pgPaymentStatusRawVal + ", 그대로");
        });
    }

    /** 예외 완료 (IM-497 A, 대기-27 A). 결과를 모르는 결제는 받지 않는다. 메모는 작업 로그에 남는다 */
    public Done manualConfirm(long adminId, String paymentNo, ManualConfirm in) {
        validate(in);
        PaymentRow p0 = find(paymentNo);
        return tx.execute(st -> {
            orders.lockById(p0.orderId);
            PaymentRow p = PaymentService.pick(mapper.lockOrderPayments(p0.orderId), p0.paymentId);
            PaymentProcessingRow pr = mapper.lockProcessing(p.paymentId);
            if (in.seenStatusCd() != null && !in.seenStatusCd().equals(p.paymentStatusCd))
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CHANGED, "결제가 다른 처리에서 바뀌었습니다. 지금 " + p.paymentStatusCd);
            if (!open(pr)) throw new BusinessException(ErrorCode.PAYMENT_EXCEPTION_NOT_OPEN, "예외 처리를 기다리는 결제가 아닙니다.");
            // 결과 불명이라도 PG가 전액 취소, 남은 금액 0원이라고 답한 결제는 확인 일을 끝낼 수 있다. 결제 상태는 바꾸지 않는다 (PYC-243 조건부 A)
            if (undecided(p) && !("UNKNOWN".equals(p.paymentStatusCd) && PaymentService.CANCELED_NO_BALANCE.equals(pr.pgResultCodeRawVal))) throw new BusinessException(ErrorCode.PAYMENT_EVIDENCE_REQUIRED,
                    "승인됐는지 모르는 결제는 닫을 수 없습니다. PG에 다시 조회해 승인이나 실패가 확인되면 닫힙니다.");
            if (mapper.resolveProcessing(p.paymentId, now(), adminId, null, new Audited() {}) == 0)
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CHANGED, "예외가 다른 처리에서 끝났습니다.");
            return view(p, true, undecided(p) ? "남은 청구가 없는 것을 확인하고 끝냄. 결제 상태는 결과 불명 그대로" : "예외 완료");
        });
    }

    private static void validate(ManualConfirm in) {
        if (in != null && ("APPROVED".equals(in.resultCd()) || "FAILED".equals(in.resultCd())))
            throw new BusinessException(ErrorCode.PAYMENT_EVIDENCE_REQUIRED, "승인·실패는 관리자가 고를 수 없습니다. PG에 다시 조회한 결과로만 정해집니다.");
        if (in == null || !"NONE".equals(in.resultCd()))
            throw new BusinessException(ErrorCode.PAYMENT_MANUAL_INPUT_INVALID, "처리 결과는 NONE입니다.");
        if (in.memo() == null || in.memo().isBlank() || in.memo().strip().length() > 167)
            throw new BusinessException(ErrorCode.PAYMENT_MANUAL_INPUT_INVALID, "처리 메모(1~167자)가 필요합니다.");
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
