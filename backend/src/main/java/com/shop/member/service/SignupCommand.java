package com.shop.member.service;

import java.util.List;

/** 가입 요청 값. 실명·생년월일·휴대폰은 화면에서 받지 않고 본인인증 결과(가입 진행 쿠키)에서 쓴다. */
public record SignupCommand(String email, String password, String nickname, String channelCd, List<ConsentItem> consents,
                            String requestIp) {

    public record ConsentItem(String itemCd, boolean agreed, String termsVer) {}
}
