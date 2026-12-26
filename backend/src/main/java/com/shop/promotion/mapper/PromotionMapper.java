package com.shop.promotion.mapper;

import com.shop.promotion.domain.PromotionRows.AdminCoupon;
import com.shop.promotion.domain.PromotionRows.AdminCouponHist;
import com.shop.promotion.domain.PromotionRows.Approval;
import com.shop.promotion.domain.PromotionRows.Budget;
import com.shop.promotion.domain.PromotionRows.BudgetLedger;
import com.shop.promotion.domain.PromotionRows.Coupon;
import com.shop.promotion.domain.PromotionRows.CouponHist;
import com.shop.promotion.domain.PromotionRows.Member;
import com.shop.promotion.domain.PromotionRows.Policy;
import com.shop.promotion.domain.PromotionRows.StatChange;
import com.shop.promotion.domain.PromotionRows.Target;
import com.shop.promotion.domain.PromotionRows.WalletRow;
import com.shop.promotion.service.MemberCouponAdminService;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface PromotionMapper {

    // 할인 정책
    int findMaxPolicySerial(@Param("prefix") String prefix);
    void insertPolicy(Policy p);
    /** 마지막 승인 뒤(없으면 처음부터) 결재를 요청했거나 할인을 넓힌 관리자 (AD-62 A) */
    java.util.Set<Long> findInvolvedAdmins(@Param("policyId") long policyId);
    void insertRule(Policy p);
    int updatePolicy(Policy p);
    int updateRule(Policy p);
    int updateApprovalStatus(Policy p);
    int stopPolicy(Policy p);
    Long findPolicyId(@Param("policyNo") String policyNo);
    Long findPolicyIdByCode(@Param("code") String code);
    Policy findPolicy(@Param("id") long id, @Param("now") LocalDateTime now);
    /** 정의 행 배타 잠금 (관리자 수정·결정·중지) */
    int deleteBundleGroups(@Param("policyId") long policyId);
    int updateMaxIssue(Policy p);
    int updateBudgetAmt(@Param("policyId") long policyId, @Param("amt") long amt);
    int closeTarget(Target t);
    Policy lockPolicy(@Param("id") long id);
    /** 정의 행 공유 잠금 (발급). 중지와 줄을 선다 */
    Policy lockPolicyShared(@Param("id") long id);
    List<Policy> findPolicies(@Param("q") PolicySearch q, @Param("now") LocalDateTime now, @Param("size") int size, @Param("offset") int offset);
    long countPolicies(@Param("q") PolicySearch q, @Param("now") LocalDateTime now);

    /** keyword는 정책 번호·관리 이름·고객 표시 이름의 일부. 기간은 정책 기간과 하루라도 겹치는 것 */
    record PolicySearch(String typeCd, String approvalStatusCd, String displayStatusCd, String keyword, LocalDateTime from, LocalDateTime to) {}

    void insertTarget(Target t);
    void deleteTargets(@Param("policyId") long policyId);
    List<Target> findTargets(@Param("policyId") long policyId, @Param("now") LocalDateTime now);

    int findLastRound(@Param("policyId") long policyId);
    Approval findLastApproved(@Param("policyId") long policyId);
    void insertApproval(Approval a);
    Approval lockPendingApproval(@Param("policyId") long policyId);
    int decideApproval(Approval a);
    List<Approval> findApprovals(@Param("policyId") long policyId);

    // 발급
    Member lockMember(@Param("memberId") long memberId);
    Long findMemberId(@Param("memberNo") String memberNo);
    boolean existsCouponSanction(@Param("memberId") long memberId, @Param("now") LocalDateTime now);
    boolean existsConfirmedPurchase(@Param("memberId") long memberId);
    int countIssued(@Param("policyId") long policyId, @Param("memberId") long memberId, @Param("from") LocalDateTime from);
    Long findLatestCouponId(@Param("policyId") long policyId, @Param("memberId") long memberId);
    int findMaxIssueSerial(@Param("prefix") String prefix);
    Coupon findCouponByIssueKey(@Param("key") String key);
    void insertCoupon(Coupon c);
    void insertCouponHist(CouponHist h);
    /** 발급 누계 +1. 한도에 닿았으면 0행. 수정 컬럼과 행 버전을 바꾸지 않는다 (확정설계 2장) */
    int increaseIssued(@Param("policyId") long policyId);
    void insertStatChange(StatChange s);

    // 회수
    List<Long> findAvailableCouponIds(@Param("policyId") long policyId, @Param("size") int size);
    int countAvailable(@Param("policyId") long policyId);
    int revokeCoupon(Coupon c);

    // 주문이 부르는 상태 변경
    List<Coupon> findCouponsByIds(@Param("ids") java.util.Collection<Long> ids);
    /** @param statusCd RESERVED면 예약 주문, USED면 사용 주문으로 찾는다 */
    List<Coupon> findCouponsByOrder(@Param("statusCd") String statusCd, @Param("orderId") long orderId);
    List<Coupon> lockCouponsByIds(@Param("ids") java.util.Collection<Long> ids);
    int updateCouponStatus(Coupon c);
    /** 이 회원의 쿠폰을 지금 받을 회원: 합쳐졌으면 맨 끝의 남는 회원, 그 회원이 탈퇴를 마쳤거나 합쳐지지 않았으면 자기 자신. 없는 회원이면 null */
    Long findCouponOwner(@Param("memberId") long memberId);
    /** 되살아난 쿠폰의 회원을 c.memberId로 바꾼다 */
    int moveRestoredCoupon(Coupon c);
    void insertCouponMoveHist(@Param("id") long id, @Param("rowVer") long rowVer, @Param("beforeMemberId") long beforeMemberId, @Param("now") LocalDateTime now,
                              @Param("w") com.shop.common.persistence.Audited w);

    // 예산
    Budget lockBudget(@Param("policyId") long policyId);
    int updateBudget(Budget b);
    BudgetLedger findBudgetLedgerByKey(@Param("policyId") long policyId, @Param("key") String key);
    /** 정책 ID 순 */
    List<BudgetLedger> findBudgetLedgers(@Param("orderId") long orderId, @Param("typeCd") String typeCd);
    long sumRestored(@Param("policyId") long policyId, @Param("orderId") long orderId);
    long sumAccrualReversed(@Param("sourceId") long sourceId);
    void insertBudgetLedger(BudgetLedger l);
    void insertBudgetStatChange(BudgetLedger l);

    List<Coupon> findExpirableCoupons(@Param("now") LocalDateTime now, @Param("after") Coupon after, @Param("size") int size);

    // 관리자 회원 쿠폰
    List<AdminCoupon> findAdminCoupons(@Param("q") MemberCouponAdminService.Search q, @Param("fromAt") LocalDateTime fromAt, @Param("toAt") LocalDateTime toAt,
                                       @Param("size") int size, @Param("offset") int offset);
    long countAdminCoupons(@Param("q") MemberCouponAdminService.Search q, @Param("fromAt") LocalDateTime fromAt, @Param("toAt") LocalDateTime toAt);
    List<AdminCouponHist> findAdminCouponHists(@Param("couponId") long couponId);

    // 쿠폰함
    WalletRow findWalletOne(@Param("memberId") long memberId, @Param("couponId") long couponId, @Param("now") LocalDateTime now);
    List<WalletRow> findWallet(@Param("memberId") long memberId, @Param("ended") boolean ended, @Param("now") LocalDateTime now,
                               @Param("cursorAt") LocalDateTime cursorAt, @Param("cursorId") Long cursorId, @Param("size") int size);
    long countWallet(@Param("memberId") long memberId, @Param("ended") boolean ended, @Param("now") LocalDateTime now);

    record TargetName(String targetTypeCd, Long targetId, String targetCode, String targetNm) {}

    /** 아직 저장되지 않은 대상(결재 요청의 JSON)의 코드와 이름 */
    List<TargetName> findTargetNames(@Param("targets") List<com.shop.promotion.service.DiscountPolicyService.TargetInput> targets);
}
