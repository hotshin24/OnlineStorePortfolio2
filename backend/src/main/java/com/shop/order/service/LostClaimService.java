package com.shop.order.service;

import com.shop.claim.domain.ClaimRows;
import com.shop.claim.mapper.ClaimMapper;
import com.shop.claim.mapper.LostClaimMapper;
import com.shop.claim.mapper.LostClaimMapper.Case;
import com.shop.claim.mapper.LostClaimMapper.Step;
import com.shop.claim.service.ReturnRequestService;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.order.mapper.OrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 고객은 보냈다고 하는데 창고에 오지 않았고 택배사도 분실을 인정하지 않은 상품의 심사 (클레임 CL-220 A).
 * <ol>
 *   <li>담당자가 판단 근거와 의견을 적어 심사를 요청한다.</li>
 *   <li>요청하지 않은 다른 관리자가 승인하거나 거절한다. 승인하면 분실로 환불하고, 거절하면 오지 않은 수량만 거절하고 고객에게 까닭을 알린다.</li>
 *   <li>거절한 뒤 고객이 이의를 내면 적고 처음부터 다시 심사한다. 앞서 결정한 사람은 다시 결정하지 못한다.</li>
 * </ol>
 * 7일은 회사 안의 목표다. 넘겨도 저절로 거절하지 않고 목록 맨 위에 보인다. 온 상품의 환불은 이 심사를 기다리지 않는다.
 * 잠금은 주문 → 주문 상품 → 클레임 순이라 반품 확인이나 택배사 인정과 겹치면 한쪽이 끝난 뒤의 상태를 다시 본다.
 */
@Service
public class LostClaimService {

    static final String REQUESTED = "LOST_CLAIM_REVIEW_REQUESTED", APPROVED = "LOST_CLAIM_APPROVED", REJECTED = "LOST_CLAIM_REJECTED", OBJECTED = "LOST_CLAIM_OBJECTED",
            HELD = "LOST_REFUND_HELD", AUTO = "LOST_AUTO_REFUNDED";

    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items) {}
    /** @param actions REQUEST, DECIDE, OBJECT, HOLD마다 지금 할 수 없는 까닭. 할 수 있으면 null */
    public record Detail(Case item, int missingQty, List<Step> steps, Map<String, String> actions, Review review) {}
    /**
     * 심사의 기간. 이의를 받아 다시 심사하면 가장 최근의 것이다
     *
     * @param targetDt 회사 안의 심사 목표일 @param days 심사를 요청한 날부터 결정한 날(아직이면 오늘)까지의 날수. 요청하지 않았으면 null
     */
    public record Review(java.time.LocalDate targetDt, LocalDateTime requestedAt, LocalDateTime decidedAt, Long days) {}
    public record Result(long claimItemId, String stepCd, String itemResultCd, long claimRowVersion) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int DETAIL_MAX = 334;

    private final LostClaimMapper mapper;
    private final ClaimMapper claims;
    private final OrderMapper orders;
    private final ReturnRequestService returns;
    private final ConsumerWithdrawalReturnService refunds;
    private final NotificationService notifications;
    private final Clock clock;
    private final com.shop.common.code.PolicyValues policy;

    public LostClaimService(LostClaimMapper mapper, ClaimMapper claims, OrderMapper orders, ReturnRequestService returns, ConsumerWithdrawalReturnService refunds, NotificationService notifications, Clock clock,
                            com.shop.common.code.PolicyValues policy) {
        this.mapper = mapper;
        this.claims = claims;
        this.orders = orders;
        this.returns = returns;
        this.refunds = refunds;
        this.notifications = notifications;
        this.clock = clock;
        this.policy = policy;
    }

    /** @param stage START, REVIEW, REJECTED, APPROVED, AUTO_REFUNDED. 비우면 모두 @param scopes 담당 창고. 전체 담당이면 null */
    @Transactional(readOnly = true)
    public Page list(String stage, Integer page, Integer size, List<Long> scopes) {
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.min(100, Math.max(1, size));
        if (scopes != null && scopes.isEmpty()) return new Page(p, n, 0, List.of());
        String s = stage == null || stage.isBlank() ? null : stage;
        return new Page(p, n, mapper.count(s, scopes), mapper.list(s, scopes, targetDays(), LocalDateTime.now(clock).toLocalDate(), n, (long) (p - 1) * n));
    }

    @Transactional(readOnly = true)
    public long warehouseOf(long claimItemId) { return found(claimItemId).warehouseId; }

    @Transactional(readOnly = true)
    public Detail detail(long claimItemId, long adminId) {
        Case c = found(claimItemId);
        List<Step> steps = mapper.steps(claimItemId);
        Map<String, String> actions = new LinkedHashMap<>();
        actions.put("REQUEST", requestBlocked(c, steps));
        actions.put("DECIDE", decideBlocked(c, steps, adminId));
        actions.put("OBJECT", objectBlocked(c, steps));
        actions.put("HOLD", holdBlocked(c, steps));
        return new Detail(c, missing(c), steps, actions, review(c, steps));
    }

    /** @param accept 고객의 말을 받아들이자는 의견이면 true. 결정은 다른 관리자가 한다 */
    @Transactional
    public Result request(long claimItemId, String basis, String evidence, boolean accept, long rowVersion) {
        Case c = lock(claimItemId, rowVersion);
        stop(requestBlocked(c, mapper.steps(claimItemId)));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qty", missing(c));
        body.put("opinion", accept ? "ACCEPT" : "REJECT");
        body.put("why", text(basis, "판단 근거", 120));
        body.put("evidence", text(evidence, "확인한 자료", 80));
        return step(c, REQUESTED, body, c.approvedQty, c.rejectedQty, now());
    }

    @Transactional
    public Result approve(long claimItemId, String reason, long rowVersion) {
        Case c = decidable(claimItemId, rowVersion);
        int qty = missing(c);
        LocalDateTime now = now();
        Map<String, Object> body = Map.of("qty", qty, "why", text(reason, "결정한 까닭", 200));
        refunds.refundReviewedLoss(c.orderItemId, claimItemId, qty, now);   // 환불 금액이 앞 회차를 이력에서도 읽으므로 이력은 환불 뒤에 적는다
        c = found(claimItemId);
        step(c, APPROVED, body, c.approvedQty, c.rejectedQty, now);
        return result(claimItemId, APPROVED);
    }

    /**
     * 오지 않은 수량만 거절한다.
     *
     * @param internalOpinion 내부 심사 의견. 관리자 상세에만 보이고 고객에게 가지 않는다 @param customerReason 고객에게 그대로 가는 까닭
     */
    @Transactional
    public Result reject(long claimItemId, String internalOpinion, String customerReason, long rowVersion) {
        Case c = decidable(claimItemId, rowVersion);
        int qty = missing(c);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qty", qty);
        body.put("why", text(internalOpinion, "내부 심사 의견", 120));
        String told = text(customerReason, "고객에게 알릴 까닭", 140);
        body.put("customerReason", told);
        LocalDateTime now = now();
        boolean again = !"PENDING".equals(c.itemResultCd);   // 이의를 다시 심사해 또 거절하면 수량은 그대로다
        step(c, REJECTED, body, c.approvedQty, again ? c.rejectedQty : c.rejectedQty + qty, now);
        if (!again) returns.recordLoss(claimItemId, 0, now);
        if (c.memberId != null)
            notifications.request(NotificationType.CLM_REJECTED, Recipient.member(c.memberId), NotificationType.CLM_REJECTED.name() + ":" + claimItemId + ":" + mapper.steps(claimItemId).stream().filter(s -> s.reasonCd.equals(REJECTED)).count(),
                    "CLM_CLAIM", c.claimId, Map.of("주문번호", c.orderNo, "상품명", c.itemNm, "거절수량", Integer.toString(qty), "거절사유", told));
        return result(claimItemId, REJECTED);
    }

    /** 고객이 전화나 이메일로 낸 이의를 적는다. 개인정보는 적지 않는다 */
    @Transactional
    public Result object(long claimItemId, String content, long rowVersion) {
        Case c = lock(claimItemId, rowVersion);
        stop(objectBlocked(c, mapper.steps(claimItemId)));
        return step(c, OBJECTED, Map.of("why", text(content, "고객이 말한 내용", 200)), c.approvedQty, c.rejectedQty, now());
    }

    // ---------------------------------------------------------------- 회사가 먼저 하는 환불과 보류 (CL-234 A)

    /** 주문과 신청을 잠그고 지금 값을 읽는다. 저절로 하는 처리가 부른다 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Case lockForAuto(long claimItemId) {
        Case c = lockLatest(claimItemId);
        return mapper.steps(claimItemId).isEmpty() ? c : null;   // 그사이 사람이 심사를 시작했거나 보류했다
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void autoRefund(Case c, LocalDate dueDt) {
        int qty = missing(c);
        LocalDateTime now = now();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qty", qty);
        body.put("knownAt", c.knownAt.toString());
        body.put("dueDt", dueDt.toString());
        body.put("why", "택배사가 가져간 기록이 있고 보류할 까닭이 없음");
        refunds.refundSuspectedLoss(c.orderItemId, c.claimItemId, qty, now);
        c = found(c.claimItemId);
        step(c, AUTO, body, c.approvedQty, c.rejectedQty, now);
    }

    /** 담당자가 까닭을 적고 저절로 환불하지 않게 멈춘다 */
    @Transactional
    public Result hold(long claimItemId, String reason, long rowVersion) {
        Case c = lock(claimItemId, rowVersion);
        stop(holdBlocked(c, mapper.steps(claimItemId)));
        return hold(c, List.of("ADMIN_HOLD"), text(reason, "보류하는 까닭", 120));
    }

    /** 보류하고 심사로 보낸다. 고객에게 확인 중이라는 것과 예정일을 알린다 @param codes 보류한 까닭의 코드 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRED)
    public Result hold(Case c, List<String> codes, String why) {
        int qty = missing(c);
        LocalDateTime now = now();
        LocalDate target = now.toLocalDate().plusDays(targetDays());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qty", qty);
        body.put("holds", codes);
        body.put("why", why);
        body.put("targetDt", target.toString());
        Result r = step(c, HELD, body, c.approvedQty, c.rejectedQty, now);
        if (c.memberId != null)
            notifications.request(NotificationType.CLM_LOSS_CHECKING, Recipient.member(c.memberId), NotificationType.CLM_LOSS_CHECKING.name() + ":" + c.claimItemId, "CLM_CLAIM", c.claimId,
                    Map.of("주문번호", c.orderNo, "상품명", c.itemNm, "확인수량", Integer.toString(qty), "예정일", target.toString()));
        return r;
    }

    /** 심사 목표일을 넘기고 끝나지 않은 상품. 오래된 것부터 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> overdue(LocalDate today) {
        return mapper.list(null, null, targetDays(), today, 1000, 0).stream().filter(r -> "Y".equals(r.get("OVERDUE_YN"))).toList();
    }

    static String holdBlocked(Case c, List<Step> steps) {
        if (!steps.isEmpty()) return "이미 심사하고 있거나 끝난 상품입니다.";
        return "PENDING".equals(c.itemResultCd) && c.requestedQty > c.approvedQty && !"WITHDRAWN".equals(c.claimStatusCd) ? null : "오지 않은 상품이 없습니다.";
    }

    // ---------------------------------------------------------------- 규칙

    /** 오지 않았고 아직 환불하지 않은 수량 */
    public static int missing(Case c) {
        if ("PENDING".equals(c.itemResultCd)) return c.approvedQty >= c.arrivedQty ? c.requestedQty - c.approvedQty : 0;
        return c.notArrivedQty;
    }

    static String requestBlocked(Case c, List<Step> steps) {
        String last = last(steps);
        if (REQUESTED.equals(last)) return "이미 심사를 기다리고 있습니다.";
        if (APPROVED.equals(last)) return "이미 받아들인 상품입니다.";
        if (AUTO.equals(last)) return "회사가 먼저 환불한 상품입니다.";
        if (REJECTED.equals(last)) return "거절로 끝났습니다. 고객이 이의를 냈으면 먼저 적어 주세요.";
        return missingBlocked(c);
    }

    static String decideBlocked(Case c, List<Step> steps, long adminId) {
        if (!REQUESTED.equals(last(steps))) return "결정을 기다리는 심사가 아닙니다.";
        if (steps.get(steps.size() - 1).adminUserId == adminId) return "내가 요청한 심사는 결정할 수 없습니다. 다른 관리자가 해야 합니다.";
        if (steps.stream().anyMatch(s -> s.reasonCd.equals(REJECTED) && s.adminUserId == adminId)) return "앞서 거절한 사람은 이의를 다시 심사할 수 없습니다.";
        return missingBlocked(c);
    }

    static String objectBlocked(Case c, List<Step> steps) {
        return REJECTED.equals(last(steps)) ? missingBlocked(c) : "거절한 심사에만 이의를 적을 수 있습니다.";
    }

    private static String missingBlocked(Case c) {
        // 회수가 끝나지 않았어도 남은 박스가 모두 분실로 알려졌거나 기록이 멈췄으면 심사할 수 있다 (CL-234 A)
        if (!"PICKUP_COMPLETED".equals(c.pickupRequestStatusCd) && (c.openCnt > 0 || c.lostQty == 0 || c.lostQty != missing(c))) return "아직 올 수 있는 박스가 있습니다. 회수가 끝난 뒤에 심사합니다.";
        if ("WITHDRAWN".equals(c.claimStatusCd)) return "철회한 반품입니다.";
        if ("PENDING".equals(c.itemResultCd) && c.approvedQty < c.arrivedQty) return "도착한 상품의 반품 확인을 먼저 해 주세요.";
        return missing(c) > 0 ? null : "오지 않은 상품이 없습니다.";
    }

    private Review review(Case c, List<Step> steps) {
        LocalDateTime base = "PICKUP_COMPLETED".equals(c.pickupRequestStatusCd) ? c.pickupEndedAt : c.knownAt, asked = null, decided = null;
        for (Step s : steps) switch (s.reasonCd) {
            case OBJECTED, HELD -> { base = s.occurredAt; asked = decided = null; }
            case REQUESTED -> { asked = s.occurredAt; decided = null; }
            default -> decided = s.occurredAt;
        }
        return new Review(base == null ? null : base.toLocalDate().plusDays(targetDays()), asked, decided,
                asked == null ? null : ChronoUnit.DAYS.between(asked.toLocalDate(), (decided == null ? now() : decided).toLocalDate()));
    }

    private int targetDays() { return policy.number(com.shop.common.code.PolicyKey.CLAIM_COURIER_LOSS_REVIEW_DAYS); }

    private static String last(List<Step> steps) { return steps.isEmpty() ? null : steps.get(steps.size() - 1).reasonCd; }

    // ---------------------------------------------------------------- 저장

    private Case decidable(long claimItemId, long rowVersion) {
        Case c = lock(claimItemId, rowVersion);
        stop(decideBlocked(c, mapper.steps(claimItemId), Long.parseLong(ActorContext.current().id())));
        return c;
    }

    private Case lock(long claimItemId, long rowVersion) {
        Case c = lockLatest(claimItemId);
        if (c.claimRowVer != rowVersion) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 신청이 다른 처리에서 바뀌었습니다. 새로 고친 뒤 다시 해 주세요.");
        return c;
    }

    private Case lockLatest(long claimItemId) {
        Case c = found(claimItemId);
        orders.lockForShipment(c.orderId);
        claims.lockTargets(c.orderId);
        claims.lockClaimById(c.claimId);
        return found(claimItemId);
    }

    private Result step(Case c, String reasonCd, Map<String, Object> body, int approvedQty, int rejectedQty, LocalDateTime now) {
        String detail = JSON.writeValueAsString(body);
        if (detail.length() > DETAIL_MAX) throw invalid("적은 글이 깁니다. 조금 줄여 주세요.");
        Actor a = ActorContext.current();
        if (mapper.touch(c.claimId, c.claimRowVer, now, a.type().name(), a.id()) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 신청이 다른 처리에서 바뀌었습니다.");
        ClaimRows.Hist h = new ClaimRows.Hist();
        h.claimId = c.claimId;
        h.beforeStatusCd = h.afterStatusCd = c.claimStatusCd;
        h.statusChangeReasonCd = reasonCd;
        h.statusChangeDetailDesc = detail;
        h.occurredAt = now;
        h.claimRowVer = c.claimRowVer + 1;
        h.claimItemId = c.claimItemId;
        h.itemApprovedQty = approvedQty;
        h.itemRejectedQty = rejectedQty;
        claims.insertHist(h);
        return new Result(c.claimItemId, reasonCd, c.itemResultCd, c.claimRowVer + 1);
    }

    private Result result(long claimItemId, String stepCd) {
        Case c = found(claimItemId);
        return new Result(claimItemId, stepCd, c.itemResultCd, c.claimRowVer);
    }

    private Case found(long claimItemId) {
        Case c = mapper.find(claimItemId);
        if (c == null) throw new BusinessException(ErrorCode.PICKUP_NOT_FOUND, "택배로 회수한 반품 상품이 아닙니다.");
        return c;
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static String text(String s, String name, int max) {
        if (s == null || s.isBlank()) throw invalid(name + "을(를) 적어 주세요.");
        String t = s.strip().replaceAll("\\s+", " ");
        if (t.length() > max) throw invalid(name + "은(는) " + max + "자까지 적을 수 있습니다.");
        return t;
    }

    private static void stop(String why) {
        if (why != null) throw new BusinessException(ErrorCode.PICKUP_STATE_CONFLICT, why);
    }

    private static BusinessException invalid(String why) { return new BusinessException(ErrorCode.INVALID_REQUEST, why); }
}
