package com.shop.member.productalert;

import com.shop.common.web.SalesChannel;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** 내 재입고·발매 알림 신청 (회원 C-402 A). 회원은 토큰의 회원 ID로만 찾는다 */
@RestController
@RequestMapping("/api/members/me/product-alerts")
public class MeProductAlertController {

    private final ProductAlertService service;

    public MeProductAlertController(ProductAlertService service) { this.service = service; }

    /** 신청. 새로 만들면 201, 있던 신청이나 다시 연 신청이면 200 */
    @PostMapping
    public ResponseEntity<ProductAlertService.Alert> request(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                                             @RequestBody ProductAlertService.Input body) {
        ProductAlertService.Created c = service.request(id(jwt), channel, body);
        return ResponseEntity.status(c.created() ? 201 : 200).body(c.alert());
    }

    /** 내 신청, 신청한 때가 새 것부터 */
    @GetMapping
    public ProductAlertService.Page list(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                         @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20") int size) {
        return service.list(id(jwt), channel, cursor, size);
    }

    /** 기다리는 신청의 대상만 (단추 표시용) */
    @GetMapping("/keys")
    public ProductAlertService.Keys keys(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt) { return service.keys(id(jwt)); }

    /** 취소. 없거나 남의 신청이어도 204 */
    @DeleteMapping("/{alertId}")
    public ResponseEntity<Void> cancel(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt, @PathVariable long alertId) {
        service.cancel(id(jwt), alertId);
        return ResponseEntity.noContent().build();
    }

    private static long id(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }
}
