package com.shop.member.service;

import java.time.LocalDateTime;

/** 동의 한 항목이 바뀔 때 그 동의로 만든 것을 함께 고치는 연결. 회원 행을 배타로 잠근 저장 트랜잭션 안에서 불린다. 던지면 동의 저장도 되돌아간다 */
public interface ConsentChangeListener {
    void onConsentChanged(long memberId, String item, boolean agreed, LocalDateTime now);
}
