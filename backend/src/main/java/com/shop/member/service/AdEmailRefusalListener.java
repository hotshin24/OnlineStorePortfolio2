package com.shop.member.service;

/** 이메일 광고 수신을 거부한 것을 알아야 하는 모듈. 거부하는 트랜잭션 안에서, 회원 행을 배타로 잡은 뒤에 부른다 */
public interface AdEmailRefusalListener {
    void onAdEmailRefused(long memberId);
}
