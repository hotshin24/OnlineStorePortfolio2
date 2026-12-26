package com.shop.closing;

import com.shop.closing.ClosingMapper.Row;
import com.shop.closing.ClosingRules.Month;
import com.shop.closing.ClosingRules.Problem;
import com.shop.closing.ClosingRules.Status;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.history.StatusHistory;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * 재고 월 마감 (8-2 C, IC-250 A~IC-287 A, IC-407 A). 상태를 바꾸는 일은 모든 달의 행을 배타로 잠그고 하므로, 원장을 넣는 트랜잭션이 끝나야 마감하고 마감이 끝나야 원장이 들어간다.
 * <p>사은품 월말 스냅샷은 마감과 다시 마감 때 원장으로 계산한다. 운영자재 월말 스냅샷은 후속 연결 대상이다.</p>
 */
@Service
public class ClosingService {

    static final String TABLE = "INV_MONTHLY_CLOSING";

    private final ClosingMapper mapper;
    private final StatusHistory history;
    private final Clock clock;
    private final boolean enabled;
    private final TransactionTemplate tx;

    public ClosingService(ClosingMapper mapper, StatusHistory history, Clock clock, PlatformTransactionManager tm,
                          @Value("${shop.inventory.closing.enabled:false}") boolean enabled) {
        this.mapper = mapper;
        this.history = history;
        this.clock = clock;
        this.enabled = enabled;
        this.tx = new TransactionTemplate(tm);
    }

    /**
     * 첫 원장의 달부터 이번 달까지, 20일부터는 다음 달까지 없는 달의 행을 미마감으로 만든다 (IC-276 A). 지난달도 사람이 확인하고 마감한다 (IC-555 A).
     * 기동 시와 매일 호출하며, 기존 달의 마감 상태는 바꾸지 않는다. @return 만든 수
     */
    @Transactional
    public int prepareMonths(LocalDate today) {
        YearMonth now = YearMonth.from(today), last = today.getDayOfMonth() >= 20 ? now.plusMonths(1) : now;
        LocalDate first = mapper.findFirstLedgerDate();
        Set<String> existing = mapper.findAll().stream().map(r -> r.closingYm).collect(java.util.stream.Collectors.toSet());
        int n = 0;
        for (YearMonth m = first == null ? now : YearMonth.from(first); !m.isAfter(last); m = m.plusMonths(1)) {
            Row r = new Row();
            r.closingYm = ClosingLedgerGuard.YM.format(m);
            // MySQL 연결 설정에 따라 기존 행도 1건으로 반환되므로 이미 있던 달은 세지 않는다.
            int inserted = mapper.insertOpen(r);
            if (!existing.contains(r.closingYm)) n += inserted > 0 ? 1 : 0;
        }
        return n;
    }

    @Transactional(readOnly = true)
    public List<Row> months() { return mapper.findAll(); }

    /**
     * 마감 앞의 대사: 실재고와 원장 합계, 월초·월말 스냅샷과 그 사이 증감 (AD-63 A 조건).
     * @param snapshotCompared 월초와 월말을 견준 현재고 수. 0이면 그 비교는 하지 못한 것이다
     * @param mismatches       맞지 않는 현재고. 100개까지
     * @param negatives        말일 수량이 음수가 되는 현재고. 하나라도 있으면 마감하지 못한다. 0으로 고치지 않고 원장을 바로잡는다
     */
    public record Reconciliation(int snapshotCompared, List<ClosingMapper.Mismatch> mismatches, List<Long> negatives) {}

    public Reconciliation reconcile(YearMonth ym) {
        LocalDate start = ym.atDay(1).minusDays(1), end = ym.atEndOfMonth();
        return new Reconciliation(mapper.countSnapshotPairs(start, end), mapper.findMismatches(start, ym.atDay(1), end, 100), mapper.findNegativeMonthEnd(end, 100));
    }

    /** 가마감: 늦게 확정되는 사유만 더 받는다 (IC-264 A) */
    @Transactional
    public Row preClose(YearMonth ym, long adminId) {
        return change(ym, adminId, "가마감", all -> ClosingRules.preClose(all, ym, today()), (r, now) -> {
            r.monthlyClosingStatusCd = "PRE_CLOSED";
            r.preClosedAt = now;
            r.preClosedByAdminUserId = adminId;
        });
    }

    @Transactional
    public Row cancelPreClose(YearMonth ym, long adminId) {
        return change(ym, adminId, "가마감 취소", all -> ClosingRules.cancelPreClose(all, ym), (r, now) -> {
            r.monthlyClosingStatusCd = "OPEN";
            r.preClosedAt = null;
            r.preClosedByAdminUserId = null;
        });
    }

    /**
     * 마감과 다시 마감. 그 달 원장의 행 수와 합계를 적어 두어 뒤에 바뀌면 찾는다 (IC-253 A).
     * 확인 중인 재고 예외나 맞지 않는 대사가 있어도 마감할 수 있지만 메모가 필요하다 (IC-254 A). 대사는 원장 전체를 읽으므로 잠그기 전에 한다.
     */
    public Row close(YearMonth ym, String note, long adminId) {
        String memo = note == null || note.isBlank() ? null : note.strip();
        if (memo != null && memo.length() > 334) throw new BusinessException(ErrorCode.INVALID_REQUEST, "마감 메모는 334자까지 적을 수 있습니다.");
        if (!enabled) throw refused(List.of("NOT_STARTED"));
        refresh(ym);   // 지난 밤 뒤에 앞 달 날짜로 들어온 원장까지 스냅샷에 넣고 견준다
        Reconciliation r = reconcile(ym);
        if (!r.negatives().isEmpty()) throw new BusinessException(ErrorCode.STOCK_CLOSING_NOT_ALLOWED, "말일 수량이 음수가 되는 재고가 있습니다. 원장을 바로잡은 뒤 마감해 주세요.",
                Map.of("problems", List.of("NEGATIVE_MONTH_END"), "stockIds", r.negatives()));
        int off = r.mismatches().size();
        if (off > 0 && memo == null) throw new BusinessException(ErrorCode.STOCK_CLOSING_NOT_ALLOWED, "수량이 맞지 않는 재고가 있습니다. 그대로 마감하는 까닭을 적어 주세요.",
                Map.of("problems", List.of("NOTE_REQUIRED"), "mismatchCnt", off));
        Row closed = tx.execute(s -> closeLocked(ym, memo, adminId));
        if (closed.closingRevisionCnt > 0) recalculatePending();
        return mapper.findAll().stream().filter(x -> x.monthlyClosingId.equals(closed.monthlyClosingId)).findFirst().orElseThrow();
    }

    private Row closeLocked(YearMonth ym, String memo, long adminId) {
        return change(ym, adminId, memo == null ? "마감" : memo, all -> ClosingRules.close(all, ym, today()), (r, now) -> {
            int open = mapper.countOpenExceptions(ym.plusMonths(1).atDay(1).atStartOfDay());
            if (open > 0 && memo == null) throw new BusinessException(ErrorCode.STOCK_CLOSING_NOT_ALLOWED, "확인 중인 재고 예외가 " + open + "건 있습니다. 그대로 마감하는 까닭을 적어 주세요.",
                    Map.of("problems", List.of("NOTE_REQUIRED"), "openExceptionCnt", open));
            fillFreebieSnapshot(ym);
            ClosingMapper.Sum sum = mapper.sumLedger(ym.atDay(1), ym.atEndOfMonth());
            r.monthlyClosingStatusCd = "CLOSED";
            r.closedAt = now;
            if (r.firstClosedAt == null) r.firstClosedAt = now;
            r.closedByAdminUserId = adminId;
            r.closedLedgerRowCnt = sum.rowCnt;
            r.closedLedgerNetQty = sum.netQty;
            r.openExceptionCnt = open;
            r.closingNoteCn = memo;
        });
    }

    private void refresh(YearMonth from) {
        tx.executeWithoutResult(s -> {
            mapper.findSnapshotDates(from.atDay(1)).forEach(d -> mapper.refillSnapshot(new java.util.HashMap<>(Map.of("dt", d))));
            mapper.findFreebieSnapshotMonths(ClosingLedgerGuard.YM.format(from)).forEach(m -> fillFreebieSnapshot(YearMonth.parse(m, ClosingLedgerGuard.YM)));
        });
    }

    private void fillFreebieSnapshot(YearMonth ym) {
        List<Long> negatives = new java.util.ArrayList<>(mapper.findNegativeFreebieMonthEnd(ym.atDay(1).minusDays(1)));
        negatives.addAll(mapper.findNegativeFreebieMonthEnd(ym.atEndOfMonth()));
        if (!negatives.isEmpty()) throw new BusinessException(ErrorCode.STOCK_CLOSING_NOT_ALLOWED, "월말 사은품 수량이 음수입니다. 원장을 바로잡아 주세요.",
                Map.of("problems", List.of("NEGATIVE_MONTH_END"), "freebieStockIds", negatives));
        mapper.fillFreebieSnapshot(ClosingLedgerGuard.YM.format(ym), ym.atDay(1), ym.atEndOfMonth(), new com.shop.common.persistence.Audited() {});
    }

    /**
     * 다시 마감한 달부터의 스냅샷을 원장으로 다시 계산하고 끝난 때를 적는다 (IC-255 A, IC-271 A). 한 트랜잭션이고, 그사이 다시 열렸으면 되돌린다.
     * 마감한 직후에 부르고, 그때 실패한 것은 매일 작업이 이어 한다. @return 마친 달 수
     */
    public int recalculatePending() {
        int n = 0;
        for (Row r : mapper.findAll().reversed()) {
            boolean pending = r.monthlyClosingStatusCd.equals("CLOSED") && r.closingRevisionCnt > 0 && (r.snapshotRecalculatedAt == null || r.snapshotRecalculatedAt.isBefore(r.closedAt));
            if (!pending) continue;
            n += Boolean.TRUE.equals(tx.execute(s -> ActorContext.callAs(new Actor(com.shop.common.actor.ActorType.BATCH, "INV_CLOSING"), () -> {
                mapper.findSnapshotDates(YearMonth.parse(r.closingYm, ClosingLedgerGuard.YM).atDay(1)).forEach(d -> mapper.refillSnapshot(new java.util.HashMap<>(Map.of("dt", d))));
                mapper.findFreebieSnapshotMonths(r.closingYm).forEach(m -> fillFreebieSnapshot(YearMonth.parse(m, ClosingLedgerGuard.YM)));
                boolean same = mapper.markRecalculated(r.monthlyClosingId, r.closingRevisionCnt, r.closedAt, LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS), new com.shop.common.persistence.Audited() {}) == 1;
                if (!same) s.setRollbackOnly();
                return same;
            }))) ? 1 : 0;
        }
        return n;
    }

    /** 마감 수정: 요청한 사람과 다른 관리자가 승인하면 그 달에 다시 원장을 넣을 수 있다 (IC-251 A). @param approver 지금 처리하는 관리자 */
    @Transactional
    public Row allowRevision(YearMonth ym, String reason, long requester, long approver) {
        if (reason == null || reason.isBlank() || reason.length() > 334) throw new BusinessException(ErrorCode.INVALID_REQUEST, "마감을 고치는 까닭을 334자까지 적어 주세요.");
        return change(ym, approver, reason.strip(), all -> ClosingRules.allowRevision(all, ym, requester, approver), (r, now) -> {
            r.monthlyClosingStatusCd = "REVISION_ALLOWED";
            r.closingRevisionCnt++;
            r.closingRevisionReasonCn = reason.strip();
            r.closingRevisionRequestedByAdminUserId = requester;
            r.closingRevisionApprovedByAdminUserId = approver;
            r.revisionAllowedAt = now;
        });
    }

    /** 결산 확정. 재고 마감 행을 잠근 뒤 같은 달 정산 확정을 확인한다. 정산 확정은 해제되지 않는다 (IC-528 A). */
    @Transactional
    public Row finalizeMonth(YearMonth ym, long adminId) {
        return change(ym, adminId, "결산 확정", all -> ClosingRules.finalizeMonth(all, ym,
                "FINALIZED".equals(mapper.settlementStatus(ClosingLedgerGuard.YM.format(ym)))), (r, now) -> {
            r.monthlyClosingStatusCd = "FINALIZED";
            r.finalizedAt = now;
            r.finalizedByAdminUserId = adminId;
        });
    }

    /** 마감한 뒤 원장이 달라진 달. 매일 검사가 부른다 (IC-253 A) */
    @Transactional(readOnly = true)
    public List<String> changedAfterClosing() {
        return mapper.findAll().stream().filter(r -> r.monthlyClosingStatusCd.equals("CLOSED") || r.monthlyClosingStatusCd.equals("FINALIZED")).filter(r -> {
            YearMonth ym = YearMonth.parse(r.closingYm, ClosingLedgerGuard.YM);
            ClosingMapper.Sum now = mapper.sumLedger(ym.atDay(1), ym.atEndOfMonth());
            return now.rowCnt != r.closedLedgerRowCnt || now.netQty != r.closedLedgerNetQty;
        }).map(r -> r.closingYm).toList();
    }

    private Row change(YearMonth ym, long adminId, String why, Function<List<Month>, Set<Problem>> rule, BiConsumer<Row, LocalDateTime> apply) {
        if (!enabled) throw refused(List.of("NOT_STARTED"));   // 원장을 막지 않는 동안 마감하면 마감한 숫자가 바뀐다
        return ActorContext.callAs(Actor.admin(adminId), () -> {
            List<Row> rows = mapper.lockAll();
            List<Month> all = rows.stream().map(r -> new Month(YearMonth.parse(r.closingYm, ClosingLedgerGuard.YM), Status.valueOf(r.monthlyClosingStatusCd),
                    r.closingRevisionCnt, r.closedAt, r.snapshotRecalculatedAt)).toList();
            Set<Problem> no = rule.apply(all);
            if (!no.isEmpty()) throw refused(no.stream().map(Enum::name).sorted().toList());
            Row r = rows.stream().filter(x -> x.closingYm.equals(ClosingLedgerGuard.YM.format(ym))).findFirst().orElseThrow();
            String from = r.monthlyClosingStatusCd;
            LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
            apply.accept(r, now);
            if (mapper.update(r) != 1) throw new IllegalStateException("월 마감을 고치지 못함: " + r.closingYm);
            history.record(TABLE, r.monthlyClosingId, "MONTHLY_CLOSING_STATUS_CD", from, r.monthlyClosingStatusCd, why, now);
            return r;
        });
    }

    private LocalDate today() { return LocalDate.now(clock); }
    private static BusinessException refused(List<String> problems) {
        return new BusinessException(ErrorCode.STOCK_CLOSING_NOT_ALLOWED, "지금은 처리할 수 없습니다.", Map.of("problems", problems));
    }
}
