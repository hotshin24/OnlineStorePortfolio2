package com.shop.member.api;

import com.shop.member.service.MemberQueryService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 내 정보. 회원은 토큰의 회원 ID로만 찾는다(공개 회원번호를 URL로 받지 않음, 법률 L7-3). */
@RestController
public class MeController {

    private final MemberQueryService query;

    public MeController(MemberQueryService query) {
        this.query = query;
    }

    @GetMapping("/api/members/me")
    public MemberQueryService.MyInfo me(@AuthenticationPrincipal Jwt jwt) {
        return query.me(Long.parseLong(jwt.getSubject()));
    }
}
