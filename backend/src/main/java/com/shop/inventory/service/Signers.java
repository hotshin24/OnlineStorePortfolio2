package com.shop.inventory.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;

/**
 * 실사 조정·관리자 정정·분실 정리의 요청·승인 관리자 (구현 IM-303 A). 한 번 호출로 원장을 넣고 원장 생성 = 승인(IC-112 A).
 * 요청 관리자를 지정하지 않으면 호출자가 요청 관리자이고 승인은 없다. 지정하면 호출자가 승인 관리자다
 * (승인 권한 (STOCK_ADJUST, APPROVE)은 컨트롤러가 확인, IM-304 A). 요청 ≠ 승인 (IC-110 A).
 */
public record Signers(long requester, Long approver) {

    public static Signers resolve(long caller, Long requested, boolean approvalNeeded, ErrorCode requiredCode, String what) {
        if (requested == null) {
            if (approvalNeeded) throw new BusinessException(requiredCode, what + "은(는) 승인 관리자가 요청 관리자를 지정해 넣어야 합니다.");
            return new Signers(caller, null);
        }
        if (requested == caller) throw new BusinessException(ErrorCode.STOCK_SELF_APPROVAL, "요청 관리자와 승인 관리자가 같을 수 없습니다.");
        return new Signers(requested, caller);
    }
}
