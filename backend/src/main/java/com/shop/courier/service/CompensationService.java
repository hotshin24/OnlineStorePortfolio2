package com.shop.courier.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.history.StatusHistory;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.courier.domain.AccidentKind;
import com.shop.courier.domain.AccidentRow;
import com.shop.courier.domain.AccidentApprovalRow;
import com.shop.courier.mapper.AccidentApprovalMapper;
import com.shop.courier.mapper.AccidentMapper;
import com.shop.courier.service.AccidentService.Locked;
import com.shop.courier.service.AccidentService.Result;
import com.shop.pickup.rule.AccidentRules;
import com.shop.pickup.rule.AccidentRules.State;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.shop.courier.service.AccidentService.conflict;
import static com.shop.courier.service.AccidentService.invalid;
import static com.shop.courier.service.AccidentService.or0;
import static com.shop.courier.service.AccidentService.past;
import static com.shop.courier.service.AccidentService.state;
import static com.shop.courier.service.AccidentService.stop;

/**
 * 배송 사고의 돈: 청구, 청구액 고치기, 택배사 결정, 이의, 받은 금액, 종결 (배송 DC-215 A~DC-218 A, DC-243 A, 관리자 AD-57 B).
 * <p>
 * 청구했던 가장 큰 금액보다 덜 받고 끝내거나, 청구액을 그보다 낮추거나, 같은 박스와 유형으로 다시 청구하려면 승인이 필요하다.
 * 요청은 {@link AccidentApprovalService}가 받고, 승인하면 여기의 {@link #apply}가 같은 트랜잭션에서 사고에 저장한다 (DC-281 A).
 * 청구했거나 요청한 사람은 승인하지 못한다.
 */
@Service
public class CompensationService {

    /** 이력에서 읽은 것 @param max 가장 크게 청구했던 금액. 청구한 적이 없으면 0 @param claimants 청구하거나 청구액을 고친 관리자 */
    record Claimed(long max, Set<Long> claimants) {}

    static final String REPAYMENT = "COMPENSATION_REPAYMENT_APPROVED";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> METHODS = Set.of("BANK_TRANSFER", "FREIGHT_OFFSET", "MIXED");

    private final AccidentService accidents;
    private final AccidentMapper mapper;
    private final StatusHistory history;
    private final AccidentApprovalMapper approvals;

    public CompensationService(AccidentService accidents, AccidentMapper mapper, StatusHistory history, AccidentApprovalMapper approvals) {
        this.approvals = approvals;
        this.accidents = accidents;
        this.mapper = mapper;
        this.history = history;
    }

    // ---------------------------------------------------------------- 청구

    /** 같은 박스에서 같은 사고로 이미 배상을 받았으면 승인 요청을 거쳐야 한다 */
    @Transactional
    public Result claim(AccidentKind kind, long id, long claimAmt, LocalDateTime claimedAt, String expectedMethodCd, long rowVersion) {
        Locked k = accidents.locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(AccidentService.claimBlocked(a, k.lines()));
        amount(claimAmt, accidents.limit(k));
        past(claimedAt, a.courierNotifiedAt, k.now(), "청구 일시");
        if (expectedMethodCd != null && !METHODS.contains(expectedMethodCd)) throw invalid("배상 방식을 확인해 주세요.");
        if (paidBefore(k) != null) throw needsApproval("같은 박스에서 같은 사고로 이미 배상을 받았습니다. 다시 청구하려면");
        return claimNow(k, claimAmt, claimedAt, expectedMethodCd, me());
    }

    private Result claimNow(Locked k, long claimAmt, LocalDateTime claimedAt, String expectedMethodCd, long by) {
        AccidentRow a = k.row();
        a.compensationClaimAmt = claimAmt;
        a.compensationClaimedAt = claimedAt;
        a.expectedCompensationMethodCd = expectedMethodCd;
        return accidents.move(k, State.CLAIMED, "COMPENSATION_CLAIMED", claimJson(k, claimedAt, null, claimAmt, by));
    }

    /** 청구액 고치기. 결정을 기다리는 동안에만. 지금 청구액보다 낮추면 승인이 필요하다. 승인받아 낮춘 뒤 다시 올리는 것은 낮추기가 아니고, 덜 받고 끝낼 때는 가장 크게 청구했던 금액과 다시 견준다 (D23-57) */
    @Transactional
    public Result changeClaim(AccidentKind kind, long id, long claimAmt, long rowVersion) {
        Locked k = accidents.locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(changeClaimBlocked(a));
        checkNewAmount(k, claimAmt);
        if (claimAmt < a.compensationClaimAmt) throw needsApproval("청구액을 낮추려면");
        return changeNow(k, claimAmt, me());
    }

    private void checkNewAmount(Locked k, long claimAmt) {
        AccidentRow a = k.row();
        amount(claimAmt, accidents.limit(k));
        if (a.compensationClaimAmt == claimAmt) throw invalid("지금 청구액과 같습니다.");
        // 이의를 낸 사고에는 앞 결정이 남아 있다. 표는 결정과 청구액이 맞아야 저장된다
        if (a.compensationDecisionCd != null && !AccidentRules.validDecision(AccidentService.decision(a.compensationDecisionCd), claimAmt, or0(a.compensationApprovedAmt)))
            throw conflict("앞서 받은 결정과 맞지 않는 금액입니다. 새 결정을 받은 뒤 다시 청구해 주세요.");
    }

    private Result changeNow(Locked k, long claimAmt, long by) {
        AccidentRow a = k.row();
        long old = a.compensationClaimAmt;
        a.compensationClaimAmt = claimAmt;
        record(k, a.accidentStatusCd, "COMPENSATION_CLAIMED", claimJson(k, k.now(), old, claimAmt, by));
        return accidents.write(k);
    }

    // ---------------------------------------------------------------- 택배사의 결정과 이의

    /** 택배사가 알려 준 결정을 적는다. 회수 중 분실을 인정받았으면 기다리던 고객 환불을 이어서 한다 (CL-219 A) */
    @Transactional
    public Result decide(AccidentKind kind, long id, String decisionCd, long approvedAmt, String rejectionReason, LocalDateTime decidedAt, long rowVersion) {
        accidents.lockForRefund(kind, id);
        Locked k = accidents.locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(AccidentService.moveBlocked(a, State.DECIDED));
        fill(k, decisionCd, approvedAmt, rejectionReason, decidedAt);
        Result r = accidents.move(k, State.DECIDED, "COURIER_DECIDED", decisionJson(a, seq(kind, id) + 1));
        accidents.refundLosses(k);
        return r;
    }

    /** 잘못 적은 결정을 고친다. 이미 한 고객 환불은 되돌리지 않는다 */
    @Transactional
    public Result correctDecision(AccidentKind kind, long id, String decisionCd, long approvedAmt, String rejectionReason, LocalDateTime decidedAt, long rowVersion) {
        accidents.lockForRefund(kind, id);
        Locked k = accidents.locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(correctBlocked(a));
        fill(k, decisionCd, approvedAmt, rejectionReason, decidedAt);
        record(k, a.accidentStatusCd, "DECISION_CORRECTED", decisionJson(a, seq(kind, id)));
        Result r = accidents.write(k);
        accidents.refundLosses(k);
        return r;
    }

    private void fill(Locked k, String decisionCd, long approvedAmt, String rejectionReason, LocalDateTime decidedAt) {
        AccidentRow a = k.row();
        if (!Set.of("APPROVED_FULL", "APPROVED_PARTIAL", "REJECTED").contains(Objects.toString(decisionCd))) throw invalid("택배사의 결정을 골라 주세요.");
        if (!AccidentRules.validDecision(AccidentService.decision(decisionCd), a.compensationClaimAmt, approvedAmt))
            throw invalid("승인액이 결정과 맞지 않습니다. 전액 승인은 청구액 " + won(a.compensationClaimAmt) + "과 같고, 일부 승인은 그보다 적고, 거절은 0원입니다.");
        boolean rejected = decisionCd.equals("REJECTED");
        if (rejected) text(rejectionReason, "거절 까닭");
        if (or0(a.compensationReceivedAmt) > approvedAmt) throw conflict("이미 받은 " + won(a.compensationReceivedAmt) + "보다 적은 승인액입니다.");
        past(decidedAt, a.compensationClaimedAt, k.now(), "결정 일시");
        accidents.changed(k, "COMPENSATION_DECISION_CD", a.compensationDecisionCd, decisionCd);
        accidents.changed(k, "COMPENSATION_APPROVED_AMT", a.compensationApprovedAmt, approvedAmt);
        accidents.changed(k, "COMPENSATION_DECIDED_AT", a.compensationDecidedAt, decidedAt);
        a.compensationDecisionCd = decisionCd;
        a.compensationApprovedAmt = approvedAmt;
        a.compensationDecidedAt = decidedAt;
        a.compensationRejectionReasonCn = rejected ? rejectionReason.strip() : null;
    }

    /** 결정에 다시 다툰다. 새 결정을 기다리는 상태로 돌아간다 */
    @Transactional
    public Result object(AccidentKind kind, long id, String ground, LocalDateTime at, long rowVersion) {
        Locked k = accidents.locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(objectBlocked(a));
        text(ground, "이의를 내는 근거");
        past(at, a.compensationDecidedAt, k.now(), "이의 일시");
        a.objectionAt = at;
        Map<String, Object> j = json("ACCIDENT_OBJECTION/1", seq(kind, id));
        j.put("at", at.toString());
        j.put("decisionAt", a.compensationDecidedAt.toString());
        j.put("ground", ground.strip());
        return accidents.move(k, State.CLAIMED, "OBJECTION_FILED", write(j));
    }

    /** 지금까지 받은 금액의 합계를 넣는다. 나눠 받으면 합계로 덮어쓴다 (차수-16 A) */
    @Transactional
    public Result received(AccidentKind kind, long id, long totalAmt, LocalDateTime at, long rowVersion) {
        Locked k = accidents.locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(receiveBlocked(a));
        if (totalAmt < 0 || totalAmt > a.compensationApprovedAmt) throw invalid("받은 금액의 합계는 승인액 " + won(a.compensationApprovedAmt) + "까지입니다.");
        past(at, a.compensationClaimedAt, k.now(), "받은 일시");
        accidents.changed(k, "COMPENSATION_RECEIVED_AMT", a.compensationReceivedAmt, totalAmt);
        a.compensationReceivedAmt = totalAmt;
        a.compensationReceivedAt = at;
        return accidents.write(k);
    }

    // ---------------------------------------------------------------- 종결

    /** 청구한 사고를 가장 크게 청구했던 금액보다 덜 받고 끝내려면 승인 요청을 거쳐야 한다 */
    @Transactional
    public Result close(AccidentKind kind, long id, String reasonCd, String reasonDesc, long rowVersion) {
        Locked k = accidents.locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        text(reasonDesc, "까닭");
        closable(k, reasonCd);
        Claimed c = claimed(kind, id, a);
        if (closeNeedsApproval(a, c)) throw needsApproval("청구한 " + won(c.max) + "보다 적은 " + won(or0(a.compensationReceivedAmt)) + "만 받고 끝내려면");
        return closeNow(k, reasonCd, reasonDesc);
    }

    private static void closable(Locked k, String reasonCd) {
        if (!AccidentService.closeReasons(k.row(), k.now().toLocalDate()).contains(reasonCd)) throw conflict("지금 고를 수 없는 종결 사유입니다.");
    }

    private Result closeNow(Locked k, String reasonCd, String reasonDesc) {
        k.row().accidentCloseReasonCd = reasonCd;
        k.row().nextFollowupAt = null;
        return accidents.move(k, State.CLOSED, reasonCd, reasonDesc.strip());
    }

    // ---------------------------------------------------------------- 승인 요청 (DC-281 A)

    static final String REDUCED = "REDUCED_SETTLEMENT", LOWERED = "CLAIM_AMOUNT_REDUCTION", WITHDRAWN = "CLAIM_WITHDRAWAL", AGAIN = "DUPLICATE_CLAIM", REPAY = "COMPENSATION_REPAYMENT";

    /** 요청할 때와 승인할 때 똑같이 본다. 승인할 수 있는 요청이면 금액 셋과 앞선 사고를 돌려준다 */
    record Plan(long max, long current, long agreed, Long previousId) {}

    Plan plan(Locked k, AccidentApprovalRow in) {
        AccidentRow a = k.row();
        AccidentKind kind = k.kind();
        long got = or0(a.compensationReceivedAmt), current = or0(a.compensationClaimAmt);
        Claimed c = claimed(kind, a.accidentId, a);
        boolean closing = Set.of(REDUCED, WITHDRAWN).contains(in.approvalTypeCd), repay = in.approvalTypeCd.equals(REPAY);
        if (!closing && in.accidentCloseReasonCd != null) throw invalid("종결 사유는 끝내는 요청에만 넣습니다.");
        if (!repay && (in.recoveredDt != null || in.recoveredItemConditionCn != null)) throw invalid("되찾은 상품은 배상금을 돌려줄 때만 넣습니다.");
        return switch (in.approvalTypeCd) {
            case AGAIN -> {
                stop(AccidentService.claimBlocked(a, k.lines()));
                amount(in.agreedAmt, accidents.limit(k));
                AccidentRow paid = paidBefore(k);
                if (paid == null) throw conflict("승인이 필요 없는 청구입니다. 바로 청구해 주세요.");
                yield new Plan(in.agreedAmt, 0, in.agreedAmt, paid.accidentId);
            }
            case LOWERED -> {
                stop(changeClaimBlocked(a));
                checkNewAmount(k, in.agreedAmt);
                if (in.agreedAmt >= current) throw conflict("승인이 필요 없는 금액입니다. 바로 고쳐 주세요.");
                yield new Plan(c.max, current, in.agreedAmt, null);
            }
            case REDUCED, WITHDRAWN -> {
                closable(k, in.accidentCloseReasonCd);
                boolean withdrawal = "CLAIM_WITHDRAWN".equals(in.accidentCloseReasonCd) && got == 0;   // 받은 금액이 있으면 철회가 아니라 덜 받기다
                if (withdrawal != in.approvalTypeCd.equals(WITHDRAWN)) throw invalid(withdrawal ? "청구를 철회하는 요청입니다. 유형을 확인해 주세요." : "덜 받고 끝내는 요청입니다. 유형을 확인해 주세요.");
                if (!closeNeedsApproval(a, c)) throw conflict("승인이 필요 없습니다. 바로 끝내 주세요.");
                if (in.agreedAmt != got) throw invalid("합의 금액은 지금까지 받은 " + won(got) + "과 같아야 합니다. 받은 금액을 먼저 적어 주세요.");
                yield new Plan(c.max, current, got, null);
            }
            case REPAY -> {
                stop(repayBlocked(a));
                if (in.recoveredItemConditionCn == null || in.recoveredItemConditionCn.isBlank() || in.recoveredItemConditionCn.length() > 500) throw invalid("검수한 상품 상태를 적어 주세요(500자까지).");
                if (in.recoveredDt == null || in.recoveredDt.isAfter(k.now().toLocalDate()) || in.recoveredDt.isBefore(a.getCreatedAt().toLocalDate()))
                    throw invalid("되찾은 날은 사고를 등록한 날부터 오늘까지입니다.");   // 배상보다 먼저 찾아도 된다 (DC-283 A)
                long left = got - approvals.sumRepaid(kind, a.accidentId);
                if (in.agreedAmt < 1 || in.agreedAmt > left) throw invalid("돌려줄 금액은 1원부터 " + won(left) + "까지입니다. 받은 배상금은 " + won(got) + "입니다.");
                yield new Plan(c.max, current, in.agreedAmt, null);
            }
            default -> throw invalid("승인 유형을 확인해 주세요.");
        };
    }

    /**
     * 승인한 요청을 사고에 저장한다. 글은 요청 표에 있고 이력에는 요청 번호와 금액, 두 사람만 적는다.
     * 청구한 사람은 요청한 관리자다. 승인자는 승인만 했다.
     *
     * @return 승인을 적은 이력 번호
     */
    long apply(Locked k, AccidentApprovalRow r, long approvedBy) {
        AccidentRow a = k.row();
        boolean repay = r.approvalTypeCd.equals(REPAY);
        Map<String, Object> j = json(repay ? "ACCIDENT_REPAYMENT/2" : "ACCIDENT_APPROVAL/2", null);
        j.put("req", r.accidentApprovalRequestId);
        if (repay) {
            j.put("received", or0(a.compensationReceivedAmt));
            j.put("repay", r.agreedAmt);
        } else {
            j.put("claimMax", r.maxClaimAmt);
            j.put("accepted", r.agreedAmt);
        }
        j.put("requestedBy", r.requestedByAdminUserId);
        j.put("approvedBy", approvedBy);
        if (r.previousAccidentId() != null) j.put("previousAccidentId", r.previousAccidentId());
        long hist = record(k, a.accidentStatusCd, repay ? REPAYMENT : r.approvalTypeCd.equals(AccidentApprovalService.TOTAL_LOSS) ? "TOTAL_LOSS_CONFIRMED" : r.approvalTypeCd.equals(AGAIN) ? "DUPLICATE_CLAIM_APPROVED" : "REDUCTION_APPROVED", write(j));
        switch (r.approvalTypeCd) {
            case AGAIN -> claimNow(k, r.agreedAmt, k.now(), null, r.requestedByAdminUserId);   // 승인 전에는 청구하지 않으므로 청구한 때는 지금이다
            case LOWERED -> changeNow(k, r.agreedAmt, r.requestedByAdminUserId);
            case REDUCED, WITHDRAWN -> closeNow(k, r.accidentCloseReasonCd, r.requestReasonCn);
            default -> { }   // 돌려줄 배상금: 사고의 상태와 받은 금액, 끝난 고객 환불은 바꾸지 않는다. 돈을 보내는 일은 4차 정산이 한다 (DC-280 A)
        }
        return hist;
    }

    static String repayBlocked(AccidentRow a) {
        if (state(a) != State.CLOSED) return "배상을 받고 끝난 사고만 돌려줄 금액을 정합니다.";
        return or0(a.compensationReceivedAmt) == 0 ? "받은 배상금이 없습니다." : null;
    }

    // ---------------------------------------------------------------- 지금 할 수 있는지 (조회의 actions와 같이 쓴다)

    static String changeClaimBlocked(AccidentRow a) {
        return switch (state(a)) {
            case CLAIMED -> null;
            case CLOSED -> "끝난 사고입니다.";
            case DECIDED -> "이미 결정을 받았습니다. 다투려면 이의를 먼저 내 주세요.";
            default -> "아직 청구하지 않았습니다.";
        };
    }

    static String correctBlocked(AccidentRow a) { return state(a) == State.DECIDED ? null : state(a) == State.CLOSED ? "끝난 사고입니다." : "고칠 결정이 없습니다."; }

    static String objectBlocked(AccidentRow a) { return state(a) == State.DECIDED ? null : state(a) == State.CLOSED ? "끝난 사고입니다." : "다툴 결정이 없습니다."; }

    static String receiveBlocked(AccidentRow a) {
        if (state(a) != State.DECIDED) return state(a) == State.CLOSED ? "끝난 사고입니다." : "택배사의 결정을 먼저 적어 주세요.";
        return or0(a.compensationApprovedAmt) == 0 ? "승인받은 금액이 없습니다." : null;
    }

    /** 이 사유로 끝낼 때 승인이 필요한지는 사유가 아니라 금액으로 정한다 */
    static boolean closeNeedsApproval(AccidentRow a, Claimed c) { return or0(a.compensationReceivedAmt) < c.max; }

    static String approveBlocked(Claimed c, long adminId) { return c.claimants.contains(adminId) ? "이 사고를 청구한 사람은 승인할 수 없습니다." : null; }

    /** 승인받지 않은 채 이미 배상을 받은 같은 유형의 사고. 없으면 null */
    static AccidentRow paidBefore(List<AccidentRow> all, AccidentRow a) {
        return all.stream().filter(o -> !o.accidentId.equals(a.accidentId) && o.accidentTypeCd.equals(a.accidentTypeCd) && or0(o.compensationReceivedAmt) > 0)
                .max(java.util.Comparator.comparing(o -> o.accidentId)).orElse(null);
    }

    private static AccidentRow paidBefore(Locked k) { return paidBefore(k.all(), k.row()); }

    Claimed claimed(AccidentKind kind, long id, AccidentRow a) {
        long max = a.compensationClaimedAt == null ? 0 : or0(a.compensationClaimAmt);
        Set<Long> by = new HashSet<>();
        for (JsonNode j : records(kind, id, "COMPENSATION_CLAIMED")) {
            max = Math.max(max, j.get("amount").asLong());
            by.add(j.get("by").asLong());
        }
        return new Claimed(max, by);
    }

    // ---------------------------------------------------------------- 이력 (2-14, 28-6의 형식)

    private static BusinessException needsApproval(String what) {
        return new BusinessException(ErrorCode.ACCIDENT_APPROVAL_REQUIRED, what + " 다른 관리자의 승인이 필요합니다. 증빙을 붙여 승인을 요청해 주세요.");
    }

    private static long me() { return Long.parseLong(ActorContext.current().id()); }

    private String claimJson(Locked k, LocalDateTime at, Long before, long amount, long by) {
        Map<String, Object> j = json("ACCIDENT_CLAIM/1", records(k.kind(), k.row().accidentId, "COMPENSATION_CLAIMED").size() + 1);
        j.put("at", at.toString());
        j.put("before", before);
        j.put("amount", amount);
        j.put("by", by);
        return write(j);
    }

    private static String decisionJson(AccidentRow a, int seq) {
        Map<String, Object> j = json("ACCIDENT_DECISION/1", seq);
        j.put("code", a.compensationDecisionCd);
        j.put("at", a.compensationDecidedAt.toString());
        j.put("claim", a.compensationClaimAmt);
        j.put("approved", a.compensationApprovedAmt);
        j.put("reason", a.compensationRejectionReasonCn);
        return write(j);
    }

    /** 지금까지의 결정 회차 */
    private int seq(AccidentKind kind, long id) { return records(kind, id, "COURIER_DECIDED").size(); }

    private List<JsonNode> records(AccidentKind kind, long id, String reasonCd) {
        return mapper.history(kind.getTable(), id).stream().filter(h -> reasonCd.equals(h.get("STATUS_CHANGE_REASON_CD"))).map(h -> JSON.readTree((String) h.get("STATUS_CHANGE_REASON_CN"))).toList();
    }

    private static Map<String, Object> json(String form, Integer seq) {
        Map<String, Object> j = new LinkedHashMap<>();
        j.put("f", form);
        if (seq != null) j.put("seq", seq);
        return j;
    }

    private static String write(Map<String, Object> j) {
        String s = JSON.writeValueAsString(j);
        if (s.length() > 500) throw invalid("적은 글이 너무 깁니다. 조금 줄여 주세요.");
        return s;
    }

    /** 상태를 바꾸지 않는 기록 */
    private long record(Locked k, String statusCd, String reasonCd, String json) {
        return history.record(k.kind().getTable(), k.row().accidentId, "ACCIDENT_STATUS_CD", statusCd, statusCd, reasonCd, json, k.now()).statusHistId;
    }

    private static void amount(long amt, long limit) {
        if (amt < 1 || amt > limit) throw invalid("청구할 수 있는 금액은 1원부터 " + won(limit) + "까지입니다.");
    }

    private static void text(String v, String name) {
        if (v == null || v.isBlank() || v.strip().length() > 167) throw invalid(name + "을(를) 적어 주세요(167자까지). 이름이나 전화번호는 적지 마세요.");
    }

    private static String won(long v) { return String.format("%,d원", v); }
}
