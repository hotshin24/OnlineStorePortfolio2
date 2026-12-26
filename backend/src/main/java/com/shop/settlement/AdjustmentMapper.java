package com.shop.settlement;

import com.shop.settlement.AdjustmentRows.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 손실·조정 요청과 원장 (IM-1603 A) */
@Mapper
public interface AdjustmentMapper {

    /** 가장 이른 열린 달. 공유로 잠가 이 트랜잭션이 끝날 때까지 가마감되지 않는다 */
    String lockOpenMonth();

    String findOpenMonth();

    /** 그 달이 아직 열려 있으면 그 달 */
    String lockMonthIfOpen(@Param("ym") String ym);

    List<Account> findAccounts();

    /** @return 풀리지 않은 차이 건이면 그 번호. 잠근다 */
    Long lockOpenDifference(@Param("id") long id);

    int countLive(@Param("key") String key);

    String findLastNo(@Param("prefix") String prefix);

    int insertRequest(Request r);

    Request findRequestByKey(@Param("key") String key);

    Request lockRequest(@Param("id") long id);

    int decide(Request r);

    int insertLedger(Ledger l);

    Ledger findLedger(@Param("id") long id);

    int countCorrections(@Param("id") long id);

    long count(@Param("status") String status, @Param("ym") String ym, @Param("requesterId") Long requesterId);

    List<View> find(@Param("status") String status, @Param("ym") String ym, @Param("requesterId") Long requesterId, @Param("size") int size, @Param("offset") int offset);

    View findOne(@Param("id") long id);

    String findEvidence(@Param("id") long id);

    long countLedger(@Param("ym") String ym, @Param("type") String type);

    long sumLedger(@Param("ym") String ym, @Param("type") String type);

    List<AdjustmentRows.LedgerView> findLedgers(@Param("ym") String ym, @Param("type") String type, @Param("limit") int limit, @Param("offset") int offset);
}
