package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.payment.deposit.DepositPayoutService;
import com.shop.payment.deposit.DepositPayoutView;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/** 결제 운영의 전체 회원 조회 권한을 따른다. 이름·계좌·은행 거래 정보는 보내지 않는다. */
@RestController
@RequestMapping("/api/admin/deposit-payouts")
public class AdminDepositPayoutController {
    private final DepositPayoutService service;
    public AdminDepositPayoutController(DepositPayoutService service) { this.service = service; }

    @GetMapping
    @AdminPermission(menu = "PAY_DEPOSIT", action = "READ")
    public List<DepositPayoutView> list(@RequestParam(required = false) Long memberId, @RequestParam(required = false) Long beforeId,
                                       @RequestParam(defaultValue = "20") int size) {
        return service.search(memberId, beforeId, size).stream().map(DepositPayoutView::of).toList();
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "PAY_DEPOSIT", action = "READ")
    public DepositPayoutView detail(@PathVariable long id) { return DepositPayoutView.of(service.detail(id)); }
}
