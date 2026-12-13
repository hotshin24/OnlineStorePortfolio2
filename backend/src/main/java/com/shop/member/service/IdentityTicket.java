package com.shop.member.service;

/**
 * 가입 밖 목적의 본인인증 결과 쿠키 SHOP_IDV 내용 (구현 IM-368 A): 목적과 가입 쿠키와 같은 결과 값. 서버 키로 AES-GCM 암호화.
 * 결과를 쓰는 API가 목적·회원·유효 시간·미사용을 로그 행에서 다시 확인하고 조건부 UPDATE로 한 번만 쓴다 (C-107, C-182).
 */
public record IdentityTicket(String purposeCd, JoinTicket result) {
}
