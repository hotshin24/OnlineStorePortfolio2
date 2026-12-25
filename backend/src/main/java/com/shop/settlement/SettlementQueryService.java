package com.shop.settlement;

import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.settlement.SettlementMapper.DifferenceWrite;
import com.shop.settlement.SettlementViews.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 월 마감 화면과 대사 차이 화면의 조회, 차이 건의 맡기와 해결 (IM-1602 A, IM-1606 A). 마감 상태는 SettlementClosingService가 바꾼다.
 * 막는 까닭은 여기 한 곳에서 정하고, 마감을 만들 때도 같은 checks를 쓴다.
 */
@Service
public class SettlementQueryService {

    public static final String CLOSING = "SCM_SETTLEMENT_CLOSING", RECONCILIATION = "SCM_SETTLEMENT_RECONCILIATION";
    private static final Set<String> COST_STATUS = Set.of("CONFIRMED", "ESTIMATED", "UNKNOWN"), DIFFERENCE_STATUS = Set.of("UNSOLVED", "ALL", "OPEN", "IN_PROGRESS", "RESOLVED", "EXPLAINED");
    /** 승인된 손실·조정 줄이 있으면 LOSS_POSTED만, 없으면 나머지만 고를 수 있다. 손실로 넣고 다른 까닭으로 닫으면 두 번 처리한 셈이 된다 */
    private static final List<String> RESOLUTIONS = List.of("OUR_RECORD_FIXED", "COUNTERPART_CORRECTED", "ACCEPTED", "NEXT_PERIOD_MATCHED");

    private static final String WAITING = "이 차이로 올린 손실·조정 요청이 승인을 기다립니다. 먼저 승인하거나 거두세요.";

    private final SettlementMapper mapper;
    private final SettlementSource source;
    private final Clock clock;
    private final ObjectProvider<InventoryClosingStatus> inventoryClosing;
    private final JournalService journals;

    public SettlementQueryService(SettlementMapper mapper, SettlementSource source, Clock clock, ObjectProvider<InventoryClosingStatus> inventoryClosing, JournalService journals) {
        this.journals = journals;
        this.inventoryClosing = inventoryClosing;
        this.mapper = mapper;
        this.source = source;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)   // 한 화면의 숫자가 같은 때의 것이 되게
    public ClosingList closings(String year) {
        if (year != null && !year.matches("[0-9]{4}")) throw invalid("연도는 네 자리 숫자입니다.");
        List<ClosingRow> rows = mapper.findClosings(year).stream().map(c -> row(c, facts(c.closingYm))).toList();
        return new ClosingList(SettlementViews.DB, source.fakeVendorYn(), mapper.findClosingYears(), rows);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ClosingDetail closing(String ym, List<String> permissions) {
        Closing c = find(ym);
        Facts f = withJournals(c, facts(c.closingYm));
        List<Check> checks = checks(c, f);
        ClosingRow r = row(c, f);
        String policy = "OPEN".equals(c.settlementClosingStatusCd) ? JournalPolicy.CURRENT : c.accountingPolicyVer;
        return new ClosingDetail(SettlementViews.DB, source.fakeVendorYn(), policy, JournalPolicy.reviewed(policy) ? "Y" : "N", r.closingYm(), r.settlementClosingStatusCd(), r.preClosedAt(), r.preClosedByAdminNm(), r.closedAt(), r.closedByAdminNm(),
                r.handedOverAt(), r.handedOverByAdminNm(), r.finalizedAt(), r.finalizedByAdminNm(), r.openDifferenceCnt(), r.blockCnt(), r.closeCancelCnt(), c.rowVer, c.closingNoteCn, c.closeCancelReasonCn,
                f.calculatedAt, f.openDifferenceAmt, f.unknownCostItemCnt, f.provisionalReceiptCnt, f.estimatedCostItemCnt, f.pendingAdjustmentCnt, f.pendingOpeningBalanceCnt, checks,
                mapper.findRevenues(c.closingYm), mapper.findBalances(c.closingYm), mapper.findVats(c.closingYm), mapper.findJournals(c.settlementClosingId), f.debitTotalAmt, f.creditTotalAmt,
                mapper.findClosingHistory(c.settlementClosingId), closingActions(c, checks, permissions));
    }

    /** 권한이 있는 단추만. 값은 막는 까닭이고 null이면 할 수 있다. 앞뒤 달과 가마감한 사람은 누를 때 서버가 다시 본다 */
    private static Map<String, String> closingActions(Closing c, List<Check> checks, List<String> permissions) {
        String st = c.settlementClosingStatusCd, not = "지금 상태에서는 할 수 없습니다.";
        Map<String, String> m = new LinkedHashMap<>();
        if (permissions.contains(CLOSING + ":WRITE")) m.put("preClose", "OPEN".equals(st) ? null : not);
        if (!permissions.contains(CLOSING + ":APPROVE")) return m;
        m.put("close", !"PRE_CLOSED".equals(st) ? "가마감한 달만 마감할 수 있습니다." : checks.stream().filter(k -> "CLOSE".equals(k.levelCd())).map(Check::messageCn).findFirst().orElse(null));
        m.put("handOver", !"CLOSED".equals(st) ? "마감한 달만 넘길 수 있습니다." : c.handedOverAt != null ? "이미 회계에 넘겼습니다." : null);
        m.put("cancelClose", !"CLOSED".equals(st) ? not : c.handedOverAt != null ? "회계에 넘긴 달은 취소할 수 없습니다." : null);
        m.put("finalize", !"CLOSED".equals(st) ? not : c.handedOverAt == null ? "회계에 넘긴 달만 확정할 수 있습니다." : null);
        return m;
    }

    /** 마감하는 트랜잭션이 달을 잠근 뒤 다시 보는 까닭 */
    List<Check> checksNow(String ym) {
        return checks(mapper.findClosing(ym), facts(ym));
    }

    /** 가마감을 막을 금액을 미리 보인다. 원천을 다시 세므로 한 달을 볼 때만 */
    private Facts withJournals(Closing c, Facts f) {
        if ("OPEN".equals(c.settlementClosingStatusCd)) f.journalProblems = journals.compute(YearMonth.of(Integer.parseInt(c.closingYm.substring(0, 4)), Integer.parseInt(c.closingYm.substring(4))), JournalPolicy.CURRENT).problems();
        return f;
    }

    int openDifferenceCnt(String ym) { return facts(ym).openDifferenceCnt; }

    @Transactional(readOnly = true)
    public ItemCostPage itemCosts(String ym, String status, int page, int size) {
        if (status != null && !COST_STATUS.contains(status)) throw invalid("원가 상태가 맞지 않습니다.");
        String m = find(ym).closingYm;
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        return new ItemCostPage(SettlementViews.DB, source.fakeVendorYn(), p, s, mapper.countItemCosts(m, status), mapper.findItemCosts(m, status, s, Math.multiplyExact(p - 1, s)));
    }

    // ---------------------------------------------------------------- 마감을 막는 까닭

    /**
     * 그 달에 무엇이 남았나. CLOSE 마감을 막음, FINALIZE 결산 확정을 막음, MEMO 마감 메모가 필요함, NOTE 알림, OK 통과.
     * 마감한 달도 지금 상태로 다시 본다. 마감한 뒤 생긴 차이가 보이게 하기 위해서다
     */
    static List<Check> checks(Closing c, Facts f) {
        List<Check> out = new ArrayList<>();
        out.add(f.inventoryClosed == null ? new Check("INVENTORY_CLOSING", "CLOSE", "같은 달의 재고 월 마감이 끝났는지 아직 확인할 수 없습니다. 재고 월 마감 기능이 이어진 뒤에 마감할 수 있습니다.")
                : f.inventoryClosed ? new Check("INVENTORY_CLOSING", "OK", "같은 달의 재고 월 마감이 끝났습니다.") : new Check("INVENTORY_CLOSING", "CLOSE", "같은 달의 재고 월 마감을 먼저 끝내야 합니다."));
        out.add(f.unknownCostItemCnt > 0 ? new Check("UNKNOWN_COST", "CLOSE", "원가를 모르는 품목이 " + f.unknownCostItemCnt + "개 있습니다. 가마감까지만 할 수 있습니다.")
                : new Check("UNKNOWN_COST", "OK", "원가를 모르는 품목이 없습니다."));
        if (f.estimatedCostItemCnt > 0) out.add(new Check("ESTIMATED_COST", "NOTE", "승인된 추정 원가를 쓴 품목이 " + f.estimatedCostItemCnt + "개 있습니다. 보고서에 추정이라고 표시합니다."));
        out.add(f.provisionalReceiptCnt > 0 ? new Check("PROVISIONAL_RECEIPT", "CLOSE", "이 달 입고 가운데 원가가 확정되지 않은 것이 " + f.provisionalReceiptCnt + "건 있습니다(추정 운임 포함). 가마감까지만 할 수 있습니다.")
                : new Check("PROVISIONAL_RECEIPT", "OK", "이 달 입고의 원가가 모두 확정됐습니다."));
        out.add(f.journalRowCnt == 0 ? new Check("JOURNAL_BALANCE", "CLOSE", "이 달의 집계와 전기 자료를 아직 만들지 않았습니다.")
                : f.debitTotalAmt != f.creditTotalAmt ? new Check("JOURNAL_BALANCE", "CLOSE", "차변과 대변의 합이 " + String.format("%,d", Math.abs(f.debitTotalAmt - f.creditTotalAmt)) + "원 다릅니다.")
                : new Check("JOURNAL_BALANCE", "OK", "차변과 대변의 합이 같습니다."));
        if (f.journalProblems != null && !f.journalProblems.isEmpty()) out.add(new Check("JOURNAL_UNMAPPED", "CLOSE", "계정이 정해지지 않은 금액이 있어 가마감할 수 없습니다: " + String.join(", ", f.journalProblems)));
        out.add(f.openDifferenceCnt > 0 ? new Check("OPEN_DIFFERENCE", "MEMO", "풀리지 않은 대사 차이가 " + f.openDifferenceCnt + "건 있습니다. 마감하려면 까닭을 적어야 합니다.")
                : new Check("OPEN_DIFFERENCE", "OK", "풀리지 않은 대사 차이가 없습니다."));
        if (f.olderOpenDifferenceCnt > 0) out.add(new Check("OLDER_OPEN_DIFFERENCE", "NOTE", "앞선 달의 풀리지 않은 차이가 " + f.olderOpenDifferenceCnt + "건 있습니다."));
        if (f.pendingAdjustmentCnt > 0) out.add(new Check("PENDING_ADJUSTMENT", "MEMO", "승인을 기다리는 손실·조정 요청이 " + f.pendingAdjustmentCnt + "건 있습니다. 마감하려면 까닭을 적어야 하고, 마감하면 이 요청은 승인할 수 없습니다."));
        if (f.pendingOpeningBalanceCnt > 0) out.add(new Check("PENDING_OPENING_BALANCE", "CLOSE", "승인을 기다리는 처음 값이 " + f.pendingOpeningBalanceCnt + "건 있습니다."));
        return out;
    }

    private Facts facts(String ym) {
        YearMonth m = YearMonth.of(Integer.parseInt(ym.substring(0, 4)), Integer.parseInt(ym.substring(4)));
        Facts f = mapper.findFacts(ym, m.atDay(1), m.plusMonths(1).atDay(1));
        InventoryClosingStatus inventory = inventoryClosing.getIfAvailable();
        f.inventoryClosed = inventory == null ? null : inventory.closed(m);
        return f;
    }

    /** 마감한 달의 차이 건수는 마감할 때 적어 둔 수가 아니라 지금 남은 수다. 화면이 같은 뜻으로 읽게 한다 */
    private static ClosingRow row(Closing c, Facts f) {
        int blocks = (int) checks(c, f).stream().filter(k -> "CLOSE".equals(k.levelCd()) || "FINALIZE".equals(k.levelCd())).count();
        return new ClosingRow(c.closingYm.substring(0, 4) + "-" + c.closingYm.substring(4), c.settlementClosingStatusCd, c.preClosedAt, c.preClosedByAdminNm, c.closedAt, c.closedByAdminNm,
                c.handedOverAt, c.handedOverByAdminNm, c.finalizedAt, c.finalizedByAdminNm, f.openDifferenceCnt, "FINALIZED".equals(c.settlementClosingStatusCd) ? 0 : blocks, c.closeCancelCnt);
    }

    private Closing find(String ym) {
        String m;
        try {
            m = String.format("%04d%02d", YearMonth.parse(String.valueOf(ym)).getYear(), YearMonth.parse(ym).getMonthValue());
        } catch (DateTimeException e) {
            throw invalid("연월은 2026-11처럼 적습니다.");
        }
        Closing c = mapper.findClosing(m);
        if (c == null) throw new BusinessException(ErrorCode.SETTLEMENT_NOT_FOUND, "아직 열지 않은 정산 달입니다.");
        return c;
    }

    // ---------------------------------------------------------------- 대사 차이

    @Transactional(readOnly = true)
    public DifferencePage differences(DifferenceSearch q, int page, int size) {
        if (!DIFFERENCE_STATUS.contains(q.status())) throw invalid("차이 상태가 맞지 않습니다.");
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        List<Difference> items = mapper.findDifferences(q, s, Math.multiplyExact(p - 1, s));
        items.forEach(d -> d.fakeVendorYn = source.fakeVendorYn(d.reconciliationKindCd));
        long open = mapper.countDifferences(new DifferenceSearch(null, null, "UNSOLVED", null, null, null, false));
        return new DifferencePage(SettlementViews.DB, source.fakeVendorYn(), p, s, mapper.countDifferences(q), open, items);
    }

    @Transactional(readOnly = true)
    public DifferenceDetail difference(long id, long adminId, List<String> permissions) {
        Difference d = mapper.findDifference(id);
        if (d == null) throw new BusinessException(ErrorCode.SETTLEMENT_NOT_FOUND, "없는 차이 건입니다.");
        d.fakeVendorYn = source.fakeVendorYn(d.reconciliationKindCd);
        String state = mapper.findAdjustmentState(id);
        Map<String, String> actions = new LinkedHashMap<>();
        if (permissions.contains(RECONCILIATION + ":WRITE")) {
            actions.put("assign", assignBlocked(d, adminId));
            String blocked = resolveBlocked(d, adminId);
            actions.put("resolve", blocked == null && "WAITING".equals(state) ? WAITING : blocked);
            actions.put("reraise", reraiseBlocked(d, state));
        }
        return new DifferenceDetail(SettlementViews.DB, d, "POSTED".equals(state) ? List.of("LOSS_POSTED") : RESOLUTIONS, actions);
    }

    /** 내가 맡는다. 다른 담당자의 것도 넘겨받을 수 있다 */
    @Transactional
    public void assign(long id, long adminId, long rowVer) {
        Difference d = seen(id, rowVer);
        allow(assignBlocked(d, adminId));
        RowVersions.requireUpdated(mapper.assignDifference(write(id, adminId, rowVer)), "SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE", id);
    }

    /** 맡은 사람만 해결한다. 화면에서 본 뒤 대사가 금액을 고쳤으면 409이고, 새 금액을 보고 다시 처리한다 */
    @Transactional
    public void resolve(long id, long adminId, String resolutionCd, String memo, long rowVer) {
        if (!"LOSS_POSTED".equals(resolutionCd) && !RESOLUTIONS.contains(String.valueOf(resolutionCd))) throw invalid("지금 고를 수 없는 처리 방법입니다.");
        if (memo == null || memo.isBlank() || memo.strip().length() > 334) throw invalid("처리 내용을 334자 안으로 적으세요.");
        Difference d = seen(id, rowVer);
        allow(resolveBlocked(d, adminId));
        checkAdjustment(id, resolutionCd);
        DifferenceWrite w = write(id, adminId, rowVer);
        w.differenceResolutionCd = resolutionCd;
        w.handlingMemoCn = memo.strip();
        w.resolvedAt = LocalDateTime.now(clock);
        RowVersions.requireUpdated(mapper.resolveDifference(w), "SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE", id);
        checkAdjustment(id, resolutionCd);   // 차이 건을 잠근 뒤에 다시 본다. 요청과 승인도 이 행을 잠근다
    }

    /**
     * 닫은 차이를 사유와 함께 새 건으로 올린다 (WC-465 A). 앞 건의 처리와 메모는 그대로 남는다.
     *
     * @return 새 건 번호
     */
    @Transactional
    public long reraise(long id, String reason, long rowVer) {
        if (reason == null || reason.isBlank() || reason.strip().length() > 320) throw invalid("다시 올리는 까닭을 320자 안으로 적으세요.");
        Difference d = seen(id, rowVer);
        allow(reraiseBlocked(d, mapper.findAdjustmentState(id)));
        DifferenceWrite w = write(id, 0, rowVer);
        w.handlingMemoCn = "다시 올림: " + reason.strip();
        w.resolvedAt = LocalDateTime.now(clock);
        try {
            if (mapper.reraiseDifference(w) != 1) allow("이미 더 새로운 건이 있습니다.");
        } catch (org.springframework.dao.DuplicateKeyException e) {
            allow("이미 더 새로운 건이 있습니다.");   // 대사나 다른 담당자가 방금 만들었다
        }
        return w.newDifferenceId;
    }

    private void checkAdjustment(long id, String resolutionCd) {
        String state = mapper.findAdjustmentState(id);
        if ("WAITING".equals(state)) allow(WAITING);
        if ("POSTED".equals(state) != "LOSS_POSTED".equals(resolutionCd)) throw invalid("지금 고를 수 없는 처리 방법입니다.");
    }

    private Difference seen(long id, long rowVer) {
        Difference d = mapper.findDifference(id);
        if (d == null) throw new BusinessException(ErrorCode.SETTLEMENT_NOT_FOUND, "없는 차이 건입니다.");
        RowVersions.requireUpdated(d.rowVer == rowVer ? 1 : 0, "SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE", id);
        return d;
    }

    private static DifferenceWrite write(long id, long adminId, long rowVer) {
        DifferenceWrite w = new DifferenceWrite();
        w.reconciliationDifferenceId = id;
        w.adminUserId = adminId;
        w.rowVer = rowVer;
        return w;
    }

    private static boolean open(Difference d) { return "OPEN".equals(d.differenceStatusCd) || "IN_PROGRESS".equals(d.differenceStatusCd); }

    private static String assignBlocked(Difference d, long adminId) {
        if (!open(d)) return "이미 끝난 차이입니다.";
        return d.responsibleAdminUserId != null && d.responsibleAdminUserId == adminId ? "이미 맡은 차이입니다." : null;
    }

    private static String resolveBlocked(Difference d, long adminId) {
        if (!open(d)) return "이미 끝난 차이입니다.";
        return d.responsibleAdminUserId == null || d.responsibleAdminUserId != adminId ? "먼저 담당자로 맡아야 합니다." : null;
    }

    /** 원장에 살아 있는 손실을 둔 채 다시 올리면 같은 손실을 두 번 넣을 수 있다 */
    private static String reraiseBlocked(Difference d, String adjustmentState) {
        if (!"RESOLVED".equals(d.differenceStatusCd)) return "끝난 차이만 다시 올릴 수 있습니다.";
        return "POSTED".equals(adjustmentState) ? "손실로 넣은 차이입니다. 손실·조정 원장을 먼저 정정하세요." : null;
    }

    private static void allow(String blocked) { if (blocked != null) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, blocked); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.SETTLEMENT_INVALID, m); }
}
