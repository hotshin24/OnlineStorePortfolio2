package com.shop.claim.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.claim.service.NotArrivedReturnService;
import com.shop.claim.service.NotArrivedReturnService.AdminClaim;
import com.shop.claim.service.ReturnRequestService;
import com.shop.claim.service.ReturnRequestService.Line;
import jakarta.servlet.http.HttpServletRequest;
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
    public record ProxyBody(@NotEmpty @Size(max = 50) List<@Valid ItemBody> items, @Size(max = 334) String reasonDetail, @NotNull LocalDateTime receivedAt, @jakarta.validation.constraints.Min(0) Integer freebieReturnQty) {}

    /** @param cause 왜 오지 않았는지: CUSTOMER(고객이 보내지 않음), CARRIER, SELLER, UNKNOWN */
    public record NotArrivedBody(@NotNull NotArrivedReturnService.Cause cause, @NotNull String evidence, @NotNull Long rowVersion) {}

    private final ReturnRequestService returns;
    private final NotArrivedReturnService notArrived;

    public AdminReturnController(ReturnRequestService returns, NotArrivedReturnService notArrived) {
        this.returns = returns;
        this.notArrived = notArrived;
    }

    @GetMapping
    @AdminPermission(menu = "ORD_ORDER", action = "READ")
    public List<AdminClaim> list(@PathVariable String orderNo) {
        return notArrived.listByOrderNo(orderNo);
    }

    @PostMapping
    @AdminPermission(menu = "ORD_ORDER", action = "WRITE")
    public ResponseEntity<List<AdminClaim>> proxy(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String orderNo, @Valid @RequestBody ProxyBody body) {
        returns.requestByAdmin(p.adminUserId(), orderNo, body.items().stream().map(i -> new Line(i.orderItemNo(), i.qty(), i.reasonCd())).toList(),
                body.reasonDetail(), body.receivedAt(), body.freebieReturnQty());
        return ResponseEntity.status(HttpStatus.CREATED).body(notArrived.listByOrderNo(orderNo));
    }

    /** 물건이 오지 않은 신청을 확인한다. 고객이 보내지 않은 것이면 닫고, 택배사·회사 탓이거나 모르면 확인한 내용만 남긴다 (STB-103) */
    @PostMapping("/{claimNo}/not-arrived")
    @AdminPermission(menu = "ORD_ORDER", action = "WRITE")
    public NotArrivedReturnService.Result notArrived(@PathVariable String orderNo, @PathVariable String claimNo, HttpServletRequest req, @Valid @RequestBody NotArrivedBody body) {
        return notArrived.check(orderNo, claimNo, body.cause(), body.evidence(), body.rowVersion(), req.getRemoteAddr());
    }
}
