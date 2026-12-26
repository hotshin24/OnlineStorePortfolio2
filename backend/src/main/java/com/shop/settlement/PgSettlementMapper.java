package com.shop.settlement;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** PG 정산 자료: 파일, 건별 내역, 지급 합계, 수수료 계약 */
@Mapper
public interface PgSettlementMapper {

    /** 사용 중인 PG 업체의 코드. 없으면 null */
    String findPgVendorCd(@Param("id") long id);

    // ---------------------------------------------------------------- 파일

    ExternalFile findFileByHash(@Param("hash") byte[] hash);

    /** 같은 업체의 적재된 PG 파일 가운데 기간이 겹치는 것. 잠근다 */
    List<ExternalFile> lockOverlappingFiles(@Param("vendorId") long vendorId, @Param("start") LocalDate start, @Param("end") LocalDate end);

    int nextFileSn(@Param("vendorId") long vendorId, @Param("start") LocalDate start);

    void insertFile(ExternalFile f);

    int updateFileStatus(ExternalFile f);

    ExternalFile findFile(@Param("id") long id);

    long countFiles(@Param("vendorId") Long vendorId);

    List<ExternalFile> findFiles(@Param("vendorId") Long vendorId, @Param("size") int size, @Param("offset") int offset);

    // ---------------------------------------------------------------- 건별 내역

    /** 이 파일의 줄이 든 상점과 지급일 */
    List<Payout> findPayoutDays(@Param("fileId") long fileId);

    /** 앞 차수 파일의 줄을 지급 합계에서 뺀다. 줄은 지우지 않는다 */
    int detachFromPayout(PgTransaction supersededFile);

    /** 같은 거래가 이미 있으면 그 행. 잠근다 */
    PgTransaction lockTransaction(@Param("vendorId") long vendorId, @Param("no") String no, @Param("type") String type, @Param("cancelNo") String cancelNo);

    void insertTransaction(PgTransaction t);

    void updateTransaction(PgTransaction t);

    List<FeeContract> findContracts(@Param("vendorId") long vendorId);

    void insertContract(FeeContract c);

    int endContract(FeeContract c);

    // ---------------------------------------------------------------- 지급 합계

    /** from부터의 지급 행과 그 바로 앞 행. 날짜순으로 잠근다 */
    List<Payout> lockPayouts(@Param("vendorId") long vendorId, @Param("mid") String mid, @Param("from") LocalDate from);

    void insertPayout(Payout p);

    int updatePayout(Payout p);

    int attachToPayout(Payout p);

    /** 적재된 파일의 줄을 지급일로 더한 값 */
    Payout sumPayout(@Param("vendorId") long vendorId, @Param("mid") String mid, @Param("payoutDt") LocalDate payoutDt);

    long countPayouts(@Param("vendorId") Long vendorId, @Param("status") String status);

    List<Payout> findPayouts(@Param("vendorId") Long vendorId, @Param("status") String status, @Param("size") int size, @Param("offset") int offset);

    // ---------------------------------------------------------------- 우리 기록과 맞춤

    int matchApprovals(PgTransaction file);

    int matchCancels(PgTransaction file);

    /** 파일의 줄과 맞춘 우리 금액. 우리 금액이 null이면 맞는 결제나 취소가 없다 */
    List<Compared> findCompared(@Param("fileId") long fileId, @Param("after") long after, @Param("limit") int limit);

    /** 기간 안에 끝난 우리 승인과 PG 취소 가운데 적재된 파일에 없는 것 */
    List<OnlyOurs> findOnlyOurs(@Param("vendorId") long vendorId, @Param("pgCd") String pgCd, @Param("from") LocalDate from, @Param("next") LocalDate next);

    class ExternalFile extends Audited {
        public long externalFileId;
        public Long externalVendorId, uploadedByAdminUserId;
        public String externalFileTypeCd, externalFileStatusCd, fileNm, collectionRouteCd, vendorNm;
        @com.fasterxml.jackson.annotation.JsonIgnore public String fileUrl;
        @com.fasterxml.jackson.annotation.JsonIgnore public byte[] fileHash;
        public LocalDate periodStartDt, periodEndDt;
        public int fileSn;
        public Integer lineCnt;
        public Long totalAmt;
        public LocalDateTime receivedAt, loadedAt;
        /** 이 파일로 돌린 마지막 대사 */
        public Long lastSettlementRunId;
        public String lastRunStatusCd;
        public Integer lastDifferenceCnt;
    }

    class PgTransaction extends Audited {
        public long pgTransactionId, externalVendorId, externalFileId, transactionAmt, feeAmt, feeVatAmt, payoutAmt;
        public String pgTransactionNo, pgTransactionTypeCd, pgCancelTransactionNo, pgMidVal, paymentMethodCd, cardCompanyCd, easyPayProviderCd, pgCd;
        public Long interestFreeShareAmt, pgFeeContractId, expectedFeeAmt;
        public java.math.BigDecimal appliedFeeRt, appliedInterestFreeRt;
        public LocalDateTime transactedAt;
        public LocalDate payoutDueDt;
        public int installmentMonthCnt;
        /** 이 줄을 넣은 파일의 상태와 기간 (잠글 때만) */
        public String externalFileStatusCd;
    }

    class FeeContract extends Audited {
        public long pgFeeContractId, externalVendorId, fixedFeeAmt, rowVer;
        public String contractMemoCn, paymentMethodCd, cardCompanyCd, easyPayProviderCd, interestFreeShareJson;
        public LocalDate applyStartDt, applyEndDt;
        public java.math.BigDecimal feeRt;
    }

    class Payout extends Audited {
        public long pgPayoutId, externalVendorId, expectedPayoutAmt, approvedAmt, canceledAmt, feeTotalAmt, feeVatTotalAmt, carriedInAmt, shortfallAmt, heldChangeAmt, heldBalanceAmt;
        public String pgMidVal, pgPayoutStatusCd, negativeSettlementMethodCd, negativeSettlementBasisJson, vendorNm;
        public LocalDate payoutDt;
        public Long depositedAmt;
        public LocalDateTime matchedAt;
        public int transactionCnt;
    }

    class Compared {
        public long pgTransactionId, transactionAmt, feeAmt;
        public String pgTransactionTypeCd, pgTransactionNo, pgCancelTransactionNo;
        public Long paymentId, paymentCancelId, ourAmt, pgFeeContractId, expectedFeeAmt;
    }

    class OnlyOurs {
        public String tableNm;
        public long rowId, amt;
    }
}
