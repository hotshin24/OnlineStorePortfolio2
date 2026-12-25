package com.shop.member.setting;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** 내 알림 수신 설정: 신청한 재입고와 발매 알림을 받을지 (C-326 A, C-250 A). 광고 수신 동의와는 다르다 */
@RestController
@RequestMapping("/api/members/me/notification-settings")
public class MeNotificationSettingController {

    private final MemberSettingService service;

    public MeNotificationSettingController(MemberSettingService service) { this.service = service; }

    @GetMapping
    public MemberSettingService.Notifications get(@AuthenticationPrincipal Jwt jwt) { return service.notifications(Long.parseLong(jwt.getSubject())); }

    @PutMapping
    public MemberSettingService.Notifications put(@AuthenticationPrincipal Jwt jwt, @RequestBody MemberSettingService.Notifications body) {
        return service.change(Long.parseLong(jwt.getSubject()), body);
    }
}
