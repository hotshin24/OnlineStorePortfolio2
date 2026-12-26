package com.shop.payment.service;

import com.shop.common.persistence.DbErrors;
import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.payment.PaymentPolicy;
import com.shop.payment.domain.*;
import com.shop.payment.mapper.RefundMapper;
import com.shop.common.persistence.Audited;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.pg.PgCancel;
import com.shop.payment.pg.PgClient;
import com.shop.payment.pg.PgDeclinedException;
import com.shop.payment.pg.PgNotFoundException;
import com.shop.payment.pg.PgUnknownResultException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 환불 요청 처리기와 취소 배치 (IM-81 A, IM-89 A, IM-90 A). 취소 한 번 = T1(결제 행 잠금, 잔액 확인, 취소 행 + 처리 중 금액, 다음 조회 예정 일시
 * = 지금 + 응답 대기 한도로 커밋, PYC-172 A) → PG 취소(트랜잭션 밖, 취소번호를 중복 방지 키로) → T2(결과 반영).
 * <ul>
 *   <li>새 실행 금액 = 원결제 환불 지시 − 완료 − 끝나지 않은 취소 행 금액 (PYC-167 A). 결제 취소 가능 잔액이 모자라면 보류(대사 필요).</li>
 *   <li>PG가 DONE을 돌려줄 때만 완료, 다른 값·응답 없음은 결과 불명으로 두고 같은 취소번호로 조회 (PYC-175 A, 5-9 A).</li>
 *   <li>명확한 실패는 처리 중 금액을 잡아 둔 채 정책값 간격·횟수로 다시 보내고, 넘으면 예외 수동 처리(재시도 한도 초과)로 넘기며 처리 중 금액에서 뺀다
 *       (PYC-161 B, PYC-123 A). 환불 요청은 보류(실행 결과 확인 대기 EXECUTION_UNKNOWN)로 두고 운영자 처리를 기다린다 (PYC-167 A, 구현 IM-499 A).</li>
 *   <li>조회에서 거래 없음이면 같은 취소번호로 다시 보낸다. 조회 횟수가 정책값에 닿도록 결과가 없으면 예외 수동 처리(기타)로 올리고 조회를 멈춘다(요청은 같은 보류).</li>
 *   <li>운영자 처리 (구현 IM-498 A): 실패 행 재전송(PYC-166 A·PYC-169 A·PYC-171 A), 결과 불명 행 완료 확정, 실패·결과 불명 행 실패 확정.
 *       처리한 트랜잭션에서 환불 요청을 다시 판정한다 (PYC-170 A). 대사 필요 보류도 운영자가 다시 판정한다 (IM-500 A).</li>
 * </ul>
 * 잠그는 순서: 회원 행 → 결제 행 → 환불 요청 / 회원 행 → 결제 행 → 취소 행 → 환불 요청. 트랜잭션은 늘 새로 연다(커밋 뒤 콜백에서도 부르므로).
 * PG 밖 환불(계좌 송금·예치금)은 뒤 범위다 (IM-81 A, IM-495 A).
 */
@Service
public class RefundProcessor {

    public static final String REFUND_JOB = "PAY_REFUND_PROCESS";
    public static final String CANCEL_JOB = "PAY_CANCEL_INQUIRY";
    private static final Logger log = LoggerFactory.getLogger(RefundProcessor.class);
    private static final Map<String, String> CANCEL_REASON = Map.of(
            "OUT_OF_STOCK_REFUND", "OUT_OF_STOCK_REFUND",
            "ABNORMAL_APPROVAL_AUTO_CANCEL", "ABNORMAL_APPROVAL_AUTO_CANCEL",
            "AMOUNT_MISMATCH_AUTO_CANCEL", "AMOUNT_MISMATCH_AUTO_CANCEL",
            "CUSTOMER_WITHDRAWAL_REFUND", "CUSTOMER_WITHDRAWAL_REFUND");   // 1차 고객 취소·청약철회 (PYC-218 A)
    private static final Map<String, String> PG_REASON = Map.of(
            "OUT_OF_STOCK_REFUND", "상품 결품",
            "ABNORMAL_APPROVAL_AUTO_CANCEL", "이상 승인 자동 취소",
            "AMOUNT_MISMATCH_AUTO_CANCEL", "승인 금액 불일치 자동 취소",
            "CUSTOMER_WITHDRAWAL_REFUND", "고객 취소·청약철회");

    private final RefundMapper mapper;
    private final List<PgClient> pgClients;
    private final PaymentPolicy props;
    private final BatchRunner runner;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final NotificationService notifications;

    public RefundProcessor(RefundMapper mapper, List<PgClient> pgClients, PaymentPolicy props, BatchRunner runner,
                           PlatformTransactionManager tm, Clock clock, NotificationService notifications) {
        this.notifications = notifications;
        this.mapper = mapper;
        this.pgClients = pgClients;
        this.props = props;
        this.runner = runner;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    /** 완료 알림의 회원 FK도 고려해 반품·결품과 같은 회원 → 결제 순서로 잠근다. */
    private CancelBalance lockBalanceAfterMember(long paymentId) {
        mapper.lockMemberBeforePayment(paymentId);
        return mapper.lockBalance(paymentId);
    }

    /** 처리 결과 (테스트·배치 집계용) */
    public enum Result { SKIPPED, NOTHING_TO_SEND, HELD, COMPLETED, FAILED_RETRY, FAILED_LIMIT, UNKNOWN, STILL_UNKNOWN, INQUIRY_LIMIT }

    private record Send(long cancelId, String pgCd, String paymentKey, String cancelNo, long amount, long taxFree, String reason) {}

    private record PgResult(PgCancel cancel, PgDeclinedException declined, String unknown) {}

    // ================================================================ 커밋 뒤 한 번 (IM-89 A)

    /** 환불 요청을 만든 트랜잭션의 커밋 뒤 콜백. 실패해도 호출자에 알리지 않고 배치에 맡긴다 */
    void processAfterCommit(long refundRequestId) {
        try {
            ActorContext.callAs(new Actor(ActorType.SYSTEM, REFUND_JOB), () -> process(refundRequestId));
        } catch (RuntimeException e) {
            log.warn("환불 요청 {} 즉시 처리 실패, 환불 요청 처리 배치가 다시 집는다", refundRequestId, DbErrors.forLog(e));
        }
    }

    /** 환불 요청 하나를 처리한다: 보낼 금액이 있으면 취소 행을 만들고 PG에 보낸다 */
    public Result process(long refundRequestId) {
        Object claimed = tx.execute(s -> claim(refundRequestId));
        if (claimed instanceof Send send) return sendAndApply(send);
        return (Result) claimed;
    }

    private Object claim(long id) {
        LocalDateTime now = now();
        RefundRequestRow r0 = mapper.findRefund(id);
        if (r0 == null || r0.targetPaymentId == null) return Result.SKIPPED;
        CancelBalance bal = lockBalanceAfterMember(r0.targetPaymentId);
        RefundRequestRow r = mapper.lockRefund(id);
        boolean open = "REQUESTED".equals(r.refundRequestStatusCd) || "PROCESSING".equals(r.refundRequestStatusCd);
        if (!open || r.nextProcessAt == null || r.nextProcessAt.isAfter(now)) return Result.SKIPPED;
        r.expectStatusCd = r.refundRequestStatusCd;
        long outstanding = r.paymentRefundAmt - r.paymentRefundCompletedAmt - mapper.sumUnfinishedCancel(id);
        if (outstanding <= 0) {   // 보낸 취소의 결과를 기다리는 중: 결과 반영이 요청을 끝낸다
            r.status("PROCESSING", now);
            r.nextProcessAt = null;
            writeRefund(r);
            return Result.NOTHING_TO_SEND;
        }
        if (!"APPROVED".equals(bal.paymentStatusCd) || bal.refundableAmt < outstanding) {
            // 취소 가능 잔액이 모자람: 다른 취소가 잡았거나 PG 밖 환불이 있었다. 운영자가 대사한다 (5-1 B)
            r.status("ON_HOLD", now);
            r.refundHoldReasonCd = "RECONCILIATION_REQUIRED";
            r.refundHoldStartedAt = now;
            r.nextProcessAt = null;
            writeRefund(r);
            return Result.HELD;
        }
        TaxSplit split = split(bal, outstanding, taxFreeWanted(r, outstanding));
        PaymentRefundRow c = new PaymentRefundRow();
        c.paymentId = bal.paymentId;
        c.refundSn = mapper.nextCancelSn(bal.paymentId);
        c.refundRequestId = id;
        c.paymentRefundRequestKeyVal = "RR:" + id + ":" + c.refundSn;
        c.cancelNo = bal.paymentNo + "-C" + String.format("%03d", c.refundSn);
        c.refundExecutionReasonCd = CANCEL_REASON.get(r.paymentRefundReasonCd);
        if (c.refundExecutionReasonCd == null) throw new IllegalStateException("1차에 없는 환불 사유 " + r.paymentRefundReasonCd);
        c.paymentRefundProcessStatusCd = "REQUESTED";
        c.requestedAt = now;
        c.nextInquiryAt = now.plus(props.cancelResponseWait());   // PG 호출 전 커밋 (PYC-172 A)
        c.refundAmt = outstanding;
        c.taxableSupplyAmt = split.taxable();
        c.vatAmt = split.vat();
        c.taxExemptAmt = split.taxFree();
        c.refundBaseDt = r.refundBaseDt;
        c.refundDueDt = r.refundDueDt;
        c.refundFulfilledAt = now;   // PG 취소의 이행 일시는 취소 요청 일시 (5-8 A)
        if (r.refundDueDt != null && now.toLocalDate().isAfter(r.refundDueDt))
            c.refundDelayDayCnt = (int) ChronoUnit.DAYS.between(r.refundDueDt, now.toLocalDate());
        mapper.insertCancel(c);
        mapper.insertCancelDetail(c);
        mapper.addCancelAmounts(new CancelAmountChange(bal.paymentId, outstanding, 0));
        r.status("PROCESSING", now);
        if (r.firstProcessStartedAt == null) r.firstProcessStartedAt = now;
        r.nextProcessAt = now.plus(props.refundRequestClaimTimeout());   // 결과를 못 받고 멈추면 다시 집어 남은 금액을 본다
        writeRefund(r);
        return new Send(c.paymentRefundId, bal.pgCd, bal.pgTransactionNo, c.cancelNo, outstanding, split.taxFree(),
                PG_REASON.get(c.refundExecutionReasonCd));
    }

    private Result sendAndApply(Send s) {
        PgResult res;
        try {
            res = new PgResult(pg(s.pgCd(), s.cancelNo()).cancel(s.pgCd(), s.paymentKey(), s.cancelNo(), s.amount(), s.taxFree(), s.reason()), null, null);
        } catch (PgDeclinedException e) {
            res = new PgResult(null, e, null);
        } catch (PgUnknownResultException e) {
            res = new PgResult(null, null, "PG_NO_RESPONSE");
        } catch (RuntimeException e) {
            log.warn("PG 취소 오류: cancel={}", s.cancelNo(), e);
            res = new PgResult(null, null, e.getClass().getSimpleName());
        }
        PgResult r = res;
        return tx.execute(st -> apply(s.cancelId(), r));
    }

    /** T2: 보낸 취소의 결과 반영 */
    private Result apply(long cancelId, PgResult res) {
        LocalDateTime now = now();
        PaymentRefundRow c0 = mapper.findCancel(cancelId);
        lockBalanceAfterMember(c0.paymentId);
        PaymentRefundRow c = mapper.lockCancel(cancelId);
        if (!"REQUESTED".equals(c.paymentRefundProcessStatusCd) && !"UNKNOWN".equals(c.paymentRefundProcessStatusCd)) return Result.SKIPPED;   // 다른 경로가 먼저 확정
        c.expectStatusCd = c.paymentRefundProcessStatusCd;
        if (confirmed(res.cancel(), c.refundAmt)) {
            completed(c, res.cancel(), now);
            return Result.COMPLETED;
        }
        if (res.declined() != null) return failed(c, res.declined(), now);
        // 응답 없음, 또는 DONE이 아닌 취소 상태: 결과 불명으로 두고 조회한다 (PYC-175 A)
        c.paymentRefundProcessStatusCd = "UNKNOWN";
        c.nextInquiryAt = now.plus(props.inquiryInterval());
        c.pgResultCodeRawVal = res.cancel() == null ? res.unknown() : res.cancel().done() ? "CANCEL_MISMATCH" : PaymentService.cut(res.cancel().cancelStatus(), 50);
        writeCancel(c);
        mapper.updateCancelDetail(c);
        return Result.UNKNOWN;
    }

    /** PG의 답이 이 취소가 끝났다는 증거인가: 상태가 완료이고 금액이 같고 거래 번호가 있다. 아니면 결과 불명으로 두고 다시 묻다가 한도에서 예외로 넘긴다 */
    private static boolean confirmed(PgCancel f, long refundAmt) {
        return f != null && f.done() && f.cancelAmount() == refundAmt && f.transactionKey() != null && !f.transactionKey().isBlank();
    }

    private void completed(PaymentRefundRow c, PgCancel pc, LocalDateTime now) {
        c.paymentRefundProcessStatusCd = "COMPLETED";
        c.completedAt = now;
        c.nextInquiryAt = null;
        c.nextRetryAt = null;
        c.pgCancelTransactionNo = PaymentService.cut(pc.transactionKey(), 100);
        c.pgResultCodeRawVal = "DONE";
        c.pgResultMessageCn = null;
        c.cardIssuerInstantDiscountCancelAmt = pc.cardDiscountAmount();
        c.easyPayProviderInstantDiscountCancelAmt = pc.easyPayDiscountAmount();
        c.pgInstantDiscountCancelAmt = pc.transferDiscountAmount();
        c.pgCancelReceiptUrl = PaymentService.cut(pc.receiptUrl(), 500);
        writeCancel(c);
        mapper.updateCancelDetail(c);
        mapper.addCancelAmounts(new CancelAmountChange(c.paymentId, -c.refundAmt, c.refundAmt));
        RefundRequestRow r = mapper.lockRefund(c.refundRequestId);
        r.expectStatusCd = r.refundRequestStatusCd;
        r.paymentRefundCompletedAmt += c.refundAmt;
        if (r.paymentRefundCompletedAmt >= r.paymentRefundAmt) {
            r.status("COMPLETED", now);
            r.completedAt = now;
            r.nextProcessAt = null;
            r.refundHoldReasonCd = null;
            r.refundHoldStartedAt = null;
            writeRefund(r);
            refundCompletedNotice(r);
            return;
        } else if ("PROCESSING".equals(r.refundRequestStatusCd)) {
            r.nextProcessAt = now;   // 남은 금액이 있으면 처리기가 다시 본다
        }
        writeRefund(r);
    }

    /** PG에서 이미 끝난 취소를 환불 행으로 옮기고 환불 요청을 완료로 (PYC-242). PG에 보내지 않는다. 호출자 트랜잭션 */
    void importCompleted(RefundRequestRow r0, List<RefundRequestService.PgCanceled> cancels, LocalDateTime now) {
        for (RefundRequestService.PgCanceled pc : cancels) {
            // 결제 승인 트랜잭션이 이미 결제를 잠근 경로. PG_CONSOLE_CANCEL은 완료 안내 대상이 아니다.
            CancelBalance bal = mapper.lockBalance(r0.targetPaymentId);
            TaxSplit split = split(bal, pc.amount(), Long.MAX_VALUE);
            PaymentRefundRow c = new PaymentRefundRow();
            c.paymentId = bal.paymentId;
            c.refundSn = mapper.nextCancelSn(bal.paymentId);
            c.refundRequestId = r0.refundRequestId;
            c.paymentRefundRequestKeyVal = "RR:" + r0.refundRequestId + ":" + c.refundSn;
            c.cancelNo = bal.paymentNo + "-C" + String.format("%03d", c.refundSn);
            c.refundExecutionReasonCd = "PG_CONSOLE_CANCEL";
            c.paymentRefundProcessStatusCd = "REQUESTED";
            c.requestedAt = pc.canceledAt();
            c.refundAmt = pc.amount();
            c.taxableSupplyAmt = split.taxable();
            c.vatAmt = split.vat();
            c.taxExemptAmt = split.taxFree();
            c.refundBaseDt = r0.refundBaseDt;
            c.refundDueDt = r0.refundDueDt;
            c.refundFulfilledAt = pc.canceledAt();
            if (r0.refundDueDt != null && pc.canceledAt().toLocalDate().isAfter(r0.refundDueDt))
                c.refundDelayDayCnt = (int) ChronoUnit.DAYS.between(r0.refundDueDt, pc.canceledAt().toLocalDate());
            mapper.insertCancel(c);
            mapper.insertCancelDetail(c);
            mapper.addCancelAmounts(new CancelAmountChange(bal.paymentId, pc.amount(), 0));
            c.expectStatusCd = "REQUESTED";
            completed(c, new PgCancel("DONE", pc.transactionKey(), pc.amount(), null, pc.cardDiscountAmt(), pc.easyPayDiscountAmt(), 0, null, pc.receiptUrl()), now);
        }
    }

    /** 환불 완료 안내를 받는 사유 (구현 IM-407 A): 고객 취소·청약철회와 결품. 이상 승인·금액 불일치 자동 취소는 이미 안내해 보내지 않는다 */
    private static final java.util.Set<String> COMPLETED_NOTICE_REASONS = java.util.Set.of("CUSTOMER_WITHDRAWAL_REFUND", "OUT_OF_STOCK_REFUND");
    private static final Map<String, String> METHOD_NM = Map.of("CARD", "카드", "ONE_CLICK", "카드", "EASY_PAY", "간편결제",
            "VIRTUAL_ACCOUNT", "가상계좌", "ACCOUNT_TRANSFER", "계좌이체", "MOBILE_PHONE", "휴대폰");

    /**
     * 환불 완료 안내 (알림 NT-60 A, 결제 PYC-219 B, 구현 IM-407 A·IM-408 A): 환불 요청이 완료로 바뀌는 트랜잭션에서 1건.
     * 키 PAY_REFUND_COMPLETED:{환불 요청 ID}, 받는 사람 주문 회원(비회원 주문은 1차에 받는 사람 처리가 없어 보내지 않음).
     * 변수 주문번호·환불금액(완료된 취소 합계)·환불수단
     */
    void refundCompletedNotice(RefundRequestRow r) {
        if (!COMPLETED_NOTICE_REASONS.contains(r.paymentRefundReasonCd)) return;
        RefundNoticeInfo i = mapper.findRefundNoticeInfo(r.refundRequestId);
        if (i == null || i.memberId == null) return;
        Map<String, String> vars = new java.util.LinkedHashMap<>();
        vars.put("주문번호", i.orderNo);
        boolean pointsOnly = r.paymentRefundAmt == 0;
        String method = METHOD_NM.getOrDefault(String.valueOf(i.paymentMethodCd), "결제 수단"), point = String.format("%,d원", r.pointRestoreAmt);
        vars.put("환불금액", pointsOnly ? point : String.format("%,d원", r.paymentRefundCompletedAmt));
        vars.put("환불수단", pointsOnly ? "적립금" : r.pointRestoreAmt == 0 ? method : method + ", 적립금 " + point + " 별도");
        notifications.request(NotificationType.PAY_REFUND_COMPLETED, Recipient.member(i.memberId),
                NotificationType.PAY_REFUND_COMPLETED.name() + ":" + r.refundRequestId, "PAY_REFUND_REQUEST", r.refundRequestId, vars);
    }

    private Result failed(PaymentRefundRow c, PgDeclinedException e, LocalDateTime now) {
        c.paymentRefundProcessStatusCd = "FAILED";
        c.failedAt = now;
        c.nextInquiryAt = null;
        c.pgResultCodeRawVal = PaymentService.cut(e.code(), 50);
        c.pgResultMessageCn = PaymentService.cut(e.getMessage(), 334);
        if (c.retryCnt < props.cancelRetryMax()) {
            c.nextRetryAt = now.plus(props.cancelRetryInterval());   // 처리 중 금액은 잡아 둔다 (PYC-161 B)
            writeCancel(c);
            mapper.updateCancelDetail(c);
            return Result.FAILED_RETRY;
        }
        c.nextRetryAt = null;
        c.manualCheckRequiredYn = "Y";
        c.refundManualCheckReasonCd = "RETRY_LIMIT_EXCEEDED";
        writeCancel(c);
        mapper.updateCancelDetail(c);
        mapper.reopenCancelManual(c.paymentRefundId, "RETRY_LIMIT_EXCEEDED", new Audited() {});   // 재전송 뒤 다시 실패면 예외를 다시 연다 (PYC-171 A)
        mapper.addCancelAmounts(new CancelAmountChange(c.paymentId, -c.refundAmt, 0));
        holdForException(c.refundRequestId, now);
        return Result.FAILED_LIMIT;
    }

    // ================================================================ 결과 불명 조회·재시도 (PAY_CANCEL_INQUIRY)

    private record Inquiry(long cancelId, String pgCd, String paymentKey, String cancelNo, long amount, long taxFree, String reason, LocalDateTime inquiredAt) {}

    /** 다음 조회 예정이 지난 취소 행 하나를 조회한다 (응답 없이 멈춘 요청 상태 행 포함, PYC-172 A) */
    public Result inquireCancel(long cancelId) {
        Inquiry q = tx.execute(s -> {
            LocalDateTime now = now();
            PaymentRefundRow c0 = mapper.findCancel(cancelId);
            lockBalanceAfterMember(c0.paymentId);
            PaymentRefundRow c = mapper.lockCancel(cancelId);
            boolean open = "REQUESTED".equals(c.paymentRefundProcessStatusCd) || "UNKNOWN".equals(c.paymentRefundProcessStatusCd);
            if (!open || c.nextInquiryAt == null || c.nextInquiryAt.isAfter(now)) return null;
            c.expectStatusCd = c.paymentRefundProcessStatusCd;
            c.paymentRefundProcessStatusCd = "UNKNOWN";
            c.inquiryCnt++;
            c.lastInquiryAt = now;
            c.nextInquiryAt = now.plus(props.inquiryInterval());   // 조회 선점
            writeCancel(c);
            return new Inquiry(c.paymentRefundId, c.pgCd, c.pgTransactionNo, c.cancelNo, c.refundAmt, c.taxExemptAmt,
                    PG_REASON.get(c.refundExecutionReasonCd), now);
        });
        if (q == null) return Result.SKIPPED;
        PgCancel found = null;
        String error = null;
        boolean notFound = false;
        try {
            found = pg(q.pgCd(), q.cancelNo()).inquireCancel(q.pgCd(), q.paymentKey(), q.cancelNo());
        } catch (PgNotFoundException e) {
            notFound = true;
        } catch (PgUnknownResultException e) {
            error = "PG_NO_RESPONSE";
        } catch (RuntimeException e) {
            log.warn("PG 취소 조회 오류: cancel={}", q.cancelNo(), e);
            error = e.getClass().getSimpleName();
        }
        if (notFound) {
            // 취소가 PG에 닿지 않음: 같은 취소번호로 다시 보낸다 (5-9 A). 되풀이되어 조회 한도에 닿으면 보내지 않고 운영자에게 넘긴다
            Result stop = tx.execute(s -> resendNotFound(cancelId, q.inquiredAt()));
            if (stop != null) return stop;
            return sendAndApply(new Send(q.cancelId(), q.pgCd(), q.paymentKey(), q.cancelNo(), q.amount(), q.taxFree(), q.reason()));
        }
        PgCancel f = found;
        if (f == null && error == null) error = "PG_EMPTY_RESPONSE";
        if (f != null && f.done() && !confirmed(f, q.amount())) error = "CANCEL_MISMATCH";
        if (confirmed(f, q.amount())) {
            try {
                return tx.execute(s -> apply(cancelId, new PgResult(f, null, null)));
            } catch (RuntimeException e) {
                // 반영하다 난 오류는 모두 되돌려지고 조회 횟수는 남는다: 아래에서 다음 조회로 미루거나, 한도에 닿았으면 예외로 올린다
                log.warn("PG 취소 결과 반영 오류: cancel={}", q.cancelNo(), DbErrors.forLog(e));
                error = "APPLY_" + e.getClass().getSimpleName();
            }
        }
        String err = error;
        return tx.execute(s -> {
            LocalDateTime now = now();
            PaymentRefundRow c0 = mapper.findCancel(cancelId);
            lockBalanceAfterMember(c0.paymentId);
            PaymentRefundRow c = mapper.lockCancel(cancelId);
            if (!"UNKNOWN".equals(c.paymentRefundProcessStatusCd)) return Result.SKIPPED;
            c.pgResultCodeRawVal = err != null ? PaymentService.cut(err, 50) : PaymentService.cut(f.cancelStatus(), 50);
            if (c.inquiryCnt >= props.inquiryMaxCount()) return inquiryLimit(c, "", now);
            mapper.updateCancelDetail(c);
            return Result.STILL_UNKNOWN;
        });
    }

    /** 조회 한도 초과: 처리 중 금액은 결과를 모르므로 그대로 두고 조회를 멈춘 뒤 운영자가 확인한다 (3-7 A와 같은 방식). 끝낸 예외가 있던 행도 다시 연다 */
    private Result inquiryLimit(PaymentRefundRow c, String text, LocalDateTime now) {
        c.expectStatusCd = "UNKNOWN";
        c.nextInquiryAt = null;
        c.manualCheckRequiredYn = "Y";
        c.refundManualCheckReasonCd = "OTHER";
        c.pgResultMessageCn = "취소 조회 한도 초과 (" + c.inquiryCnt + "회)" + text;
        writeCancel(c);
        mapper.updateCancelDetail(c);
        mapper.reopenCancelManual(c.paymentRefundId, "OTHER", new Audited() {});
        holdForException(c.refundRequestId, now);
        return Result.INQUIRY_LIMIT;
    }

    /**
     * PG에 거래가 없는 취소의 다시 보내기 선점 (결제 행 → 취소 행 잠금). 보내도 되면 null, 아니면 그 결과.
     * 이 조회 뒤에 다른 조회가 행을 다시 잡았으면(최근 조회 일시가 다름) 오래된 답이라 쓰지 않는다.
     */
    private Result resendNotFound(long cancelId, LocalDateTime inquiredAt) {
        LocalDateTime now = now();
        PaymentRefundRow c0 = mapper.findCancel(cancelId);
        lockBalanceAfterMember(c0.paymentId);
        PaymentRefundRow c = mapper.lockCancel(cancelId);
        if (!"UNKNOWN".equals(c.paymentRefundProcessStatusCd) || !inquiredAt.equals(c.lastInquiryAt)) return Result.SKIPPED;
        if (c.inquiryCnt >= props.inquiryMaxCount()) return inquiryLimit(c, ", PG에 거래 없음", now);
        return resendClaim(cancelId, "UNKNOWN") ? null : Result.SKIPPED;
    }

    /** 재시도 예정이 지난 실패 행을 같은 취소번호로 다시 보낸다 (5-9 A, PYC-161 B: 금액을 다시 잡지 않음) */
    public Result retryCancel(long cancelId) {
        Boolean claimed = tx.execute(s -> resendClaim(cancelId, "FAILED"));
        if (!Boolean.TRUE.equals(claimed)) return Result.SKIPPED;
        PaymentRefundRow c = mapper.findCancel(cancelId);
        return sendAndApply(new Send(c.paymentRefundId, c.pgCd, c.pgTransactionNo, c.cancelNo, c.refundAmt, c.taxExemptAmt,
                PG_REASON.get(c.refundExecutionReasonCd)));
    }

    /**
     * 다시 보내기 선점: 상태 → 요청, 다음 조회 예정 일시 = 지금 + 응답 대기 한도 (PYC-172 A). 운영자가 아직 끝내지 않은 예외만 막는다:
     * 처리 필요 Y는 끝난 뒤에도 남으므로(PYC-20 A) 운영자가 재전송한 행은 완료 일시까지 봐야 자동 흐름이 이어진다.
     */
    private boolean resendClaim(long cancelId, String expect) {
        LocalDateTime now = now();
        PaymentRefundRow c0 = mapper.findCancel(cancelId);
        lockBalanceAfterMember(c0.paymentId);
        PaymentRefundRow c = mapper.lockCancel(cancelId);
        if (!expect.equals(c.paymentRefundProcessStatusCd) || openException(c)) return false;
        if ("FAILED".equals(expect)) {
            if (c.nextRetryAt == null || c.nextRetryAt.isAfter(now)) return false;
            c.retryCnt++;
            c.nextRetryAt = null;
        }
        c.expectStatusCd = expect;
        c.paymentRefundProcessStatusCd = "REQUESTED";
        c.nextInquiryAt = now.plus(props.cancelResponseWait());
        return mapper.updateCancel(c) == 1;
    }

    // ================================================================ 운영자 처리 (구현 IM-498 A~IM-500 A)

    /** 다시 판정 결과: 환불 요청 상태와, 보낼 수 없을 때 취소 가능 잔액의 부족 금액 */
    public record Rejudged(long refundRequestId, String refundRequestStatusCd, String refundHoldReasonCd, long shortageAmt) {}

    /** 운영자 처리 결과 */
    public record ManualResult(long paymentRefundId, String paymentRefundProcessStatusCd, Rejudged refund, Result sent) {}

    /**
     * 예외로 넘긴 실패 행 재전송 (PYC-166 A, PYC-169 A, PYC-171 A). 결제 행 잠금 → 취소 행 잠금 뒤 실패·처리 필요 Y·완료 일시 NULL인지 확인하고
     * 잔액이 모자라면 409(부족 금액). 선점 트랜잭션에서 요청 상태·처리 중 금액·완료 일시·처리자·요청 처리 중을 커밋하고 같은 취소번호로 PG를 부른다.
     */
    public ManualResult resend(long paymentRefundId, long adminId, String seenStatusCd) {
        Send send = tx.execute(st -> {
            LocalDateTime now = now();
            PaymentRefundRow c0 = mapper.findCancel(paymentRefundId);
            CancelBalance bal = lockBalanceAfterMember(c0.paymentId);
            PaymentRefundRow c = mapper.lockCancel(paymentRefundId);
            seen(c, seenStatusCd);
            if (!"FAILED".equals(c.paymentRefundProcessStatusCd) || !openException(c))
                throw new BusinessException(ErrorCode.PAYMENT_EXCEPTION_NOT_OPEN, "예외로 넘긴 실패 취소만 다시 보낼 수 있습니다. 지금 " + c.paymentRefundProcessStatusCd);
            boolean held = c.retryPending();   // 자동 재시도를 기다리던 실패는 금액을 이미 잡고 있다 (PYC-161 B)
            if (!held && (!"APPROVED".equals(bal.paymentStatusCd) || bal.refundableAmt < c.refundAmt)) {
                long shortage = c.refundAmt - Math.max(0, bal.refundableAmt);
                throw new BusinessException(ErrorCode.PAYMENT_BALANCE_SHORT, "취소 가능 잔액이 " + shortage + "원 모자랍니다.",
                        Map.of("shortageAmt", shortage, "refundableAmt", bal.refundableAmt));
            }
            c.expectStatusCd = "FAILED";
            c.paymentRefundProcessStatusCd = "REQUESTED";
            c.nextRetryAt = null;
            c.nextInquiryAt = now.plus(props.cancelResponseWait());   // PG 호출 전 커밋 (PYC-172 A)
            c.inquiryCnt = 0;   // 새로 보내는 것이라 조회 한도도 처음부터 센다
            writeCancel(c);
            mapper.resolveCancelManual(c.paymentRefundId, now, adminId, new Audited() {});
            if (!held) mapper.addCancelAmounts(new CancelAmountChange(c.paymentId, c.refundAmt, 0));
            RefundRequestRow r = mapper.lockRefund(c.refundRequestId);
            if (!"COMPLETED".equals(r.refundRequestStatusCd)) {
                r.expectStatusCd = r.refundRequestStatusCd;
                r.status("PROCESSING", now);
                r.refundHoldReasonCd = null;
                r.refundHoldStartedAt = null;
                r.nextProcessAt = now.plus(props.refundRequestClaimTimeout());
                writeRefund(r);
            }
            return new Send(c.paymentRefundId, c.pgCd, c.pgTransactionNo, c.cancelNo, c.refundAmt, c.taxExemptAmt, PG_REASON.get(c.refundExecutionReasonCd));
        });
        Result sent = sendAndApply(send);
        PaymentRefundRow after = mapper.findCancel(paymentRefundId);
        RefundRequestRow r = mapper.findRefund(after.refundRequestId);
        return new ManualResult(paymentRefundId, after.paymentRefundProcessStatusCd,
                new Rejudged(r.refundRequestId, r.refundRequestStatusCd, r.refundHoldReasonCd, 0), sent);
    }

    /**
     * 결과 불명 취소를 확정하기 전에 PG에 다시 묻는다 (대기-27 A). PG의 답이 증거다: 취소됨이면 그 응답, 그 번호의 취소가 없음이면 null.
     * 답이 없거나 끝나지 않은 상태면 아무것도 정하지 않고 409. 증거 없이 실패로 정하면 새 취소번호가 나가 환불이 두 번 될 수 있다.
     */
    private PgCancel evidence(long paymentRefundId, String seenStatusCd) {
        PaymentRefundRow c = mapper.findCancel(paymentRefundId);
        seen(c, seenStatusCd);
        if (!openException(c)) throw new BusinessException(ErrorCode.PAYMENT_EXCEPTION_NOT_OPEN, "예외 처리를 기다리는 취소가 아닙니다.");
        String why;
        try {
            PgCancel f = pg(c.pgCd, c.cancelNo).inquireCancel(c.pgCd, c.pgTransactionNo, c.cancelNo);
            if (confirmed(f, c.refundAmt)) return f;
            why = f != null && f.done() ? "PG의 취소 금액이나 거래 번호가 우리 취소와 맞지 않습니다" : "PG가 아직 끝나지 않은 상태로 답했습니다";
        } catch (PgNotFoundException e) {
            return null;
        } catch (PgUnknownResultException e) {
            why = "PG가 응답하지 않습니다";
        } catch (RuntimeException e) {
            log.warn("관리자 PG 취소 조회 오류: cancel={}", c.cancelNo, e);
            why = "PG 조회 오류 " + e.getClass().getSimpleName();
        }
        throw new BusinessException(ErrorCode.PAYMENT_EVIDENCE_REQUIRED, "취소 결과를 확인하지 못해 정할 수 없습니다. " + why + ".");
    }

    /**
     * 결과 불명으로 예외에 넘긴 취소의 완료 확정 (구현 IM-498 A, 대기-27 A): PG 조회에서 취소가 확인될 때만. 거래 번호는 PG가 준 값을 쓴다.
     * 자동 완료와 같은 반영(처리 중 → 취소 누계, 요청 완료 누계) 뒤 환불 요청을 다시 판정한다.
     */
    public ManualResult confirmCompleted(long paymentRefundId, long adminId, String seenStatusCd) {
        PgCancel found = evidence(paymentRefundId, seenStatusCd);
        if (found == null) throw new BusinessException(ErrorCode.PAYMENT_EVIDENCE_REQUIRED, "PG에 이 취소가 없습니다. 완료로 정할 수 없습니다.");
        return tx.execute(st -> {
            LocalDateTime now = now();
            PaymentRefundRow c0 = mapper.findCancel(paymentRefundId);
            lockBalanceAfterMember(c0.paymentId);
            PaymentRefundRow c = mapper.lockCancel(paymentRefundId);
            seen(c, seenStatusCd);
            if (!"UNKNOWN".equals(c.paymentRefundProcessStatusCd) || !openException(c))
                throw new BusinessException(ErrorCode.PAYMENT_EXCEPTION_NOT_OPEN, "예외로 넘긴 결과 불명 취소만 완료로 확정할 수 있습니다. 지금 " + c.paymentRefundProcessStatusCd);
            c.expectStatusCd = "UNKNOWN";
            mapper.resolveCancelManual(c.paymentRefundId, now, adminId, new Audited() {});
            completed(c, new PgCancel("DONE", found.transactionKey().strip(), c.refundAmt, null, 0, 0, 0, null, null), now);
            return new ManualResult(paymentRefundId, "COMPLETED", rejudgeLocked(c.refundRequestId, false, now), null);
        });
    }

    /**
     * 실패 확정 (구현 IM-498 A, 대기-27 A): 실패 행은 PG가 이미 거절한 것이라 완료 정보만. 결과 불명 행은 PG에 그 취소가 없다는 답이 있을 때만
     * 실패로 바꾸고 처리 중 금액에서 뺀다.
     * 환불 요청을 다시 판정해, 남은 금액을 보낼 수 있으면 요청으로 돌려 새 취소 행(새 취소번호)이 나간다 (PYC-170 A).
     */
    public ManualResult confirmFailed(long paymentRefundId, long adminId, String seenStatusCd) {
        boolean asked = "UNKNOWN".equals(mapper.findCancel(paymentRefundId).paymentRefundProcessStatusCd);
        if (asked && evidence(paymentRefundId, seenStatusCd) != null)
            throw new BusinessException(ErrorCode.PAYMENT_EVIDENCE_REQUIRED, "PG에서 이미 취소됐습니다. 실패로 정하면 환불이 두 번 나갑니다.");
        return tx.execute(st -> {
            LocalDateTime now = now();
            PaymentRefundRow c0 = mapper.findCancel(paymentRefundId);
            lockBalanceAfterMember(c0.paymentId);
            PaymentRefundRow c = mapper.lockCancel(paymentRefundId);
            seen(c, seenStatusCd);
            boolean unknown = "UNKNOWN".equals(c.paymentRefundProcessStatusCd);
            if (!(unknown || "FAILED".equals(c.paymentRefundProcessStatusCd)) || !openException(c))
                throw new BusinessException(ErrorCode.PAYMENT_EXCEPTION_NOT_OPEN, "예외로 넘긴 실패·결과 불명 취소만 실패로 확정할 수 있습니다. 지금 " + c.paymentRefundProcessStatusCd);
            if (unknown && !asked) throw new BusinessException(ErrorCode.PAYMENT_STATE_CHANGED, "취소가 다른 처리에서 바뀌었습니다. 지금 UNKNOWN");
            if (unknown || c.retryPending()) {   // 처리 중 금액을 잡고 있는 행: 재시도도 멈추고 금액을 푼다
                c.expectStatusCd = c.paymentRefundProcessStatusCd;
                c.paymentRefundProcessStatusCd = "FAILED";
                if (unknown) c.failedAt = now;
                c.nextInquiryAt = null;
                c.nextRetryAt = null;
                writeCancel(c);
                mapper.addCancelAmounts(new CancelAmountChange(c.paymentId, -c.refundAmt, 0));
            }
            mapper.resolveCancelManual(c.paymentRefundId, now, adminId, new Audited() {});
            return new ManualResult(paymentRefundId, "FAILED", rejudgeLocked(c.refundRequestId, false, now), null);
        });
    }

    /** 금액 대사 필요 보류의 다시 판정 (구현 IM-500 A): 보낼 수 있으면 요청, 아니면 보류를 그대로 두고 부족 금액을 돌려준다 */
    public Rejudged rejudge(long refundRequestId, String seenStatusCd) {
        return tx.execute(st -> {
            RefundRequestRow r0 = mapper.findRefund(refundRequestId);
            if (r0 == null) throw new BusinessException(ErrorCode.REFUND_REQUEST_NOT_FOUND, "환불 요청이 없습니다.");
            if (r0.targetPaymentId != null) lockBalanceAfterMember(r0.targetPaymentId);
            RefundRequestRow r = mapper.lockRefund(refundRequestId);
            if (seenStatusCd != null && !seenStatusCd.equals(r.refundRequestStatusCd))
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CHANGED, "환불 요청이 다른 처리에서 바뀌었습니다. 지금 " + r.refundRequestStatusCd);
            if (!"ON_HOLD".equals(r.refundRequestStatusCd) || !"RECONCILIATION_REQUIRED".equals(r.refundHoldReasonCd))
                throw new BusinessException(ErrorCode.REFUND_NOT_REJUDGEABLE, "금액 대사 필요로 보류된 환불 요청만 다시 판정합니다.");
            return rejudgeLocked(refundRequestId, true, now());
        });
    }

    /**
     * 환불 요청 다시 판정 (PYC-170 A). 호출자가 결제 행(과 취소 행)을 잠근 트랜잭션.
     * 다 이행 = 완료, 운영자가 끝내지 않은 예외 취소가 있음 = 보류 EXECUTION_UNKNOWN, 끝나지 않은 취소가 있음 = 처리 중,
     * 남은 금액을 보낼 잔액이 있음 = 요청(다음 처리 = 지금), 없음 = keepHold면 대사 필요 보류 유지, 아니면 실패·일부 실패.
     */
    private Rejudged rejudgeLocked(long refundRequestId, boolean keepHold, LocalDateTime now) {
        RefundRequestRow r = mapper.lockRefund(refundRequestId);
        if ("COMPLETED".equals(r.refundRequestStatusCd)) return new Rejudged(r.refundRequestId, r.refundRequestStatusCd, null, 0);
        r.expectStatusCd = r.refundRequestStatusCd;
        long shortage = 0;
        if (r.paymentRefundCompletedAmt >= r.paymentRefundAmt) {
            r.status("COMPLETED", now);
            r.completedAt = now;
            r.nextProcessAt = null;
            clearHold(r);
            writeRefund(r);
            refundCompletedNotice(r);
            return new Rejudged(r.refundRequestId, "COMPLETED", null, 0);
        }
        if (mapper.countOpenExceptionCancels(refundRequestId) > 0) {
            hold(r, "EXECUTION_UNKNOWN", now);
        } else if (mapper.sumUnfinishedCancel(refundRequestId) > 0) {
            r.status("PROCESSING", now);
            clearHold(r);
            r.nextProcessAt = now.plus(props.refundRequestClaimTimeout());
        } else {
            long remaining = r.paymentRefundAmt - r.paymentRefundCompletedAmt;
            CancelBalance bal = r.targetPaymentId == null ? null : lockBalanceAfterMember(r.targetPaymentId);
            if (bal != null && "APPROVED".equals(bal.paymentStatusCd) && bal.refundableAmt >= remaining) {
                r.status("REQUESTED", now);
                clearHold(r);
                r.nextProcessAt = now;
            } else {
                shortage = remaining - (bal == null ? 0 : Math.max(0, bal.refundableAmt));
                if (keepHold) return new Rejudged(r.refundRequestId, r.refundRequestStatusCd, r.refundHoldReasonCd, shortage);
                r.status(r.paymentRefundCompletedAmt + r.pointRestoreCompletedAmt == 0 ? "FAILED" : "PARTIALLY_FAILED", now);
                clearHold(r);
                r.nextProcessAt = null;
            }
        }
        writeRefund(r);
        return new Rejudged(r.refundRequestId, r.refundRequestStatusCd, r.refundHoldReasonCd, shortage);
    }

    /** 취소 행을 예외로 넘긴 같은 트랜잭션: 환불 요청을 보류 EXECUTION_UNKNOWN으로 (PYC-167 A, 구현 IM-499 A) */
    private void holdForException(long refundRequestId, LocalDateTime now) {
        RefundRequestRow r = mapper.lockRefund(refundRequestId);
        if ("COMPLETED".equals(r.refundRequestStatusCd)) return;
        r.expectStatusCd = r.refundRequestStatusCd;
        hold(r, "EXECUTION_UNKNOWN", now);
        writeRefund(r);
    }

    private static void hold(RefundRequestRow r, String reasonCd, LocalDateTime now) {
        boolean same = "ON_HOLD".equals(r.refundRequestStatusCd) && reasonCd.equals(r.refundHoldReasonCd);
        if (!"ON_HOLD".equals(r.refundRequestStatusCd)) r.status("ON_HOLD", now);
        r.refundHoldReasonCd = reasonCd;
        if (!same) r.refundHoldStartedAt = now;   // 같은 보류를 다시 점검해도 처음 시각 (PYC-141 A)
        r.nextProcessAt = null;
    }

    private static void clearHold(RefundRequestRow r) {
        r.refundHoldReasonCd = null;
        r.refundHoldStartedAt = null;
    }

    private static boolean openException(PaymentRefundRow c) {
        return "Y".equals(c.manualCheckRequiredYn) && c.manualCheckResolvedAt == null;
    }

    private static void seen(PaymentRefundRow c, String seenStatusCd) {
        if (seenStatusCd != null && !seenStatusCd.equals(c.paymentRefundProcessStatusCd))
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CHANGED, "취소가 다른 처리에서 바뀌었습니다. 지금 " + c.paymentRefundProcessStatusCd);
    }

    // ================================================================ 배치

    @Scheduled(fixedDelayString = "${shop.batch.schedule.pay-refund-process:PT1M}", initialDelayString = "PT50S")
    @BatchJob(REFUND_JOB)
    public BatchRunRow processDueRefunds() {
        return runner.run(REFUND_JOB, ctx -> page(ctx, a -> mapper.findRefundDue(ctx.now(), a, ctx.pageSize()), "REFUND:", this::process));
    }

    @Scheduled(fixedDelayString = "${shop.batch.schedule.pay-cancel-inquiry:PT1M}", initialDelayString = "PT55S")
    @BatchJob(CANCEL_JOB)
    public BatchRunRow inquireAndRetryCancels() {
        return runner.run(CANCEL_JOB, ctx -> {
            page(ctx, a -> mapper.findCancelInquiryDue(ctx.now(), a, ctx.pageSize()), "CANCEL_INQUIRY:", this::inquireCancel);
            page(ctx, a -> mapper.findCancelRetryDue(ctx.now(), a, ctx.pageSize()), "CANCEL_RETRY:", this::retryCancel);
        });
    }

    private void page(BatchContext ctx, Function<Long, List<Long>> find, String keyPrefix, Function<Long, Result> work) {
        long after = 0;
        while (true) {
            List<Long> ids = find.apply(after);
            if (ids.isEmpty()) break;
            ctx.each(ids, id -> keyPrefix + id, id -> {
                Result r = work.apply(id);
                ctx.count(r.name().toLowerCase());
                return r == Result.SKIPPED ? Outcome.SKIPPED : Outcome.SUCCESS;
            });
            after = ids.getLast();
            if (ids.size() < ctx.pageSize()) break;
        }
    }

    // ================================================================ 과세 나누기 (IM-91 B)

    /**
     * 이번에 보낼 금액 중 면세로 보낼 몫. 결품 환불은 주문 상품 과세 구분이 면세이면 상품 몫 전부(배송비는 과세)이고, 상품 몫 = min(요청 총액,
     * 분담액 − 같은 주문 상품의 앞 결품 환불 합계) (배송비는 주문 상품이 모두 취소된 마지막 결품 환불에만 붙으므로). 자동 전액 취소는 남은 면세 전부.
     */
    private long taxFreeWanted(RefundRequestRow r, long outstanding) {
        OutOfStockBasis b;
        if ("OUT_OF_STOCK_REFUND".equals(r.paymentRefundReasonCd)) b = mapper.findOutOfStockBasis(r.sourceShipmentRequestItemId);
        else if (r.refundRequestKeyVal != null && r.refundRequestKeyVal.startsWith("WITHDRAW:"))   // 반품 환불은 그 주문 상품 몫 (구현 IM-392 A)
            b = mapper.findItemRefundBasis(Long.parseLong(r.refundRequestKeyVal.split(":")[1]));
        else if (r.refundRequestKeyVal != null && r.refundRequestKeyVal.startsWith(RefundRequestService.LOST_KEY))   // 회수 중 분실 환불 (CL-219 A)
            b = mapper.findItemRefundBasis(mapper.findOrderItemOfClaimItem(Long.parseLong(r.refundRequestKeyVal.split(":")[1])));
        else return Long.MAX_VALUE;   // 자동 전액 취소·고객 출고 전 취소는 남은 면세 전부
        if (b == null || !"TAX_EXEMPT".equals(b.taxationTypeCd)) return 0;
        long itemPart = Math.min(r.paymentRefundAmt, b.itemPaymentAmt - mapper.sumItemOutOfStockRefunds(b.orderItemId, r.refundRequestId));
        long sentFree = mapper.findCancelsOfRefund(r.refundRequestId).stream()
                .filter(x -> !"FAILED".equals(x.paymentRefundProcessStatusCd) || x.retryPending()).mapToLong(x -> x.taxExemptAmt).sum();
        return Math.max(0, Math.min(outstanding, itemPart - sentFree));
    }

    /**
     * 과세 공급가액·부가세·면세 (IM-91 B, 6-8 A). 과세 몫 T의 공급가액 = round(T ÷ 1.1), 부가세 = T − 공급가액. 각 몫은 결제 행에 남은 값을 넘지 않고,
     * 이번 취소가 남은 취소 가능 잔액 전부이면 남은 부가세·면세를 모두 가져가고 나머지를 공급가액으로 한다.
     */
    public static TaxSplit split(CancelBalance bal, long amount, long taxFreeWanted, TaxUsed used) {
        long remV = Math.max(0, bal.vatAmt - used.vat);
        long remF = Math.max(0, bal.taxExemptAmt - used.taxFree);
        if (amount == bal.refundableAmt) {
            long vat = Math.min(remV, amount);
            long free = Math.min(remF, amount - vat);
            return new TaxSplit(amount - vat - free, vat, free);
        }
        long free = Math.min(Math.min(taxFreeWanted, remF), amount);
        long t = amount - free;
        long supply = (20 * t + 11) / 22;   // round(t × 10 ÷ 11)
        long vat = t - supply;
        if (vat > remV) {
            vat = remV;
            supply = t - vat;
        }
        return new TaxSplit(supply, vat, free);
    }

    private TaxSplit split(CancelBalance bal, long amount, long taxFreeWanted) {
        return split(bal, amount, taxFreeWanted, mapper.sumCancelTax(bal.paymentId));
    }

    // ================================================================ 도우미

    private void writeRefund(RefundRequestRow r) {
        if (mapper.updateRefund(r) == 0) throw new IllegalStateException("환불 요청 " + r.refundRequestId + " 상태가 바뀜");
    }

    private void writeCancel(PaymentRefundRow c) {
        if (mapper.updateCancel(c) == 0) throw new IllegalStateException("결제 취소 " + c.cancelNo + " 상태가 바뀜");
    }

    private PgClient pg(String pgCd, String cancelNo) {
        String environment = mapper.findPgEnvironment(cancelNo);
        if (environment == null && pgClients.size() > 1) throw new IllegalStateException("결제 환경 없음");
        return com.shop.payment.pg.PgSelection.select(pgClients, pgCd, environment);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
