package com.shop.claim.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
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
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

/** 관리자 반품 신청 조회·대리 신청 (클레임 CL-114 A, 2026-12-20). 도착 확인은 기존 반품 확인 API가 신청과 잇는다(CL-115 A) */
@RestController
@RequestMapping("/api/admin/orders/{orderNo}/return-requests")
public class AdminReturnController {
    public record ItemBody(@NotNull String orderItemNo, int qty, @NotNull String reasonCd) {}
    public record ProxyBody(@NotEmpty @Size(max = 50) List<@Valid ItemBody> items, @Size(max = 334) String reasonDetail, @NotNull LocalDateTime receivedAt) {}

    private final ReturnRequestService returns;

    public AdminReturnController(ReturnRequestService returns) {
        this.returns = returns;
    }

    @GetMapping
    @AdminPermission(menu = "ORD_ORDER", action = "READ")
    public List<ClaimView> list(@PathVariable String orderNo) {
        return returns.listByOrderNo(orderNo);
    }

    @PostMapping
    @AdminPermission(menu = "ORD_ORDER", action = "WRITE")
    public ResponseEntity<List<ClaimView>> proxy(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String orderNo, @Valid @RequestBody ProxyBody body) {
        returns.requestByAdmin(p.adminUserId(), orderNo, body.items().stream().map(i -> new Line(i.orderItemNo(), i.qty(), i.reasonCd())).toList(),
                body.reasonDetail(), body.receivedAt());
        return ResponseEntity.status(HttpStatus.CREATED).body(returns.listByOrderNo(orderNo));
    }
}
