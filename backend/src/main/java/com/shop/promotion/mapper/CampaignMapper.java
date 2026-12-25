package com.shop.promotion.mapper;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface CampaignMapper {

    class Campaign extends Audited {
        public Long campaignId;
        public String campaignNo;
        public String campaignNm;
        public String campaignTypeCd;
        public String campaignStatusCd;
        public LocalDateTime statusChangedAt;
        public LocalDateTime campaignStartAt;
        public LocalDateTime campaignEndAt;
        public Long discountBudgetAmt;
        public Long advertisingBudgetAmt;
        public Long targetSalesAmt;
        public Integer targetNewMemberCnt;
        public String campaignGoalDesc;
        public String targetCustomerDesc;
        public String utmCampaignVal;
        public Long responsibleAdminUserId;
        public String resultSummaryDesc;
        public String cancelReasonDesc;
        public long rowVer;
        /** 읽을 때만 */
        public String responsibleAdminNm;
    }

    /** 캠페인에 묶인 정책 한 줄과 비용을 세는 데 드는 값 */
    class CampaignPolicy {
        public long discountPolicyId;
        public String discountPolicyNo;
        public String managementNm;
        public String discountPolicyTypeCd;
        public String displayStatusCd;
        public String useYn;
        public String benefitMethodCd;
        public Long discountAmt;
        public java.math.BigDecimal discountRt;
        public Long maxDiscountAmt;
        public Long budgetAmt;
        public Integer maxIssueQty;
        /** 이미 쓴 금액: 예산이 있으면 예산 사용 누계, 없으면 일별 실적의 할인 − 환원 */
        public long usedAmt;
        public long rowVer;
        /** 서비스가 채움: BUDGET, COMPUTED, UNCAPPED, STOPPED_USED */
        public String costBasisCd;
        public Long costAmt;
    }

    /** 담당으로 고를 수 있는 관리자: 사용 중인 관리자 */
    record AdminOption(Long adminUserId, String adminNm) {}

    List<AdminOption> findAdminOptions();
    int findMaxSerial(@Param("prefix") String prefix);
    int insert(Campaign c);
    int update(Campaign c);
    int updateStatus(Campaign c);
    List<Campaign> findCampaigns(@Param("status") String status, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    Campaign find(@Param("no") String no);
    Campaign lock(@Param("no") String no);
    List<CampaignPolicy> findPolicies(@Param("campaignId") long campaignId, @Param("now") LocalDateTime now);
    Long findCampaignIdOfPolicy(@Param("policyId") long policyId);
    int updatePolicyCampaign(PolicyCampaign p);

    class PolicyCampaign extends Audited {
        public long discountPolicyId;
        public Long campaignId;
        public long rowVer;
    }
}
