package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 할인 한도 변경 요청 1행 (PRD_DISCOUNT_LIMIT_CHANGE_REQUEST, STB-123 할인한도-표 A) */
public class DiscountLimitChangeRow extends Audited {
    public Long discountLimitChangeRequestId;
    public Long styleId;
    public Integer changeRequestSn;
    public Long previousChangeRequestId;
    public String limitChangeDirectionCd;
    public String limitChangeStatusCd;
    public Integer beforeDiscountLimitRt;
    public LocalDateTime beforeLimitApplyEndAt;
    public Integer beforeEffectiveLimitRt;
    public Integer afterDiscountLimitRt;
    public LocalDateTime afterLimitApplyEndAt;
    public Integer afterEffectiveLimitRt;
    public Integer companyDefaultLimitRt;
    public Integer specialDiscountBasisLimitRt;
    public String limitChangeReasonCd;
    public String limitChangeReasonCn;
    public Long requestedByAdminUserId;
    public LocalDateTime requestedAt;
    public Long decidedByAdminUserId;
    public LocalDateTime decidedAt;
    public String decisionCommentCn;
    public LocalDateTime appliedAt;
    public LocalDateTime revokedAt;
    public Integer runningOverLimitCnt;
    public Integer reservedOverLimitCnt;
    public String impactJson;
    public LocalDateTime impactCheckedAt;
}
