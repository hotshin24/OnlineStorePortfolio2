package com.shop.member.api;

import com.shop.common.security.JwtService;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.member.service.MemberAccountService;
import com.shop.member.service.MemberAccountService.EmailChangeResult;
import com.shop.member.service.MemberAccountService.WithdrawalView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 회원 탈퇴·내 정보 변경 API 8개 (구현 IM-246 A). 판매 채널 헤더는 다른 회원 API처럼 필수.
 * 회원은 토큰의 회원 ID로만 찾고(법률 L7-3), 기기는 토큰의 기기 행 ID(dsid)로 안다 (IM-240 A·IM-244 A).
 */
@RestController
@RequestMapping("/api/members/me")
public class MeAccountController {

    private final MemberAccountService service;

    public MeAccountController(MemberAccountService service) {
        this.service = service;
    }

    public record WithdrawalRequest(@Size(max = 30) String reasonCd, @Size(max = 500) String reasonDesc) {}

    public record NicknameRequest(@Size(max = 20) String nickname) {}

    public record PasswordRequest(@NotBlank String currentPassword, @NotBlank @Size(min = 8, max = 64) String newPassword) {}

    public record NoticeResponse(LocalDate nextNoticeDt) {}

    public record EmailChangeRequest(@NotBlank @jakarta.validation.constraints.Email @Size(max = 254) String email) {}

    public record EmailConfirmRequest(@NotBlank @Size(max = 10) String code) {}

    @PostMapping("/withdrawal")
    public WithdrawalView requestWithdrawal(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                            @Valid @RequestBody(required = false) WithdrawalRequest body) {
        return service.requestWithdrawal(memberId(jwt), deviceId(jwt), body == null ? null : body.reasonCd(), body == null ? null : body.reasonDesc());
    }

    @GetMapping("/withdrawal")
    public WithdrawalView withdrawal(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt) {
        return service.withdrawal(memberId(jwt));
    }

    @PostMapping("/withdrawal/revoke")
    public ResponseEntity<Void> revoke(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt) {
        service.revokeWithdrawal(memberId(jwt));
        return ResponseEntity.noContent().build();
    }

    @PatchMapping
    public ResponseEntity<Void> changeNickname(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                               @Valid @RequestBody NicknameRequest body) {
        service.changeNickname(memberId(jwt), body.nickname());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password")
    public ResponseEntity<Void> changePassword(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                               @Valid @RequestBody PasswordRequest body) {
        service.changePassword(memberId(jwt), deviceId(jwt), body.currentPassword(), body.newPassword());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password/notice-later")
    public NoticeResponse noticeLater(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt) {
        return new NoticeResponse(service.postponePasswordNotice(memberId(jwt)));
    }

    @PostMapping("/email-change")
    public ResponseEntity<Void> requestEmailChange(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                                   @Valid @RequestBody EmailChangeRequest body) {
        service.requestEmailChange(memberId(jwt), body.email());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/email-change/confirm")
    public ResponseEntity<Void> confirmEmailChange(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                                   @Valid @RequestBody EmailConfirmRequest body) {
        EmailChangeResult r = service.confirmEmailChange(memberId(jwt), body.code());
        if (r == EmailChangeResult.INVALID) throw new BusinessException(ErrorCode.EMAIL_CHANGE_CODE_INVALID, "인증번호가 맞지 않습니다.");
        if (r == EmailChangeResult.EXPIRED)
            throw new BusinessException(ErrorCode.EMAIL_CHANGE_CODE_EXPIRED, "인증번호가 없거나 만료됐습니다. 다시 받아 주세요.");
        return ResponseEntity.noContent().build();
    }

    private static long memberId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }

    /** 액세스 토큰의 기기 행 ID. 이 기능 전에 발급된 토큰에는 없어 NULL (그러면 모든 기기 계열을 폐기) */
    private static Long deviceId(Jwt jwt) {
        Object v = jwt.getClaim(JwtService.DEVICE);
        return v instanceof Number n ? n.longValue() : null;
    }
}
