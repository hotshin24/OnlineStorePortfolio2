package com.shop.member.domain;

import com.shop.common.persistence.Audited;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 회원 MBR_MEMBER (가입·로그인에 쓰는 컬럼만). */
public class MemberRow extends Audited {
    private Long memberId;
    private String memberNo;
    private String memberStatusCd;
    private LocalDateTime memberStatusChangedAt;
    private LocalDateTime joinedAt;
    private String analyticsIdentifierVal;
    private byte[] ciHash;
    private String memberNm;
    private LocalDate birthDt;
    private LocalDateTime lastActivityAt;
    private Long gradeId;
    private LocalDateTime gradeAppliedAt;
    /** 재가입 회원의 신규 혜택 제한 만료일 (39-2, C-134 A, 구현 IM-243 A) */
    private LocalDate newMemberBenefitRestrictionEndDt;

    public Long getMemberId() { return memberId; }
    public MemberRow setMemberId(Long v) { this.memberId = v; return this; }
    public String getMemberNo() { return memberNo; }
    public MemberRow setMemberNo(String v) { this.memberNo = v; return this; }
    public String getMemberStatusCd() { return memberStatusCd; }
    public MemberRow setMemberStatusCd(String v) { this.memberStatusCd = v; return this; }
    public LocalDateTime getMemberStatusChangedAt() { return memberStatusChangedAt; }
    public MemberRow setMemberStatusChangedAt(LocalDateTime v) { this.memberStatusChangedAt = v; return this; }
    public LocalDateTime getJoinedAt() { return joinedAt; }
    public MemberRow setJoinedAt(LocalDateTime v) { this.joinedAt = v; return this; }
    public String getAnalyticsIdentifierVal() { return analyticsIdentifierVal; }
    public MemberRow setAnalyticsIdentifierVal(String v) { this.analyticsIdentifierVal = v; return this; }
    public byte[] getCiHash() { return ciHash; }
    public MemberRow setCiHash(byte[] v) { this.ciHash = v; return this; }
    public String getMemberNm() { return memberNm; }
    public MemberRow setMemberNm(String v) { this.memberNm = v; return this; }
    public LocalDate getBirthDt() { return birthDt; }
    public MemberRow setBirthDt(LocalDate v) { this.birthDt = v; return this; }
    public LocalDateTime getLastActivityAt() { return lastActivityAt; }
    public MemberRow setLastActivityAt(LocalDateTime v) { this.lastActivityAt = v; return this; }
    public Long getGradeId() { return gradeId; }
    public MemberRow setGradeId(Long v) { this.gradeId = v; return this; }
    public LocalDateTime getGradeAppliedAt() { return gradeAppliedAt; }
    public MemberRow setGradeAppliedAt(LocalDateTime v) { this.gradeAppliedAt = v; return this; }
    public LocalDate getNewMemberBenefitRestrictionEndDt() { return newMemberBenefitRestrictionEndDt; }
    public MemberRow setNewMemberBenefitRestrictionEndDt(LocalDate v) { this.newMemberBenefitRestrictionEndDt = v; return this; }
}
