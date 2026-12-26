package com.shop.inventory.mapper;

import com.shop.inventory.domain.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 재고 대사 실행·재고 예외 (구현 IM-293 A~IM-300 A) */
@Mapper
public interface ReconMapper {

    ReconRunRow findRunByKey(@Param("key") String key);

    /** 같은 유형·대상·기준일의 전체 범위 실행. 완료한 것이 있으면 그 행, 없으면 마지막 실행 (IC-336 A, IC-337 A) */
    ReconRunRow findDoneOrLastRun(@Param("typeCd") String typeCd, @Param("targetCd") String targetCd, @Param("dt") LocalDate dt);

    ReconRunRow findRun(@Param("id") long id);

    /** 앞 실행이 실행 중으로 멈춘 행을 실패로 (같은 유형·대상·범위의 실행 중 행은 하나, UK_INV_RECONCILIATION_RUN_RUNNING) */
    int failStaleRunning(ReconRunRow r);

    int insertRun(NewRun r);

    /** 넣을 실행 행. 실패 재실행(RETRY)이면 다시 돌린 실행, 그 밖에는 null (IC-337 A, CK_INV_RECONCILIATION_RUN_RETRY) */
    class NewRun extends ReconRunRow {
        public Long retryOfReconciliationRunId;
    }

    /** 배치 실행의 기준 일자. 재실행이면 원래 실행의 것, 기준 일자가 없으면 null */
    LocalDate findBatchBaseDt(@Param("batchRunId") long batchRunId);

    int completeRun(ReconRunRow r);

    int failRun(ReconRunRow r);

    /** ② 판매 상품 현재고 × (예약, 할당): 현재고 칸과 같은 상태 확보의 남은 수량 합계 */
    List<ReconDiff> commitmentDiffs();
    List<ReconDiff> freebieDiffs();
    StockExceptionView lockCheckingFreebie(@Param("typeCd") String typeCd, @Param("freebieStockId") long freebieStockId, @Param("bucketCd") String bucketCd);

    /** ③ 대상 창고 이동 입고 예정: 확보 수량과 입고 대기 확보의 남은 수량 합계 */
    List<ReconDiff> inboundPlanDiffs(@Param("dt") LocalDate dt);

    /** ⑥ 대상 창고 이동 입고 예정: 정리 전이면 출발 캐시·예정 수량과 출발 원장, 기준일에 정리됐으면 출발 원장과 도착 원장 */
    List<ReconDiff> transferDiffs(@Param("dt") LocalDate dt);

    /** 같은 (유형, 대상, 수량 구분)의 확인 중 예외 (UK_INV_STOCK_EXCEPTION_CHECKING) */
    StockExceptionView lockChecking(@Param("typeCd") String typeCd, @Param("stockId") Long stockId, @Param("inboundPlanId") Long inboundPlanId,
                                    @Param("bucketCd") String bucketCd);

    int insertReconException(ReconExceptionWrite w);

    /** 다시 찾기: 새 실행이 지금 가리키는 마지막 실행보다 늦을 때만 마지막 실행·수량을 고치고 행 버전 +1 (IC-66 C, IC-344 A, IC-493 A) */
    int refindException(ReconExceptionWrite w);

    /** 도착 확인 기한이 지났는데 다 오지 않은 열린 창고 이동 */
    List<Long> overdueTransfers(@Param("now") LocalDateTime now);

    int insertSignal(ReconExceptionWrite w);

    List<StockExceptionView> listExceptions(@Param("typeCd") String typeCd, @Param("statusCd") String statusCd, @Param("warehouseIds") List<Long> warehouseIds,
                                            @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    StockExceptionView findException(@Param("id") long id);

    int closeException(ReconExceptionWrite w);

    /** 이 예외를 가리키는 피킹 결품 원장의 정상 수량 증감 합 (정정 포함, 없으면 0) */
    int sumPickShortage(long stockExceptionId);

    List<ReconRunRow> listRuns(@Param("typeCd") String typeCd, @Param("from") LocalDate from, @Param("to") LocalDate to);
}
