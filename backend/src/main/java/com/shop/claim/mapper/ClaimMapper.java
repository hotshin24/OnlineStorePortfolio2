package com.shop.claim.mapper;

import com.shop.claim.domain.ClaimRows;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface ClaimMapper {
    /** 주문 행 잠금 (클레임 잠금 순서 회원 → 주문 → 주문 상품 상세 → 클레임, CL-37 A). 없으면 null */
    Map<String, Object> lockOrder(@Param("orderNo") String orderNo);
    List<ClaimRows.Target> listTargets(@Param("orderId") long orderId);
    List<ClaimRows.Target> lockTargets(@Param("orderId") long orderId);
    ClaimRows.Target findTarget(@Param("orderItemId") long orderItemId);
    int countClaimNo(@Param("claimNo") String claimNo);
    void insertClaim(ClaimRows.Claim c);
    void insertItem(ClaimRows.Item i);
    void insertHist(ClaimRows.Hist h);
    ClaimRows.Claim lockClaim(@Param("orderId") long orderId, @Param("claimNo") String claimNo);
    int withdraw(@Param("claimId") long claimId, @Param("rowVer") long rowVer, @Param("at") LocalDateTime at, @Param("reasonCd") String reasonCd, @Param("actorTypeCd") String actorTypeCd,
                 @Param("ut") String ut, @Param("ub") String ub);
    /** 도착 확인할 주문 상품의 진행 중 신청 상품 (먼저 신청한 것부터) */
    List<ClaimRows.Item> lockOpenItems(@Param("orderItemId") long orderItemId);
    /** 결과를 정했지만 오지 않은 수량이 남아 택배사가 나중에 인정할 수 있는 신청 상품 */
    List<Long> lockUnsettledLosses(@Param("orderItemId") long orderItemId);
    /** confirmedReasonCd: 관리자가 확정한 사유. null이면 신청 사유 그대로 */
    int approveItem(@Param("claimItemId") long claimItemId, @Param("qty") int qty, @Param("confirmedReasonCd") String confirmedReasonCd, @Param("at") LocalDateTime at,
                    @Param("ut") String ut, @Param("ub") String ub);
    long findOrderItemId(@Param("claimItemId") long claimItemId);
    long findClaimId(@Param("claimItemId") long claimItemId);
    int recordLoss(@Param("claimItemId") long claimItemId, @Param("qty") int qty, @Param("adminId") long adminId, @Param("at") LocalDateTime at,
                   @Param("ut") String ut, @Param("ub") String ub);
    /** 오지 않아 거절했던 수량을 분실로 고침 (이의 심사에서 승인, CL-220 A) */
    int recordLossAfterRejection(@Param("claimItemId") long claimItemId, @Param("qty") int qty, @Param("adminId") long adminId, @Param("at") LocalDateTime at,
                                 @Param("ut") String ut, @Param("ub") String ub);
    int sumApproved(@Param("claimId") long claimId);

    /** 도착을 확인한 수량 가운데 그 사유의 합. 관리자가 확정한 사유가 있으면 그것을, 없으면 고객이 고른 사유를 본다 */
    int sumReturnedByReasons(@Param("orderId") long orderId, @Param("reasons") java.util.Collection<String> reasons);
    /** 관리자가 확정한 사유, 없으면 고객이 신청한 사유 */
    String findReason(@Param("claimItemId") long claimItemId);
    /** 확정한 사유로 클레임의 귀책을 다시 정한다. 한 상품이라도 판매자 잘못이면 판매자 귀책이다 */
    int confirmFault(@Param("claimId") long claimId, @Param("rowVer") long rowVer, @Param("adminId") long adminId, @Param("at") LocalDateTime at,
                     @Param("ut") String ut, @Param("ub") String ub);
    int sumSellerFaultReturned(long orderId);
    /** 같은 신청의 다른 상품 가운데 판매자 잘못 */
    int countSellerFaultItems(@Param("claimId") long claimId, @Param("exceptClaimItemId") long exceptClaimItemId);
    int sumLostRefunded(@Param("orderItemId") long orderItemId);
    Map<String, Object> findOrder(@Param("orderNo") String orderNo);
    int countPendingItems(@Param("claimId") long claimId);
    ClaimRows.Claim lockClaimById(@Param("claimId") long claimId);
    int complete(@Param("claimId") long claimId, @Param("rowVer") long rowVer, @Param("at") LocalDateTime at,
                 @Param("ut") String ut, @Param("ub") String ub);
    /** 오지 않은 반품 닫기 (STB-103) */
    int rejectNotArrivedItems(@Param("claimId") long claimId, @Param("at") LocalDateTime at, @Param("ut") String ut, @Param("ub") String ub);
    int rejectNotArrived(@Param("claimId") long claimId, @Param("rowVer") long rowVer, @Param("evidence") String evidence, @Param("at") LocalDateTime at,
                         @Param("ut") String ut, @Param("ub") String ub);
    ClaimRows.Claim findClosedNotArrived(@Param("orderItemId") long orderItemId);
    List<Map<String, Object>> listNotArrivedChecks(@Param("claimId") long claimId);
    List<Map<String, Object>> listClaims(@Param("orderId") long orderId);
    List<Map<String, Object>> listItems(@Param("orderId") long orderId);
    /** 관리자 반품 목록 (IM-958 A) */
    long countReturns(@Param("f") com.shop.claim.service.ReturnListService.Filter f);
    List<Map<String, Object>> listReturns(@Param("f") com.shop.claim.service.ReturnListService.Filter f);
}
