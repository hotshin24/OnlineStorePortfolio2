package com.shop.payment.deposit;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 예치금 원장 (2차). 쓰는 메서드는 회원 행을 배타로 잠근 뒤에만 부른다 */
@Mapper
public interface DepositLedgerMapper {

    DepositLedgerRow findByKey(@Param("key") String key);

    DepositLedgerRow find(@Param("id") long id);

    int insert(DepositLedgerRow row);

    /** 남은 금액과 차감 내역만 고친다 */
    int update(DepositLedgerRow row);

    /** 남은 금액이 있는 입금 건. 카드성 → 기타 → 현금성, 같으면 먼저 들어온 것부터 */
    List<DepositLedgerRow> findLots(@Param("memberId") long memberId);

    long sumRemaining(@Param("memberId") long memberId, @Param("cashOnly") boolean cashOnly);

    DepositLedgerRow findPayout(@Param("payoutRequestId") long payoutRequestId);

    /** 고객에게 보일 한 줄. 차감 내역, 관리자, 조정 사유는 읽지 않는다 */
    record HistoryLine(Long depositLedgerId, String transactionTypeCd, String creditReasonCd, Long amt, String description, String orderNo, LocalDateTime createdAt) {}

    List<HistoryLine> findHistory(@Param("memberId") long memberId, @Param("before") Long before, @Param("limit") int limit);
}
