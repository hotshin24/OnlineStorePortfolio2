package com.shop.settlement;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 손실·조정 요청과 원장의 행과 화면 모양 (IM-1603 A, 확정_정산조정요청표.md). 금액은 비용이 +, 회수가 − */
public final class AdjustmentRows {

    private AdjustmentRows() {}

    /** 손실·조정 원장 1줄. 승인된 것만 들어가고 고치지 않는다 */
    public static class Ledger extends Audited {
        public Long adjustmentLedgerId, bookValueAmt, sourceRowId, reconciliationDifferenceId, originalAdjustmentLedgerId, requestedByAdminUserId, approvedByAdminUserId;
        public String ledgerKeyVal, adjustmentTypeCd, adjustmentYm, originalYm, accountCd, counterAccountCd, sourceTableNm, reasonCn, currencyCd, correctionYn = "N";
        public long adjustmentAmt;
        public BigDecimal foreignAmt;
        public LocalDateTime occurredAt, approvedAt;
    }

    public static class Request extends Audited {
        public Long adjustmentRequestId, originalAdjustmentLedgerId, reconciliationDifferenceId, requestedByAdminUserId, decidedByAdminUserId, adjustmentLedgerId;
        public String adjustmentRequestNo, adjustmentRequestStatusCd = "REQUESTED", ledgerKeyVal, adjustmentTypeCd, adjustmentYm, originalYm, accountCd, counterAccountCd, reasonCn, evidenceJson, decisionReasonCn, correctionYn = "N";
        public long adjustmentAmt, rowVer;
        public LocalDateTime occurredAt, requestedAt, decidedAt;
    }

    /** 화면에 주는 한 줄. 연월은 2026-11 모양 */
    public static class View {
        public long adjustmentRequestId, adjustmentAmt, rowVer;
        public String adjustmentRequestNo, adjustmentRequestStatusCd, adjustmentTypeCd, adjustmentYm, originalYm, accountCd, counterAccountCd, accountNm, correctionYn, reasonCn, requestedByAdminNm, decidedByAdminNm, decisionReasonCn;
        public Long originalAdjustmentLedgerId, reconciliationDifferenceId, adjustmentLedgerId;
        public LocalDateTime occurredAt, requestedAt, decidedAt;
        public int evidenceCnt;
        @JsonIgnore public Long requestedByAdminUserId;
        public Map<String, String> actions;
    }

    /** 원장 한 줄. 고칠 수 없고, 틀리면 반대 줄이 correctedYn을 Y로 만든다 */
    public static class LedgerView {
        public long adjustmentLedgerId, adjustmentAmt;
        public String ledgerKeyVal, adjustmentTypeCd, adjustmentTypeNm, adjustmentYm, originalYm, accountCd, counterAccountCd, accountNm, reasonCn, correctionYn, correctedYn, requestedByAdminNm, approvedByAdminNm, sourceTableNm;
        public Long bookValueAmt, sourceRowId, reconciliationDifferenceId, originalAdjustmentLedgerId, adjustmentRequestId;
        public java.time.LocalDateTime occurredAt, approvedAt, createdAt;
    }

    /** totalAmt는 조건에 맞는 모든 줄의 합. 0보다 크면 손실, 작으면 수익 */
    public record LedgerPage(String dataSourceCd, String fakeVendorYn, int page, int size, long totalCnt, long totalAmt, List<LedgerView> items) {}

    public record Page(String dataSourceCd, String fakeVendorYn, int page, int size, long totalCnt, long waitingCnt, List<View> items) {}

    /** @param openYm 지금 넣을 수 있는 달. 없으면 null이고 요청할 수 없다 */
    public record Options(String openYm, List<String> adjustmentTypeCds, List<Account> accounts) {}

    public static class Account { public String accountCd, accountNm; }

    /**
     * @param requestKey 화면이 만든 키. 같은 키로 다시 보내면 처음 요청을 돌려준다
     * @param originalYm 원래 들어갔어야 할 달 (2026-10)
     * @param evidenceFiles 먼저 올린 증빙의 이름
     */
    public record Input(UUID requestKey, String adjustmentTypeCd, long adjustmentAmt, String originalYm, String accountCd, String counterAccountCd, Long reconciliationDifferenceId, LocalDateTime occurredAt, String reasonCn,
                        List<String> evidenceFiles) {}
}
