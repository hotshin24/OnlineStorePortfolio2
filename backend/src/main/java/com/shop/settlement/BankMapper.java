package com.shop.settlement;

import com.shop.common.persistence.Audited;
import com.shop.settlement.PgSettlementMapper.ExternalFile;
import com.shop.settlement.PgSettlementMapper.Payout;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 회사 계좌 거래 (WC-36 A) */
@Mapper
public interface BankMapper {

    List<String> findAccounts();

    ExternalFile findFileByHash(@Param("hash") byte[] hash);

    int nextFileSn(@Param("start") LocalDate start);

    BankTx findSame(@Param("account") String account, @Param("no") String no);

    void insert(BankTx t);

    /** 맞추지 않은 거래. 번호순 */
    List<BankTx> findUnmatched(@Param("direction") String direction);

    BankTx lock(@Param("id") long id);

    int updateMatch(BankTx t);

    boolean existsOut(@Param("no") String transferReferenceNo);

    /** 나간 줄과 되돌아온 줄을 서로 묶는다 (WC-432 A) */
    int pairReturned(BankTx t);

    /** 이미 이 대상에 맞춘 출금이 있나 */
    boolean existsWithdrawal(@Param("table") String table, @Param("rowId") long rowId);

    /** 입금을 기다리는 지급. 받을 돈이 있는 것만 */
    List<Payout> lockExpectedPayouts(@Param("until") LocalDate until);

    Payout lockPayout(@Param("id") long id);

    int depositPayout(Payout p);

    long count(@Param("account") String account, @Param("status") String status, @Param("direction") String direction, @Param("from") LocalDate from, @Param("next") LocalDate next);

    List<BankTx> find(@Param("account") String account, @Param("status") String status, @Param("direction") String direction, @Param("from") LocalDate from, @Param("next") LocalDate next,
                      @Param("size") int size, @Param("offset") int offset);

    class BankTx extends Audited {
        public long bankTransactionId, transactionAmt;
        public String companyAccountCd, bankTransactionNo, bankDirectionCd, counterpartAccountMaskedVal, transferReferenceNo, matchStatusCd, bankMatchTargetCd, matchedTableNm;
        /** 고객 이름이 들어올 수 있어 화면에 보내지 않는다 (WC-57 A) */
        @com.fasterxml.jackson.annotation.JsonIgnore public String bankSummaryCn;
        public Long balanceAfterAmt, matchedRowId, externalFileId, pairedBankTransactionId;
        public LocalDateTime transactedAt, matchedAt;
        /** 고칠 때 기대하는 앞 상태 */
        @com.fasterxml.jackson.annotation.JsonIgnore public String beforeStatusCd;
    }
}
