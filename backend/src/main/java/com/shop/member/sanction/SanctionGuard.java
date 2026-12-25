package com.shop.member.sanction;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * 이용이 제한된 회원의 요청을 막는다. 종료 배치가 늦어도 기간이 지났으면 막지 않는다.
 * 동시에 걸리는 제재와 겹치지 않게 하려면 부르는 쪽이 회원 행을 잠근 뒤 부른다(주문 생성은 이미 잠근다).
 */
@Component
public class SanctionGuard {

    /**
     * 실제로 막는 곳이 있는 제한. 관리자 API는 이것만 받는다. 나머지는 걸어도 막히지 않아, 관리자가 막은 줄 알게 되기 때문이다 (23번이 찾음, 구현 IM-1502).
     * 상품평은 쓰기와 고치기, 문의는 일반 문의와 상품 Q&A(18번), 쿠폰은 받기(CouponIssueService)와 주문에 쓰기(OrderDiscountService)를 막는다. 적립금은 서버를 만들 때 COUPON_POINT를 본다.
     */
    public static final java.util.Set<SanctionRules.Type> CONNECTED = java.util.EnumSet.of(SanctionRules.Type.ORDER, SanctionRules.Type.PAYMENT, SanctionRules.Type.REVIEW, SanctionRules.Type.INQUIRY,
            SanctionRules.Type.COUPON_POINT, SanctionRules.Type.ACCOUNT_SUSPENSION);

    private final SanctionMapper mapper;
    private final Clock clock;

    public SanctionGuard(SanctionMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public void require(long memberId, SanctionRules.Type type) {
        if (restricted(memberId, type)) throw new BusinessException(ErrorCode.MEMBER_RESTRICTED, "이용이 제한되어 있습니다. 고객센터에 문의해 주세요.");
    }

    public boolean restricted(long memberId, SanctionRules.Type type) {
        var now = mapper.findEffectiveTypes(memberId, LocalDateTime.now(clock));
        return now.contains(type.name()) || now.contains(SanctionRules.Type.ACCOUNT_SUSPENSION.name());
    }
}
