package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/**
 * 가격 종료 변경 행 PRD_PRICE_APPLY_END_CHANGE (컬러 특가의 처음 종료 정하기·연장·앞당기기, PC-120 A, PC-181~PC-191, IM-158 A).
 * 유형·반영 마감은 생성 컬럼이라 읽기만 한다.
 */
public class PriceApplyEndChangeRow extends Audited {
    public Long priceApplyEndChangeId;
    public Long priceChangeRequestId;
    public Long priceHistId;
    public LocalDateTime beforeApplyEndAt;
    public LocalDateTime afterApplyEndAt;
    public String applyEndChangeTypeCd;
    public String applyEndChangeReasonCd;
    public String applyEndChangeReasonCn;
    public Long beforeApplyEndChangeRequestId;
    public LocalDateTime applyDeadlineAt;
    public Long discountBasisListPriceHistId;
    public LocalDateTime discountBasisAt;
    public Integer extendedMaxDiscountRt;
    public Integer appliedDiscountLimitRt;
    public String discountLimitSourceCd;
    public String overLimitYn;
    public String applyEndChangeStatusCd;
    public Long retryOfPriceApplyEndChangeId;

    public boolean extend() {
        return beforeApplyEndAt != null && afterApplyEndAt.isAfter(beforeApplyEndAt);
    }
}
