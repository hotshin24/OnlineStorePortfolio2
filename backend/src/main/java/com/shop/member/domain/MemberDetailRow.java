package com.shop.member.domain;

import com.shop.common.persistence.Audited;
import java.time.LocalDateTime;

/** 회원 상세 MBR_MEMBER_DETAIL (연락처·로그인 기록, C-188 B). */
public class MemberDetailRow extends Audited {
    private Long memberId;
    private byte[] emailEnc;
    private byte[] emailHash;
    private byte[] mobilePhoneNumberEnc;
    private byte[] mobilePhoneNumberHash;
    private String mobileCarrierCd;
    private byte[] memberNameBirthDateHash;
    private byte[] memberNameMobilePhoneNumberLastFourDigitsHash;
    private String hashKeyVer;
    private String birthMonthDayVal;
    private String genderCd;
    private String foreignerYn;
    private String nicknameNm;
    private LocalDateTime lastLoginAt;
    private String lastLoginChannelCd;
    private LocalDateTime lastIdentityVerifiedAt;

    public Long getMemberId() { return memberId; }
    public MemberDetailRow setMemberId(Long v) { this.memberId = v; return this; }
    public byte[] getEmailEnc() { return emailEnc; }
    public MemberDetailRow setEmailEnc(byte[] v) { this.emailEnc = v; return this; }
    public byte[] getEmailHash() { return emailHash; }
    public MemberDetailRow setEmailHash(byte[] v) { this.emailHash = v; return this; }
    public byte[] getMobilePhoneNumberEnc() { return mobilePhoneNumberEnc; }
    public MemberDetailRow setMobilePhoneNumberEnc(byte[] v) { this.mobilePhoneNumberEnc = v; return this; }
    public byte[] getMobilePhoneNumberHash() { return mobilePhoneNumberHash; }
    public MemberDetailRow setMobilePhoneNumberHash(byte[] v) { this.mobilePhoneNumberHash = v; return this; }
    public String getMobileCarrierCd() { return mobileCarrierCd; }
    public MemberDetailRow setMobileCarrierCd(String v) { this.mobileCarrierCd = v; return this; }
    public byte[] getMemberNameBirthDateHash() { return memberNameBirthDateHash; }
    public MemberDetailRow setMemberNameBirthDateHash(byte[] v) { this.memberNameBirthDateHash = v; return this; }
    public byte[] getMemberNameMobilePhoneNumberLastFourDigitsHash() { return memberNameMobilePhoneNumberLastFourDigitsHash; }
    public MemberDetailRow setMemberNameMobilePhoneNumberLastFourDigitsHash(byte[] v) { this.memberNameMobilePhoneNumberLastFourDigitsHash = v; return this; }
    public String getHashKeyVer() { return hashKeyVer; }
    public MemberDetailRow setHashKeyVer(String v) { this.hashKeyVer = v; return this; }
    public String getBirthMonthDayVal() { return birthMonthDayVal; }
    public MemberDetailRow setBirthMonthDayVal(String v) { this.birthMonthDayVal = v; return this; }
    public String getGenderCd() { return genderCd; }
    public MemberDetailRow setGenderCd(String v) { this.genderCd = v; return this; }
    public String getForeignerYn() { return foreignerYn; }
    public MemberDetailRow setForeignerYn(String v) { this.foreignerYn = v; return this; }
    public String getNicknameNm() { return nicknameNm; }
    public MemberDetailRow setNicknameNm(String v) { this.nicknameNm = v; return this; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public MemberDetailRow setLastLoginAt(LocalDateTime v) { this.lastLoginAt = v; return this; }
    public String getLastLoginChannelCd() { return lastLoginChannelCd; }
    public MemberDetailRow setLastLoginChannelCd(String v) { this.lastLoginChannelCd = v; return this; }
    public LocalDateTime getLastIdentityVerifiedAt() { return lastIdentityVerifiedAt; }
    public MemberDetailRow setLastIdentityVerifiedAt(LocalDateTime v) { this.lastIdentityVerifiedAt = v; return this; }
}
