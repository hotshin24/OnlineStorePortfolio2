package com.shop.settlement;

import com.shop.settlement.SettlementViews.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/** 월 정산 마감과 대사 차이의 조회와 차이 건 처리 (4차 정산, 넘김_정산서버_할일차례.md 1·4번) */
@Mapper
public interface SettlementMapper {

    List<String> findClosingYears();

    /** @param year 비우면 모두 */
    List<Closing> findClosings(@Param("year") String year);

    Closing findClosing(@Param("ym") String ym);

    /** @param first 그 달 첫날 @param next 다음 달 첫날 */
    Facts findFacts(@Param("ym") String ym, @Param("first") LocalDate first, @Param("next") LocalDate next);

    List<Revenue> findRevenues(@Param("ym") String ym);

    List<Balance> findBalances(@Param("ym") String ym);

    List<Vat> findVats(@Param("ym") String ym);

    List<Journal> findJournals(@Param("closingId") long closingId);

    List<Hist> findClosingHistory(@Param("closingId") long closingId);

    long countItemCosts(@Param("ym") String ym, @Param("status") String status);

    List<ItemCost> findItemCosts(@Param("ym") String ym, @Param("status") String status, @Param("size") int size, @Param("offset") int offset);

    long countDifferences(@Param("q") DifferenceSearch q);

    List<Difference> findDifferences(@Param("q") DifferenceSearch q, @Param("size") int size, @Param("offset") int offset);

    Difference findDifference(@Param("id") long id);

    int assignDifference(DifferenceWrite w);

    int resolveDifference(DifferenceWrite w);

    /** 끝난 건을 가리키는 새 건. 이 키의 마지막 건일 때만 만든다 */
    int reraiseDifference(DifferenceWrite w);

    /** 이 차이 건에서 만든 손실·조정: WAITING 승인을 기다림, POSTED 원장에 있고 되돌리지 않음, NONE */
    String findAdjustmentState(@Param("id") long id);

    class DifferenceWrite extends com.shop.common.persistence.Audited {
        public long reconciliationDifferenceId, rowVer, adminUserId;
        public String differenceResolutionCd, handlingMemoCn;
        public Long newDifferenceId;
        public java.time.LocalDateTime resolvedAt;
    }
}
