package com.shop.member.service;

import java.time.LocalDateTime;

/** 체형 정보 동의를 거둘 때 그 동의로 저장한 값을 지우는 연결. 회원 행을 배타로 잠근 동의 변경 트랜잭션 안에서 불린다 */
public interface BodyConsentListener {
    void onBodyConsentRevoked(long memberId, LocalDateTime now);
}
