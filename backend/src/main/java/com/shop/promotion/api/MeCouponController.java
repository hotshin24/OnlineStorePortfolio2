package com.shop.promotion.api;

import com.shop.promotion.service.CouponIssueService;
import com.shop.promotion.service.CouponIssueService.Entered;
import com.shop.promotion.service.CouponWalletService;
import com.shop.promotion.service.CouponWalletService.CouponPage;
import com.shop.promotion.service.CouponWalletService.CouponView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

    /** ownedCnt: 이 쿠폰을 지금까지 받은 장수. 처음 넣을 때는 0(생략 가능), 한 장 더 받을 때는 앞 응답의 ownedCnt */
    public record CodeRequest(@NotBlank @Size(max = 60) String code, @PositiveOrZero Integer ownedCnt) {}

    /** issued가 false면 이미 받은 쿠폰을 돌려준 것이다. canReceiveMore면 "한 장 더 받을까요?"를 물을 수 있다 */
    public record CodeResult(CouponView coupon, boolean issued, int ownedCnt, boolean canReceiveMore) {}

    @GetMapping
    public CouponPage list(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "AVAILABLE") Group group, @RequestParam(required = false) String cursor,
                           @RequestParam(defaultValue = "10") int size) {
        return wallet.list(memberId(jwt), group == Group.ENDED, cursor, size);
    }

    @PostMapping("/code")
    public ResponseEntity<CodeResult> enterCode(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CodeRequest body) {
        long id = memberId(jwt);
        Entered e = issue.enterCode(id, body.code(), body.ownedCnt() == null ? 0 : body.ownedCnt());
        return ResponseEntity.status(e.issued() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(new CodeResult(wallet.one(id, e.memberCouponId()), e.issued(), e.ownedCnt(), e.canReceiveMore()));
    }

    private static long memberId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
