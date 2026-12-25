package com.shop.member.api;

import com.shop.common.web.SalesChannel;
import com.shop.member.taste.TasteService;
import com.shop.member.taste.TasteService.Taste;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 내 취향 (3차, C-404 B, C-407 A). 회원은 토큰의 회원 ID로만 찾는다 */
@RestController
@RequestMapping("/api/members/me/taste")
public class MeTasteController {

    private final TasteService service;

    public MeTasteController(TasteService service) { this.service = service; }

    /** @param termsVersion 켤 때 화면이 보여 준 글의 버전 */
    public record Personalize(@NotNull Boolean on, String termsVersion) {}
    public record Interests(List<Long> categoryIds, List<String> colors) {}

    @GetMapping
    public Taste mine(@AuthenticationPrincipal Jwt jwt) { return service.mine(id(jwt)); }

    @PutMapping("/personalized")
    public Taste personalize(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Personalize b, HttpServletRequest req) {
        return service.personalize(id(jwt), b.on(), b.termsVersion(), channel.name(), req.getRemoteAddr());
    }

    @PutMapping("/interests")
    public Taste pick(@AuthenticationPrincipal Jwt jwt, @RequestBody Interests b) { return service.pick(id(jwt), b.categoryIds(), b.colors()); }

    @PostMapping("/reset")
    public Taste reset(@AuthenticationPrincipal Jwt jwt) { return service.reset(id(jwt)); }

    private static long id(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }
}
