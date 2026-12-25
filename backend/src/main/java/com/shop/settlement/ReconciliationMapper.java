package com.shop.settlement;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 대사 실행과 차이 건을 쓰는 곳. 모든 대사가 {@link ReconciliationRuns}를 거쳐 여기만 쓴다 */
@Mapper
public interface ReconciliationMapper {

    int nextRunSn(@Param("kind") String kind, @Param("vendorId") Long vendorId, @Param("start") LocalDate start);

    void insertRun(Run r);

    int finishRun(Run r);

    /** 이 키의 마지막 차이 건. 없으면 null */
    Row lockLatest(@Param("key") String key);

    void insertDifference(Row d);

    int updateFound(Row d);

    class Run extends Audited {
        public long settlementRunId;
        public String reconciliationKindCd, settlementRunStatusCd;
        public Long externalVendorId, externalFileId, batchRunId, executedByAdminUserId, ourAmt, counterpartAmt;
        public Integer ourCnt, counterpartCnt;
        public LocalDate periodStartDt, periodEndDt;
        public int runSn, differenceCnt;
        public long differenceAmt;
        public LocalDateTime startedAt, finishedAt;
    }

    class Row extends Audited {
        public long reconciliationDifferenceId, settlementRunId, lastSettlementRunId, differenceAmt, rowVer;
        public String differenceKeyVal, differenceTypeCd, differenceStatusCd, differenceResolutionCd, ourVal, counterpartVal, targetTableNm;
        public Long ourAmt, counterpartAmt, targetRowId, previousReconciliationDifferenceId;
        public int recurrenceSn = 1;
        /** 금액이나 값이 바뀌었을 때만 1. 담당자가 옛 금액을 보고 처리하지 못하게 행 버전을 올린다 */
        public int changed;
        public LocalDateTime detectedAt;
    }
}
