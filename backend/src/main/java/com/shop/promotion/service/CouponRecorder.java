package com.shop.promotion.service;

import com.shop.common.actor.ActorType;
import com.shop.promotion.domain.PromotionRows.Coupon;
import com.shop.promotion.domain.PromotionRows.CouponHist;
import com.shop.promotion.domain.PromotionRows.StatChange;
import com.shop.promotion.mapper.PromotionMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** 쿠폰 상태가 바뀐 트랜잭션에서 이력 1행과 실적 증감 1행을 함께 남긴다 (확정설계 9-2, 10-4) */
@Component
public class CouponRecorder {

    private final PromotionMapper mapper;

    public CouponRecorder(PromotionMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Coupon c, String event, String reason, String before, String after, long afterRowVer, Long adminId, String metric, LocalDateTime at) {
        CouponHist h = new CouponHist();
        h.memberCouponId = c.memberCouponId;
        h.afterMemberCouponRowVer = afterRowVer;
        h.couponEventTypeCd = event;
        h.couponEventReasonCd = reason;
        h.beforeStatusCd = before;
        h.afterStatusCd = after;
        h.occurredAt = at;
        h.processedByAdminUserId = adminId;
        mapper.insertCouponHist(h);
        StatChange s = new StatChange();
        s.discountPolicyId = c.discountPolicyId;
        s.statDt = at.toLocalDate();
        s.changeEventKeyVal = "COUPON_HIST:" + h.memberCouponHistId;
        s.statMetricCd = metric;
        s.metricDeltaVal = 1;
        s.setCreatedByTypeCd(ActorType.SYSTEM);   // 탈퇴 뒤에도 남는 행이라 회원 번호를 행위자로 적지 않는다
        s.setCreatedBy("coupon");
        mapper.insertStatChange(s);
    }
}
