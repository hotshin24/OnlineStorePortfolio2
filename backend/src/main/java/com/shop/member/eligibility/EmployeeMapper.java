package com.shop.member.eligibility;

import com.shop.common.persistence.Audited;
import com.shop.member.domain.AccountRows.EmailCode;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 임직원 자격과 그 종료 (2차, C-332 A~C-336 A, C-351 A) */
@Mapper
public interface EmployeeMapper {

    // 회사 이메일 인증번호 (목적 EMPLOYEE_COMPANY_EMAIL)
    EmailCode findLastCode(@Param("memberId") long memberId);
    LocalDateTime findLastCodeAt(@Param("memberId") long memberId);
    int countCodesSince(@Param("memberId") long memberId, @Param("since") LocalDateTime since);
    int closeOpenCodes(@Param("memberId") long memberId, @Param("reason") String reason, @Param("now") LocalDateTime now, @Param("w") Audited w);
    void insertCode(EmailCode c);
    EmailCode lockOpenCode(@Param("memberId") long memberId);
    int failCode(@Param("id") long id, @Param("now") LocalDateTime now, @Param("w") Audited w);
    int verifyCode(@Param("id") long id, @Param("now") LocalDateTime now, @Param("w") Audited w);

    // 자격
    /** 마지막으로 동의한 본인 사용·재판매 제한 글의 버전. 병합으로 닫힌 줄도 본다 */
    String findAgreedTermsVer(@Param("memberId") long memberId);
    Long findOwner(@Param("hashes") List<byte[]> hashes);
    int grant(@Param("memberId") long memberId, @Param("hash") byte[] hash, @Param("now") LocalDateTime now, @Param("due") LocalDate due, @Param("w") Audited w);
    int revoke(@Param("memberId") long memberId, @Param("w") Audited w);
    boolean isReviewing(@Param("memberId") long memberId);
    /** 이 회원이나 이 회원에 합쳐진 계정이 거짓 인증이나 강제 취소로 끝난 적이 있음 */
    String findLastEndReason(@Param("memberId") long memberId);
    boolean wasRevoked(@Param("memberId") long memberId);
    boolean isUsable(@Param("memberId") long memberId, @Param("today") LocalDate today);
    List<Long> findExpired(@Param("today") LocalDate today, @Param("after") long after, @Param("limit") int limit);
    List<Long> findDueSoon(@Param("today") LocalDate today, @Param("until") LocalDate until, @Param("after") long after, @Param("limit") int limit);

    // 그해의 한도
    int openLimit(@Param("memberId") long memberId, @Param("year") int year, @Param("amt") int amt, @Param("now") LocalDateTime now, @Param("w") Audited w);
    int endLimits(@Param("memberId") long memberId, @Param("year") int year, @Param("now") LocalDateTime now, @Param("w") Audited w);
    Limit findLimit(@Param("memberId") long memberId, @Param("year") int year);

    // 종료
    void insertTermination(Termination t);
    Termination findTermination(@Param("id") long id);
    Termination lockTermination(@Param("id") long id);
    int decide(Termination t);
    List<Termination> findTerminations(@Param("memberId") Long memberId, @Param("status") String status, @Param("offset") int offset, @Param("limit") int limit);
    int countTerminations(@Param("memberId") Long memberId, @Param("status") String status);

    // 그 회원의 임직원 할인 주문
    List<Long> findDiscountedOrders(@Param("memberId") long memberId);
    OrderImpact findImpact(@Param("orderId") long orderId);
    /** 거짓 인증이나 강제 취소로 끝나기 전에 임직원 할인을 받아 만든 주문인가 */
    boolean isOrderAffected(@Param("orderId") long orderId);

    class Limit {
        public long employeeAnnualDiscountLimitId;
        public String limitStatusCd;
        public BigDecimal annualDiscountLimitAmt;
        public BigDecimal usedAmt;
    }

    class OrderImpact {
        public String orderNo;
        public String orderStatusCd;
        public int beforeShipCnt;
        public int shippedCnt;
        public BigDecimal shippedDiscountAmt;
    }

    class Termination extends Audited {
        public Long employeeEligibilityTerminationId;
        public long memberId;
        public String memberNo;
        public String terminationReasonCd;
        public String terminationStatusCd;
        public LocalDateTime employeeVerifiedAt;
        public LocalDate employeeReverificationDueDt;
        public Long employeeAnnualDiscountLimitId;
        public String terminationReasonCn;
        public String evidenceCn;
        public LocalDateTime discountBlockedAt;
        public Long requestedByAdminUserId;
        public String requestedByAdminNm;
        public LocalDateTime requestedAt;
        public Long decidedByAdminUserId;
        public String decidedByAdminNm;
        public LocalDateTime decidedAt;
        public String decisionReasonCn;
        public LocalDateTime terminatedAt;
        public int paymentPendingOrderCnt;
        public int heldOrderCnt;
        public int shippedOrderCnt;
        public BigDecimal shippedDiscountAmt = BigDecimal.ZERO;
        public long rowVer;
    }
}
