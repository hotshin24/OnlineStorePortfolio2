package com.shop.courier.service;

import com.shop.courier.domain.AccidentKind;
import com.shop.courier.domain.AccidentRow;
import com.shop.courier.domain.AccidentRow.Box;
import com.shop.courier.domain.AccidentRow.BoxLine;
import com.shop.courier.mapper.AccidentMapper;
import com.shop.pickup.rule.AccidentRules.State;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 배송 사고 조회. 개인정보가 없다(상품 이름과 주문번호까지). 단추마다 누를 수 없는 까닭을 함께 준다 */
@Service
public class AccidentQueryService {

    public record Search(String trackingNo, String caseNo, String status, String type, Long responsibleAdminId, Boolean openOnly, Boolean followupDue, Integer noticeDueDays, Integer page, Integer size, String sort) {}
    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items) {}
    /** @param responsibleAdminNm 담당 관리자 이름. 없으면 null @param pastAccidents 같은 박스의 다른 사고 */
    public record Detail(AccidentRow accident, String responsibleAdminNm, Box box, List<BoxLine> lines, List<AccidentRow> pastAccidents, List<Map<String, Object>> history, long remainingLimitAmt,
                         Map<String, String> actions, List<String> closeReasons, Approvals approvals, List<Long> pickupRequestIds) {}
    /**
     * @param claimMaxAmt 가장 크게 청구했던 금액. 이보다 낮추거나 덜 받고 끝내면 승인이 필요하다
     * @param claim 다시 청구할 때 승인이 필요한지 @param close 지금 끝낼 때 승인이 필요한지
     * @param pending 승인을 기다리는 요청. 없으면 null
     * @param repaidAmt 되찾은 상품 때문에 이미 돌려주기로 승인한 배상금의 합. 받은 배상금에서 이것을 뺀 만큼 더 돌려줄 수 있다
     * @param blockedReason 지금 보는 관리자가 승인할 수 없는 까닭. 권한은 따로 본다
     */
    public record Approvals(long claimMaxAmt, boolean claim, boolean close, String blockedReason, PendingApproval pending, long repaidAmt) {}
    /** @param stale 요청한 뒤 사고가 바뀌어 지금 승인하면 무효가 된다 */
    public record PendingApproval(long approvalRequestId, String typeCd, long agreedAmt, long requestedBy, String requestedByNm, java.time.LocalDateTime requestedAt, boolean stale) {}
    /** 등록 창: 박스와 지난 사고 */
    public record BoxView(Box box, List<BoxLine> lines, List<AccidentRow> accidents) {}

    private final AccidentMapper mapper;
    private final AccidentService service;
    private final CompensationService compensation;
    private final com.shop.courier.mapper.AccidentApprovalMapper approvalRows;
    private final Clock clock;

    public AccidentQueryService(AccidentMapper mapper, AccidentService service, CompensationService compensation, com.shop.courier.mapper.AccidentApprovalMapper approvalRows, Clock clock) {
        this.approvalRows = approvalRows;
        this.compensation = compensation;
        this.mapper = mapper;
        this.service = service;
        this.clock = clock;
    }

    /** @param scopes 담당 창고. 전체 담당이면 null */
    @Transactional(readOnly = true)
    public Page list(AccidentKind kind, Search s, List<Long> scopes) {
        int page = s.page() == null ? 1 : Math.max(1, s.page()), size = s.size() == null ? 50 : Math.min(100, Math.max(1, s.size()));
        if (scopes != null && scopes.isEmpty()) return new Page(page, size, 0, List.of());
        LocalDate today = LocalDate.now(clock);
        Map<String, Object> f = new HashMap<>();
        f.put("scopes", scopes);
        f.put("trackingNo", blank(s.trackingNo()));
        f.put("caseNo", blank(s.caseNo()));
        f.put("status", blank(s.status()));
        f.put("type", blank(s.type()));
        f.put("adminId", s.responsibleAdminId());
        f.put("openOnly", Boolean.TRUE.equals(s.openOnly()));
        f.put("followupBefore", Boolean.TRUE.equals(s.followupDue()) ? today.plusDays(1).atStartOfDay() : null);
        f.put("noticeBefore", s.noticeDueDays() == null ? null : today.plusDays(Math.min(60, Math.max(0, s.noticeDueDays()))));
        f.put("today", today);
        f.put("byDue", "DUE".equals(s.sort()));   // 가까운 기한부터. 기한이 없으면 뒤
        f.put("size", size);
        f.put("offset", (long) (page - 1) * size);
        return new Page(page, size, mapper.count(kind, f), mapper.list(kind, f));
    }

    @Transactional(readOnly = true)
    public Detail detail(AccidentKind kind, long id) {
        Long waybillId = mapper.findWaybillId(kind, id);
        if (waybillId == null) throw AccidentService.notFound();
        Box box = mapper.findBox(kind, waybillId);
        List<BoxLine> lines = mapper.findLines(kind, waybillId);
        List<AccidentRow> all = mapper.findByBox(kind, waybillId);
        AccidentRow a = all.stream().filter(x -> x.accidentId == id).findFirst().orElseThrow(AccidentService::notFound);
        List<String> close = AccidentService.closeReasons(a, LocalDate.now(clock));
        Map<String, String> actions = new LinkedHashMap<>();
        actions.put("EDIT", AccidentService.editBlocked(a));
        actions.put("CHANGE_TYPE", AccidentService.editBlocked(a) != null ? AccidentService.editBlocked(a) : a.compensationClaimedAt != null ? "배상을 청구한 사고는 유형을 바꿀 수 없습니다."
                : lines.stream().anyMatch(l -> AccidentService.linked(l, id)) ? "상품을 이은 사고는 유형을 바꿀 수 없습니다." : null);
        actions.put("LINK_ITEMS", AccidentService.linkBlocked(a));
        actions.put("NOTIFY", AccidentService.moveBlocked(a, State.NOTIFIED));
        actions.put("ACCEPTED", AccidentService.moveBlocked(a, State.ACCEPTED));
        actions.put("CLAIM", AccidentService.claimBlocked(a, lines));
        actions.put("CHANGE_CLAIM", CompensationService.changeClaimBlocked(a));
        actions.put("DECIDE", AccidentService.moveBlocked(a, State.DECIDED));
        actions.put("CORRECT_DECISION", CompensationService.correctBlocked(a));
        actions.put("OBJECT", CompensationService.objectBlocked(a));
        actions.put("RECEIVE", CompensationService.receiveBlocked(a));
        actions.put("PROOF", AccidentService.proofBlocked(a));
        actions.put("SUPPLEMENT_REQUEST", AccidentService.supplementRequestBlocked(a));
        actions.put("SUPPLEMENT_SUBMIT", AccidentService.supplementSubmitBlocked(a));
        actions.put("CLOSE", close.isEmpty() ? "끝난 사고입니다." : null);
        CompensationService.Claimed c = compensation.claimed(kind, id, a);
        com.shop.common.actor.Actor me = com.shop.common.actor.ActorContext.current();
        com.shop.courier.domain.AccidentApprovalRow w = approvalRows.findPending(kind, id);
        Approvals approvals = new Approvals(c.max(), CompensationService.paidBefore(all, a) != null, CompensationService.closeNeedsApproval(a, c),
                me.type() == com.shop.common.actor.ActorType.ADMIN ? CompensationService.approveBlocked(c, Long.parseLong(me.id())) : "관리자만 승인합니다.",
                w == null ? null : new PendingApproval(w.accidentApprovalRequestId, w.approvalTypeCd, w.agreedAmt, w.requestedByAdminUserId, mapper.adminName(w.requestedByAdminUserId), w.requestedAt, w.accidentRowVer != a.rowVer), approvalRows.sumRepaid(kind, id));
        return new Detail(a, a.responsibleAdminUserId == null ? null : mapper.adminName(a.responsibleAdminUserId), box, lines, all.stream().filter(x -> x != a).toList(), mapper.history(kind.getTable(), id), service.limit(box, all, id), actions, close, approvals,
                kind == AccidentKind.PICKUP ? mapper.findPickupRequestIds(waybillId) : List.of());
    }

    @Transactional(readOnly = true)
    public BoxView box(AccidentKind kind, long waybillId) {
        Box box = mapper.findBox(kind, waybillId);
        if (box == null) throw AccidentService.notFound();
        return new BoxView(box, mapper.findLines(kind, waybillId), mapper.findByBox(kind, waybillId));
    }

    /** 담당으로 고를 수 있는 관리자 (사용 중) */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> admins() { return mapper.activeAdmins(); }

    /** 창고 범위 검사에 쓴다. 없으면 null */
    @Transactional(readOnly = true)
    public Long warehouseOfAccident(AccidentKind kind, long id) {
        Long waybillId = mapper.findWaybillId(kind, id);
        return waybillId == null ? null : warehouseOfBox(kind, waybillId);
    }

    @Transactional(readOnly = true)
    public Long warehouseOfBox(AccidentKind kind, long waybillId) {
        Box box = mapper.findBox(kind, waybillId);
        return box == null ? null : box.warehouseId;
    }

    private static String blank(String v) { return v == null || v.isBlank() ? null : v.strip(); }
}
