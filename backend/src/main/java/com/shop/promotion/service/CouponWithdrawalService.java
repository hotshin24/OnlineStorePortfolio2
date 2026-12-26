package com.shop.promotion.service;

import com.shop.member.service.MemberWithdrawalListener;
import com.shop.promotion.mapper.CouponWithdrawalMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 탈퇴 확정에서 그 회원이 쓰지 않은 쿠폰(사용 가능, 만료, 회수)과 이력을 지운다 (PM-46 A).
 * 쓴 쿠폰, 결제를 기다리는 주문이 잡은 쿠폰, 주문이 가리키는 쿠폰(취소로 돌려받은 것 등, PM-48 A)은 주문과 함께 남긴다.
 * 발급 수량과 예산은 바꾸지 않는다: 발급한 사실은 그대로다.
 */
@Service
public class CouponWithdrawalService implements MemberWithdrawalListener {

    private final CouponWithdrawalMapper mapper;

    public CouponWithdrawalService(CouponWithdrawalMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void onWithdrawn(long memberId, LocalDateTime now) {
        List<Long> ids = mapper.lockUnused(memberId);
        if (ids.isEmpty()) return;
        mapper.clearCartSelection(ids);
        mapper.deleteHist(ids);
        mapper.deleteCoupons(ids);
    }
}
