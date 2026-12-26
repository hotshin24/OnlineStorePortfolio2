package com.shop.payment.deposit;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/members/me/deposits/payouts")
public class MeDepositPayoutController {
    public record Request(String requestKey, long amount) {}
    private final DepositPayoutService service;
    public MeDepositPayoutController(DepositPayoutService service) { this.service = service; }

    @PostMapping
    public DepositPayoutView request(@AuthenticationPrincipal Jwt jwt, @RequestBody Request body) {
        return DepositPayoutView.of(service.request(Long.parseLong(jwt.getSubject()), body.requestKey(), body.amount()));
    }

    @PostMapping("/{id}/cancel")
    public DepositPayoutView cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return DepositPayoutView.of(service.cancel(Long.parseLong(jwt.getSubject()), id));
    }

    @GetMapping
    public List<DepositPayoutView> list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) Long beforeId,
                                       @RequestParam(defaultValue = "20") int size) {
        return service.search(Long.parseLong(jwt.getSubject()), beforeId, size).stream().map(DepositPayoutView::of).toList();
    }
}
