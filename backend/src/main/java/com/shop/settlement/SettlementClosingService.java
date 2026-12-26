package com.shop.settlement;

import com.shop.admin.service.ActionLogWriter;
import com.shop.settlement.SettlementClosingMapper.Reopening;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.settlement.SettlementClosingMapper.Change;
import com.shop.settlement.SettlementClosingMapper.Month;
import com.shop.settlement.SettlementClosingMapper.UnbookedRefund;
import com.shop.settlement.SettlementViews.Check;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 정산 달의 상태를 바꾼다: 가마감, 마감, 마감 취소, 회계 전달, 결산 확정 (WC-47 A, WC-48 A, WC-51 A). 막는 까닭은 조회 화면과 같은 checks를 쓴다.
 * 다시 열기는 이미 접수한 요청을 다른 사람이 승인할 때만 허용한다(WC-460 A). 마감 취소는 가마감으로만 돌아간다.
 */
@Service
public class SettlementClosingService {

    static final String TABLE = "SCM_SETTLEMENT_MONTHLY_CLOSING";

    private final SettlementClosingMapper mapper;
    private final SettlementQueryService query;
    private final ItemCostService costs;
    private final RevenueService revenue;
    private final JournalService journals;
    private final BalanceService balances;
    private final StatusHistory history;
    private final Clock clock;
    private final ActionLogWriter actions;

    public SettlementClosingService(SettlementClosingMapper mapper, SettlementQueryService query, ItemCostService costs, RevenueService revenue, JournalService journals, BalanceService balances, StatusHistory history, Clock clock, ActionLogWriter actions) {
        this.actions = actions;
        this.mapper = mapper;
        this.query = query;
        this.costs = costs;
        this.revenue = revenue;
        this.journals = journals;
        this.balances = balances;
        this.history = history;
        this.clock = clock;
    }

    /** 그 달의 원가, 월 매출, 월 잔액, 전기 자료를 다시 만들고 가마감한다. 하나라도 실패하면 모두 되돌린다. @param adminId 배치가 하면 null @return 정산 달 번호 */
    @Transactional
    public long preClose(YearMonth ym, Long adminId, Long rowVer) {
        List<Month> all = mapper.lockMonths();
        Month m = find(all, ym, "OPEN", rowVer), before = neighbor(all, m, -1);
        LocalDate next = ym.plusMonths(1).atDay(1);
        if (LocalDate.now(clock).isBefore(next)) throw state("그 달이 끝난 뒤에 가마감할 수 있습니다.");
        if (before != null && "OPEN".equals(before.settlementClosingStatusCd)) throw state("앞 달(" + before.closingYm + ")을 먼저 가마감하세요.");
        if (all.stream().anyMatch(x -> x.closingYm.compareTo(m.closingYm) > 0 && !"OPEN".equals(x.settlementClosingStatusCd))) throw state("뒤의 달부터 열어야 합니다.");
        UnbookedRefund u = mapper.findUnbookedMissingRefunds(m.closingYm, next);
        if (u.cnt > 0) throw state("받지 못한 상품을 환불했는데 매출에서 빼지 않은 주문 상품이 " + u.cnt + "건, " + String.format("%,d", u.amt) + "원 있습니다. 이 환불을 적는 방법이 정해진 뒤에 가마감할 수 있습니다.");
        Reopening request = mapper.lockReopening(m.settlementClosingId);
        if (m.closingVersionNo > 0 || request != null) {
            if (request == null || !"APPROVED".equals(request.closingReopeningStatusCd)
                    || request.beforeClosingVersionNo != m.closingVersionNo || !mapper.sameJournal(request.closingReopeningId, m.settlementClosingId))
                throw state("다시 열기 승인 내역과 앞 전기 자료가 맞지 않습니다.");
        }
        costs.prepare(ym);
        revenue.aggregate(m.closingYm);   // 원가를 채운 뒤에 더해야 월 매출의 원가가 맞다
        balances.prepare(ym, m.settlementClosingId, before == null);
        journals.build(ym, m.settlementClosingId);
        Change c = change(m, adminId, null);
        c.accountingPolicyVer = JournalPolicy.CURRENT;
        long id = done(mapper.preClose(c), m, "PRE_CLOSED", null, c.at);
        if (request != null) {
            c.reopeningId = request.closingReopeningId;
            c.reopeningVer = request.rowVer;
            if (mapper.finishReopening(c) != 1) throw state("다시 가마감할 요청이 바뀌었습니다.");
        }
        return id;
    }

    /** 요청만 만들며 달이나 전기 자료를 바꾸지 않는다. 기존 WC-460 승인 경로가 이 요청을 사용한다. */
    @Transactional
    public void requestReopening(YearMonth ym, long adminId, String reason, long rowVer) {
        List<Month> all = mapper.lockMonths();
        Month m = all.stream().filter(x -> x.closingYm.equals(ItemCostService.ym(ym))).findFirst()
                .orElseThrow(() -> state("정산 달이 없습니다."));
        RowVersions.requireUpdated(m.rowVer == rowVer ? 1 : 0, TABLE, m.settlementClosingId);
        if (!("PRE_CLOSED".equals(m.settlementClosingStatusCd) || "CLOSED".equals(m.settlementClosingStatusCd))
                || m.handedOverAt != null || m.closingVersionNo < 1)
            throw state("회계에 넘기기 전 가마감 또는 마감한 달만 다시 열 수 있습니다.");
        if (all.stream().anyMatch(x -> x.closingYm.compareTo(m.closingYm) > 0 && !"OPEN".equals(x.settlementClosingStatusCd)))
            throw state("뒤의 달부터 열어야 합니다.");
        if (mapper.lockReopening(m.settlementClosingId) != null) throw state("진행 중인 다시 열기 요청이 있습니다.");
        RowVersions.requireUpdated(mapper.requestReopening(change(m, adminId, text(reason, true, "다시 여는 까닭을 적으세요."))), TABLE, m.settlementClosingId);
    }

    @Transactional
    public Reopening reopening(YearMonth ym) {
        Month m = mapper.lockMonths().stream().filter(x -> x.closingYm.equals(ItemCostService.ym(ym))).findFirst()
                .orElseThrow(() -> state("정산 달이 없습니다."));
        return mapper.lockReopening(m.settlementClosingId);
    }

    /** 아직 승인하지 않은 요청만 거두거나 반려한다. 달이나 전기 자료는 바꾸지 않는다. */
    @Transactional
    public void decideReopening(YearMonth ym, long requestId, long adminId, long rowVer, String reason, boolean withdraw) {
        Month m = mapper.lockMonths().stream().filter(x -> x.closingYm.equals(ItemCostService.ym(ym))).findFirst()
                .orElseThrow(() -> state("정산 달이 없습니다."));
        Reopening r = mapper.lockReopening(m.settlementClosingId);
        if (r == null || r.closingReopeningId != requestId || r.rowVer != rowVer || !"REQUESTED".equals(r.closingReopeningStatusCd))
            throw state("다시 열기 요청이 바뀌었습니다.");
        if (withdraw != (adminId == r.requestedByAdminUserId))
            throw state(withdraw ? "요청한 사람만 거둘 수 있습니다." : "요청한 사람은 반려할 수 없습니다.");
        Change c = change(m, adminId, text(reason, true, "판단 사유를 적으세요."));
        c.reopeningId = requestId; c.reopeningVer = rowVer;
        c.decisionCd = withdraw ? "WITHDRAWN" : "REJECTED";
        RowVersions.requireUpdated(mapper.decideReopening(c), "SCM_SETTLEMENT_CLOSING_REOPENING", requestId);
    }

    /** 요청 당시 전기 자료는 다음 가마감 때까지 그대로 둔다. */
    @Transactional
    public void approveReopening(YearMonth ym, long requestId, long adminId, long rowVer) {
        List<Month> all = mapper.lockMonths();
        Month m = all.stream().filter(x -> x.closingYm.equals(ItemCostService.ym(ym))).findFirst()
                .orElseThrow(() -> state("정산 달이 없습니다."));
        Reopening r = mapper.lockReopening(m.settlementClosingId);
        if (r == null || r.closingReopeningId != requestId || r.rowVer != rowVer || !"REQUESTED".equals(r.closingReopeningStatusCd))
            throw state("다시 열기 요청이 바뀌었습니다.");
        if (adminId == r.requestedByAdminUserId) throw state("다시 열기를 요청한 사람은 승인할 수 없습니다.");
        if (m.handedOverAt != null || !m.settlementClosingStatusCd.equals(r.beforeClosingStatusCd)
                || m.closingVersionNo != r.beforeClosingVersionNo || !Objects.equals(m.accountingPolicyVer, r.beforeAccountingPolicyVer))
            throw state("회계에 넘겼거나 마감 상태 또는 기준이 바뀌었습니다.");
        if (all.stream().anyMatch(x -> x.closingYm.compareTo(m.closingYm) > 0 && !"OPEN".equals(x.settlementClosingStatusCd)))
            throw state("뒤의 달부터 열어야 합니다.");
        if (!mapper.sameJournal(requestId, m.settlementClosingId)) throw state("다시 열기를 요청할 때와 전기 금액이 다릅니다.");
        Change c = change(m, adminId, null);
        c.reopeningId = requestId;
        c.reopeningVer = rowVer;
        done(mapper.reopen(c), m, "OPEN", r.requestReasonCn, c.at);
        if (mapper.approveReopening(c) != 1) throw state("다시 열기 요청이 바뀌었습니다.");
    }

    /** 가마감한 사람이 아닌 재무 승인자가 마감한다. 남은 차이나 승인 대기가 있으면 까닭을 적어야 한다 */
    @Transactional
    public long close(YearMonth ym, long adminId, String note, long rowVer) {
        List<Month> all = mapper.lockMonths();
        Month m = find(all, ym, "PRE_CLOSED", rowVer), before = neighbor(all, m, -1);
        if (Objects.equals(m.preClosedByAdminUserId, adminId)) throw state("가마감한 사람은 마감을 승인할 수 없습니다.");
        if (before != null && !closed(before)) throw state("앞 달(" + before.closingYm + ")을 먼저 마감하세요.");
        List<Check> checks = query.checksNow(m.closingYm);
        String blocked = checks.stream().filter(k -> "CLOSE".equals(k.levelCd())).map(Check::messageCn).collect(Collectors.joining(" "));
        if (!blocked.isEmpty()) throw state(blocked);
        String memo = text(note, checks.stream().anyMatch(k -> "MEMO".equals(k.levelCd())), "남은 것이 있는 채 마감하려면 까닭을 적으세요.");
        Change c = change(m, adminId, memo);
        c.openDifferenceCnt = query.openDifferenceCnt(m.closingYm);
        return done(mapper.close(c), m, "CLOSED", memo, c.at);
    }

    /** 회계에 넘기기 전에만. 뒤의 달이 이미 마감됐으면 뒤부터 취소한다 */
    @Transactional
    public long cancelClose(YearMonth ym, long adminId, String reason, long rowVer) {
        List<Month> all = mapper.lockMonths();
        Month m = find(all, ym, "CLOSED", rowVer), after = neighbor(all, m, 1);
        if (m.handedOverAt != null) throw state("회계에 넘긴 달은 마감을 취소할 수 없습니다. 열린 달에 원래 달을 적어 조정하세요.");
        if (after != null && closed(after)) throw state("뒤의 달(" + after.closingYm + ")부터 취소하세요.");
        Change c = change(m, adminId, text(reason, true, "마감을 취소하는 까닭을 적으세요."));
        return done(mapper.cancelClose(c), m, "PRE_CLOSED", c.noteCn, c.at);
    }

    /** 전기 자료를 회계에 넘겼다고 적는다. 이 뒤로는 되돌리지 못한다 */
    @Transactional
    public long handOver(YearMonth ym, long adminId, long rowVer, String ip) {
        Month m = find(mapper.lockMonths(), ym, "CLOSED", rowVer);
        if (m.handedOverAt != null) throw state("이미 회계에 넘긴 달입니다.");
        requireReviewed();
        int unmapped = mapper.countUnmappedAccounts(m.settlementClosingId);
        if (unmapped > 0) throw state("회계 시스템의 계정 번호가 정해지지 않은 줄이 " + unmapped + "개 있습니다.");
        Change c = change(m, adminId, null);
        c.at = c.at.truncatedTo(ChronoUnit.MICROS);
        RowVersions.requireUpdated(mapper.handOver(c), TABLE, m.settlementClosingId);
        String at = c.at.format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.SSSSSS", java.util.Locale.ROOT));
        String ref = "{\"handOver\":{\"at\":\"" + at + "\",\"version\":" + m.closingVersionNo + "}}";
        actions.writeWithReasonTogether(adminId, "STATUS_CHANGE", "SCM_SETTLEMENT_CLOSING", ip, ref,
                "전기 자료 회계 전달", c.at, TABLE, m.settlementClosingId);
        return m.settlementClosingId;
    }

    /** 끝 상태다. 앞 달부터 확정한다 */
    @Transactional
    public long finalizeMonth(YearMonth ym, long adminId, long rowVer) {
        List<Month> all = mapper.lockMonths();
        Month m = find(all, ym, "CLOSED", rowVer), before = neighbor(all, m, -1);
        if (m.handedOverAt == null) throw state("회계에 넘긴 달만 확정할 수 있습니다.");
        if (before != null && !"FINALIZED".equals(before.settlementClosingStatusCd)) throw state("앞 달(" + before.closingYm + ")부터 확정하세요.");
        requireReviewed();
        Change c = change(m, adminId, null);
        return done(mapper.finalizeMonth(c), m, "FINALIZED", null, c.at);
    }

    /** 회계 검토를 마친 기준(V와 숫자)일 때만. 임시 기준으로 만든 자료는 회사 밖으로 내보내거나 확정하지 않는다 (WC-473 A) */
    private static void requireReviewed() {
        if (!JournalPolicy.reviewed(JournalPolicy.CURRENT)) throw state("계정 기준이 회계 검토 전이라 회계에 넘기거나 확정할 수 없습니다.");
    }

    private long done(int updated, Month m, String after, String reason, LocalDateTime at) {
        RowVersions.requireUpdated(updated, TABLE, m.settlementClosingId);
        history.record(TABLE, m.settlementClosingId, "SETTLEMENT_CLOSING_STATUS_CD", m.settlementClosingStatusCd, after, reason, at);
        return m.settlementClosingId;
    }

    /** 잠근 뒤에 본 상태와 화면이 본 버전이 모두 맞아야 한다. rowVer가 null이면 배치다 */
    private static Month find(List<Month> all, YearMonth ym, String status, Long rowVer) {
        Month m = all.stream().filter(x -> x.closingYm.equals(ItemCostService.ym(ym))).findFirst().orElseThrow(() -> new BusinessException(ErrorCode.SETTLEMENT_NOT_FOUND, "아직 열지 않은 정산 달입니다."));
        if (rowVer != null) RowVersions.requireUpdated(m.rowVer == rowVer ? 1 : 0, TABLE, m.settlementClosingId);
        if (!status.equals(m.settlementClosingStatusCd)) throw state("지금 상태에서 할 수 없습니다: " + m.settlementClosingStatusCd);
        return m;
    }

    private static Month neighbor(List<Month> all, Month m, int step) {
        return all.stream().filter(x -> Integer.signum(x.closingYm.compareTo(m.closingYm)) == step)
                .min((a, b) -> step * a.closingYm.compareTo(b.closingYm)).orElse(null);
    }

    private static boolean closed(Month m) { return "CLOSED".equals(m.settlementClosingStatusCd) || "FINALIZED".equals(m.settlementClosingStatusCd); }

    private Change change(Month m, Long adminId, String note) {
        Change c = new Change();
        c.settlementClosingId = m.settlementClosingId;
        c.rowVer = m.rowVer;
        c.adminUserId = adminId;
        c.noteCn = note;
        c.at = LocalDateTime.now(clock);
        return c;
    }

    private static String text(String s, boolean required, String message) {
        String t = s == null || s.isBlank() ? null : s.strip();
        if (t == null && required) throw new BusinessException(ErrorCode.SETTLEMENT_INVALID, message);
        if (t != null && t.length() > 334) throw new BusinessException(ErrorCode.SETTLEMENT_INVALID, "334자 안으로 적으세요.");
        return t;
    }

    private static BusinessException state(String m) { return new BusinessException(ErrorCode.SETTLEMENT_STATE, m); }
}
