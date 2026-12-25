package com.shop.member.service;

/**
 * 법정대리인이 동의를 거둔 뒤 결제하지 않은 주문을 정리하는 연결. 철회가 커밋된 뒤, 트랜잭션 밖에서 불린다.
 * 여기서 실패해도 철회는 그대로다: 남은 주문은 결제 승인이 동의를 다시 확인해 막고, 결제 기한이 지나면 만료 배치가 정리한다.
 */
public interface GuardianRevocationListener {

    /** @param expired 만료시킨 주문 수 @param waitingResult 결제 요청이 이미 나가 결과를 기다리는 주문 수 */
    record Closed(int expired, int waitingResult) {}

    Closed onConsentRevoked(long memberId);
}
