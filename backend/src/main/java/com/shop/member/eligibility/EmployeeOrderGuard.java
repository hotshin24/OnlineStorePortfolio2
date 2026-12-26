package com.shop.member.eligibility;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Component;

/** 거짓 인증이나 강제 취소로 끝난 임직원이 그 전에 할인받아 만든 주문 (C-335 조건부 A). 결제가 끝나지 않았던 주문이 뒤늦게 이어질 때 쓴다 */
@Component
public class EmployeeOrderGuard {

    private final EmployeeMapper mapper;

    public EmployeeOrderGuard(EmployeeMapper mapper) { this.mapper = mapper; }

    /** 결제를 새로 시작하지 못한다. 이미 업체가 승인한 결제의 반영은 막지 않고 주문을 보류한다 */
    public void requirePayable(long orderId) {
        if (affected(orderId)) throw new BusinessException(ErrorCode.ORDER_NOT_PAYABLE, "임직원 자격이 끝나 결제할 수 없는 주문입니다. 다시 주문해 주세요.");
    }

    public boolean affected(long orderId) { return mapper.isOrderAffected(orderId); }
}
