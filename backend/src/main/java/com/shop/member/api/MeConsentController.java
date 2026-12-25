package com.shop.member.api;

import com.shop.common.web.SalesChannel;
import com.shop.member.service.ConsentService;
import com.shop.member.service.ConsentService.Change;
import com.shop.member.service.ConsentService.ConsentView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 내 동의 조회·변경 (마이페이지 Communication Preferences, 구현 IM-534 A~IM-537 A).
 * 회원은 토큰의 회원 ID로만 찾는다(법률 L7-3). 판매 채널 헤더는 동의 행 채널로 남긴다.
 */
@RestController
@RequestMapping("/api/members/me/consents")
public class MeConsentController {

    private final ConsentService service;

    public MeConsentController(ConsentService service) {
        this.service = service;
    }

    /** seenChangedAt: 화면이 받은 그 항목의 의사 표시 일시. 다르면 409 CONSENT_CHANGED (처음 동의하는 항목처럼 값이 없었으면 null) */
    public record ChangeItem(@NotBlank @Size(max = 40) String item, @NotNull Boolean agreed, LocalDateTime seenChangedAt, @Size(max = 20) String seenTermsVersion) {}

    public record ChangeRequest(@NotEmpty @Size(max = 20) List<@Valid ChangeItem> items) {}

    public record ConsentsResponse(List<ConsentView> items) {}

    @GetMapping
    public ConsentsResponse list(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt) {
        return new ConsentsResponse(service.list(memberId(jwt)));
    }

    /** 저장 한 번 (Save preferences, IM-536 A): 바뀐 항목만 새 현재 행, 바뀐 광고 항목이 있으면 처리 결과 통지 1건 */
    @PutMapping
    public ConsentsResponse change(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                   @Valid @RequestBody ChangeRequest body, HttpServletRequest req) {
        List<Change> changes = body.items().stream().map(i -> new Change(i.item(), i.agreed(), i.seenChangedAt(), i.seenTermsVersion())).toList();
        return new ConsentsResponse(service.change(memberId(jwt), changes, channel.name(), req.getRemoteAddr()));
    }

    private static long memberId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
