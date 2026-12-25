package com.shop.claim.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 택배사가 분실을 인정하지 않은 상품의 심사 (클레임 CL-220 A). 심사의 단계는 칸이 아니라 신청 상품의 이력에서 읽는다 */
@Mapper
public interface LostClaimMapper {

    class Case {
        public long claimItemId;
        public long claimId;
        public String claimNo;
        public String claimStatusCd;
        public long claimRowVer;
        public long orderId;
        public String orderNo;
        public Long memberId;
        public long orderItemId;
        public String itemNm;
        public int requestedQty;
        public int approvedQty;
        public int rejectedQty;
        public String itemResultCd;
        public int notArrivedQty;
        public int confirmedLostQty;
        public long pickupRequestId;
        public String pickupRequestStatusCd;
        public LocalDateTime pickupEndedAt;
        public int arrivedQty;
        public long warehouseId;
        /** 택배사가 가져간 뒤 오지 않은 것으로 보는 수량과 그 근거 (CL-234 A) */
        public int lostQty;
        public int openCnt;
        public LocalDateTime knownAt;
        public int unrecordedCnt;
        public int correctedCnt;
        public int splitCnt;
    }

    class Step {
        public String reasonCd;
        public String detail;
        public LocalDateTime occurredAt;
        public long adminUserId;
        public String adminNm;
    }

    /** 먼저 환불하거나 보류할지 볼 신청 상품 */
    List<Long> findLossCandidates();

    long lossAmount(@Param("claimId") long claimId);

    int countPriorLosses(@Param("claimId") long claimId, @Param("since") LocalDateTime since);

    Case find(@Param("claimItemId") long claimItemId);

    /** 심사의 이력. 오래된 것부터 */
    List<Step> steps(@Param("claimItemId") long claimItemId);

    /** 이력 한 줄마다 신청의 행 버전을 하나 올린다 */
    int touch(@Param("claimId") long claimId, @Param("rowVer") long rowVer, @Param("at") LocalDateTime at, @Param("ut") String ut, @Param("ub") String ub);

    /** @param days 심사 목표 일수 */
    List<Map<String, Object>> list(@Param("stage") String stage, @Param("scopes") List<Long> scopes, @Param("days") int days, @Param("today") LocalDate today, @Param("size") int size, @Param("offset") long offset);

    long count(@Param("stage") String stage, @Param("scopes") List<Long> scopes);
}
