package com.shop.inventory.mapper;

import com.shop.inventory.domain.AdjustStockRow;
import com.shop.inventory.domain.CorrectionRow;
import com.shop.inventory.domain.ReconExceptionWrite;
import com.shop.inventory.domain.StockExceptionView;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 실사 조정과 관리자 정정 해제 (구현 IM-302 A~IM-311 A) */
@Mapper
public interface StocktakeMapper {

    AdjustStockRow lockStock(@Param("stockId") long stockId);

    /** 정상·불량 상대 증감과 품절·최초 판매 가능·재고 수량 변경 일시 (IC-73 A, IC-24 A) */
    int adjustStock(AdjustStockRow r);

    StockExceptionView lockException(@Param("id") long id);

    /** 처리 내용 덧붙임 (확인 중 그대로, 행 버전 +1) */
    int appendNote(ReconExceptionWrite w);

    CorrectionRow lockCommitment(@Param("id") long id);

    Integer lockPlanCommitted(@Param("planId") long planId);

    /** 현재고 칸(예약·할당)의 진행 중 확보 합계, 한 행을 뺄 수 있음 */
    int sumStockActive(@Param("stockId") long stockId, @Param("statusCd") String statusCd, @Param("excludeId") Long excludeId);

    /** 입고 예정 확보 수량의 진행 중 확보 합계 */
    int sumPlanActive(@Param("planId") long planId, @Param("excludeId") Long excludeId);

    int releaseForCorrection(CorrectionRow r);


    int reducePlanCommitted(@Param("planId") long planId, @Param("qty") int qty, @Param("r") CorrectionRow r);

    int insertCorrectionEvent(CorrectionRow r);

    boolean existsEventKey(@Param("commitmentId") long commitmentId, @Param("key") String key);

    /** 불량 전환·해제 원장 (key가 있으면 원장 키로, 없으면 원장 ID로). 다른 사유의 원장이면 null */
    com.shop.inventory.domain.DefectLedger findDefectLedger(@Param("key") String key, @Param("ledgerId") Long ledgerId);
}
