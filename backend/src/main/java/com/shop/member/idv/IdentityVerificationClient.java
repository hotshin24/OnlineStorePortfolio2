package com.shop.member.idv;

/**
 * 본인인증 업체 어댑터 (구현 결정 IM-24 A). 업체 계약 뒤 실제 구현을 더하고, 지금은 로컬·테스트용 가짜 구현만 있다.
 * 업체별 응답 값(통신사 코드 등)은 구현이 회원 공통코드 값으로 바꿔 돌려준다(4, C-9). [확인 필요: 업체 계약]
 */
public interface IdentityVerificationClient {

    /** 인증을 시작하고 업체 거래번호를 돌려준다. */
    String start(String methodCd);

    /** 거래번호로 결과를 조회한다. 고객 취소·실패도 결과로 돌려준다(예외 아님). */
    IdentityResult result(String transactionNo);

    /** 로그인한 회원의 본인 정보 다시 인증(UPDATE_IDENTITY_INFO)을 시작했을 때 부른다. 실제 업체는 할 일 없음, 가짜 구현만 쓴다 (구현 IM-513 A) */
    default void startedForMember(String transactionNo, long memberId) {}
}
