package com.shop.settlement;

import com.shop.common.persistence.NamedLock;
import com.shop.settlement.ReconciliationMapper.Row;
import com.shop.settlement.ReconciliationMapper.Run;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 대사 한 번을 돌리는 틀 (WC-27 A, WC-424 A). 실행 중 행을 먼저 커밋하고, 비교와 차이 건은 한 트랜잭션에서 넣는다. 실패하면 비교한 것은 모두 되돌리고 실행만 실패로 남긴다.
 * <ul>
 *   <li>같은 차이는 한 행이다. 다시 나오면 금액과 횟수를 고치고, 처음 찾은 금액은 그대로 둔다. 담당자와 메모는 건드리지 않는다.</li>
 *   <li>해결한 뒤 다시 나오면 앞 건을 가리키는 새 건이다. 다만 받아들였거나 손실로 넣은 차이가 금액과 근거까지 그대로 다시 나오면 새 건을 만들지 않고, 끝난 건의 횟수와 마지막 본 때만 고친다 (WC-465 A).</li>
 *   <li>비교한 근거(적용한 계약 번호 등)는 ourVal과 counterpartVal에 적는다. 금액이 같아도 근거가 바뀌면 새 건이 된다. 파일을 다시 올리면 바뀌는 행 번호는 근거로 적지 않는다.</li>
 *   <li>나오지 않게 된 차이를 저절로 닫지 않는다. 사람이 확인하고 닫는다. 이체처럼 번호, 금액, 방향이 모두 맞은 것이 확인된 대상만 {@link Report#settled}로 닫는다.</li>
 * </ul>
 */
@Component
public class ReconciliationRuns {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationRuns.class);

    /** 무엇을 대사하나. adminId와 batchRunId 가운데 하나만 */
    public record Target(String kindCd, Long vendorId, LocalDate start, LocalDate end, Long fileId, Long adminId, Long batchRunId) {
        public Target {
            if ((adminId == null) == (batchRunId == null)) throw new IllegalArgumentException("실행한 관리자와 배치 실행 중 하나만");
        }
    }

    /**
     * 찾은 차이. 우리 행이 있으면 table과 rowId가 우리 행이고, 없으면 상대 자료의 행이고 subject에 상대의 거래번호를 적는다.
     *
     * @param subject 키에 넣을 대상. 비우면 "표:행 번호"
     */
    public record Found(String typeCd, String subject, String table, Long rowId, Long ourAmt, Long counterpartAmt, String ourVal, String counterpartVal) {
        public long differenceAmt() { return ourAmt == null && counterpartAmt == null ? 0 : (counterpartAmt == null ? 0 : counterpartAmt) - (ourAmt == null ? 0 : ourAmt); }
    }

    /** 비교하는 쪽이 채우는 결과. found는 부르는 즉시 저장한다 */
    public interface Report extends Consumer<Found> {
        void settled(String table, long rowId, Long adminId, String memo);

        void totals(int ourCnt, long ourAmt, int counterpartCnt, long counterpartAmt);
    }

    private final ReconciliationMapper mapper;
    private final NamedLock names;
    private final Clock clock;
    private final TransactionTemplate tx;

    public ReconciliationRuns(ReconciliationMapper mapper, NamedLock names, Clock clock, PlatformTransactionManager tm) {
        this.mapper = mapper;
        this.names = names;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    /** @return 대사 실행 번호 */
    @Transactional(propagation = Propagation.NEVER)   // 바깥 트랜잭션이 있으면 실행 중 행과 실패 표시가 함께 되돌아간다
    public long run(Target t, Consumer<Report> compare) {
        Run r = tx.execute(s -> start(t));
        try {
            tx.executeWithoutResult(s -> {
                compare.accept(new Report() {
                    public void accept(Found f) {
                        if (!record(r, t, f)) return;
                        r.differenceCnt++;
                        r.differenceAmt = Math.addExact(r.differenceAmt, f.differenceAmt());
                    }

                    public void settled(String table, long rowId, Long adminId, String memo) {
                        Row d = new Row();
                        d.targetTableNm = table;
                        d.targetRowId = rowId;
                        d.differenceKeyVal = t.kindCd + ":";
                        d.closedByAdminUserId = t.adminId != null ? t.adminId : adminId;
                        d.ourVal = memo;
                        d.detectedAt = LocalDateTime.now(clock);
                        mapper.closeSettled(d);
                    }

                    public void totals(int ourCnt, long ourAmt, int counterpartCnt, long counterpartAmt) {
                        r.ourCnt = ourCnt;
                        r.ourAmt = ourAmt;
                        r.counterpartCnt = counterpartCnt;
                        r.counterpartAmt = counterpartAmt;
                    }
                });
                finish(r, "COMPLETED");
            });
        } catch (RuntimeException e) {
            log.error("정산 대사 실패: 실행 {} {}", r.settlementRunId, t, e);
            r.differenceCnt = 0;
            r.differenceAmt = 0;
            r.ourCnt = r.counterpartCnt = null;
            r.ourAmt = r.counterpartAmt = null;
            tx.executeWithoutResult(s -> finish(r, "FAILED"));
            throw e;
        }
        return r.settlementRunId;
    }

    private Run start(Target t) {
        names.lock(List.of("SETTLEMENT_RUN:" + t.kindCd + ":" + (t.vendorId == null ? 0 : t.vendorId)));
        Run r = new Run();
        r.reconciliationKindCd = t.kindCd;
        r.externalVendorId = t.vendorId;
        r.periodStartDt = t.start;
        r.periodEndDt = t.end;
        r.externalFileId = t.fileId;
        r.executedByAdminUserId = t.adminId;
        r.batchRunId = t.batchRunId;
        r.startedAt = LocalDateTime.now(clock);
        r.runSn = mapper.nextRunSn(t.kindCd, t.vendorId, t.start);
        mapper.insertRun(r);
        return r;
    }

    private void finish(Run r, String status) {
        r.settlementRunStatusCd = status;
        r.finishedAt = LocalDateTime.now(clock);
        if (mapper.finishRun(r) != 1) throw new IllegalStateException("대사 실행이 이미 끝남: " + r.settlementRunId);
    }

    /** @return 이미 처리한 차이라 넣지 않았으면 false */
    private boolean record(Run run, Target t, Found f) {
        String subject = f.subject != null ? f.subject : f.table + ":" + f.rowId;
        Row d = new Row();
        d.differenceKeyVal = t.kindCd + ":" + (t.vendorId == null ? 0 : t.vendorId) + ":" + subject + ":" + f.typeCd;
        if (d.differenceKeyVal.length() > 255) throw new IllegalArgumentException("차이 키가 255자를 넘음: " + d.differenceKeyVal);
        d.settlementRunId = d.lastSettlementRunId = run.settlementRunId;
        d.differenceTypeCd = f.typeCd;
        d.differenceAmt = f.differenceAmt();
        d.ourAmt = f.ourAmt;
        d.counterpartAmt = f.counterpartAmt;
        d.ourVal = f.ourVal;
        d.counterpartVal = f.counterpartVal;
        d.targetTableNm = f.table;
        d.targetRowId = f.rowId;
        d.detectedAt = LocalDateTime.now(clock);
        for (int i = 0; i < 2; i++) {
            Row last = mapper.lockLatest(d.differenceKeyVal);
            boolean same = last != null && Objects.equals(last.ourAmt, d.ourAmt) && Objects.equals(last.counterpartAmt, d.counterpartAmt)
                    && Objects.equals(last.ourVal, d.ourVal) && Objects.equals(last.counterpartVal, d.counterpartVal);
            if (last != null && List.of("OPEN", "IN_PROGRESS").contains(last.differenceStatusCd)) {
                d.reconciliationDifferenceId = last.reconciliationDifferenceId;
                d.changed = same ? 0 : 1;
                if (mapper.updateFound(d) != 1) throw new IllegalStateException("잠근 차이 건을 고치지 못함: " + last.reconciliationDifferenceId);
                return true;
            }
            if (same && List.of("ACCEPTED", "LOSS_POSTED").contains(String.valueOf(last.differenceResolutionCd))) {
                d.reconciliationDifferenceId = last.reconciliationDifferenceId;
                if (mapper.updateFound(d) != 1) throw new IllegalStateException("잠근 차이 건을 고치지 못함: " + last.reconciliationDifferenceId);
                return false;
            }
            if (last != null) {
                d.previousReconciliationDifferenceId = last.reconciliationDifferenceId;
                d.recurrenceSn = last.recurrenceSn + 1;
            }
            try {
                mapper.insertDifference(d);
                return true;
            } catch (DuplicateKeyException e) {
                if (i == 1) throw e;   // 처음은 같은 차이를 다른 대사가 방금 넣은 것이라 그 행을 고친다
            }
        }
        throw new IllegalStateException();
    }
}
