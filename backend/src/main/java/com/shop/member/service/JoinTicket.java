package com.shop.member.service;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 가입 진행 쿠키 내용 (C-183): 본인인증 행 (ID, 발생 일시)와 인증 결과의 가입 정보. 서버 키로 AES-GCM 암호화(위조하면 복호화 실패)해 HttpOnly 쿠키로만 넘긴다.
 * CI는 넣지 않는다(행의 CI 해시를 쓴다). 업체가 결과를 한 번만 조회하게 하는 경우가 많아 결과 값을 쿠키에 담는다 [확인 필요: 업체 계약].
 */
public record JoinTicket(long logId, LocalDateTime occurredAt, String name, LocalDate birthDate, String genderCd,
                         boolean foreigner, String mobilePhone, String mobileCarrierCd) {
}
