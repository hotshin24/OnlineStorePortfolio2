package com.shop.promotion.api;

import com.shop.promotion.service.CouponIssueService;
import com.shop.promotion.service.CouponWalletService;
import com.shop.promotion.service.CouponWalletService.CouponPage;
import com.shop.promotion.service.CouponWalletService.CouponView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** 고객 쿠폰함: 내 쿠폰 목록과 코드 등록. 회원은 토큰의 회원 ID로만 찾는다 */
@RestController
@RequestMapping("/api/members/me/coupons")
public class MeCouponController {

    private final CouponWalletService wallet;
    private final CouponIssueService issue;

    public MeCouponController(CouponWalletService wallet, CouponIssueService issue) {
        this.wallet = wallet;
        this.issue = issue;
    }

    public enum Group { AVAILABLE, ENDED }

    public record CodeRequest(@NotBlank @Size(max = 60) String code) {}

    @GetMapping
    public CouponPage list(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "AVAILABLE") Group group, @RequestParam(required = false) String cursor,
                           @RequestParam(defaultValue = "10") int size) {
        return wallet.list(memberId(jwt), group == Group.ENDED, cursor, size);
    }

    @PostMapping("/code")
    @ResponseStatus(HttpStatus.CREATED)
    public CouponView enterCode(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CodeRequest body) {
        long id = memberId(jwt);
        return wallet.one(id, issue.enterCode(id, body.code()));
    }

    private static long memberId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
