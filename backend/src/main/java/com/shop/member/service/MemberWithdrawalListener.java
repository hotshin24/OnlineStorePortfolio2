package com.shop.member.service;

import java.time.LocalDateTime;

/** 탈퇴가 확정될 때 회원을 가리키는 자기 행을 정리하는 연결. 회원 행을 배타로 잠근 탈퇴 확정 트랜잭션 안에서 불린다 */
public interface MemberWithdrawalListener {
    void onWithdrawn(long memberId, LocalDateTime now);
}
