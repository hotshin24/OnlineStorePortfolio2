package com.shop.member.wishlist;

import com.shop.common.web.SalesChannel;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 내 찜 (회원 C-402 A). 회원은 토큰의 회원 ID로만 찾는다 */
@RestController
@RequestMapping("/api/members/me/wishlist")
public class MeWishlistController {

    public record Keys(List<Long> styleColorIds) {}

    private final WishlistService service;

    private final PriceDropService priceDrops;

    public MeWishlistController(WishlistService service, PriceDropService priceDrops) {
        this.service = service;
        this.priceDrops = priceDrops;
    }

    /** 찜 목록, 찜한 때가 새 것부터 */
    @GetMapping
    public WishlistService.Page list(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                     @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20") int size, @RequestParam(defaultValue = "false") boolean dropped) {
        return service.list(id(jwt), channel, cursor, size, dropped);
    }

    /** 찜한 컬러 번호만 (카드의 표시용) */
    @GetMapping("/keys")
    public Keys keys(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt) { return new Keys(service.keys(id(jwt))); }

    /** 찜하기. 이미 있으면 그대로 200 */
    @PutMapping("/{styleColorId}")
    public WishlistService.Saved add(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt, @PathVariable long styleColorId,
                                     @RequestBody WishlistService.Input body) {
        return service.add(id(jwt), channel, styleColorId, body);
    }

    /** 지우기. 없어도 204 */
    @DeleteMapping("/{styleColorId}")
    public ResponseEntity<Void> remove(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt, @PathVariable long styleColorId) {
        service.remove(id(jwt), styleColorId);
        return ResponseEntity.noContent().build();
    }

    /** 가격이 내리면 이메일로 받기. 이메일 광고 동의가 없으면 409, 찜하지 않았으면 404 */
    @PutMapping("/{styleColorId}/price-alert")
    public ResponseEntity<Void> priceAlertOn(@AuthenticationPrincipal Jwt jwt, @PathVariable long styleColorId) {
        priceDrops.turnOn(id(jwt), styleColorId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{styleColorId}/price-alert")
    public ResponseEntity<Void> priceAlertOff(@AuthenticationPrincipal Jwt jwt, @PathVariable long styleColorId) {
        priceDrops.turnOff(id(jwt), styleColorId);
        return ResponseEntity.noContent().build();
    }

    private static long id(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }
}
