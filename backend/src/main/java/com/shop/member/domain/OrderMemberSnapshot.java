package com.shop.member.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 주문 생성 때 잠근 회원 행과 그 회원의 등급 기준 버전 행 (주문 5-4 B, OC-261 A~OC-264 A의 복사 원천). */
public class OrderMemberSnapshot {
    public Long memberId;
    public String memberStatusCd;
    public LocalDate birthDt;
    public byte[] ciHash;
    public String testAccountYn;
    public String memberTypeCd;
    public String manualGradeYn;
    public LocalDate manualGradeEndDt;
    public LocalDate manualVipEndDt;

    // 등급 기준 버전 (MBR_MEMBER.GRADE_ID가 가리키는 행)
    public Long gradeId;
    public String gradeCd;
    public Integer gradeOrderSn;
    public BigDecimal discountRt;
    public BigDecimal pointAccumulationRt;
    public String freeShippingYn;
    public Integer monthlyFreeReturnExchangeCnt;
    public String earlyAccessYn;
}
