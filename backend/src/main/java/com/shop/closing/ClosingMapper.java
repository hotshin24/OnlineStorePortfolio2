package com.shop.closing;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** INV_MONTHLY_CLOSING 재고 월 마감 (2차, 재고 정책명세 "월 마감" 조) */
@Mapper
public interface ClosingMapper {

    class Row extends Audited {
        public Long monthlyClosingId;
        public String closingYm;
        public String monthlyClosingStatusCd;
        public LocalDateTime closedAt;
        public LocalDateTime firstClosedAt;
        public Long closedByAdminUserId;
        public Long closedLedgerRowCnt;
        public Long closedLedgerNetQty;
        public Integer openExceptionCnt;
        public String closingNoteCn;
        public LocalDateTime preClosedAt;
        public Long preClosedByAdminUserId;
        public LocalDateTime finalizedAt;
        public Long finalizedByAdminUserId;
        public int closingRevisionCnt;
        public String closingRevisionReasonCn;
        public Long closingRevisionRequestedByAdminUserId;
        public Long closingRevisionApprovedByAdminUserId;
        public LocalDateTime revisionAllowedAt;
        public LocalDateTime snapshotRecalculatedAt;
    }

    /** 그 달 업무 일자의 판매 상품 원장: 행 수와 실물 4칸 증감 합계 */
    class Sum {
        public long rowCnt;
        public long netQty;
    }

    /** 대사가 맞지 않는 현재고. 스냅샷이 없으면 그 두 칸은 null이고 월 증감은 견주지 않는다 */
    class Mismatch {
        public long stockId;
        public long physicalQty;
        public long ledgerQty;
        public Long startQty;
        public Long endQty;
        public long monthDeltaQty;
    }

    /** 원장을 넣는 쪽: 그 달 행만 공유로 잠근다. 행이 없으면 null (IC-407 A) */
    String lockStatusForLedger(@Param("ym") String ym);
    /** 상태를 바꾸는 쪽: 모든 달을 연월 순으로 배타로 잠근다 */
    List<Row> lockAll();
    /** 재고 마감 행을 잠근 뒤 같은 달 정산의 확정 여부를 읽는다 (IC-528 A). */
    String settlementStatus(@Param("ym") String ym);
    List<Row> findAll();
    int insertOpen(Row row);
    List<Long> findNegativeFreebieMonthEnd(@Param("to") LocalDate to);
    int fillFreebieSnapshot(@Param("ym") String ym, @Param("from") LocalDate from, @Param("to") LocalDate to, @Param("w") Audited w);
    List<String> findFreebieSnapshotMonths(@Param("from") String from);
    int update(Row row);
    LocalDate findFirstLedgerDate();
    Sum sumLedger(@Param("from") LocalDate from, @Param("to") LocalDate to);
    /** 실재고 = 원장 합계, 월초 + 그 달 증감 = 월말. @param startDt 앞 달 말일 */
    List<Mismatch> findMismatches(@Param("startDt") LocalDate startDt, @Param("from") LocalDate from, @Param("to") LocalDate to, @Param("limit") int limit);
    /** 월초와 월말 스냅샷이 둘 다 있는 현재고 수 */
    int countSnapshotPairs(@Param("startDt") LocalDate startDt, @Param("to") LocalDate to);
    /** 그달 말일의 수량이 음수로 계산되는 현재고. 앞 달 날짜로 늦게 넣은 원장 때문이다. 있으면 마감하지 못한다 */
    List<Long> findNegativeMonthEnd(@Param("to") LocalDate to, @Param("limit") int limit);
    List<LocalDate> findSnapshotDates(@Param("from") LocalDate from);
    /** 있는 스냅샷 하루치를 원장으로 다시 계산한다 (V237). 트랜잭션 안에서 부른다 */
    void refillSnapshot(java.util.Map<String, Object> call);
    /** 그사이 다시 열거나 다시 마감했으면 0 */
    int markRecalculated(@Param("id") long id, @Param("revisionCnt") int revisionCnt, @Param("closedAt") LocalDateTime closedAt, @Param("at") LocalDateTime at, @Param("w") Audited w);
    int countOpenExceptions(@Param("before") LocalDateTime before);
}
