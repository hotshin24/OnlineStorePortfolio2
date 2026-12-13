package com.shop.payment.service;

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
import com.shop.payment.PaymentProperties;
import com.shop.payment.domain.*;
import com.shop.payment.mapper.RefundMapper;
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
 *       (PYC-161 B, PYC-123 A). 그때 다른 끝나지 않은 취소가 없으면 환불 요청은 실패(완료 0원) 또는 일부 실패.</li>
 *   <li>조회에서 거래 없음이면 같은 취소번호로 다시 보낸다. 조회 횟수가 정책값에 닿도록 결과가 없으면 예외 수동 처리(기타)로 올리고 조회를 멈춘다.</li>
 * </ul>
 * 잠그는 순서: 결제 행 → 환불 요청 / 결제 행 → 취소 행 → 환불 요청. 트랜잭션은 늘 새로 연다(커밋 뒤 콜백에서도 부르므로).
 * 운영자 재전송·예외 완료·PG 밖 환불(계좌 송금·예치금)은 뒤 범위다 (IM-81 A).
 */
@Service
public class RefundProcessor {

    public static final String REFUND_JOB = "PAY_REFUND_PROCESS";
    public static final String CANCEL_JOB = "PAY_CANCEL_INQUIRY";
    private static final Logger log = LoggerFactory.getLogger(RefundProcessor.class);
    private static final Map<String, String> CANCEL_REASON = Map.of(
            "OUT_OF_STOCK_REFUND", "OUT_OF_STOCK_CANCEL",
            "ABNORMAL_APPROVAL_AUTO_CANCEL", "ABNORMAL_APPROVAL_AUTO_CANCEL",
            "AMOUNT_MISMATCH_AUTO_CANCEL", "AMOUNT_MISMATCH_AUTO_CANCEL",
            "CUSTOMER_WITHDRAWAL_REFUND", "CUSTOMER_WITHDRAWAL_CANCEL");   // 1차 고객 취소·청약철회 (PYC-218 A)
    private static final Map<String, String> PG_REASON = Map.of(
            "OUT_OF_STOCK_CANCEL", "상품 결품",
            "ABNORMAL_APPROVAL_AUTO_CANCEL", "이상 승인 자동 취소",
            "AMOUNT_MISMATCH_AUTO_CANCEL", "승인 금액 불일치 자동 취소",
            "CUSTOMER_WITHDRAWAL_CANCEL", "고객 취소·청약철회");

    private final RefundMapper mapper;
    private final List<PgClient> pgClients;
    private final PaymentProperties props;
    private final BatchRunner runner;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final NotificationService notifications;

    public RefundProcessor(RefundMapper mapper, List<PgClient> pgClients, PaymentProperties props, BatchRunner runner,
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
            log.warn("환불 요청 {} 즉시 처리 실패, 환불 요청 처리 배치가 다시 집는다", refundRequestId, e);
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
        CancelBalance bal = mapper.lockBalance(r0.targetPaymentId);
        RefundRequestRow r = mapper.lockRefund(id);
        boolean open = "REQUESTED".equals(r.refundRequestStatusCd) || "PROCESSING".equals(r.refundRequestStatusCd);
        if (!open || r.nextProcessAt == null || r.nextProcessAt.isAfter(now)) return Result.SKIPPED;
        r.expectStatusCd = r.refundRequestStatusCd;
        long outstanding = r.pgRefundAmt - r.paymentRefundCompletedAmt - mapper.sumUnfinishedCancel(id);
        if (outstanding <= 0) {   // 보낸 취소의 결과를 기다리는 중: 결과 반영이 요청을 끝낸다
            r.status("PROCESSING", now);
            r.nextProcessAt = null;
            writeRefund(r);
            return Result.NOTHING_TO_SEND;
        }
        if (!"APPROVED".equals(bal.paymentStatusCd) || bal.cancelableAmt < outstanding) {
            // 취소 가능 잔액이 모자람: 다른 취소가 잡았거나 PG 밖 환불이 있었다. 운영자가 대사한다 (5-1 B)
            r.status("ON_HOLD", now);
            r.refundHoldReasonCd = "RECONCILIATION_REQUIRED";
            r.refundHoldStartedAt = now;
            r.nextProcessAt = null;
            writeRefund(r);
            return Result.HELD;
        }
        TaxSplit split = split(bal, outstanding, taxFreeWanted(r, outstanding));
        PaymentCancelRow c = new PaymentCancelRow();
        c.paymentId = bal.paymentId;
        c.cancelSn = mapper.nextCancelSn(bal.paymentId);
        c.refundRequestId = id;
        c.cancelRequestKeyVal = "RR:" + id + ":" + c.cancelSn;
        c.cancelNo = bal.paymentNo + "-C" + String.format("%03d", c.cancelSn);
        c.paymentCancelReasonCd = CANCEL_REASON.get(r.paymentRefundReasonCd);
        if (c.paymentCancelReasonCd == null) throw new IllegalStateException("1차에 없는 환불 사유 " + r.paymentRefundReasonCd);
        c.cancelProcessStatusCd = "REQUESTED";
        c.requestedAt = now;
        c.nextInquiryAt = now.plus(props.cancelResponseWait());   // PG 호출 전 커밋 (PYC-172 A)
        c.cancelAmt = outstanding;
        c.taxableSupplyAmt = split.taxable();
        c.vatAmt = split.vat();
        c.taxFreeAmt = split.taxFree();
        c.refundBaseDt = r.refundBaseDt;
        c.refundDueDt = r.refundDueDt;
        c.refundFulfilledAt = now;   // PG 취소의 이행 일시는 취소 요청 일시 (5-8 A)
        if (r.refundDueDt != null && now.toLocalDate().isAfter(r.refundDueDt))
            c.refundDelayDaysCnt = (int) ChronoUnit.DAYS.between(r.refundDueDt, now.toLocalDate());
        mapper.insertCancel(c);
        mapper.insertCancelDetail(c);
        mapper.addCancelAmounts(new CancelAmountChange(bal.paymentId, outstanding, 0));
        r.status("PROCESSING", now);
        if (r.processStartedAt == null) r.processStartedAt = now;
        r.nextProcessAt = now.plus(props.refundRequestClaimTimeout());   // 결과를 못 받고 멈추면 다시 집어 남은 금액을 본다
        writeRefund(r);
        return new Send(c.paymentCancelId, bal.pgCd, bal.pgTransactionNo, c.cancelNo, outstanding, split.taxFree(),
                PG_REASON.get(c.paymentCancelReasonCd));
    }

    private Result sendAndApply(Send s) {
        PgResult res;
        try {
            res = new PgResult(pg(s.pgCd()).cancel(s.pgCd(), s.paymentKey(), s.cancelNo(), s.amount(), s.taxFree(), s.reason()), null, null);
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
        PaymentCancelRow c0 = mapper.findCancel(cancelId);
        mapper.lockBalance(c0.paymentId);
        PaymentCancelRow c = mapper.lockCancel(cancelId);
        if (!"REQUESTED".equals(c.cancelProcessStatusCd) && !"UNKNOWN".equals(c.cancelProcessStatusCd)) return Result.SKIPPED;   // 다른 경로가 먼저 확정
        c.expectStatusCd = c.cancelProcessStatusCd;
        if (res.cancel() != null && res.cancel().done()) {
            completed(c, res.cancel(), now);
            return Result.COMPLETED;
        }
        if (res.declined() != null) return failed(c, res.declined(), now);
        // 응답 없음, 또는 DONE이 아닌 취소 상태: 결과 불명으로 두고 조회한다 (PYC-175 A)
        c.cancelProcessStatusCd = "UNKNOWN";
        c.nextInquiryAt = now.plus(props.inquiryInterval());
        c.pgResultCd = res.cancel() != null ? PaymentService.cut(res.cancel().cancelStatus(), 50) : res.unknown();
        writeCancel(c);
        mapper.updateCancelDetail(c);
        return Result.UNKNOWN;
    }

    private void completed(PaymentCancelRow c, PgCancel pc, LocalDateTime now) {
        c.cancelProcessStatusCd = "COMPLETED";
        c.completedAt = now;
        c.nextInquiryAt = null;
        c.nextRetryAt = null;
        c.pgCancelTransactionNo = PaymentService.cut(pc.transactionKey(), 100);
        c.pgResultCd = "DONE";
        c.pgResultMessageCn = null;
        c.cardIssuerInstantDiscountCancelAmt = pc.cardDiscountAmount();
        c.easyPayProviderInstantDiscountCancelAmt = pc.easyPayDiscountAmount();
        c.pgInstantDiscountCancelAmt = pc.transferDiscountAmount();
        c.pgCancelReceiptUrl = PaymentService.cut(pc.receiptUrl(), 500);
        writeCancel(c);
        mapper.updateCancelDetail(c);
        mapper.addCancelAmounts(new CancelAmountChange(c.paymentId, -c.cancelAmt, c.cancelAmt));
        RefundRequestRow r = mapper.lockRefund(c.refundRequestId);
        r.expectStatusCd = r.refundRequestStatusCd;
        r.paymentRefundCompletedAmt += c.cancelAmt;
        if (r.paymentRefundCompletedAmt >= r.pgRefundAmt) {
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

    /** 환불 완료 안내를 받는 사유 (구현 IM-407 A): 고객 취소·청약철회와 결품. 이상 승인·금액 불일치 자동 취소는 이미 안내해 보내지 않는다 */
    private static final java.util.Set<String> COMPLETED_NOTICE_REASONS = java.util.Set.of("CUSTOMER_WITHDRAWAL_REFUND", "OUT_OF_STOCK_REFUND");
    private static final Map<String, String> METHOD_NM = Map.of("CARD", "카드", "ONE_CLICK", "카드", "EASY_PAY", "간편결제",
            "VIRTUAL_ACCOUNT", "가상계좌", "ACCOUNT_TRANSFER", "계좌이체", "MOBILE_PHONE", "휴대폰");

    /**
     * 환불 완료 안내 (알림 NT-60 A, 결제 PYC-219 B, 구현 IM-407 A·IM-408 A): 환불 요청이 완료로 바뀌는 트랜잭션에서 1건.
     * 키 PAY_REFUND_COMPLETED:{환불 요청 ID}, 받는 사람 주문 회원(비회원 주문은 1차에 받는 사람 처리가 없어 보내지 않음).
     * 변수 주문번호·환불금액(완료된 취소 합계)·환불수단
     */
    private void refundCompletedNotice(RefundRequestRow r) {
        if (!COMPLETED_NOTICE_REASONS.contains(r.paymentRefundReasonCd)) return;
        RefundNoticeInfo i = mapper.findRefundNoticeInfo(r.refundRequestId);
        if (i == null || i.memberId == null) return;
        Map<String, String> vars = new java.util.LinkedHashMap<>();
        vars.put("주문번호", i.orderNo);
        vars.put("환불금액", String.format("%,d원", r.paymentRefundCompletedAmt));
        vars.put("환불수단", METHOD_NM.getOrDefault(String.valueOf(i.paymentMethodCd), "결제 수단"));
        notifications.request(NotificationType.PAY_REFUND_COMPLETED, Recipient.member(i.memberId),
                NotificationType.PAY_REFUND_COMPLETED.name() + ":" + r.refundRequestId, "PAY_REFUND_REQUEST", r.refundRequestId, vars);
    }

    private Result failed(PaymentCancelRow c, PgDeclinedException e, LocalDateTime now) {
        c.cancelProcessStatusCd = "FAILED";
        c.failedAt = now;
        c.nextInquiryAt = null;
        c.pgResultCd = PaymentService.cut(e.code(), 50);
        c.pgResultMessageCn = PaymentService.cut(e.getMessage(), 334);
        if (c.retryCnt < props.cancelRetryMax()) {
            c.nextRetryAt = now.plus(props.cancelRetryInterval());   // 처리 중 금액은 잡아 둔다 (PYC-161 B)
            writeCancel(c);
            mapper.updateCancelDetail(c);
            return Result.FAILED_RETRY;
        }
        c.nextRetryAt = null;
        c.manualCheckRequiredYn = "Y";
        c.cancelManualCheckReasonCd = "RETRY_LIMIT_EXCEEDED";
        writeCancel(c);
        mapper.updateCancelDetail(c);
        mapper.addCancelAmounts(new CancelAmountChange(c.paymentId, -c.cancelAmt, 0));
        RefundRequestRow r = mapper.lockRefund(c.refundRequestId);
        if (mapper.sumUnfinishedCancel(r.refundRequestId) == 0 && !"COMPLETED".equals(r.refundRequestStatusCd)) {
            r.expectStatusCd = r.refundRequestStatusCd;
            r.status(r.paymentRefundCompletedAmt == 0 ? "FAILED" : "PARTIALLY_FAILED", now);
            r.nextProcessAt = null;
            r.refundHoldReasonCd = null;
            r.refundHoldStartedAt = null;
            writeRefund(r);
        }
        return Result.FAILED_LIMIT;
    }

    // ================================================================ 결과 불명 조회·재시도 (PAY_CANCEL_INQUIRY)

    private record Inquiry(long cancelId, String pgCd, String paymentKey, String cancelNo, long amount, long taxFree, String reason) {}

    /** 다음 조회 예정이 지난 취소 행 하나를 조회한다 (응답 없이 멈춘 요청 상태 행 포함, PYC-172 A) */
    public Result inquireCancel(long cancelId) {
        Inquiry q = tx.execute(s -> {
            LocalDateTime now = now();
            PaymentCancelRow c0 = mapper.findCancel(cancelId);
            mapper.lockBalance(c0.paymentId);
            PaymentCancelRow c = mapper.lockCancel(cancelId);
            boolean open = "REQUESTED".equals(c.cancelProcessStatusCd) || "UNKNOWN".equals(c.cancelProcessStatusCd);
            if (!open || c.nextInquiryAt == null || c.nextInquiryAt.isAfter(now)) return null;
            c.expectStatusCd = c.cancelProcessStatusCd;
            c.cancelProcessStatusCd = "UNKNOWN";
            c.inquiryCnt++;
            c.lastInquiryAt = now;
            c.nextInquiryAt = now.plus(props.inquiryInterval());   // 조회 선점
            writeCancel(c);
            return new Inquiry(c.paymentCancelId, c.pgCd, c.pgTransactionNo, c.cancelNo, c.cancelAmt, c.taxFreeAmt,
                    PG_REASON.get(c.paymentCancelReasonCd));
        });
        if (q == null) return Result.SKIPPED;
        PgCancel found = null;
        String error = null;
        boolean notFound = false;
        try {
            found = pg(q.pgCd()).inquireCancel(q.pgCd(), q.paymentKey(), q.cancelNo());
        } catch (PgNotFoundException e) {
            notFound = true;
        } catch (PgUnknownResultException e) {
            error = "PG_NO_RESPONSE";
        } catch (RuntimeException e) {
            log.warn("PG 취소 조회 오류: cancel={}", q.cancelNo(), e);
            error = e.getClass().getSimpleName();
        }
        if (notFound) {
            // 취소가 PG에 닿지 않음: 같은 취소번호로 다시 보낸다 (5-9 A)
            Boolean again = tx.execute(s -> resendClaim(cancelId, "UNKNOWN"));
            if (!Boolean.TRUE.equals(again)) return Result.SKIPPED;
            return sendAndApply(new Send(q.cancelId(), q.pgCd(), q.paymentKey(), q.cancelNo(), q.amount(), q.taxFree(), q.reason()));
        }
        PgCancel f = found;
        if (f != null && f.done()) return tx.execute(s -> apply(cancelId, new PgResult(f, null, null)));
        String err = error;
        return tx.execute(s -> {
            LocalDateTime now = now();
            PaymentCancelRow c0 = mapper.findCancel(cancelId);
            mapper.lockBalance(c0.paymentId);
            PaymentCancelRow c = mapper.lockCancel(cancelId);
            if (!"UNKNOWN".equals(c.cancelProcessStatusCd)) return Result.SKIPPED;
            c.pgResultCd = f != null ? PaymentService.cut(f.cancelStatus(), 50) : err;
            if (c.inquiryCnt >= props.inquiryMaxCount()) {
                // 조회 한도 초과: 처리 중 금액은 결과를 모르므로 그대로 두고 운영자가 확인한다 (3-7 A와 같은 방식)
                c.expectStatusCd = "UNKNOWN";
                c.nextInquiryAt = null;
                c.manualCheckRequiredYn = "Y";
                c.cancelManualCheckReasonCd = "OTHER";
                c.pgResultMessageCn = "취소 조회 한도 초과 (" + c.inquiryCnt + "회)";
                writeCancel(c);
                mapper.updateCancelDetail(c);
                return Result.INQUIRY_LIMIT;
            }
            mapper.updateCancelDetail(c);
            return Result.STILL_UNKNOWN;
        });
    }

    /** 재시도 예정이 지난 실패 행을 같은 취소번호로 다시 보낸다 (5-9 A, PYC-161 B: 금액을 다시 잡지 않음) */
    public Result retryCancel(long cancelId) {
        Boolean claimed = tx.execute(s -> resendClaim(cancelId, "FAILED"));
        if (!Boolean.TRUE.equals(claimed)) return Result.SKIPPED;
        PaymentCancelRow c = mapper.findCancel(cancelId);
        return sendAndApply(new Send(c.paymentCancelId, c.pgCd, c.pgTransactionNo, c.cancelNo, c.cancelAmt, c.taxFreeAmt,
                PG_REASON.get(c.paymentCancelReasonCd)));
    }

    /** 다시 보내기 선점: 상태 → 요청, 다음 조회 예정 일시 = 지금 + 응답 대기 한도 (PYC-172 A) */
    private boolean resendClaim(long cancelId, String expect) {
        LocalDateTime now = now();
        PaymentCancelRow c0 = mapper.findCancel(cancelId);
        mapper.lockBalance(c0.paymentId);
        PaymentCancelRow c = mapper.lockCancel(cancelId);
        if (!expect.equals(c.cancelProcessStatusCd) || "Y".equals(c.manualCheckRequiredYn)) return false;
        if ("FAILED".equals(expect)) {
            if (c.nextRetryAt == null || c.nextRetryAt.isAfter(now)) return false;
            c.retryCnt++;
            c.nextRetryAt = null;
        }
        c.expectStatusCd = expect;
        c.cancelProcessStatusCd = "REQUESTED";
        c.nextInquiryAt = now.plus(props.cancelResponseWait());
        return mapper.updateCancel(c) == 1;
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
        if ("OUT_OF_STOCK_REFUND".equals(r.paymentRefundReasonCd)) b = mapper.findOutOfStockBasis(r.shipmentRequestItemId);
        else if (r.refundRequestKeyVal != null && r.refundRequestKeyVal.startsWith("WITHDRAW:"))   // 반품 환불은 그 주문 상품 몫 (구현 IM-392 A)
            b = mapper.findItemRefundBasis(Long.parseLong(r.refundRequestKeyVal.split(":")[1]));
        else return Long.MAX_VALUE;   // 자동 전액 취소·고객 출고 전 취소는 남은 면세 전부
        if (b == null || !"TAX_EXEMPT".equals(b.taxationTypeCd)) return 0;
        long itemPart = Math.min(r.refundTotalAmt, b.itemPaymentAmt - mapper.sumItemOutOfStockRefunds(b.orderItemId, r.refundRequestId));
        long sentFree = mapper.findCancelsOfRefund(r.refundRequestId).stream()
                .filter(x -> !"FAILED".equals(x.cancelProcessStatusCd) || x.retryPending()).mapToLong(x -> x.taxFreeAmt).sum();
        return Math.max(0, Math.min(outstanding, itemPart - sentFree));
    }

    /**
     * 과세 공급가액·부가세·면세 (IM-91 B, 6-8 A). 과세 몫 T의 공급가액 = round(T ÷ 1.1), 부가세 = T − 공급가액. 각 몫은 결제 행에 남은 값을 넘지 않고,
     * 이번 취소가 남은 취소 가능 잔액 전부이면 남은 부가세·면세를 모두 가져가고 나머지를 공급가액으로 한다.
     */
    public static TaxSplit split(CancelBalance bal, long amount, long taxFreeWanted, TaxUsed used) {
        long remV = Math.max(0, bal.vatAmt - used.vat);
        long remF = Math.max(0, bal.taxFreeAmt - used.taxFree);
        if (amount == bal.cancelableAmt) {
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

    private void writeCancel(PaymentCancelRow c) {
        if (mapper.updateCancel(c) == 0) throw new IllegalStateException("결제 취소 " + c.cancelNo + " 상태가 바뀜");
    }

    private PgClient pg(String pgCd) {
        return pgClients.stream().filter(c -> c.supports(pgCd)).findFirst()
                .orElseThrow(() -> new IllegalStateException("PG 어댑터 없음: " + pgCd));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
