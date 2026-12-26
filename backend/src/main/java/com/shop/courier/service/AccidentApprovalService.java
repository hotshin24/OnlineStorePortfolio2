package com.shop.courier.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.courier.domain.AccidentApprovalRow;
import com.shop.courier.domain.AccidentKind;
import com.shop.courier.mapper.AccidentApprovalMapper;
import com.shop.courier.service.AccidentService.Locked;
import com.shop.courier.service.CompensationService.Plan;
import com.shop.sourcing.service.SourcingFiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.shop.courier.service.AccidentService.conflict;
import static com.shop.courier.service.AccidentService.invalid;
import static com.shop.courier.service.AccidentService.stop;

/**
 * 배송 사고의 승인: 요청 → 목록에서 승인·반려, 요청한 사람은 철회 (배송 DC-281 A).
 * 잠금은 운송장 → 사고 → 요청 순서다. 승인, 사고 저장, 이력은 한 트랜잭션이라 승인만 되고 금액이 저장되지 않는 일이 없다.
 * 요청한 뒤 사고가 바뀌었으면 승인하지 않고 "무효"로 저장한다. 다시 요청해야 한다.
 */
@Service
public class AccidentApprovalService {

    /** @param amount 합의 금액: 받을 금액, 낮춘 청구액, 다시 청구할 금액, 돌려줄 금액 @param closeReasonCd 끝내는 요청에만 @param files 증빙 1~5개 */
    public record Ask(String typeCd, long amount, String closeReasonCd, LocalDate recoveredDt, String recoveredItemCondition, String reason, String requestKey, List<byte[]> files) {}
    /** @param reason 무효이면 그 까닭 */
    public record Outcome(long approvalRequestId, String statusCd, String reason, long rowVersion) {}

    static final int MAX_FILES = 5;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AccidentService accidents;
    private final CompensationService money;
    private final AccidentApprovalMapper mapper;
    private final SourcingFiles files;
    private final com.shop.pickup.service.PickupCountService counts;
    static final String TOTAL_LOSS = "TOTAL_LOSS_CONFIRMATION";

    public AccidentApprovalService(AccidentService accidents, CompensationService money, AccidentApprovalMapper mapper, SourcingFiles files, com.shop.pickup.service.PickupCountService counts) {
        this.accidents = accidents;
        this.money = money;
        this.mapper = mapper;
        this.files = files;
        this.counts = counts;
    }

    /** 같은 요청 키로 다시 오면 처음 것을 돌려준다 */
    @Transactional
    public Outcome request(AccidentKind kind, long accidentId, Ask in, long rowVersion) {
        String key = key(in.requestKey());
        text(in.reason(), "요청 사유");
        if (in.files() == null || in.files().isEmpty() || in.files().size() > MAX_FILES) throw invalid("증빙 파일을 1개에서 " + MAX_FILES + "개까지 붙여 주세요.");
        accidents.lockForRefund(kind, accidentId);
        Locked k = accidents.locked(kind, accidentId, null);
        AccidentApprovalRow same = mapper.findByKey(key);
        if (same != null) {
            if (same.kind() != kind || same.accidentId() != accidentId || same.requestedByAdminUserId != me() || !same.approvalTypeCd.equals(in.typeCd()) || same.agreedAmt != in.amount())
                throw conflict("이미 다른 요청에 쓴 요청 키입니다.");
            return outcome(same);
        }
        if (k.row().rowVer != rowVersion) throw new com.shop.common.persistence.RowVersionConflictException(kind.getTable(), accidentId);
        AccidentApprovalRow waiting = mapper.findPending(kind, accidentId);
        if (waiting != null) {
            if (waiting.accidentRowVer == k.row().rowVer) throw conflict("이 사고에는 승인을 기다리는 요청이 이미 있습니다.");
            decide(k, mapper.lock(waiting.accidentApprovalRequestId), "INVALIDATED", STALE, null);
        }

        AccidentApprovalRow r = new AccidentApprovalRow();
        r.approvalRequestKeyVal = key;
        r.accident(kind, accidentId);
        r.approvalTypeCd = Objects.toString(in.typeCd(), "");
        r.approvalStatusCd = "PENDING";
        r.agreedAmt = in.amount();
        r.accidentCloseReasonCd = in.closeReasonCd();
        r.recoveredDt = in.recoveredDt();
        r.recoveredItemConditionCn = in.recoveredItemCondition() == null || in.recoveredItemCondition().isBlank() ? null : in.recoveredItemCondition().strip();
        r.requestReasonCn = in.reason().strip();
        Plan p = plan(k, r);
        r.maxClaimAmt = p.max();
        r.currentClaimAmt = p.current();
        r.agreedAmt = p.agreed();
        r.previous(kind, p.previousId());
        r.accidentRowVer = k.row().rowVer;
        r.statusChangedAt = r.requestedAt = k.now();
        r.requestedByAdminUserId = me();
        r.evidenceJson = evidence(accidentId, in.files());
        mapper.insert(r);
        return outcome(r);
    }

    private Plan plan(Locked k, AccidentApprovalRow r) {
        if (!TOTAL_LOSS.equals(r.approvalTypeCd)) return money.plan(k, r);
        var a = k.row();
        if (k.kind() != AccidentKind.PICKUP || !"TOTAL_LOSS".equals(a.accidentTypeCd)
                || !"CLOSED".equals(a.accidentStatusCd) || !"SETTLEMENT_CONFIRMED".equals(a.accidentCloseReasonCd)
                || !("APPROVED_FULL".equals(a.compensationDecisionCd) || "APPROVED_PARTIAL".equals(a.compensationDecisionCd))
                || a.compensationApprovedAmt == null || a.compensationApprovedAmt <= 0
                || !Objects.equals(a.compensationApprovedAmt, a.compensationReceivedAmt))
            throw conflict("배상을 인정받아 전액 수령하고 대사를 끝낸 회수 전부 분실 사고만 확정할 수 있습니다.");
        if (r.agreedAmt != 0 || r.accidentCloseReasonCd != null || r.recoveredDt != null || r.recoveredItemConditionCn != null)
            throw invalid("분실 확정은 금액 0이며 종결·회수상품 입력은 비워 주세요.");
        counts.checkAccidentLoss(k.box().waybillId);
        var c = money.claimed(k.kind(), r.accidentId(), a);
        return new Plan(c.max(), a.compensationClaimAmt == null ? 0 : a.compensationClaimAmt, 0, null);
    }

    private static final String STALE = "요청한 뒤 사고가 바뀌었습니다.";

    /** 권한 (DLV_SHIPMENT, APPROVE)은 컨트롤러가 확인한다. 무효가 되어도 저장해야 하므로 오류를 던지지 않고 결과로 알린다 */
    @Transactional
    public Outcome approve(long id, String reason, long rowVersion) {
        optional(reason);
        Locked k = lockAccident(id);
        AccidentApprovalRow r = pending(id, rowVersion);
        stop(approveBlocked(k, r, me()));
        if (r.accidentRowVer != k.row().rowVer) return decide(k, r, "INVALIDATED", STALE, null);
        try {
            Plan p = plan(k, r);   // 행 버전이 같아도 날짜나 같은 박스의 다른 사고 때문에 조건이 달라질 수 있다
            if (p.max() != r.maxClaimAmt || p.agreed() != r.agreedAmt || !Objects.equals(p.previousId(), r.previousAccidentId())) return decide(k, r, "INVALIDATED", STALE, null);
        } catch (BusinessException e) {
            return decide(k, r, "INVALIDATED", e.getMessage(), null);
        }
        if (TOTAL_LOSS.equals(r.approvalTypeCd)) counts.confirmAccidentLoss(k.box().waybillId, r.accidentId(), me());
        return decide(k, r, "APPROVED", reason, money.apply(k, r, me()));
    }

    @Transactional
    public Outcome reject(long id, String reason, long rowVersion) {
        text(reason, "반려하는 까닭");
        Locked k = lockAccident(id);
        AccidentApprovalRow r = pending(id, rowVersion);
        stop(approveBlocked(k, r, me()));
        return decide(k, r, "REJECTED", reason, null);
    }

    /** 요청한 사람이 결정 전에 거둔다 */
    @Transactional
    public Outcome withdraw(long id, String reason, long rowVersion) {
        optional(reason);
        Locked k = lockAccident(id);
        AccidentApprovalRow r = pending(id, rowVersion);
        stop(withdrawBlocked(r, me()));
        return decide(k, r, "WITHDRAWN", reason, null);
    }

    // ---------------------------------------------------------------- 지금 할 수 있는지 (조회의 actions와 같이 쓴다)

    static String decided(AccidentApprovalRow r) { return r.approvalStatusCd.equals("PENDING") ? null : "이미 결정한 요청입니다."; }

    private String approveBlocked(Locked k, AccidentApprovalRow r, long admin) {
        return approveBlocked(r, money.claimed(k.kind(), r.accidentId(), k.row()), admin);
    }

    static String approveBlocked(AccidentApprovalRow r, CompensationService.Claimed c, long admin) {
        if (decided(r) != null) return decided(r);
        return r.requestedByAdminUserId == admin ? "내가 요청한 것은 승인하거나 반려할 수 없습니다." : TOTAL_LOSS.equals(r.approvalTypeCd) ? null : CompensationService.approveBlocked(c, admin);
    }

    static String withdrawBlocked(AccidentApprovalRow r, long admin) {
        if (decided(r) != null) return decided(r);
        return r.requestedByAdminUserId == admin ? null : "요청한 사람만 거둘 수 있습니다.";
    }

    // ---------------------------------------------------------------- 도우미

    private Locked lockAccident(long id) {
        AccidentApprovalRow r = mapper.find(id);
        if (r == null) throw notFound();
        accidents.lockForRefund(r.kind(), r.accidentId());
        return accidents.locked(r.kind(), r.accidentId(), null);
    }

    private AccidentApprovalRow pending(long id, long rowVersion) {
        AccidentApprovalRow r = mapper.lock(id);
        stop(decided(r));
        if (r.rowVer != rowVersion) throw new com.shop.common.persistence.RowVersionConflictException("DLV_ACCIDENT_APPROVAL_REQUEST", id);
        return r;
    }

    private Outcome decide(Locked k, AccidentApprovalRow r, String status, String reason, Long histId) {
        r.approvalStatusCd = status;
        r.statusChangedAt = r.decidedAt = k.now();
        r.decidedByAdminUserId = me();
        r.decisionReasonCn = reason == null || reason.isBlank() ? null : reason.strip();
        r.accidentStatusHistId = histId;
        RowVersions.requireUpdated(mapper.decide(r), "DLV_ACCIDENT_APPROVAL_REQUEST", r.accidentApprovalRequestId);
        r.rowVer++;
        return outcome(r);
    }

    /** 파일은 공개 폴더가 아닌 곳에 둔다. 저장이 되돌려지면 파일도 지운다 */
    private String evidence(long accidentId, List<byte[]> bodies) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (byte[] b : bodies) {
            boolean pdf = b != null && b.length > 0 && b[0] == '%';
            SourcingFiles.Stored s = pdf ? files.putPdf("accident-approvals/" + accidentId, b) : files.putPhoto("accident-approvals/" + accidentId, b);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("n", list.size() + 1);
            m.put("type", pdf ? "PDF" : "PHOTO");
            m.put("path", s.path());
            m.put("size", b.length);
            m.put("sha256", HexFormat.of().formatHex(s.sha256()));
            list.add(m);
        }
        return JSON.writeValueAsString(list);
    }

    private static Outcome outcome(AccidentApprovalRow r) { return new Outcome(r.accidentApprovalRequestId, r.approvalStatusCd, r.decisionReasonCn, r.rowVer); }
    private static long me() { return Long.parseLong(ActorContext.current().id()); }

    private static String key(String v) {
        try {
            return UUID.fromString(Objects.toString(v)).toString();
        } catch (IllegalArgumentException e) {
            throw invalid("요청 키가 올바르지 않습니다.");
        }
    }

    private static void text(String v, String name) {
        if (v == null || v.isBlank() || v.strip().length() > 500) throw invalid(name + "을(를) 적어 주세요(500자까지). 이름이나 전화번호는 적지 마세요.");
    }

    private static void optional(String v) { if (v != null && v.strip().length() > 500) throw invalid("까닭은 500자까지입니다."); }

    static BusinessException notFound() { return new BusinessException(ErrorCode.ACCIDENT_NOT_FOUND, "승인 요청을 찾을 수 없습니다."); }
}
