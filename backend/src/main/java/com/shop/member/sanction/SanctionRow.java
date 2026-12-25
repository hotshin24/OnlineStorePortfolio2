package com.shop.member.sanction;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 회원 제재 한 건 (회원 C-314 A, C-315 A) */
public class SanctionRow extends Audited {
    public Long sanctionId;
    public long memberId;
    public String restrictionTypeCd;
    public String sanctionSourceCd;
    public String sanctionReasonCd;
    public String sanctionStatusCd;
    public LocalDateTime statusChangedAt;
    public LocalDateTime sanctionStartAt;
    public LocalDateTime sanctionEndAt;
    public String customerNoticeCn;
    public String sanctionMemoDesc;
    public String evidenceTargetTypeCd;
    public Long evidenceTargetId;
    public Long previousSanctionId;
    public Long requestedByAdminUserId;
    public Long approvedByAdminUserId;
    public LocalDateTime approvedAt;
    /** 지금 기다리는 해제 요청. 거절되면 비운다 (C-325 A) */
    public Long releaseRequestedByAdminUserId;
    public LocalDateTime releaseRequestedAt;
    public Long releaseApprovedByAdminUserId;
    public LocalDateTime releasedAt;
    public String releasedByTypeCd;
    public String releasedBy;
    public String releaseReasonCd;
    public String releaseReasonDesc;
    public long rowVer;

    SanctionRules.Sanction rule() {
        return new SanctionRules.Sanction(SanctionRules.Type.valueOf(restrictionTypeCd), SanctionRules.State.valueOf(sanctionStatusCd), sanctionStartAt, sanctionEndAt);
    }
}
