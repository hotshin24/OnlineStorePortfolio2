package com.shop.payment.point;

import java.util.Collection;

/** 계정 병합의 이력. 병합 기능이 구현한다. 구현이 없으면 합친 계정이 없는 것으로 본다 */
public interface MemberMergeView {

    /** 이 회원으로 합쳐진 옛 계정들. 여러 번 합쳤으면 끝까지 */
    Collection<Long> absorbedBy(long memberId);

    /** 이 회원의 적립금을 지금 가진 회원. 합쳐지지 않았으면 자기 자신 */
    long survivorOf(long memberId);
}
