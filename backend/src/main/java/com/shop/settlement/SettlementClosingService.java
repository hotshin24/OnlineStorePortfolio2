package com.shop.settlement;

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
 * 달을 다시 열어 줄을 넣는 것은 요청과 독립 승인이 따로 있고(WC-460 A) 여기서 하지 않는다. 마감 취소는 가마감으로만 돌아간다.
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

    public SettlementClosingService(SettlementClosingMapper mapper, SettlementQueryService query, ItemCostService costs, RevenueService revenue, JournalService journals, BalanceService balances, StatusHistory history, Clock clock) {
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
        UnbookedRefund u = mapper.findUnbookedMissingRefunds(m.closingYm, next);
        if (u.cnt > 0) throw state("받지 못한 상품을 환불했는데 매출에서 빼지 않은 주문 상품이 " + u.cnt + "건, " + String.format("%,d", u.amt) + "원 있습니다. 이 환불을 적는 방법이 정해진 뒤에 가마감할 수 있습니다.");
        costs.prepare(ym);
        revenue.aggregate(m.closingYm);   // 원가를 채운 뒤에 더해야 월 매출의 원가가 맞다
        balances.prepare(ym, m.settlementClosingId, before == null);
        journals.build(ym, m.settlementClosingId);
        Change c = change(m, adminId, null);
        c.accountingPolicyVer = JournalPolicy.CURRENT;
        return done(mapper.preClose(c), m, "PRE_CLOSED", null, c.at);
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
    public long handOver(YearMonth ym, long adminId, long rowVer) {
        Month m = find(mapper.lockMonths(), ym, "CLOSED", rowVer);
        if (m.handedOverAt != null) throw state("이미 회계에 넘긴 달입니다.");
        requireReviewed();
        int unmapped = mapper.countUnmappedAccounts(m.settlementClosingId);
        if (unmapped > 0) throw state("회계 시스템의 계정 번호가 정해지지 않은 줄이 " + unmapped + "개 있습니다.");
        RowVersions.requireUpdated(mapper.handOver(change(m, adminId, null)), TABLE, m.settlementClosingId);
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
        int i = all.indexOf(m) + step;
        return i < 0 || i >= all.size() ? null : all.get(i);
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
