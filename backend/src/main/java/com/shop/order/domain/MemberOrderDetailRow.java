package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 회원 주문 상세 ORD_MEMBER_ORDER_DETAIL (주문 당시 회원 스냅샷, OC-228 C). 회원 자격·실적·임직원·체형 컬럼은 2차 전이라 NULL (OC-264 A). */
public class MemberOrderDetailRow extends Audited {
    public Long orderId;
    public Long orderGradeId;
    public String orderGradeCd;
    public String orderMemberTypeCd;
    public BigDecimal orderGradeDiscountRt;
    public BigDecimal orderGradePointEarnRt;
    public String orderGradeFreeDeliveryYn;
    public Integer orderMonthlyFreeReturnExchangeLimitCnt;
    public String orderEarlyAccessYn;
    public String gradeDiscountResultCd;
    public long gradeDiscountBaseAmt;
    public String gradePointEarnResultCd;
    public long gradePointEarnBaseAmt;
    public String orderTestAccountYn;
    public String orderManualGradeYn;
    public LocalDate orderManualGradeEndDt;
    public LocalDate orderManualVipEndDt;
    /** 자격을 보지 않은 주문은 아래가 모두 null */
    public String orderEmployeeYn;
    public LocalDate orderEmployeeReverificationDueDt;
    public String orderCouponPointRestrictedYn;
    public Long orderRecentTwelveMonthPurchaseConfirmedAmt;
    public Long employeeAnnualDiscountLimitId;
    public Long orderEmployeeAnnualLimitAmt;
    public Long employeeUsedBeforeOrderAmt;
    public String employeeDiscountResultCd;
}
