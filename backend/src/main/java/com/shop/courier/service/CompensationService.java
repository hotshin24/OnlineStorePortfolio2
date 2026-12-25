package com.shop.courier.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.history.StatusHistory;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.courier.domain.AccidentKind;
import com.shop.courier.domain.AccidentRow;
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
 * 승인이 곧 저장이다. 승인자가 요청한 관리자를 지정해 그 처리를 직접 한다(재고 실사 조정과 같음). 청구했거나 요청한 사람은 승인하지 못한다.
 * 승인 권한 (DLV_SHIPMENT, APPROVE)은 컨트롤러가 확인한다. 사고 표에는 승인 칸이 없어 상태 이력에 정해진 형식의 JSON으로 남긴다.
 */
@Service
public class CompensationService {

    /** 승인자가 넣는 것 @param requestedBy 요청한 관리자 @param reason 승인하는 까닭 */
    public record Approval(Long requestedBy, String reason) {}

    /** 이력에서 읽은 것 @param max 가장 크게 청구했던 금액. 청구한 적이 없으면 0 @param claimants 청구하거나 청구액을 고친 관리자 */
    record Claimed(long max, Set<Long> claimants) {}

    static final String REPAYMENT = "COMPENSATION_REPAYMENT_APPROVED";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> METHODS = Set.of("BANK_TRANSFER", "FREIGHT_OFFSET", "MIXED");

    private final AccidentService accidents;
    private final AccidentMapper mapper;
    private final StatusHistory history;

    public CompensationService(AccidentService accidents, AccidentMapper mapper, StatusHistory history) {
        this.accidents = accidents;
        this.mapper = mapper;
        this.history = history;
    }

    // ---------------------------------------------------------------- 청구

    /** @param approval 같은 박스에서 같은 사고로 이미 배상을 받았을 때만 */
    @Transactional
    public Result claim(AccidentKind kind, long id, long claimAmt, LocalDateTime claimedAt, String expectedMethodCd, Approval approval, long rowVersion) {
        Locked k = accidents.locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(AccidentService.claimBlocked(a, k.lines()));
        amount(claimAmt, accidents.limit(k));
        past(claimedAt, a.courierNotifiedAt, k.now(), "청구 일시");
        if (expectedMethodCd != null && !METHODS.contains(expectedMethodCd)) throw invalid("배상 방식을 확인해 주세요.");
        AccidentRow paid = paidBefore(k);
        if (paid != null) {
            Signed s = sign(approval, claimed(kind, id, a), "같은 박스에서 같은 사고로 이미 배상을 받았습니다. 다시 청구하려면");
            record(k, a.accidentStatusCd, "DUPLICATE_CLAIM_APPROVED", approvalJson(s, claimAmt, claimAmt, paid.accidentId));
        }
        a.compensationClaimAmt = claimAmt;
        a.compensationClaimedAt = claimedAt;
        a.expectedCompensationMethodCd = expectedMethodCd;
        return accidents.move(k, State.CLAIMED, "COMPENSATION_CLAIMED", claimJson(kind, id, claimedAt, null, claimAmt));
    }

    /** 청구액 고치기. 결정을 기다리는 동안에만. 가장 크게 청구했던 금액보다 낮추면 승인이 필요하다 */
    @Transactional
    public Result changeClaim(AccidentKind kind, long id, long claimAmt, Approval approval, long rowVersion) {
        Locked k = accidents.locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(changeClaimBlocked(a));
        amount(claimAmt, accidents.limit(k));
        if (a.compensationClaimAmt == claimAmt) throw invalid("지금 청구액과 같습니다.");
        // 이의를 낸 사고에는 앞 결정이 남아 있다. 표는 결정과 청구액이 맞아야 저장된다
        if (a.compensationDecisionCd != null && !AccidentRules.validDecision(AccidentService.decision(a.compensationDecisionCd), claimAmt, or0(a.compensationApprovedAmt)))
            throw conflict("앞서 받은 결정과 맞지 않는 금액입니다. 새 결정을 받은 뒤 다시 청구해 주세요.");
        Claimed before = claimed(kind, id, a);
        if (claimAmt < before.max) record(k, a.accidentStatusCd, "REDUCTION_APPROVED", approvalJson(sign(approval, before, "청구액을 낮추려면"), before.max, claimAmt, null));
        long old = a.compensationClaimAmt;
        a.compensationClaimAmt = claimAmt;
        record(k, a.accidentStatusCd, "COMPENSATION_CLAIMED", claimJson(kind, id, k.now(), old, claimAmt));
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

    /** 청구한 사고를 가장 크게 청구했던 금액보다 덜 받고 끝내면 승인이 필요하다 */
    @Transactional
    public Result close(AccidentKind kind, long id, String reasonCd, String reasonDesc, Approval approval, long rowVersion) {
        Locked k = accidents.locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        text(reasonDesc, "까닭");
        if (!AccidentService.closeReasons(a, k.now().toLocalDate()).contains(reasonCd)) throw conflict("지금 고를 수 없는 종결 사유입니다.");
        Claimed c = claimed(kind, id, a);
        long got = or0(a.compensationReceivedAmt);
        if (got < c.max) record(k, a.accidentStatusCd, "REDUCTION_APPROVED", approvalJson(sign(approval, c, "청구한 " + won(c.max) + "보다 적은 " + won(got) + "만 받고 끝내려면"), c.max, got, null));
        a.accidentCloseReasonCd = reasonCd;
        a.nextFollowupAt = null;
        return accidents.move(k, State.CLOSED, reasonCd, reasonDesc.strip());
    }

    // ---------------------------------------------------------------- 배상을 받은 뒤 되찾은 상품 (DC-280 A)

    /** @param condition 창고에서 검수한 상품 상태 @param evidence 증빙 번호 (검수 기록, 택배사 반환 요청서 등) */
    public record Repayment(java.time.LocalDate foundOn, String condition, long repayAmt, String evidence) {}

    /**
     * 돌려줄 배상금을 승인해 남긴다. 실제로 돈을 보내는 일은 4차 정산이 한다.
     * 사고의 상태와 받은 금액, 이미 끝난 고객 환불은 바꾸지 않는다. 사고 행을 잠그므로 같은 요청이 두 번 와도 한 줄만 남는다.
     */
    @Transactional
    public Result approveRepayment(AccidentKind kind, long id, Repayment in, Approval approval, long rowVersion) {
        Locked k = accidents.locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(repayBlocked(a));
        text(in.condition(), "검수한 상품 상태");
        text(in.evidence(), "증빙 번호");
        if (in.condition().strip().length() > 60 || in.evidence().strip().length() > 60 || approval != null && approval.reason() != null && approval.reason().strip().length() > 100)
            throw invalid("상품 상태와 증빙 번호는 60자, 승인하는 까닭은 100자까지입니다.");
        if (in.foundOn() == null || in.foundOn().isAfter(k.now().toLocalDate()) || in.foundOn().isBefore(a.compensationReceivedAt.toLocalDate()))
            throw invalid("되찾은 날은 배상을 받은 날부터 오늘까지입니다.");
        long received = or0(a.compensationReceivedAmt), before = 0;
        for (JsonNode j : records(kind, id, REPAYMENT)) {
            if (j.get("evidence").asString().equals(in.evidence().strip())) {
                if (j.get("repay").asLong() == in.repayAmt() && j.get("foundOn").asString().equals(in.foundOn().toString())) return new Result(id, a.accidentStatusCd, a.rowVer);
                throw conflict("이 증빙 번호로 이미 " + won(j.get("repay").asLong()) + "을 돌려주기로 승인했습니다.");
            }
            before += j.get("repay").asLong();
        }
        if (in.repayAmt() < 1 || in.repayAmt() > received - before)
            throw invalid("돌려줄 금액은 1원부터 " + won(received - before) + "까지입니다. 받은 배상금은 " + won(received) + "입니다.");
        Signed s = sign(approval, claimed(kind, id, a), "받은 배상금을 돌려주려면");
        Map<String, Object> j = json("ACCIDENT_REPAYMENT/1", null);
        j.put("foundOn", in.foundOn().toString());
        j.put("condition", in.condition().strip());
        j.put("received", received);
        j.put("repay", in.repayAmt());
        j.put("evidence", in.evidence().strip());
        j.put("requestedBy", s.requestedBy);
        j.put("approvedBy", s.approvedBy);
        j.put("reason", s.reason);
        record(k, a.accidentStatusCd, REPAYMENT, write(j));
        return new Result(id, a.accidentStatusCd, a.rowVer);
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

    private record Signed(long requestedBy, long approvedBy, String reason) {}

    private Signed sign(Approval v, Claimed c, String what) {
        if (v == null) throw new BusinessException(ErrorCode.ACCIDENT_APPROVAL_REQUIRED, what + " 다른 관리자의 승인이 필요합니다. 승인 권한이 있는 관리자가 요청한 관리자를 지정해 처리해 주세요.");
        text(v.reason, "승인하는 까닭");
        long me = Long.parseLong(ActorContext.current().id());
        if (v.requestedBy == null || mapper.countActiveAdmin(v.requestedBy) == 0) throw invalid("요청한 관리자를 골라 주세요.");
        if (v.requestedBy == me) throw conflict("요청한 사람은 승인할 수 없습니다.");
        stop(approveBlocked(c, me));
        return new Signed(v.requestedBy, me, v.reason.strip());
    }

    private String claimJson(AccidentKind kind, long id, LocalDateTime at, Long before, long amount) {
        Map<String, Object> j = json("ACCIDENT_CLAIM/1", records(kind, id, "COMPENSATION_CLAIMED").size() + 1);
        j.put("at", at.toString());
        j.put("before", before);
        j.put("amount", amount);
        j.put("by", Long.parseLong(ActorContext.current().id()));
        return write(j);
    }

    private static String approvalJson(Signed s, long claimMax, long accepted, Long previousId) {
        Map<String, Object> j = json("ACCIDENT_APPROVAL/1", null);
        j.put("claimMax", claimMax);
        j.put("accepted", accepted);
        j.put("requestedBy", s.requestedBy);
        j.put("approvedBy", s.approvedBy);
        j.put("reason", s.reason);
        if (previousId != null) j.put("previousAccidentId", previousId);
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
    private void record(Locked k, String statusCd, String reasonCd, String json) {
        history.record(k.kind().getTable(), k.row().accidentId, "ACCIDENT_STATUS_CD", statusCd, statusCd, reasonCd, json, k.now());
    }

    private static void amount(long amt, long limit) {
        if (amt < 1 || amt > limit) throw invalid("청구할 수 있는 금액은 1원부터 " + won(limit) + "까지입니다.");
    }

    private static void text(String v, String name) {
        if (v == null || v.isBlank() || v.strip().length() > 167) throw invalid(name + "을(를) 적어 주세요(167자까지). 이름이나 전화번호는 적지 마세요.");
    }

    private static String won(long v) { return String.format("%,d원", v); }
}
