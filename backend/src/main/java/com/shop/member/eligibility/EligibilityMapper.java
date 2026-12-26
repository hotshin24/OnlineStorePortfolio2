package com.shop.member.eligibility;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/** MBR_MEMBER_ELIGIBILITY 회원 자격·이용 제한·구매 실적 (2차, C-168 C). s = 흡수되는 회원, t = 남는 회원 */
@Mapper
public interface EligibilityMapper {
    /** 이미 있으면 그대로 둔다 */
    int insertDefault(@Param("memberId") long memberId, @Param("w") Audited w);
    /** 지금 유효한 제재로 제한 칸 5개와 다음에 다시 볼 때를 고친다. 막는 판단은 이 칸이 아니라 제재 행으로 한다 */
    int refreshRestrictions(@Param("memberId") long memberId, @Param("now") LocalDateTime now, @Param("w") Audited w);
    /** 자격과 신청 내용, 사유, 실적을 처음 값으로 */
    int reset(@Param("memberId") long memberId, @Param("w") Audited w);

    /** 두 행을 번호 순으로 잠근다 */
    java.util.List<Long> lockBoth(@Param("s") long s, @Param("t") long t);
    /** 흡수되는 회원의 자격을 읽는다. {@link #reset}으로 비운 뒤 {@link #giveEmployee}, {@link #giveQualification}으로 넣는다 (회사 이메일 해시 UK) */
    Row find(@Param("memberId") long memberId);
    int giveEmployee(@Param("t") long t, @Param("r") Row r, @Param("w") Audited w);
    int giveQualification(@Param("t") long t, @Param("r") Row r, @Param("w") Audited w);
    int addPurchases(@Param("t") long t, @Param("r") Row r, @Param("w") Audited w);

    class Row {
        public long memberId;
        public String employeeYn;
        public LocalDateTime employeeVerifiedAt;
        public byte[] employeeCompanyEmailHash;
        public java.time.LocalDate employeeReverificationDueDt;
        public String qualificationApplicationTypeCd;
        public String qualificationApprovalStatusCd;
        public LocalDateTime qualificationAppliedAt;
        public String influencerSnsChannelCd;
        public String influencerSnsAccountUrl;
        public Long influencerFollowerCnt;
        public Long qualificationDecidedByAdminUserId;
        public LocalDateTime qualificationDecidedAt;
        public java.time.LocalDate qualificationEndDt;
        public String qualificationRejectionReasonCn;
        public String qualificationRevocationReasonCn;
        public LocalDateTime sanctionReviewFlaggedAt;
        public java.math.BigDecimal recentTwelveMonthPurchaseConfirmedAmt;
        public java.math.BigDecimal totalPurchaseConfirmedAmt;
        public java.time.LocalDate lastPurchaseDt;
        public java.time.LocalDate firstPurchaseDt;
    }
}
