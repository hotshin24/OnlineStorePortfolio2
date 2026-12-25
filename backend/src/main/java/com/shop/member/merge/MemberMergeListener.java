package com.shop.member.merge;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 계정을 합칠 때 자기 표의 행을 남는 회원으로 옮기는 연결. 두 회원의 주문과 회원 행을 배타로 잠근 병합 트랜잭션 안에서 불린다.
 * 옮길 수 없으면 {@link MergeBlockedException}이나 409 오류를 던지면 전체가 되돌아간다.
 */
public interface MemberMergeListener {

    /** @return 병합 이력에 남길 수와 금액 (개인정보 없이). 없으면 빈 Map */
    Map<String, Object> onMerged(long sourceMemberId, long targetMemberId, LocalDateTime now);

    /** 두 회원의 합계. 병합 전과 뒤가 1원이라도 다르면 전체를 되돌린다. 셀 것이 없으면 빈 Map */
    default Map<String, Object> totals(long sourceMemberId, long targetMemberId) { return Map.of(); }
}
