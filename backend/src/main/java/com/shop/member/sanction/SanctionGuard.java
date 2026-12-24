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

    private final SanctionMapper mapper;
    private final Clock clock;

    public SanctionGuard(SanctionMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public void require(long memberId, SanctionRules.Type type) {
        var now = mapper.findEffectiveTypes(memberId, LocalDateTime.now(clock));
        if (now.contains(type.name()) || now.contains(SanctionRules.Type.ACCOUNT_SUSPENSION.name()))
            throw new BusinessException(ErrorCode.MEMBER_RESTRICTED, "이용이 제한되어 있습니다. 고객센터에 문의해 주세요.");
    }
}
