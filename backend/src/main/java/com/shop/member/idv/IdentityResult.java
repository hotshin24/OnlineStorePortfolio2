package com.shop.member.idv;

import java.time.LocalDate;

/**
 * 본인인증 업체 결과 (공통 결정 13번 휴대폰·간편인증). 실명·생년월일·성별·내외국인·휴대폰·통신사는 회원 가입 정보로 저장한다(회원 4, 37-4).
 * CI 원문은 서버가 바로 HMAC 해시로 바꾸고 버린다(4-1, 4-3).
 */
public record IdentityResult(boolean success, String failReason, String name, LocalDate birthDate, String genderCd,
                             boolean foreigner, String mobilePhone, String mobileCarrierCd, String ci) {

    public static IdentityResult fail(String reason) {
        return new IdentityResult(false, reason, null, null, null, false, null, null, null);
    }
}
