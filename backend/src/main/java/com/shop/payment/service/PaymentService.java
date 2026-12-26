package com.shop.payment.service;

import com.shop.notification.service.NotificationService;
import com.shop.notification.domain.Recipient;
import com.shop.notification.domain.NotificationType;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.order.domain.OrderPaymentState;
import com.shop.delivery.service.ShipmentRequestService;
import com.shop.order.service.OrderPaymentSupport;
import com.shop.payment.PaymentPolicy;
import com.shop.payment.domain.*;
import com.shop.payment.mapper.PaymentMapper;
import com.shop.payment.pg.PgCancel;
import com.shop.payment.pg.PgClient;
import com.shop.payment.pg.PgDeclinedException;
import com.shop.payment.pg.PgPayment;
import com.shop.payment.pg.PgUnknownResultException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 회원 주문 결제: 시작·승인·결제창 실패 (IM-53 B~IM-61 A).
 * <ul>
 *   <li>시작: 주문 행 잠금 → 요청 키(3-4 A) → 주문 결제 대기·기한 → 진행 중 결제 없음 → 시도 상한(9-2 A) → 라우팅 행(1-5 A) →
 *       같은 주문의 준비·인증 완료 행을 "새 시도로 대체" 만료(PYC-21 A) → 결제 행 "준비"(2-1 A).</li>
 *   <li>승인 T1: 주문 행 → 결제 행 → 처리 정보 잠금, 인증 기록, 금액 검증(3-3 A), 승인 제한 시간(3-4 A), 주문 기한(OC-258 A), 이미 결제된 주문(PYC-26 A),
 *       승인 요청 일시 조건부 UPDATE로 선점(3-4 A) 뒤 커밋. PG 호출은 트랜잭션 밖(3-6 A). T2: 같은 순서로 잠그고 결과를 반영,
 *       승인이면 같은 트랜잭션에서 주문·주문 상품·재고 할당(IM-58 A), 응답이 없으면 결과 불명(3-7 A).</li>
 *   <li>마지막 허용 시도(차수 = 시도 상한)가 실패·만료로 끝나면 같은 트랜잭션에서 주문을 만료한다(주문 OC-246 A).</li>
 * </ul>
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final Pattern REQUEST_KEY = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    /** 결과 확정 경로 BROWSER_RETURN·SYNC_RESPONSE로 둘 수 있는 실패 사유 (CK_PAY_PAYMENT_BROWSER_RETURN, CK_PAY_PAYMENT_FAILURE_REASON_BY_STATUS) */
    /** PG가 "취소됨, 남은 금액 0원"이라고 답함. 고객에게 남은 청구가 없다고 말해도 되는 유일한 근거 (PYC-242) */
    static final String CANCELED_NO_BALANCE = "CANCELED_NO_BALANCE";
    /** 전액 취소됐다고 했다가 다르게 답함. 자동으로는 정하지 않고, 담당자가 PG에 확인한 뒤 다시 조회하면 그때의 답을 따른다 (PYC-243) */
    static final String CANCELED_CONTRADICTED = "CANCELED_CONTRADICTED";
    static final Set<String> PG_FAILURE_REASONS =
            Set.of("USER_ABORTED", "PG_DECLINED", "AUTHENTICATION_FAILED", "SAVED_CARD_INVALID", "CARRIER_LIMIT_EXCEEDED", "PG_ERROR", "OTHER");
    /** 토스 결제창 이탈 코드 */
    private static final Set<String> USER_ABORT_CODES = Set.of("PAY_PROCESS_CANCELED", "USER_CANCEL");

    private final PaymentMapper mapper;
    private final OrderPaymentSupport orders;
    private final ShipmentRequestService shipmentRequests;
    private final RefundRequestService refunds;
    private final com.shop.order.service.ResaleCheckService resale;
    private final com.shop.member.eligibility.EmployeeOrderGuard employees;
    private final com.shop.order.service.OrderHoldService holds;
    private final NotificationService notifications;
    private final com.shop.product.service.ProductOrderService products;
    private final PaymentFailureGuard guard;
    private final com.shop.member.sanction.SanctionGuard sanctions;
    private final List<PgClient> pgClients;
    private final PaymentPolicy props;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final com.shop.delivery.service.DeliveryAreas areas;

    public PaymentService(PaymentMapper mapper, OrderPaymentSupport orders, ShipmentRequestService shipmentRequests, RefundRequestService refunds,
                          List<PgClient> pgClients, PaymentPolicy props, PlatformTransactionManager tm, Clock clock, NotificationService notifications,
                          com.shop.product.service.ProductOrderService products,
                          com.shop.order.service.ResaleCheckService resale, com.shop.member.eligibility.EmployeeOrderGuard employees, com.shop.order.service.OrderHoldService holds, PaymentFailureGuard guard, com.shop.delivery.service.DeliveryAreas areas,
                          com.shop.member.sanction.SanctionGuard sanctions) {
        this.sanctions = sanctions;
        this.areas = areas;
        this.guard = guard;
        this.resale = resale;
        this.employees = employees;
        this.holds = holds;
        this.notifications = notifications;
        this.products = products;
        this.mapper = mapper;
        this.orders = orders;
        this.shipmentRequests = shipmentRequests;
        this.refunds = refunds;
        this.pgClients = pgClients;
        this.props = props;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    public record StartResult(String paymentNo, boolean created) {}

    LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    // ================================================================ 시작

    public StartResult start(long memberId, String orderNo, SalesChannel channel, String requestKey, String requestIp, PaymentStartRequest req) {
        if (requestKey == null || !REQUEST_KEY.matcher(requestKey).matches())
            throw new BusinessException(ErrorCode.PAYMENT_REQUEST_KEY_REQUIRED, "결제 요청 키 헤더 Idempotency-Key(영문·숫자·-·_ 8~64자)가 필요합니다.");
        boolean easy = "EASY_PAY".equals(req.paymentMethodCd());
        if (easy != (req.easyPayProviderCd() != null))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "간편결제는 제공사를 함께 고르고, 카드는 제공사를 비웁니다.");
        return ActorContext.callAs(Actor.member(memberId), () -> tx.execute(s -> {
            LocalDateTime now = now();
            OrderPaymentState o = orders.lockByNo(orderNo);
            if (o == null || !Objects.equals(o.memberId, memberId))
                throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다.");
            PaymentRow existing = mapper.findByRequestKey(requestKey);
            if (existing != null) {
                if (existing.orderId == o.orderId && "ORDER".equals(existing.paymentPurposeCd)) return new StartResult(existing.paymentNo, false);
                throw keyReused();
            }
            sanctions.require(memberId, com.shop.member.sanction.SanctionRules.Type.PAYMENT);   // 결제 제한 (2차 제재). 이미 시작한 결제의 승인은 막지 않는다
            if (!"PAYMENT_PENDING".equals(o.orderStatusCd))
                throw new BusinessException(ErrorCode.ORDER_NOT_PAYABLE, "결제할 수 없는 주문입니다. (" + o.orderStatusCd + ")");
            employees.requirePayable(o.orderId);   // 거짓 인증이나 강제 취소로 끝난 임직원의 할인 주문 (C-335 조건부 A)
            if (req.expectedPaymentAmt() != null && req.expectedPaymentAmt() != o.paymentAmt)
                throw new BusinessException(ErrorCode.ORDER_AMOUNT_CHANGED, "화면에 보인 금액과 주문 금액이 다릅니다. 다시 확인하세요.", java.util.Map.of("paymentAmt", o.paymentAmt));
            // 기한은 주문 일시 + 고른 수단의 기한 (구현 IM-963 A). 거부하면 주문의 기한은 그대로라 기한이 더 긴 다른 수단은 고를 수 있다
            LocalDateTime due = orders.paymentDueAt(o, req.paymentMethodCd());
            if (!now.isBefore(due))
                throw new BusinessException(ErrorCode.ORDER_NOT_PAYABLE, "결제 기한이 지난 주문입니다.");
            orders.requireDeliverable(o.orderId, areas);   // 막기 전에 만든 결제 대기 주문도 여기서 멈춘다 (구현 IM-993)
            products.requirePayable(orders.lines(o.orderId), o.orderedAt, now);   // 주문 뒤 바뀐 판매 조건, 한도, 사본 (구현 IM-268 A, STB-69)

            List<PaymentRow> ps = mapper.lockOrderPayments(o.orderId);
            if (ps.stream().anyMatch(PaymentService::inProgress))
                throw new BusinessException(ErrorCode.PAYMENT_IN_PROGRESS, "결제 결과를 확인하고 있습니다. 잠시 뒤 주문 내역에서 확인하세요.");
            int sn = ps.stream().mapToInt(p -> p.paymentSn).max().orElse(0) + 1;
            if (sn > props.orderAttemptMax())
                throw new BusinessException(ErrorCode.PAYMENT_ATTEMPT_LIMIT_EXCEEDED, "이 주문의 결제 시도 횟수를 넘었습니다.");
            com.shop.order.domain.PaymentCondition cond = orders.paymentCondition(o.orderId);
            if (cond != null) {   // 결제 수단 할인을 받은 주문 (PYC-254 A)
                if (!cond.choice().allowsStart(req.paymentMethodCd(), req.easyPayProviderCd()))
                    throw new BusinessException(ErrorCode.PAYMENT_METHOD_NOT_ALLOWED, "이 주문은 \"" + cond.discountNm + "\" 할인을 받아 정해진 결제 수단으로만 낼 수 있습니다. 다른 수단으로 내려면 주문을 취소하고 다시 주문하세요.",
                            java.util.Map.of("paymentCondition", cond));
                String canceling = mapper.findCancelingMismatch(o.orderId);
                if (canceling != null)
                    throw new BusinessException(ErrorCode.PAYMENT_CANCEL_UNCONFIRMED, "앞서 낸 결제를 취소하고 있습니다. 취소가 확인되면 다시 결제할 수 있습니다.", java.util.Map.of("paymentNo", canceling));
            }
            guard.checkStart(memberId, ip(requestIp), now);   // 회원·IP 반복 실패 (9-2 A)
            PgRouting route = mapper.findRouting(now, req.paymentMethodCd(), req.easyPayProviderCd());
            if (route == null)
                throw new BusinessException(ErrorCode.PG_ROUTING_NOT_FOUND, "지금 이 결제 수단을 쓸 수 없습니다.");

            orders.changePaymentDue(o, due, now);

            // 진행 중인 시도는 주문마다 최신 1개: 이전 준비·인증 완료(승인 요청 전) 행을 만료 (PYC-21 A, 입금 대기는 이번 범위 밖)
            for (PaymentRow p : ps) {
                if (!("READY".equals(p.paymentStatusCd) || ("AUTHENTICATED".equals(p.paymentStatusCd) && p.approvalRequestedAt == null))) continue;
                expireRow(p, "REPLACED_BY_NEW_ATTEMPT", now);
                write(p);
            }

            PaymentRow p = new PaymentRow();
            p.orderId = o.orderId;
            p.paymentSn = sn;
            p.paymentNo = o.orderNo + String.format("%03d", sn);
            p.paymentRequestKeyVal = requestKey;
            p.memberId = memberId;
            p.paymentMethodCd = req.paymentMethodCd();
            p.requestAmt = o.paymentAmt;   // 요청 금액 = 주문 PG 결제 금액 (2-7 A)
            p.taxableSupplyAmt = o.pgTaxableAmt - o.pgVatAmt;
            p.vatAmt = o.pgVatAmt;
            p.taxExemptAmt = o.pgTaxExemptAmt;
            p.pgCd = route.pgCd;
            p.salesChannelCd = channel.name();
            p.paymentRequestIp = ip(requestIp);
            try {
                mapper.insertPayment(p);
            } catch (DuplicateKeyException e) {
                if (String.valueOf(e.getMostSpecificCause().getMessage()).contains("UK_PAY_PAYMENT_PAYMENT_REQUEST_KEY_VAL")) throw keyReused();
                throw e;
            }
            PaymentProcessingRow pr = new PaymentProcessingRow();
            pr.paymentId = p.paymentId;
            pr.pgEnvironmentCd = pg(p.pgCd).environmentCode();
            pr.easyPayProviderCd = req.easyPayProviderCd();
            pr.pgMidVal = route.pgMidVal;
            pr.midPurposeCd = route.midPurposeCd;
            pr.merchantDisplayNm = route.merchantDisplayNm;
            mapper.insertProcessing(pr);
            return new StartResult(p.paymentNo, true);
        }));
    }

    // ================================================================ 승인

    private enum Step { CALL_PG, DONE }

    public PaymentView confirm(long memberId, String paymentNo, PaymentConfirmRequest req) {
        PaymentRow p0 = owned(memberId, paymentNo);
        return ActorContext.callAs(Actor.member(memberId), () -> {
            String card = cardIdentifier(p0, req);   // PG 호출이라 트랜잭션 밖에서 (IM-876 A)
            String issuer = cardIssuer(p0, req);
            Step step = tx.execute(s -> claim(p0, req, card, issuer));
            if (step == Step.CALL_PG) {
                Outcome out;
                try {
                    out = new Outcome(own(pg(p0.pgCd, p0.paymentNo).confirm(p0.pgCd, req.paymentKey(), p0.paymentNo, req.amount()), p0.paymentNo), null, null);
                } catch (PgDeclinedException e) {
                    out = new Outcome(null, e, null);
                } catch (PgUnknownResultException e) {
                    out = new Outcome(null, null, e);
                } catch (RuntimeException e) {
                    log.warn("PG 승인 호출 오류, 결과 불명으로 둠: payment={}", p0.paymentNo, e);
                    out = new Outcome(null, null, new PgUnknownResultException(e.getClass().getSimpleName()));
                }
                Outcome result = out;
                // PG 승인 뒤 반영: 교착·잠금 대기 초과면 같은 결과로 T2만 다시 (PG는 다시 부르지 않음, 이미 반영됐으면 apply가 아무것도 안 함, 구현 IM-973 A).
                // 끝내 실패하면 결제는 승인 요청 중으로 남고 결과 불명 조회 배치·웹훅이 나중에 반영한다
                com.shop.common.persistence.LockConflictRetry.run("결제 승인 반영 " + p0.paymentNo, () -> tx.executeWithoutResult(s -> apply(p0, result)));
            }
            return seen(paymentNo);
        });
    }

    private record Outcome(PgPayment approved, PgDeclinedException declined, PgUnknownResultException unknown) {}

    /** T1: 인증 기록·검증·승인 요청 선점. PG를 불러도 되면 CALL_PG */
    private Step claim(PaymentRow p0, PaymentConfirmRequest req, String card, String issuer) {
        guard.lockForClaim(p0.memberId, card);   // 행 잠금보다 먼저
        LocalDateTime now = now();
        OrderPaymentState o = orders.lockById(p0.orderId);
        List<PaymentRow> ps = mapper.lockOrderPayments(o.orderId);
        PaymentRow p = pick(ps, p0.paymentId);
        PaymentProcessingRow pr = mapper.lockProcessing(p.paymentId);

        if ("READY".equals(p.paymentStatusCd)) {
            if (!pg(p.pgCd, p.paymentNo).environmentCode().equals(pr.pgEnvironmentCd))
                throw new BusinessException(ErrorCode.PG_ROUTING_NOT_FOUND, "결제를 시작한 때와 결제사 연결이 다릅니다.");
            p.expectStatus = "READY";
            p.authenticatedAmt = req.amount();
            p.pgTransactionNo = req.paymentKey();
            pr.authenticatedAt = now;
            if (req.amount() != p.requestAmt) {   // 인증 금액 ≠ 요청 금액 = 주문 결제 금액 (3-3 A)
                failRow(p, "AMOUNT_MISMATCH", "INTERNAL_DECISION", now);
                finish(o, p, pr, now);
                return Step.DONE;
            }
            p.paymentStatusCd = "AUTHENTICATED";
        } else if ("AUTHENTICATED".equals(p.paymentStatusCd) && p.approvalRequestedAt == null) {
            p.expectStatus = "AUTHENTICATED";
            if (!req.paymentKey().equals(p.pgTransactionNo) || !Objects.equals(req.amount(), p.authenticatedAmt))
                throw new BusinessException(ErrorCode.PAYMENT_CONFIRM_MISMATCH, "이미 받은 인증 결과와 결제 키·금액이 다릅니다.");
        } else {
            return Step.DONE;   // 승인 요청 중이거나 이미 끝남: 지금 상태를 돌려준다
        }

        // 인증 뒤 PG 승인 제한 시간 (3-4 A)
        if (!now.isBefore(pr.authenticatedAt.plus(props.pgApprovalTimeLimit()))) {
            expireRow(p, "APPROVAL_TIME_LIMIT_PASSED", now);
            finish(o, p, pr, now);
            return Step.DONE;
        }
        // 주문 결제 기한 (주문 OC-258 A): 지났으면 PG를 부르지 않고 주문과 결제를 만료 (만료 배치와 같은 처리)
        if (!"PAYMENT_PENDING".equals(o.orderStatusCd) || !now.isBefore(o.paymentDueAt)) {
            expireRow(p, "ORDER_EXPIRED", now);
            write(p);
            mapper.updateProcessing(pr);
            if ("PAYMENT_PENDING".equals(o.orderStatusCd)) orders.expire(o, "PAYMENT_TIMEOUT", null, now);
            return Step.DONE;
        }
        // 이미 결제된 주문 (PYC-26 A)
        if (ps.stream().anyMatch(x -> x.paymentId.longValue() != p.paymentId && inProgress(x))) {
            failRow(p, "DUPLICATE_PAYMENT", "INTERNAL_DECISION", now);
            finish(o, p, pr, now);
            return Step.DONE;
        }
        // 승인 전에 할인 조건과 다른 카드인 것을 알았다: PG에 승인을 요청하지 않는다 (PYC-254 A). 모르면 승인 응답으로 확인한다
        String company = issuer == null ? null : mapper.findCodeMapping(p.pgCd, "CARD_COMPANY", issuer);
        com.shop.order.domain.PaymentCondition cond = issuer == null ? null : orders.paymentCondition(o.orderId);   // 우리 카드사로 바꿀 수 없는 코드도 맞는 것으로 보지 않는다
        if (cond != null && cond.cardCompanyCd != null && !cond.cardCompanyCd.equals(company)) {
            failRow(p, "PAYMENT_METHOD_MISMATCH", "INTERNAL_DECISION", now);
            finish(o, p, pr, now);
            return Step.DONE;
        }
        // 카드별·회원별·IP별 반복 실패 (9-2 A, IM-876 A). 카드 식별 값은 실패해도 남아야 다음 시도를 셀 수 있다
        if (card != null) {
            PaymentMethodDetailRow d = new PaymentMethodDetailRow();
            d.paymentId = p.paymentId;
            d.pgCardIdentifierVal = card;
            mapper.insertMethodDetail(d);
        }
        if (guard.checkClaim(p, card, now) == PaymentFailureGuard.Verdict.CARD_BLOCKED) {
            failRow(p, "ATTEMPT_LIMIT_EXCEEDED", "INTERNAL_DECISION", now);
            finish(o, p, pr, now);
            return Step.DONE;
        }
        // 승인 요청 일시 선점: 1행을 바꾼 요청만 PG를 부른다 (3-4 A)
        p.approvalRequestedAt = now;
        if (write(p) == 0) return Step.DONE;
        mapper.updateProcessing(pr);
        return Step.CALL_PG;
    }

    /** T2: PG 결과 반영 */
    private void apply(PaymentRow p0, Outcome out) {
        LocalDateTime now = now();
        OrderPaymentState o = orders.lockById(p0.orderId);
        PaymentRow p = pick(mapper.lockOrderPayments(o.orderId), p0.paymentId);
        PaymentProcessingRow pr = mapper.lockProcessing(p.paymentId);
        if (!"AUTHENTICATED".equals(p.paymentStatusCd) || p.approvalRequestedAt == null) {
            // 다른 경로가 먼저 정했다. 그래도 PG가 승인했으면 버리지 않는다: 이미 실패·만료면 늦은 승인으로 받아 전액 자동 취소하고, 결과 불명이면 승인으로 (STB-105)
            if (out.approved() != null) applyPgResult(o, mapper.lockOrderPayments(o.orderId), p, pr, out.approved(), "SYNC_RESPONSE", now);
            return;
        }
        p.expectStatus = "AUTHENTICATED";
        p.expectApprovalRequested = true;

        if (out.unknown() != null) {
            p.paymentStatusCd = "UNKNOWN";
            p.unknownOccurredAt = now;
            p.nextInquiryAt = now;   // 조회 배치(5단계)가 바로 집도록. 조회 간격 정책값은 그 배치에서
            write(p);
            return;
        }
        if (out.declined() != null) {
            PgDeclinedException e = out.declined();
            String mapped = mapper.findCodeMapping(p.pgCd, "PAYMENT_FAILURE_REASON", e.code());
            failRow(p, mapped != null && PG_FAILURE_REASONS.contains(mapped) ? mapped : "PG_ERROR", "SYNC_RESPONSE", now);
            pr.pgResultCodeRawVal = cut(e.code(), 50);
            pr.pgResultMessageCn = cut(e.getMessage(), 334);
            finish(o, p, pr, now);
            return;
        }
        approve(o, p, pr, out.approved(), now, "SYNC_RESPONSE", null);
    }

    /**
     * PG 조회 결과 적용 (3-5 C: 동기 응답·웹훅·조회 배치가 같은 적용을 거친다, IM-71 B). 호출자가 주문 행 → 결제 행 → 처리 정보를 잠근 뒤 부른다.
     * <ul>
     *   <li>PG 승인(DONE): 승인 반영. 실패·만료 행이면 이상 승인(이전 사유·일시·확정 경로 유지, 3-8 A·PYC-47 B), 주문이 결제 대기가 아니거나
     *       다른 진행 중 결제가 있어도 이상 승인. 같은 트랜잭션에서 자동 전액 취소 환불 요청을 만든다 (IM-71 B, IM-92 A).</li>
     *   <li>거래 없음(r = null)·PG 중단·만료(ABORTED, EXPIRED): 결과 불명이나 승인 요청 중인 인증 완료 행만 실패로 (3-7 A).
     *       승인을 요청한 지 정책값(2분)이 지나지 않았으면 거래 없음은 쓰지 않는다.</li>
     *   <li>PG 취소됨(CANCELED): 승인과 전액 취소가 모두 확인되면 각각 적고, 아니면 원래 상태와 확인할 수 없는 항목만 남긴다 (PYC-242).</li>
     *   <li>그 밖의 PG 상태: 바꾸지 않고 PG 상태 값만 남긴다.</li>
     * </ul>
     *
     * @return 결제 행을 바꿨으면 true
     */
    boolean applyPgResult(OrderPaymentState o, List<PaymentRow> ps, PaymentRow p, PaymentProcessingRow pr, PgPayment r, String route, LocalDateTime now) {
        String st = p.paymentStatusCd;
        boolean requested = p.approvalRequestedAt != null;
        p.expectStatus = st;
        p.expectApprovalRequested = requested;
        if ("UNKNOWN".equals(st) && CANCELED_CONTRADICTED.equals(pr.pgResultCodeRawVal)) {
            // 답이 엇갈린 결제는 다음 답이 무엇이든 자동으로 정하지 않는다. 담당자가 다시 조회하면 이 표시를 지우고 들어온다 (PYC-243)
            p.expectStatus = null;
            return false;
        }
        if ("UNKNOWN".equals(st) && CANCELED_NO_BALANCE.equals(pr.pgResultCodeRawVal) && (r == null || !"CANCELED".equals(r.status()))) {
            // 전액 취소됐다고 했던 결제를 PG가 이제 다르게 답함: 어느 쪽도 믿고 정하지 않는다. 담당자가 끝낸 확인도 다시 연다 (PYC-243 조건부 A)
            p.expectStatus = null;
            pr.pgResultCodeRawVal = CANCELED_CONTRADICTED;
            if (r != null) pr.pgPaymentStatusRawVal = cut(r.status(), 30);
            manual(pr, "STATUS_MISMATCH", "PG가 전액 취소됐다고 답했다가 이제 " + (r == null ? "거래 없음" : r.status()) + "이라고 답함. 어느 쪽인지 PG에 확인 필요");
            mapper.updateProcessing(pr);
            return false;
        }
        if (r != null && "DONE".equals(r.status())) {
            if ("APPROVED".equals(st)) {
                p.expectStatus = null;
                return false;
            }
            String abnormal = null;
            if ("FAILED".equals(st) || "EXPIRED".equals(st)) abnormal = "LATE";
            else if (!"PAYMENT_PENDING".equals(o.orderStatusCd)) abnormal = "ORDER_EXPIRED";
            else if (ps.stream().anyMatch(x -> x.paymentId.longValue() != p.paymentId && inProgress(x))) abnormal = "DUPLICATE_PAYMENT";
            approve(o, p, pr, r, now, route, abnormal);
            return true;
        }
        boolean open = "UNKNOWN".equals(st) || ("AUTHENTICATED".equals(st) && requested);
        if (r != null) pr.pgPaymentStatusRawVal = cut(r.status(), 30);
        if (open && r != null && "CANCELED".equals(r.status())) return canceledAtPg(o, p, pr, r, route, now);
        if (!open || (r != null && !Set.of("ABORTED", "EXPIRED").contains(r.status()))) {
            p.expectStatus = null;
            if (r != null) mapper.updateProcessing(pr);
            return false;
        }
        if (r == null && requested && p.approvalRequestedAt.isAfter(now.minus(props.approvalPendingTimeout()))) {
            p.expectStatus = null;   // 승인 요청이 아직 PG로 가는 중일 수 있다: 방금 보낸 요청의 "거래 없음"은 증거가 아니다 (STB-105)
            return false;
        }
        failRow(p, r == null ? "PG_ERROR" : "PG_DECLINED", route, now);
        p.nextInquiryAt = null;
        pr.pgResultCodeRawVal = r == null ? "NOT_FOUND_PAYMENT" : cut(r.status(), 50);
        finish(o, p, pr, now);
        return true;
    }

    /**
     * 우리가 승인을 기록하지 못한 결제에 PG가 "취소됨"이라고 답함 (PYC-242 조건부 B, 2026-12-25). 우리는 취소를 보낸 적이 없으므로 PG 관리자 화면 등에서 취소된 것이다.
     * <ul>
     *   <li>승인과 전액 취소를 PG의 답으로 모두 확인하면 각각 적는다: 받아들이지 않은 승인 + 완료된 환불(사유 PG_CONSOLE_CANCEL). PG에 취소를 다시 보내지 않고 주문도 결제 완료로 바꾸지 않는다.</li>
     *   <li>하나라도 확인되지 않으면 지어내지 않는다. 결제는 그대로 두고 PG 원래 상태와 확인할 수 없는 항목을 남긴다. 남은 금액이 0원이라는 답일 때만 0원이라고 적는다.</li>
     * </ul>
     * 카드 정보가 없는 것은 적지 않을 뿐 승인과 취소의 증거에는 넣지 않는다.
     */
    private boolean canceledAtPg(OrderPaymentState o, PaymentRow p, PaymentProcessingRow pr, PgPayment r, String route, LocalDateTime now) {
        long approvedAmt = r.discountAmount() == null ? r.totalAmount() : r.discountAmount();
        if (r.easyPay() != null) approvedAmt -= r.easyPay().discountAmount();
        List<String> missing = new java.util.ArrayList<>();
        if (r.approvedAt() == null) missing.add("승인 시각");
        if (r.paymentKey() == null || r.paymentKey().isBlank()) missing.add("거래번호");
        if (r.totalAmount() <= 0 || approvedAmt <= 0) missing.add("승인 금액");
        List<PgCancel> cs = r.cancels() == null ? List.of() : r.cancels();
        if (cs.isEmpty() || cs.stream().anyMatch(c -> !c.done() || c.canceledAt() == null || c.transactionKey() == null || c.transactionKey().isBlank() || c.cancelAmount() <= 0)) missing.add("취소 내역");
        else if (cs.stream().mapToLong(PgCancel::cancelAmount).sum() != approvedAmt) missing.add("취소 금액 합계");
        else if (r.approvedAt() != null && cs.stream().anyMatch(c -> c.canceledAt().isBefore(r.approvedAt()))) missing.add("승인과 취소의 앞뒤");
        if (r.balanceAmount() != 0) missing.add("남은 금액 0원");
        if (!missing.isEmpty()) {
            p.expectStatus = null;
            // 담당자가 같은 증빙으로 이미 끝낸 확인은 다시 열지 않는다. 증빙이 달라지면(남은 금액이 생김 등) 다시 연다 (PYC-243 조건부 A)
            if (r.balanceAmount() == 0 && canceledCheckClosed(pr)) return false;
            pr.pgPaymentStatusRawVal = r.status();
            pr.pgResultCodeRawVal = r.balanceAmount() == 0 ? CANCELED_NO_BALANCE : "CANCELED_BALANCE_REMAINS";
            manual(pr, "STATUS_MISMATCH", "PG 취소됨, 남은 금액 " + r.balanceAmount() + "원. 확인 불가: " + String.join(", ", missing));
            mapper.updateProcessing(pr);
            return false;
        }
        boolean amountMismatch = r.totalAmount() != p.requestAmt;
        p.paymentStatusCd = "APPROVED";
        p.approvedAmt = approvedAmt;
        p.cardIssuerInstantDiscountAmt = r.discountAmount() == null ? 0 : r.totalAmount() - r.discountAmount();
        p.easyPayProviderInstantDiscountAmt = r.easyPay() == null ? 0 : r.easyPay().discountAmount();
        p.approvedAt = local(r.approvedAt());
        p.pgTransactionNo = r.paymentKey();
        p.pgBalanceAmt = r.balanceAmount();
        p.pgPartialCancelableYn = r.isPartialCancelable() == null ? null : r.isPartialCancelable() ? "Y" : "N";
        p.resultConfirmRouteCd = route;
        p.resultConfirmedAt = now;
        p.nextInquiryAt = null;
        p.abnormalApprovalYn = "Y";
        p.paymentFailureReasonCd = amountMismatch ? "AMOUNT_MISMATCH" : "OTHER";
        pr.pgPaymentStatusRawVal = r.status();
        pr.pgResultCodeRawVal = CANCELED_NO_BALANCE;
        pr.pgReceiptUrl = cut(r.receiptUrl(), 500);
        pr.resultConfirmReasonCn = "PG가 승인 뒤 전액 취소됐다고 답함(" + route + "). 승인과 취소를 각각 기록. 승인 거래 키는 확인 불가";
        if (pr.manualCheckRequiredYn != null && "Y".equals(pr.manualCheckRequiredYn) && pr.manualCheckResolvedAt == null)
            pr.resultConfirmReasonCn += ". 열린 예외는 담당자가 확인";
        PaymentMethodDetailRow d = new PaymentMethodDetailRow();
        d.paymentId = p.paymentId;
        if (r.easyPay() != null) {
            long cash = Math.min(r.easyPay().amount(), p.approvedAmt);
            pr.pgEasyPayProviderRawVal = cut(r.easyPay().provider(), 10);
            pr.easyPayInnerCashAmt = cash;
            pr.easyPayInnerCardAmt = p.approvedAmt - cash;
            pr.easyPayInnerMethodCd = cash == 0 ? "CARD" : cash == p.approvedAmt ? "MONEY" : "MIXED";
            d.paymentAuthenticationProviderCd = "EASY_PAY_PROVIDER";
        }
        pr.cashReceiptTargetAmt = 0;   // 전액 취소돼 발급할 금액이 없다
        if (r.card() != null) card(p, pr, d, r.card());
        write(p);
        mapper.updateProcessing(pr);
        mapper.insertMethodDetail(d);
        refunds.importPgCancels(o.orderId, p.paymentId, p.approvedAmt, p.approvedAt.toLocalDate(), cs.stream()
                .map(c -> new RefundRequestService.PgCanceled(c.transactionKey(), c.cancelAmount(), local(c.canceledAt()), c.cardDiscountAmount(), c.easyPayDiscountAmount(), c.receiptUrl())).toList(), now);
        return true;
    }

    /** 결제 상태는 결과 불명 그대로지만, 담당자가 PG의 전액 취소 답을 확인하고 확인 일을 끝냈는가 (PYC-243 조건부 A) */
    static boolean canceledCheckClosed(PaymentProcessingRow pr) {
        return CANCELED_NO_BALANCE.equals(pr.pgResultCodeRawVal) && "Y".equals(pr.manualCheckRequiredYn) && pr.manualCheckResolvedAt != null;
    }

    private LocalDateTime local(java.time.OffsetDateTime at) {
        return at.atZoneSameInstant(clock.getZone()).toLocalDateTime().truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * 승인 반영. abnormalReason이 있으면 이상 승인: LATE = 실패·만료 뒤 승인(이전 사유 유지), 그 밖은 그 값을 실패 사유로.
     * route = 결과 확정 경로 (SYNC_RESPONSE, PG_INQUIRY, WEBHOOK)
     */
    private void approve(OrderPaymentState o, PaymentRow p, PaymentProcessingRow pr, PgPayment r, LocalDateTime now, String route, String abnormalReason) {
        pr.pgPaymentStatusRawVal = cut(r.status(), 30);
        if (!"DONE".equals(r.status())) {
            // 카드·간편결제 승인 응답은 DONE이어야 한다. 아니면 결과 불명으로 두고 운영자가 확인 (PG 상태 불일치)
            p.paymentStatusCd = "UNKNOWN";
            p.unknownOccurredAt = now;
            p.nextInquiryAt = now;
            manual(pr, "STATUS_MISMATCH", "승인 응답 상태 " + r.status());
            write(p);
            mapper.updateProcessing(pr);
            return;
        }
        String prevRoute = p.resultConfirmRouteCd;
        boolean late = "LATE".equals(abnormalReason);
        long cardDiscount = r.discountAmount() == null ? 0 : r.totalAmount() - r.discountAmount();   // 토스 discount.amount = 할인 뒤 금액 (PYC-174 A)
        long easyDiscount = r.easyPay() == null ? 0 : r.easyPay().discountAmount();
        p.paymentStatusCd = "APPROVED";
        p.approvedAmt = r.totalAmount() - cardDiscount - easyDiscount;
        p.cardIssuerInstantDiscountAmt = cardDiscount;
        p.easyPayProviderInstantDiscountAmt = easyDiscount;
        p.approvedAt = r.approvedAt() == null ? now
                : r.approvedAt().atZoneSameInstant(clock.getZone()).toLocalDateTime().truncatedTo(ChronoUnit.MICROS);
        p.pgTransactionNo = r.paymentKey();
        p.pgBalanceAmt = r.balanceAmount();
        p.pgPartialCancelableYn = r.isPartialCancelable() == null ? null : r.isPartialCancelable() ? "Y" : "N";
        p.resultConfirmRouteCd = route;
        p.resultConfirmedAt = now;
        p.nextInquiryAt = null;
        pr.pgApprovalTransactionNo = cut(r.lastTransactionKey(), 100);
        pr.pgReceiptUrl = cut(r.receiptUrl(), 500);

        boolean amountMismatch = r.totalAmount() != p.requestAmt;
        // 할인 조건과 실제로 낸 수단을 PG가 준 값으로 견준다. 다르면 주문을 확정하지 않고 전액 취소한다 (PYC-254 A)
        if (!amountMismatch && abnormalReason == null && !paidAsPromised(orders.paymentCondition(o.orderId), p, pr, r)) abnormalReason = "PAYMENT_METHOD_MISMATCH";
        if (r.easyPay() != null) {
            p.paymentMethodCd = "EASY_PAY";
            pr.easyPayProviderCd = easyPayProviderCode(p.pgCd, r.easyPay().provider());
        } else if ("카드".equals(r.method())) {
            p.paymentMethodCd = "CARD";
            pr.easyPayProviderCd = null;
        }
        boolean abnormal = amountMismatch || abnormalReason != null;
        if (late) {
            // 만료·실패 뒤 승인 (3-8 A): 이전 사유·일시는 두고 이전 확정 경로를 옮긴다 (PYC-47 B)
            p.abnormalApprovalYn = "Y";
            p.beforeAbnormalApprovalResultConfirmRouteCd = prevRoute;
            pr.resultConfirmReasonCn = cut("만료·실패 뒤 PG 승인 확인(" + route + "), 자동 전액 취소", 167);
        } else if (abnormal) {
            // 승인 뒤 금액 불일치(3-3 A) 또는 결제 대기가 아닌 주문·다른 진행 중 결제의 승인. 같은 트랜잭션에서 자동 전액 취소 환불 요청을 만들고
            // 주문은 결제 완료로 바꾸지 않는다. 예외 수동 처리 표시는 하지 않는다 (IM-92 A)
            p.abnormalApprovalYn = "Y";
            p.paymentFailureReasonCd = amountMismatch ? "AMOUNT_MISMATCH" : abnormalReason;
            pr.resultConfirmReasonCn = cut(amountMismatch ? "승인 금액 불일치(요청 " + p.requestAmt + ", PG " + r.totalAmount() + "), 자동 전액 취소"
                    : "PAYMENT_METHOD_MISMATCH".equals(abnormalReason) ? "할인 조건과 다른 결제 수단으로 승인됨, 자동 전액 취소"
                    : "주문 " + o.orderStatusCd + " 상태에서 PG 승인 확인(" + abnormalReason + "), 자동 전액 취소", 167);
        } else if (r.balanceAmount() != p.approvedAmt) {
            manual(pr, "STATUS_MISMATCH", "PG 남은 결제 금액 " + r.balanceAmount() + " ≠ 승인 금액 " + p.approvedAmt);   // PYC-72 A
        }

        PaymentMethodDetailRow d = new PaymentMethodDetailRow();
        d.paymentId = p.paymentId;
        if (r.easyPay() != null) {
            long cash = Math.min(r.easyPay().amount(), p.approvedAmt);
            pr.pgEasyPayProviderRawVal = cut(r.easyPay().provider(), 10);
            pr.easyPayInnerCashAmt = cash;
            pr.easyPayInnerCardAmt = p.approvedAmt - cash;
            pr.easyPayInnerMethodCd = cash == 0 ? "CARD" : cash == p.approvedAmt ? "MONEY" : "MIXED";
            pr.cashReceiptTargetAmt = cash;   // 간편결제는 앱에서 현금성으로 낸 금액 이하 (PYC-84 A)
            d.paymentAuthenticationProviderCd = "EASY_PAY_PROVIDER";
            d.paymentAuthenticationMethodCd = "EASY_PAY";
        } else {
            pr.cashReceiptTargetAmt = 0;      // 카드는 0 (6-2 A)
            d.paymentAuthenticationProviderCd = "ISSUER";
            d.paymentAuthenticationMethodCd = r.card() != null && r.card().authMethod() != null ? r.card().authMethod() : "APP_CARD";
        }
        if (r.card() != null) card(p, pr, d, r.card());

        write(p);
        mapper.updateProcessing(pr);
        mapper.insertMethodDetail(d);
        if (abnormal) {
            // 이상 승인 자동 전액 취소 (IM-92 A, 3-3 A, 3-8 A): 기산일 = 승인 일자, 커밋 뒤 처리기가 PG에 보낸다
            refunds.createAutoCancel(o.orderId, p.paymentId, p.approvedAmt, amountMismatch, p.approvedAt.toLocalDate(), now);
            abnormalNotice(o, p);
            return;
        }
        if ("PAYMENT_PENDING".equals(o.orderStatusCd)) {
            orders.markPaid(o, p.paymentId, now);
            shipmentRequests.createForPaidOrder(o.orderId, now);   // 결제 완료와 같은 트랜잭션에서 출고 요청 (IM-63 A, 주문 1-5 A)
            if (employees.affected(o.orderId)) holds.holdForEmployeeReview(o.orderId, "결제 결과를 기다리는 동안 임직원 자격이 끝남. 고객에게 알리고 정해 주세요");
            resale.holdIfSuspected(o.orderId);   // 재판매 의심이면 주문과 방금 만든 출고 요청을 함께 보류 (주문 8-3 A, 구현 IM-851 B)
        } else {   // 승인 요청 중인 주문은 만료하지 않으므로 오지 않는 경로. 오면 운영자가 확인
            manual(pr, "STATUS_MISMATCH", "승인됐으나 주문 상태 " + o.orderStatusCd);
            mapper.updateProcessing(pr);
        }
    }

    private String easyPayProviderCode(String pgCd, String provider) {
        return EasyPayProviderCodes.resolve(pgCd, provider,
                mapper.findCodeMapping(pgCd, "EASY_PAY_PROVIDER", provider));
    }

    /** PG가 알려 준 수단과 카드사가 할인 조건에 맞는가. 우리 코드로 바꿀 수 없는 값은 맞는 것으로 보지 않는다 */
    private boolean paidAsPromised(com.shop.order.domain.PaymentCondition c, PaymentRow p, PaymentProcessingRow pr, PgPayment r) {
        if (c == null) return true;
        if (!c.choice().allowsStart(p.paymentMethodCd, pr.easyPayProviderCd) || "EASY_PAY".equals(c.methodCd) != (r.easyPay() != null)) return false;
        if (c.easyPayProviderCd != null && !c.easyPayProviderCd.equals(easyPayProviderCode(p.pgCd, r.easyPay().provider()))) return false;
        return c.cardCompanyCd == null || r.card() != null && c.cardCompanyCd.equals(mapper.findCodeMapping(p.pgCd, "CARD_COMPANY", r.card().issuerCode()));
    }

    /**
     * 이상 승인 자동 취소 안내 (결제 3-8 A, 구현 IM-261 A): 자동 취소 환불 요청을 만드는 트랜잭션에서 1건, 키 PAY_ABNORMAL_APPROVAL_CANCELED:{결제 ID}.
     * 승인 금액 불일치 자동 취소도 같은 종류. 변수 주문번호·결제금액 (IM-263 A). 비회원 결제는 1차에 받는 사람 처리가 없어 보내지 않는다
     */
    private void abnormalNotice(OrderPaymentState o, PaymentRow p) {
        if (p.memberId == null) return;
        java.util.Map<String, String> vars = new java.util.LinkedHashMap<>();
        vars.put("주문번호", o.orderNo);
        vars.put("결제금액", String.format("%,d원", p.approvedAmt));
        notifications.request(NotificationType.PAY_ABNORMAL_APPROVAL_CANCELED, Recipient.member(p.memberId),
                NotificationType.PAY_ABNORMAL_APPROVAL_CANCELED.name() + ":" + p.paymentId, "PAY_PAYMENT", p.paymentId, vars);
    }

    /** 카드 상세. 카드사 코드는 PG 코드 대응으로 맞추고, 대응이 없으면 OTHER + 원래 값 + 예외 수동 처리 (PYC-185 A) */
    private void card(PaymentRow p, PaymentProcessingRow pr, PaymentMethodDetailRow d, PgPayment.Card c) {
        String issuer = mapper.findCodeMapping(p.pgCd, "CARD_COMPANY", c.issuerCode());
        String acquirer = c.acquirerCode() == null ? null : mapper.findCodeMapping(p.pgCd, "CARD_COMPANY", c.acquirerCode());
        d.cardCompanyCd = issuer != null ? issuer : "OTHER";
        d.cardAcquirerCd = c.acquirerCode() == null ? null : acquirer != null ? acquirer : "OTHER";
        d.pgCardCompanyRawVal = cut(c.issuerCode(), 20);
        boolean open = "Y".equals(pr.manualCheckRequiredYn) && pr.manualCheckResolvedAt == null;   // 아직 끝내지 않은 다른 예외는 덮지 않는다
        if (issuer == null && !open) manual(pr, "PG_CODE_UNMAPPED", "카드사 코드 " + c.issuerCode());
        d.maskedCardNo = cut(c.number(), 30);
        d.cardTypeCd = switch (String.valueOf(c.cardType())) { case "신용" -> "CREDIT"; case "체크" -> "CHECK"; case "기프트" -> "GIFT"; default -> null; };
        d.cardOwnerTypeCd = switch (String.valueOf(c.ownerType())) { case "개인" -> "PERSONAL"; case "법인" -> "CORPORATE"; default -> "UNKNOWN"; };
        d.cardApprovalNo = cut(c.approveNo(), 20);
        d.cardPointUsedYn = c.useCardPoint() ? "Y" : "N";
        d.installmentMonthCnt = c.installmentPlanMonths();
        boolean free = c.installmentPlanMonths() > 0 && c.isInterestFree();
        d.interestFreeTypeCd = free ? "FULL" : "NONE";
        d.interestFreeFunderCd = !free ? null : "MERCHANT".equals(c.interestPayer()) ? "MERCHANT" : "CARD_ISSUER";
    }

    // ================================================================ 결제창 실패·이탈

    public PaymentView fail(long memberId, String paymentNo, PaymentFailRequest req) {
        PaymentRow p0 = owned(memberId, paymentNo);
        return ActorContext.callAs(Actor.member(memberId), () -> {
            tx.executeWithoutResult(s -> {
                LocalDateTime now = now();
                OrderPaymentState o = orders.lockById(p0.orderId);
                PaymentRow p = pick(mapper.lockOrderPayments(o.orderId), p0.paymentId);
                PaymentProcessingRow pr = mapper.lockProcessing(p.paymentId);
                boolean open = "READY".equals(p.paymentStatusCd) || ("AUTHENTICATED".equals(p.paymentStatusCd) && p.approvalRequestedAt == null);
                if (!open) return;   // 이미 승인 요청을 보냈거나 끝난 결제는 브라우저 통지로 바꾸지 않는다
                p.expectStatus = p.paymentStatusCd;
                String reason;
                if (USER_ABORT_CODES.contains(req.code())) reason = "USER_ABORTED";
                else {
                    String mapped = mapper.findCodeMapping(p.pgCd, "PAYMENT_FAILURE_REASON", req.code());
                    reason = mapped != null && PG_FAILURE_REASONS.contains(mapped) ? mapped : "OTHER";
                }
                failRow(p, reason, "BROWSER_RETURN", now);
                pr.pgResultCodeRawVal = cut(req.code(), 50);
                pr.pgResultMessageCn = cut(req.message(), 334);
                finish(o, p, pr, now);
            });
            return seen(paymentNo);
        });
    }

    public PaymentView view(long memberId, String paymentNo) {
        owned(memberId, paymentNo);
        return seen(paymentNo);
    }

    private PaymentView seen(String paymentNo) {
        PaymentView v = mapper.findView(paymentNo);
        v.payAgain = "PAYMENT_PENDING".equals(v.orderStatusCd) && !v.blocked && now().isBefore(v.paymentDueAt);
        return v;
    }

    // ================================================================ 도우미

    private PaymentRow owned(long memberId, String paymentNo) {
        PaymentRow p = mapper.findByNo(paymentNo);
        if (p == null || !Objects.equals(p.memberId, memberId)) throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "결제가 없습니다.");
        return p;
    }

    private static String ip(String requestIp) {
        return requestIp != null && requestIp.length() <= 45 ? requestIp : null;
    }

    /** 승인 전 카드사. 카드사 조건이 있는 주문만 묻고, 조회가 안 되면 승인 응답으로 확인한다 (PYC-254 A) */
    private String cardIssuer(PaymentRow p0, PaymentConfirmRequest req) {
        boolean open = "READY".equals(p0.paymentStatusCd) || ("AUTHENTICATED".equals(p0.paymentStatusCd) && p0.approvalRequestedAt == null);
        if (!open || !"CARD".equals(p0.paymentMethodCd)) return null;
        com.shop.order.domain.PaymentCondition c = tx.execute(s -> orders.paymentCondition(p0.orderId));
        if (c == null || c.cardCompanyCd == null) return null;
        try {
            return pg(p0.pgCd, p0.paymentNo).cardIssuer(p0.pgCd, req.paymentKey(), p0.paymentNo);
        } catch (RuntimeException e) {
            log.warn("승인 전 카드사 조회 실패, 승인 응답으로 확인: payment={}", p0.paymentNo, e);
            return null;
        }
    }

    /** 승인 전 카드 식별 값. 카드 결제만 부르고, 조회가 안 되면 막지 않고 진행한다 (IM-876 A) */
    private String cardIdentifier(PaymentRow p0, PaymentConfirmRequest req) {
        boolean open = "READY".equals(p0.paymentStatusCd) || ("AUTHENTICATED".equals(p0.paymentStatusCd) && p0.approvalRequestedAt == null);
        if (!open || !"CARD".equals(p0.paymentMethodCd)) return null;
        try {
            String v = pg(p0.pgCd, p0.paymentNo).cardIdentifier(p0.pgCd, req.paymentKey(), p0.paymentNo);
            return v == null || v.isBlank() ? null : cut(v, 100);
        } catch (RuntimeException e) {
            log.warn("승인 전 카드 식별 값 조회 실패, 카드별 제한 없이 진행: payment={}", p0.paymentNo, e);
            return null;
        }
    }

    /**
     * 결제 조회. 결과를 이 결제에 반영하기 전에, PG가 그 거래에 적어 둔 주문 번호가 우리 결제번호와 같은지 본다 (대기-27 A).
     * 다른 결제의 거래를 이 결제의 승인으로 쓰지 못하게 관리자 조회, 결과 불명 배치, 웹훅이 모두 이것으로 조회한다.
     */
    PgPayment inquirePg(String pgCd, String paymentKey, String paymentNo) {
        return own(pg(pgCd, paymentNo).inquire(pgCd, paymentKey, paymentNo), paymentNo);
    }

    /** 이 결제의 거래인지 확인한다. 빈 응답은 "거래 없음"이 아니라 답이 없는 것이다 */
    private static PgPayment own(PgPayment r, String paymentNo) {
        if (r == null) throw new PgUnknownResultException("빈 응답");
        if (!paymentNo.equals(r.orderId())) {
            log.warn("PG 조회 결과가 다른 주문의 거래: payment={}, status={}", paymentNo, r.status());
            throw new com.shop.payment.pg.PgOrderMismatchException("다른 주문의 거래");
        }
        return r;
    }

    PgClient pg(String pgCd) {
        return com.shop.payment.pg.PgSelection.select(pgClients, pgCd, null);
    }

    private PgClient pg(String pgCd, String paymentNo) {
        String environment = mapper.findPgEnvironment(paymentNo);
        if (environment == null && pgClients.size() > 1) throw new IllegalStateException("결제 환경 없음");
        return com.shop.payment.pg.PgSelection.select(pgClients, pgCd, environment);
    }

    static PaymentRow pick(List<PaymentRow> ps, long paymentId) {
        return ps.stream().filter(x -> x.paymentId == paymentId).findFirst().orElseThrow();
    }

    /** 주문당 진행 중 결제 UK에 드는 행 (UK_PAY_PAYMENT_ORDER_ACTIVE) */
    static boolean inProgress(PaymentRow p) {
        return "ORDER".equals(p.paymentPurposeCd) && "N".equals(p.abnormalApprovalYn)
                && (Set.of("APPROVED", "UNKNOWN", "WAITING_DEPOSIT").contains(p.paymentStatusCd)
                || ("AUTHENTICATED".equals(p.paymentStatusCd) && p.approvalRequestedAt != null));
    }

    static void failRow(PaymentRow p, String reason, String route, LocalDateTime now) {
        p.paymentStatusCd = "FAILED";
        p.paymentFailureReasonCd = reason;
        p.resultConfirmRouteCd = route;
        p.failedAt = now;
        p.resultConfirmedAt = now;
    }

    /** 우리 판정 만료 (승인 제한 시간 경과, 주문 기한 경과, 새 시도로 대체): 확정 경로 INTERNAL_DECISION */
    static void expireRow(PaymentRow p, String reason, LocalDateTime now) {
        if (p.expectStatus == null) p.expectStatus = p.paymentStatusCd;
        p.paymentStatusCd = "EXPIRED";
        p.paymentFailureReasonCd = reason;
        p.resultConfirmRouteCd = "INTERNAL_DECISION";
        p.expiredAt = now;
        p.resultConfirmedAt = now;
    }

    /** 실패·만료 행을 쓰고, 마지막 허용 시도였으면 주문을 만료한다 (주문 OC-246 A) */
    void finish(OrderPaymentState o, PaymentRow p, PaymentProcessingRow pr, LocalDateTime now) {
        write(p);
        mapper.updateProcessing(pr);
        if ("ORDER".equals(p.paymentPurposeCd) && p.paymentSn >= props.orderAttemptMax() && "PAYMENT_PENDING".equals(o.orderStatusCd))
            orders.expire(o, "PAYMENT_FAILED", p.paymentId, now);
    }

    int write(PaymentRow p) {
        if (p.expectStatus == null) p.expectStatus = p.paymentStatusCd;
        int n = mapper.updatePaymentState(p);
        p.expectStatus = null;
        return n;
    }

    static void manual(PaymentProcessingRow pr, String reasonCd, String text) {
        pr.manualCheckRequiredYn = "Y";
        pr.manualCheckReasonCd = reasonCd;
        pr.manualCheckResolvedAt = null;   // 앞 예외를 끝낸 결제에 새 예외가 생기면 다시 연다 (앞 처리는 관리자 작업 로그)
        pr.manualCheckOpened = true;
        pr.resultConfirmReasonCn = cut(text, 167);
    }

    static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private static BusinessException keyReused() {
        return new BusinessException(ErrorCode.PAYMENT_REQUEST_KEY_REUSED, "이미 다른 주문·용도로 쓴 결제 요청 키입니다. 새 키로 다시 요청하세요.");
    }
}
