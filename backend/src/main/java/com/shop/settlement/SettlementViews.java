package com.shop.settlement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 정산 관리자 화면에 주는 모양 (30번 settlement.ts와 같은 이름). 금액이 null이면 모르는 것이고 0원이 아니다 (WC-443 A) */
public final class SettlementViews {

    private SettlementViews() {}

    public static final String DB = "DB";

    /** 조회 한 줄. MyBatis가 이름으로 채운다 */
    public static class Closing {
        public long settlementClosingId;
        public String accountingPolicyVer, closingYm, settlementClosingStatusCd, preClosedByAdminNm, closedByAdminNm, handedOverByAdminNm, finalizedByAdminNm, closingNoteCn, closeCancelReasonCn;
        public LocalDateTime preClosedAt, closedAt, handedOverAt, finalizedAt;
        public Integer openDifferenceCnt;
        public int closeCancelCnt;
        public long rowVer;
    }

    /** 한 달의 마감을 막거나 알릴 것 */
    public static class Facts {
        public int openDifferenceCnt, olderOpenDifferenceCnt, unknownCostItemCnt, estimatedCostItemCnt, provisionalReceiptCnt, pendingAdjustmentCnt, pendingOpeningBalanceCnt, journalRowCnt;
        public long openDifferenceAmt, debitTotalAmt, creditTotalAmt;
        public LocalDateTime calculatedAt;
        /** 같은 달의 재고 월 마감. 재고 월 마감 기능이 없으면 null */
        public Boolean inventoryClosed;
        /** 짝 계정이 정해지지 않아 전기 자료에 넣지 못한 금액. 살피지 않았으면 null */
        public List<String> journalProblems;
    }

    public record Check(String checkCd, String levelCd, String messageCn) {}

    public record ClosingRow(String closingYm, String settlementClosingStatusCd, LocalDateTime preClosedAt, String preClosedByAdminNm, LocalDateTime closedAt, String closedByAdminNm,
                             LocalDateTime handedOverAt, String handedOverByAdminNm, LocalDateTime finalizedAt, String finalizedByAdminNm, int openDifferenceCnt, int blockCnt, int closeCancelCnt) {}

    public record ClosingList(String dataSourceCd, String fakeVendorYn, List<String> years, List<ClosingRow> items) {}

    public static class Revenue {
        public String salesChannelCd, brandNm, taxationTypeCd;
        /** 반품액에 이미 포함된 이행 조정과 그 정정의 합계. 매출에 다시 더하지 않는다. */
        public long preOpeningReturnAmt;
        public long salesAmt, discountAmt, pointAmt, netSalesAmt, vatAmt, returnAmt;
        public Long costOfGoodsSoldAmt, freightAmt;
        public int unknownCostItemCnt;
    }

    public static class Balance {
        public String balanceTypeCd;
        public long openingBalanceAmt, earnedAmt, restoredAmt, usedAmt, withdrawnAmt, revokedAmt, expiredAmt, adjustedAmt, closingBalanceAmt;
        public LocalDateTime ledgerVerifiedAt;
    }

    public static class Vat {
        public String vatEvidenceTypeCd, vatLineKindCd, taxationTypeCd, includedInTotalYn;
        public long supplyAmt, vatAmt;
        public int transactionCnt;
    }

    public static class Journal {
        public long journalSummaryId, journalAmt;
        public String accountCd, accountNm, debitCreditCd, journalDesc, salesChannelCd, brandNm;
    }

    public static class Hist {
        public LocalDateTime changedAt;
        public String beforeStatusCd, afterStatusCd, reasonCn, adminNm;
    }

    /** @param actions 권한이 있는 일마다 null(지금 할 수 있음) 또는 막힌 까닭. 권한이 없으면 열쇠가 없다 */
    public record ClosingDetail(String dataSourceCd, String fakeVendorYn, String accountingPolicyVer, String accountingReviewedYn, String closingYm, String settlementClosingStatusCd, LocalDateTime preClosedAt, String preClosedByAdminNm,
                                LocalDateTime closedAt, String closedByAdminNm, LocalDateTime handedOverAt, String handedOverByAdminNm, LocalDateTime finalizedAt, String finalizedByAdminNm,
                                int openDifferenceCnt, int blockCnt, int closeCancelCnt, long rowVer, String closingNoteCn, String closeCancelReasonCn, LocalDateTime calculatedAt,
                                long openDifferenceAmt, int unknownCostItemCnt, int provisionalReceiptCnt, int estimatedCostItemCnt, int pendingAdjustmentCnt, int pendingOpeningBalanceCnt,
                                List<Check> checks, List<Revenue> revenues, List<Balance> balances, List<Vat> vats, List<Journal> journals, long debitTotalAmt, long creditTotalAmt,
                                List<Hist> history, Map<String, String> actions) {}

    public static class ItemCost {
        public long itemMonthlyCostId;
        public String itemKindCd, itemNo, itemNm, costBasisStatusCd, estimateReasonCn, estimateApprovedByAdminNm;
        public int openingQty, inboundQty, soldQty, closingQty;
        public Long openingAmt, inboundAmt, costOfGoodsSoldAmt, closingAmt;
        public BigDecimal averageUnitCostAmt;
    }

    public record ItemCostPage(String dataSourceCd, String fakeVendorYn, int page, int size, long totalCnt, List<ItemCost> items) {}

    public static class Difference {
        public long reconciliationDifferenceId, differenceAmt, rowVer;
        public String fakeVendorYn, reconciliationKindCd, counterpartNm, differenceTypeCd, differenceStatusCd, targetText, paymentNo, ourVal, counterpartVal, responsibleAdminNm, differenceResolutionCd, handlingMemoCn;
        public Long shipmentRequestId, ourAmt, counterpartAmt, firstOurAmt, firstCounterpartAmt, previousReconciliationDifferenceId, responsibleAdminUserId;
        public LocalDateTime firstDetectedAt, lastDetectedAt, resolvedAt;
        public int detectedCnt, recurrenceSn, runSn;
        public LocalDate periodStartDt, periodEndDt;
    }

    public record DifferencePage(String dataSourceCd, String fakeVendorYn, int page, int size, long totalCnt, long openCnt, List<Difference> items) {}

    public record DifferenceDetail(String dataSourceCd, @com.fasterxml.jackson.annotation.JsonUnwrapped Difference difference, List<String> resolutionCds, Map<String, String> actions) {}

    /** 차이 건 목록의 조건. status는 UNSOLVED(풀리지 않은 것)거나 ALL이거나 상태 코드 */
    public record DifferenceSearch(String kind, String type, String status, LocalDate from, LocalDate to, Long responsibleAdminUserId, boolean recurring) {}
}
