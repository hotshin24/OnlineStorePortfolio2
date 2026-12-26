package com.shop.settlement;

import com.shop.common.persistence.Audited;
import com.shop.settlement.JournalBook.Amount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 전기 자료의 원천 (WC-458 A, WC-473 A). 계정을 정하지 않고 종류별 금액만 읽는다. ym은 202701 꼴, first와 next는 그 달과 다음 달의 1일 */
@Mapper
public interface JournalMapper {

    List<Amount> findRevenue(@Param("ym") String ym);

    List<Amount> findOtherOut(@Param("ym") String ym, @Param("first") LocalDate first, @Param("next") LocalDate next);

    List<Amount> findFreight(@Param("ym") String ym);

    List<Amount> findPgFees(@Param("first") LocalDate first, @Param("next") LocalDate next);

    List<Amount> findCustomerPayments(@Param("first") LocalDate first, @Param("next") LocalDate next);

    List<Amount> findDeposits(@Param("first") LocalDate first, @Param("next") LocalDate next);

    List<Amount> findPgPayouts(@Param("first") LocalDate first, @Param("next") LocalDate next);

    List<Amount> findPurchases(@Param("first") LocalDate first, @Param("next") LocalDate next);

    List<Amount> findSupplierPayments(@Param("first") LocalDate first, @Param("next") LocalDate next);

    List<Amount> findAdjustments(@Param("ym") String ym);

    List<Setting> findSettings();

    class Setting { public String codeCd, val; }

    int deleteMonth(@Param("closingId") long closingId);

    int insert(Row r);

    class Row extends Audited {
        public long settlementClosingId;
        public int journalLineSn;
        public JournalBook.Line l;
        public String externalAccountNo;
        public LocalDateTime calculatedAt;
    }

    /** 공통코드에 적힌 회계 시스템 계정 번호. 아직 없으면 null */
    String findExternalAccountNo(@Param("accountCd") String accountCd);
}
