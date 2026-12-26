package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.payment.deposit.DepositTransferService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.shop.payment.deposit.DepositPayoutService;
import com.shop.payment.deposit.AdminDepositPayoutView;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/** 결제 운영의 조회·작성·승인 권한을 따른다. 계좌 원문·암호문과 은행 원문 응답은 보내지 않는다. */
@RestController
@RequestMapping("/api/admin/deposit-payouts")
public class AdminDepositPayoutController {
    private final DepositPayoutService service;
    private final DepositTransferService transfers;
    public AdminDepositPayoutController(DepositPayoutService service, DepositTransferService transfers) {
        this.service = service; this.transfers = transfers;
    }

    @GetMapping
    @AdminPermission(menu = "PAY_DEPOSIT", action = "READ")
    public List<AdminDepositPayoutView> list(@RequestParam(required = false) Long memberId, @RequestParam(required = false) Long beforeId,
                                       @RequestParam(defaultValue = "20") int size) {
        return service.search(memberId, beforeId, size).stream().map(AdminDepositPayoutView::of).toList();
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "PAY_DEPOSIT", action = "READ")
    public AdminDepositPayoutView detail(@PathVariable long id) { return AdminDepositPayoutView.of(service.detail(id)); }
    public record Rejection(String reason) {}

    @PostMapping("/{id}/transfer-request")
    @AdminPermission(menu = "PAY_DEPOSIT", action = "WRITE")
    public AdminDepositPayoutView requestTransfer(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        return AdminDepositPayoutView.of(transfers.request(p.adminUserId(), id));
    }

    @PostMapping("/{id}/approve")
    @AdminPermission(menu = "PAY_DEPOSIT", action = "APPROVE")
    public AdminDepositPayoutView approve(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        return AdminDepositPayoutView.of(transfers.approve(p.adminUserId(), id));
    }

    @PostMapping("/{id}/reject")
    @AdminPermission(menu = "PAY_DEPOSIT", action = "APPROVE")
    public AdminDepositPayoutView reject(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody Rejection body) {
        return AdminDepositPayoutView.of(transfers.reject(p.adminUserId(), id, body.reason()));
    }

    @PostMapping("/{id}/inquire")
    @AdminPermission(menu = "PAY_DEPOSIT", action = "APPROVE")
    public AdminDepositPayoutView inquire(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        return AdminDepositPayoutView.of(transfers.inquire(p.adminUserId(), id));
    }
}
