package com.shop.member.merge;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 계정 병합 (회원 C-318 A, C-327 A, C-337 B). s = 흡수되는 회원, t = 남는 회원 */
@Mapper
public interface MergeMapper {

    /** MBR_ACCOUNT_MERGE_HIST */
    class Hist extends Audited {
        public Long accountMergeHistId;
        public long sourceMemberId;
        public long targetMemberId;
        public String mergeRequestKeyVal;
        public String mergeStatusCd;
        public String accountVerificationMethodCd;
        public LocalDateTime identityVerifiedAt;
        public LocalDateTime sourceAccountVerifiedAt;
        public String evidenceTypeCd;
        public String evidenceFileUrl;
        public byte[] evidenceFileHash;
        public LocalDateTime evidenceFileDeletedAt;
        public String mergeReasonCd;
        public String mergeReasonCn;
        public LocalDateTime requestedAt;
        public Long requestedByAdminUserId;
        public Long approvedByAdminUserId;
        public LocalDateTime mergedAt;
        public String failureReasonCd;
        public long movedPointAmt;
        public long movedDepositAmt;
        public int movedCouponCnt;
        public int revokedCouponCnt;
        public int movedOrderCnt;
        public int movedClaimCnt;
        public int movedReviewCnt;
        public int movedInquiryCnt;
        public long mergedEmployeeDiscountAmt;
        public String mergeResultJson;
        public String externalCleanupStatusCd;
        public LocalDateTime externalCleanupCompletedAt;
        public long rowVer;
    }

    /** 화면에 보이는 신청 한 건. 고객의 이름과 연락처, 서류의 자리와 해시는 없다 */
    class HistView {
        public long accountMergeHistId;
        public String sourceMemberNo;
        public String targetMemberNo;
        public String mergeStatusCd;
        public String accountVerificationMethodCd;
        public LocalDateTime identityVerifiedAt;
        public LocalDateTime sourceAccountVerifiedAt;
        public String evidenceTypeCd;
        public LocalDateTime evidenceFileDeletedAt;
        public String mergeReasonCd;
        public String mergeReasonCn;
        public LocalDateTime requestedAt;
        public long requestedByAdminUserId;
        public String requestedByAdminNm;
        public Long approvedByAdminUserId;
        public String approvedByAdminNm;
        public LocalDateTime mergedAt;
        public String failureReasonCd;
        public String externalCleanupStatusCd;
    }

    class Coupon {
        public long memberCouponId;
        public long discountPolicyId;
        public long rowVer;
        public LocalDateTime issuedAt;
        public Integer perMemberIssueLimitQty;
        public String perMemberLimitPeriodCd;
    }

    class Deposit {
        public long depositLedgerId;
        public BigDecimal remainingAmt;
        public String depositSourceTypeCd;
    }

    class Limit {
        public long id;
        public int discountYearVal;
        public String limitStatusCd;
        public BigDecimal amt;
    }

    class Login {
        public long loginAccountId;
        public String loginTypeCd;
        public LocalDateTime lastLoginAt;
    }

    void insertHist(Hist h);
    List<HistView> findHistViews(@Param("id") Long id, @Param("status") String status, @Param("limit") int limit, @Param("offset") long offset);
    Hist findHist(@Param("id") long id);
    Hist findHistByKey(@Param("key") String key);
    Hist lockHist(@Param("id") long id);
    int updateHist(Hist h);
    int countOpenHists(@Param("ids") List<Long> memberIds);
    Long findTargetOf(@Param("memberId") long memberId);
    List<Long> findSourcesOf(@Param("memberId") long memberId);
    /** 처리가 끝났는데 서류 파일이 남은 병합 */
    List<Long> findEvidenceLeft(@Param("after") long after, @Param("limit") int limit);
    int countEvidenceFile(@Param("name") String name);
    List<Long> findOpenHistIds(@Param("memberId") long memberId);
    List<Long> findCleanupPending(@Param("limit") int limit);

    /** 주문을 번호 순으로 잠근다 */
    List<Long> lockOrders(@Param("ids") java.util.Collection<Long> ids);
    List<Long> findOrderIds(@Param("s") long s, @Param("t") long t);

    int countOpenPayments(@Param("s") long s, @Param("t") long t);
    int countOpenPayouts(@Param("s") long s, @Param("t") long t);
    int countPendingSanctions(@Param("s") long s, @Param("t") long t);
    /** 아직 옮기는 방법이 없는 행: 저장 결제수단(PG 등록 키), 법정대리인 동의, 프로필 사진 */
    int countUnsupported(@Param("s") long s);
    int countReservedCoupons(@Param("s") long s, @Param("t") long t);

    /** 화면에 미리 보이고, 처리할 때 다시 세어 견주는 값 */
    Map<String, Object> counts(@Param("s") long s, @Param("t") long t);
    /** 남는 회원에게 따라가는 제한: 종류, 시작, 끝 */
    List<Map<String, Object>> sanctions(@Param("s") long s, @Param("t") long t);
    /** 두 회원을 합친 수와 금액. 병합 전과 뒤가 같아야 한다 */
    Map<String, Object> totals(@Param("s") long s, @Param("t") long t);
    Map<String, Object> pointTotals(@Param("s") long s, @Param("t") long t);
    /** 병합한 뒤 흡수된 회원에게 남으면 안 되는 행의 수 */
    int countLeftovers(@Param("s") long s);

    int moveOrders(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int movePayments(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int moveShipmentRequests(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int moveClaims(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int movePayouts(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int moveSanctions(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int moveReviews(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int moveInquiries(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int moveProductQnas(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int movePendingSends(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);

    /** 도움돼요와 신고가 바뀌는 상품평 (수를 다시 셀 대상) */
    List<Long> findReactedReviews(@Param("s") long s);
    int deleteDuplicateHelpfuls(@Param("s") long s, @Param("t") long t);
    int moveHelpfuls(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int deleteDuplicateReports(@Param("s") long s, @Param("t") long t);
    int moveReports(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int recountReviews(@Param("ids") List<Long> reviewIds, @Param("w") Audited w);

    int moveAddresses(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int clearDefaultAddress(@Param("s") long s, @Param("w") Audited w);
    int deleteDuplicateWishes(@Param("s") long s, @Param("t") long t);
    int moveWishes(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int deleteDuplicateAlerts(@Param("s") long s, @Param("t") long t);
    int moveAlerts(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int mergeCartQty(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
    int deleteDuplicateCarts(@Param("s") long s, @Param("t") long t);
    int moveCarts(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);

    /** 두 회원의 아직 쓸 수 있는 쿠폰. 회수할 차례대로: 흡수된 회원 것부터, 늦게 받은 것부터 */
    List<Coupon> lockAvailableCoupons(@Param("memberId") long memberId);
    int moveCoupon(@Param("id") long id, @Param("t") long t, @Param("w") Audited w);
    int revokeCoupon(@Param("id") long id, @Param("now") LocalDateTime now, @Param("w") Audited w);
    void insertCouponHist(@Param("id") long id, @Param("rowVer") long rowVer, @Param("type") String type, @Param("reason") String reason, @Param("after") String after,
                          @Param("beforeMemberId") Long beforeMemberId, @Param("now") LocalDateTime now, @Param("w") Audited w);
    /** 두 회원이 그 기간에 받은 그 정책의 쿠폰 수 (쓴 것, 만료, 회수 포함. PM-14 A) */
    int countIssued(@Param("policyId") long policyId, @Param("s") long s, @Param("t") long t, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    List<Deposit> lockDeposits(@Param("s") long s);
    void insertDepositIn(@Param("t") long t, @Param("d") Deposit d, @Param("w") Audited w);
    void insertDepositOut(@Param("s") long s, @Param("t") long t, @Param("amt") BigDecimal amt, @Param("json") String json, @Param("w") Audited w);
    int emptyDeposits(@Param("ids") List<Long> ids, @Param("w") Audited w);

    List<Limit> lockLimits(@Param("memberId") long memberId);
    int moveLimit(@Param("id") long id, @Param("t") long t, @Param("w") Audited w);
    int addMergedLimit(@Param("id") long id, @Param("amt") BigDecimal amt, @Param("w") Audited w);
    int closeMergedLimit(@Param("id") long id, @Param("into") long into, @Param("now") LocalDateTime now, @Param("w") Audited w);
    /** 자격을 정한 뒤에 부른다. 남는 회원이 임직원이고 그해 행이 "자격 종료"일 때만 사용 가능으로 */
    int reopenLimit(@Param("t") long t, @Param("year") int year, @Param("now") LocalDateTime now, @Param("w") Audited w);

    List<Login> lockLogins(@Param("memberId") long memberId);
    int moveLogin(@Param("id") long id, @Param("t") long t, @Param("w") Audited w);
    Map<String, Object> readLogin(@Param("id") long id);
    int deleteLogin(@Param("id") long id);
    int insertLogin(@Param("row") Map<String, Object> row);
    int deleteEmailLogin(@Param("s") long s);
    int countSocialLogins(@Param("s") long s);

    int deleteDetail(@Param("s") long s);
    int closeMember(@Param("s") long s, @Param("now") LocalDateTime now, @Param("w") Audited w);
}
