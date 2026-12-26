package com.shop.settlement;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 월 잔액 (WC-40 A, WC-46 A): 예치금, 확정 적립금, 예정 적립금, 미인식 운임. 원장의 지금 상태가 아니라 일이 있었던 때로 센다. 그래서 언제 다시 만들어도 같다 */
@Mapper
public interface BalanceMapper {

    /** 그 달에 움직인 금액을 까닭별로. from이 null이면 그 달 1일 앞의 모두 */
    List<Move> findMoves(@Param("ym") String ym, @Param("from") LocalDate from, @Param("next") LocalDate next);

    /** 그 달에 움직인 원장의 줄 수. 한 줄이 두 번 움직여도 하나다 */
    List<Closing> countRows(@Param("ym") String ym, @Param("from") LocalDate from, @Param("next") LocalDate next);

    /** 앞 달의 월말 */
    List<Closing> findClosings(@Param("ym") String ym);

    /** 정산을 열 때 승인한 처음 값 */
    List<Closing> findOpenings(@Param("day") LocalDate day);

    /** 그 달과 뒤의 달. 뒤의 달은 다시 가마감할 때 새로 만든다 */
    int deleteFrom(@Param("ym") String ym);

    int insert(Row r);

    class Move { public String typeCd, reasonCd; public long amt; }

    class Closing { public String typeCd; public long amt; }

    class Row extends Audited {
        public String balanceYm, balanceTypeCd, previousBalanceYm;
        public long settlementClosingId, closingBalanceAmt, openingBalanceAmt, expiredAmt, earnedAmt, restoredAmt, usedAmt, withdrawnAmt, revokedAmt, adjustedAmt, ledgerTotalAmt;
        public int ledgerRowCnt;
        public LocalDateTime calculatedAt;
    }
}
