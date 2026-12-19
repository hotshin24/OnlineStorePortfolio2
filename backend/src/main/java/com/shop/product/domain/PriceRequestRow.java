package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 가격 변경 요청 행 PRD_PRICE_CHANGE_REQUEST (IM-147 A). 저장은 작성 중으로 넣고 같은 트랜잭션에서 요청 완료로 바꾼다 (IM-148 A) */
public class PriceRequestRow extends Audited {
    public Long priceChangeRequestId;
    public String priceChangeRequestNo;
    public String priceChangeTitleNm;
    public String priceChangeDesc;
    public int targetStyleCnt;
    public int targetPriceRowCnt;
    public Long requestedByAdminUserId;
    public String priceChangeRequestStatusCd;
    public LocalDateTime requestedAt;
    public Integer maxRequestedDiscountRt;
    public Integer overLimitStyleCnt;
    public Integer requestDefaultMaxDiscountRt;
    public String approvalBasisJson;
    public String approvalRequiredYn;
    public String priceChangeApprovalStatusCd;
    public Long approvedByAdminUserId;
    public LocalDateTime approvalDecidedAt;
    public String approvalCommentCn;
    public LocalDateTime withdrawnAt;
    public Long withdrawnByAdminUserId;
    public String priceWithdrawalReasonCd;
    public String priceWithdrawalReasonCn;
}
