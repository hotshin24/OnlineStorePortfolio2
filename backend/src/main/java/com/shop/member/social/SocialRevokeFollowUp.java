package com.shop.member.social;

/** 소셜 연결 폐기 재시도 배치가 끝난 뒤 이어서 할 일 (계정 병합의 외부 정리 마무리) */
public interface SocialRevokeFollowUp {
    void afterRevokes();
}
