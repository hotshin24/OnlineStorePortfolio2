package com.shop.member.service;

import java.util.List;

/** 가입 요청 값. 실명·생년월일·휴대폰은 화면에서 받지 않고 본인인증 결과(가입 진행 쿠키)에서 쓴다. attribution은 유입 경로(없으면 null, 구현 IM-758 A) */
public record SignupCommand(String email, String password, String nickname, String salesChannelCd, List<ConsentItem> consents,
                            String requestIp, JoinAttributions.Input attribution) {

    public record ConsentItem(String itemCd, boolean agreed, String termsVer) {}
}
