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
    int withdraw(@Param("claimId") long claimId, @Param("rowVer") long rowVer, @Param("at") LocalDateTime at, @Param("actorTypeCd") String actorTypeCd,
                 @Param("ut") String ut, @Param("ub") String ub);
    /** 도착 확인할 주문 상품의 진행 중 신청 상품 (먼저 신청한 것부터) */
    List<ClaimRows.Item> lockOpenItems(@Param("orderItemId") long orderItemId);
    int approveItem(@Param("claimItemId") long claimItemId, @Param("qty") int qty, @Param("at") LocalDateTime at,
                    @Param("ut") String ut, @Param("ub") String ub);
    long findOrderItemId(@Param("claimItemId") long claimItemId);
    long findClaimId(@Param("claimItemId") long claimItemId);
    int recordLoss(@Param("claimItemId") long claimItemId, @Param("qty") int qty, @Param("adminId") long adminId, @Param("at") LocalDateTime at,
                   @Param("ut") String ut, @Param("ub") String ub);
    int sumApproved(@Param("claimId") long claimId);

    int sumSellerFaultReturned(long orderId);
    Map<String, Object> findOrder(@Param("orderNo") String orderNo);
    int countPendingItems(@Param("claimId") long claimId);
    ClaimRows.Claim lockClaimById(@Param("claimId") long claimId);
    int complete(@Param("claimId") long claimId, @Param("rowVer") long rowVer, @Param("at") LocalDateTime at,
                 @Param("ut") String ut, @Param("ub") String ub);
    int sumLostRefunded(@Param("orderItemId") long orderItemId);
    String findCustomerReason(@Param("claimItemId") long claimItemId);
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
