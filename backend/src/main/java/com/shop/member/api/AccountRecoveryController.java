package com.shop.member.api;

import com.shop.member.service.AccountRecoveryService;
import com.shop.member.service.AccountRecoveryService.FoundEmail;
import com.shop.member.service.JoinTicketCodec;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 계정 찾기 (로그인 없이, 30-1~30-3, C-294~C-296, 구현 IM-369 A·IM-370 A·IM-372 A). 본인인증 결과는 쿠키 SHOP_IDV로만 받고
 * 결과를 쓴 응답은 그 쿠키를 지운다(실패하면 남겨 같은 결과로 다시 시도할 수 있다, 쓰였는지는 서버가 행으로 판단).
 */
@RestController
@RequestMapping("/api/members/account")
public class AccountRecoveryController {

    private final AccountRecoveryService service;
    private final JoinTicketCodec codec;

    public AccountRecoveryController(AccountRecoveryService service, JoinTicketCodec codec) {
        this.service = service;
        this.codec = codec;
    }

    public record EmailRequest(@NotBlank @Size(max = 254) String email) {}

    public record LinkConfirmRequest(@NotBlank @Size(max = 100) String token, @NotBlank @Size(max = 64) String newPassword) {}

    public record NewPasswordRequest(@NotBlank @Size(max = 64) String newPassword) {}

    /** 아이디 찾기: 찾으면 가린 이메일과 가입일, 못 찾으면 found = false (IM-369 A) */
    @PostMapping("/find-email")
    public ResponseEntity<FoundEmail> findEmail(HttpServletRequest req) {
        FoundEmail f = service.findEmail(codec.decodeIdentity(AuthCookies.read(req, AuthCookies.IDV)));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, clearIdv()).body(f);
    }

    /** 잠금만 해제 (목적 UNLOCK_LOGIN, IM-370 A) */
    @PostMapping("/unlock")
    public ResponseEntity<Void> unlock(HttpServletRequest req) {
        service.unlock(codec.decodeIdentity(AuthCookies.read(req, AuthCookies.IDV)));
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, clearIdv()).build();
    }

    /** 재설정 링크 보내기: 가입 여부와 관계없이 언제나 202 (IM-372 A) */
    @PostMapping("/password-reset/link")
    public ResponseEntity<Void> requestLink(@Valid @RequestBody EmailRequest body) {
        service.requestLink(body.email());
        return ResponseEntity.status(HttpStatus.ACCEPTED).build();
    }

    /** 링크로 재설정 (잠금은 그대로, C-296 B) */
    @PostMapping("/password-reset/link/confirm")
    public ResponseEntity<Void> confirmLink(@Valid @RequestBody LinkConfirmRequest body) {
        service.confirmLink(body.token(), body.newPassword());
        return ResponseEntity.noContent().build();
    }

    /** 본인인증으로 재설정 (목적 RESET_PASSWORD, 잠금도 해제, C-296 B) */
    @PostMapping("/password-reset/identity")
    public ResponseEntity<Void> resetByIdentity(@Valid @RequestBody NewPasswordRequest body, HttpServletRequest req) {
        service.resetByIdentity(codec.decodeIdentity(AuthCookies.read(req, AuthCookies.IDV)), body.newPassword());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, clearIdv()).build();
    }

    private static String clearIdv() {
        return AuthCookies.clear(AuthCookies.IDV, AuthCookies.IDV_PATH).toString();
    }
}
