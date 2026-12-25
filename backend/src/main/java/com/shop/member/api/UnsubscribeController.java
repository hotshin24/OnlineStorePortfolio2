package com.shop.member.api;

import com.shop.member.service.UnsubscribeService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** 로그인 없는 이메일 광고 수신거부 (C-268 A). 누구인지는 링크의 암호화한 값이 정한다 */
@RestController
@RequestMapping("/api/members/unsubscribe")
public class UnsubscribeController {

    public record Body(String token) {}

    private final UnsubscribeService service;

    public UnsubscribeController(UnsubscribeService service) { this.service = service; }

    @PostMapping
    public ResponseEntity<Void> refuse(@RequestBody Body b) {
        service.refuse(b.token());
        return ResponseEntity.noContent().build();
    }
}
