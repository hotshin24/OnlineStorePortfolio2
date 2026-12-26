package com.shop.payment.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.order.domain.OrderPaymentState;
import com.shop.order.service.OrderPaymentSupport;
import com.shop.payment.PaymentPolicy;
import com.shop.payment.domain.PaymentProcessingRow;
import com.shop.payment.domain.PaymentRow;
import com.shop.payment.domain.WebhookInboxRow;
import com.shop.payment.mapper.PaymentMapper;
import com.shop.payment.pg.PgNotFoundException;
import com.shop.payment.pg.PgOrderMismatchException;
import com.shop.payment.pg.PgPayment;
import com.shop.payment.pg.PgUnknownResultException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * PG 웹훅 (7-2 A, 3-5 C, IM-78 A). 웹훅은 "조회하라"는 신호로만 쓴다.
 * <ul>
 *   <li>수신: 수신함에 1행을 넣어 커밋하고 바로 응답한다. 중복 방지 키는 PG 이벤트 ID, 없으면 (PG, 종류, 거래번호, 상태, PG 시각)의 SHA-256 (PYC-134 A).
 *       같은 키가 다시 오면 원래 행의 중복 수신 횟수만 늘린다 (PYC-135 B). 토스 서명은 보안 키 설정 시 수신 경계에서 확인하고, 상태 반영은 항상 조회로 확인한다.</li>
 *   <li>처리 PAY_WEBHOOK_PROCESS: 행을 잡고(선점 기한, PYC-107 A) → 결제를 찾고 → PG 조회(트랜잭션 밖) → 같은 적용 함수로 반영(확정 경로 WEBHOOK).
 *       대상 없음은 대상 매칭 대기, 조회 실패는 조회 실패로 정책값 간격 뒤 다시, 한도를 넘으면 운영 검토 필요(재시도 한도 초과, PYC-130 A).</li>
 * </ul>
 */
@Service
public class PgWebhookService {

    public static final String PROCESS_JOB = "PAY_WEBHOOK_PROCESS";
    /** 결제 상태를 조회할 이벤트 (토스 결제 상태 변경). 그 밖의 종류는 무시 (UNSUPPORTED_EVENT) */
    static final String PAYMENT_STATUS_CHANGED = "PAYMENT_STATUS_CHANGED";
    private static final Pattern PG_CD = Pattern.compile("[A-Z][A-Z0-9_]{1,29}");
    private static final Pattern PAYMENT_NO = Pattern.compile("[0-9]{8}-[2-9A-HJKMNP-Z]{6}[0-9]{3}");
    private static final Logger log = LoggerFactory.getLogger(PgWebhookService.class);

    private final PaymentMapper mapper;
    private final PaymentService payments;
    private final OrderPaymentSupport orders;
    private final BatchRunner runner;
    private final PaymentPolicy props;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PgWebhookService(PaymentMapper mapper, PaymentService payments, OrderPaymentSupport orders, BatchRunner runner,
                            PaymentPolicy props, PlatformTransactionManager tm, Clock clock) {
        this.mapper = mapper;
        this.payments = payments;
        this.orders = orders;
        this.runner = runner;
        this.props = props;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    /** 웹훅 헤더 값 (토스 tosspayments-webhook-transmission-id, -retried-count) */
    public record Transmission(String transmissionId, Integer retriedCount, String senderIp, boolean signatureVerified) {
        public Transmission(String transmissionId, Integer retriedCount, String senderIp) {
            this(transmissionId, retriedCount, senderIp, false);
        }
    }

    // ================================================================ 수신

    @SuppressWarnings("unchecked")
    public void receive(String pgCd, Map<String, Object> body, Transmission t) {
        if (pgCd == null || !PG_CD.matcher(pgCd).matches() || body == null || !(body.get("eventType") instanceof String type) || type.isBlank())
            throw new BusinessException(ErrorCode.PG_WEBHOOK_INVALID, "PG 코드나 웹훅 이벤트 종류가 없습니다.");
        Map<String, Object> data = body.get("data") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        String paymentKey = str(data.get("paymentKey"));
        String orderId = str(data.get("orderId"));
        String status = str(data.get("status"));
        String createdAt = str(body.get("createdAt"));
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);

        WebhookInboxRow w = new WebhookInboxRow();
        w.pgCd = pgCd;
        w.deduplicationKeyVal = sha256(String.join("|", pgCd, type, nz(paymentKey), nz(status), nz(createdAt)));
        w.deduplicationKeyRuleVer = props.webhookDedupRuleVer();
        w.webhookEventTypeRawVal = PaymentService.cut(type, 50);
        w.receivedAt = now;
        w.webhookProcessingStatusCd = "RECEIVED";
        w.nextRetryAt = now;   // 첫 처리도 이 값으로 (PYC-107 A)
        w.webhookVerificationMethodCd = t.signatureVerified() ? "HEADER_SIGNATURE" : "NONE";
        w.signatureVerificationResultCd = t.signatureVerified() ? "VALID" : "NOT_APPLICABLE";
        w.verifiedAt = t.signatureVerified() ? now : null;
        w.paymentNo = orderId != null && PAYMENT_NO.matcher(orderId).matches() ? orderId : null;
        w.pgTransactionNo = paymentKey != null && paymentKey.length() <= 200 ? paymentKey : null;
        w.pgEventStatusRawVal = PaymentService.cut(status, 50);
        w.pgEventOccurredAt = time(createdAt);
        w.pgTransmissionIdVal = PaymentService.cut(t.transmissionId(), 200);
        w.pgRetransmissionCnt = t.retriedCount();
        w.senderIp = PaymentService.cut(t.senderIp(), 45);
        ActorContext.runAs(Actor.external(pgCd), () -> {
            try {
                tx.executeWithoutResult(s -> mapper.insertWebhook(w));
            } catch (DuplicateKeyException e) {
                tx.executeWithoutResult(s -> mapper.countDuplicateWebhook(pgCd, w.deduplicationKeyVal, now));
            }
        });
    }

    // ================================================================ 처리

    @Scheduled(fixedDelayString = "${shop.batch.schedule.pay-webhook-process:PT1M}", initialDelayString = "PT50S")
    @BatchJob(PROCESS_JOB)
    public BatchRunRow processInbox() {
        return runner.run(PROCESS_JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findWebhookDue(ctx.now(), after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "WEBHOOK:" + id, id -> processOne(ctx, id));
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
        });
    }

    private Outcome processOne(BatchContext ctx, long id) {
        LocalDateTime claimedAt = ctx.now();
        Integer n = tx.execute(s -> mapper.claimWebhook(id, claimedAt, claimedAt.plus(props.webhookProcessTimeout())));
        if (n == null || n == 0) return Outcome.SKIPPED;   // 다른 처리기가 잡음
        WebhookInboxRow w = mapper.findWebhook(id);
        w.claimedAt = claimedAt;

        if (!PAYMENT_STATUS_CHANGED.equals(w.webhookEventTypeRawVal)) return close(ctx, w, "IGNORED", "UNSUPPORTED_EVENT", null);
        PaymentRow p = w.paymentNo == null ? null : mapper.findByNo(w.paymentNo);
        if (p == null) return retry(ctx, w, "WAITING_MATCH", "TARGET_NOT_FOUND", "MATCH", "TARGET_NOT_FOUND");
        if (!p.pgCd.equals(w.pgCd) || (w.pgTransactionNo != null && p.pgTransactionNo != null && !w.pgTransactionNo.equals(p.pgTransactionNo)))
            return review(ctx, w, "TARGET_MISMATCH", p.paymentId);

        PgPayment r = null;
        try {
            r = payments.inquirePg(p.pgCd, w.pgTransactionNo != null ? w.pgTransactionNo : p.pgTransactionNo, p.paymentNo);
        } catch (PgNotFoundException e) {
            // 거래 없음: 결과 불명·승인 요청 중이면 실패로 (3-7 A), 아니면 바꿀 것 없음
        } catch (PgUnknownResultException e) {
            return retry(ctx, w, "INQUIRY_FAILED", null, "INQUIRY", "PG_NO_RESPONSE");
        } catch (PgOrderMismatchException e) {
            return review(ctx, w, "TARGET_MISMATCH", p.paymentId);   // 다른 결제의 거래. 다시 물어도 같다
        } catch (RuntimeException e) {
            log.warn("웹훅 {} PG 조회 오류", id, e);
            return retry(ctx, w, "INQUIRY_FAILED", null, "INQUIRY", PaymentService.cut(e.getClass().getSimpleName(), 100));
        }
        PgPayment result = r;
        long paymentId = p.paymentId;
        long orderId = p.orderId;
        Outcome out;
        try {
            out = tx.execute(s -> {
                LocalDateTime now = ctx.now();
                OrderPaymentState o = orders.lockById(orderId);
                List<PaymentRow> ps = mapper.lockOrderPayments(orderId);
                PaymentRow cur = PaymentService.pick(ps, paymentId);
                PaymentProcessingRow pr = mapper.lockProcessing(paymentId);
                boolean changed = payments.applyPgResult(o, ps, cur, pr, result, "WEBHOOK", now);
                w.matchedPaymentId = paymentId;
                w.processedAt = now;
                w.nextRetryAt = null;
                w.webhookProcessingStatusCd = changed ? "APPLIED" : "IGNORED";
                w.webhookProcessingReasonCd = changed ? null : "ALREADY_APPLIED";
                if (mapper.updateWebhookResult(w) == 0) {   // 선점 기한이 지나 다른 처리기가 인수함: 반영을 되돌린다 (PYC-129 B)
                    s.setRollbackOnly();
                    return Outcome.SKIPPED;
                }
                ctx.count(changed ? "applied" : "already_applied");
                return Outcome.SUCCESS;
            });
        } catch (RuntimeException e) {
            // 반영하다 난 오류: 결제 쪽은 모두 되돌려졌다. 횟수를 세어 다시 하고, 한도를 넘으면 운영 검토로 (정책명세 50조 4항·5항, PYC-131 A)
            log.warn("웹훅 {} 결제 반영 오류", id, com.shop.common.persistence.DbErrors.forLog(e));
            WebhookInboxRow again = mapper.findWebhook(id);   // 되돌려진 트랜잭션에서 바꾼 값을 버리고 저장된 행부터
            again.claimedAt = claimedAt;
            again.matchedPaymentId = paymentId;
            return retry(ctx, again, "INQUIRY_FAILED", null, "APPLY", PaymentService.cut(e.getClass().getSimpleName(), 100));
        }
        return out;
    }

    private Outcome close(BatchContext ctx, WebhookInboxRow w, String status, String reason, Long paymentId) {
        w.webhookProcessingStatusCd = status;
        w.webhookProcessingReasonCd = reason;
        w.processedAt = ctx.now();
        w.nextRetryAt = null;
        w.matchedPaymentId = paymentId;
        tx.executeWithoutResult(s -> mapper.updateWebhookResult(w));
        ctx.count(reason.toLowerCase());
        return Outcome.SUCCESS;
    }

    private Outcome review(BatchContext ctx, WebhookInboxRow w, String reason, Long paymentId) {
        LocalDateTime now = ctx.now();
        w.webhookProcessingStatusCd = "NEEDS_REVIEW";
        w.webhookProcessingReasonCd = reason;
        w.nextRetryAt = null;
        w.matchedPaymentId = paymentId;
        if (w.reviewRequiredAt == null) w.reviewRequiredAt = now;   // 처음 들어올 때만 (PYC-130 A)
        tx.executeWithoutResult(s -> mapper.updateWebhookResult(w));
        return Outcome.failed(reason);
    }

    /** 실패를 기록하고 정책값 간격 뒤 다시. 횟수가 한도를 넘으면 운영 검토 필요 (PYC-130 A) */
    private Outcome retry(BatchContext ctx, WebhookInboxRow w, String status, String reason, String stage, String code) {
        w.retryCnt++;
        w.lastFailureStageCd = stage;
        w.lastFailureCodeVal = code;
        if (w.retryCnt > props.webhookRetryMax()) return review(ctx, w, "RETRY_EXHAUSTED", w.matchedPaymentId);
        w.webhookProcessingStatusCd = status;
        w.webhookProcessingReasonCd = reason;
        w.nextRetryAt = ctx.now().plus(props.webhookRetryInterval());
        tx.executeWithoutResult(s -> mapper.updateWebhookResult(w));
        return Outcome.failed(code);
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** PG 시각을 한국 시각으로. 오프셋이 없으면 한국 시각으로 본다. 읽지 못하면 null */
    private LocalDateTime time(String s) {
        if (s == null) return null;
        try {
            return OffsetDateTime.parse(s).atZoneSameInstant(clock.getZone()).toLocalDateTime().truncatedTo(ChronoUnit.MICROS);
        } catch (RuntimeException e) {
            try {
                return LocalDateTime.parse(s).truncatedTo(ChronoUnit.MICROS);
            } catch (RuntimeException e2) {
                return null;
            }
        }
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
