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
    public BigDecimal orderGradePointAccumulationRt;
    public String orderGradeFreeShippingYn;
    public Integer orderMonthlyFreeReturnExchangeCnt;
    public String orderEarlyAccessYn;
    public String gradeDiscountResultCd;
    public long gradeDiscountBaseAmt;
    public String gradePointResultCd;
    public long gradePointBaseAmt;
    public String orderTestAccountYn;
    public String orderManualGradeYn;
    public LocalDate orderManualGradeEndDt;
    public LocalDate orderManualVipEndDt;
}
