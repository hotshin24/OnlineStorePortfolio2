package com.shop.claim.api;

import com.shop.claim.service.ReturnRequestService;
import com.shop.claim.service.ReturnRequestService.ClaimView;
import com.shop.claim.service.ReturnRequestService.Line;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 1차 고객 반품 신청 API (클레임 CL-107~CL-116, 2026-12-20): 주문의 반품 신청 목록, 신청, 철회 */
@RestController
@RequestMapping("/api/members/orders/{orderNo}/returns")
public class MemberReturnController {
    public record ItemBody(@NotNull String orderItemNo, int qty, @NotNull String reasonCd) {}
    public record RequestBody_(@NotEmpty @Size(max = 50) List<@Valid ItemBody> items, @Size(max = 334) String reasonDetail) {}

    private final ReturnRequestService returns;

    public MemberReturnController(ReturnRequestService returns) {
        this.returns = returns;
    }

    @GetMapping
    public ReturnRequestService.ReturnsView list(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo) {
        return returns.viewForMember(Long.parseLong(jwt.getSubject()), orderNo);
    }

    @PostMapping
    public ResponseEntity<ReturnRequestService.ReturnsView> request(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo, @Valid @RequestBody RequestBody_ body) {
        long memberId = Long.parseLong(jwt.getSubject());
        returns.requestByMember(memberId, orderNo, body.items().stream().map(i -> new Line(i.orderItemNo(), i.qty(), i.reasonCd())).toList(), body.reasonDetail());
        return ResponseEntity.status(HttpStatus.CREATED).body(returns.viewForMember(memberId, orderNo));
    }

    @PostMapping("/{claimNo}/withdraw")
    public ReturnRequestService.ReturnsView withdraw(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo, @PathVariable String claimNo) {
        long memberId = Long.parseLong(jwt.getSubject());
        returns.withdrawByMember(memberId, orderNo, claimNo);
        return returns.viewForMember(memberId, orderNo);
    }
}
