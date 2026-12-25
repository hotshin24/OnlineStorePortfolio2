package com.shop.cart;

import com.shop.common.web.SalesChannel;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 내 장바구니 (주문 2-1 A, OC-389 A). 회원은 토큰의 회원 ID로만 찾는다. 바꾼 뒤에는 바뀐 장바구니 전체를 돌려준다 */
@RestController
@RequestMapping("/api/members/me/cart")
public class MeCartController {

    public record Qty(Integer qty) {}
    public record Sku(Long skuId) {}
    public record Lines(List<CartService.Line> lines) {}
    public record ImportResult(int movedCnt, List<Long> skippedSkuIds, CartService.View cart) {}

    private final CartService service;

    public MeCartController(CartService service) { this.service = service; }

    @GetMapping
    public CartService.View view(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt) { return service.view(id(jwt), channel); }

    /** 담기. 같은 상품이면 수량을 더한다 */
    @PostMapping("/items")
    public CartService.View add(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt, @RequestBody CartService.Add body) {
        service.add(id(jwt), channel, body);
        return service.view(id(jwt), channel);
    }

    /** 수량을 이 값으로 */
    @PutMapping("/items/{cartId}/qty")
    public CartService.View qty(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt, @PathVariable long cartId, @RequestBody Qty body) {
        service.changeQty(id(jwt), cartId, body.qty());
        return service.view(id(jwt), channel);
    }

    /** 사이즈나 컬러 바꾸기 */
    @PutMapping("/items/{cartId}/sku")
    public CartService.View sku(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt, @PathVariable long cartId, @RequestBody Sku body) {
        service.changeSku(id(jwt), channel, cartId, body.skuId());
        return service.view(id(jwt), channel);
    }

    /** 고른 줄 지우기. 없는 줄이 있어도 200 */
    @DeleteMapping("/items")
    public CartService.View remove(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt, @RequestParam List<Long> ids) {
        service.remove(id(jwt), ids);
        return service.view(id(jwt), channel);
    }

    /** 로그인한 뒤 브라우저에 담아 둔 줄을 옮긴다 */
    @PostMapping("/import")
    public ImportResult importLines(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                    @RequestHeader(value = "Idempotency-Key", required = false) String key, @RequestBody Lines body) {
        CartService.Imported r = service.importLines(id(jwt), channel, key, body.lines());
        return new ImportResult(r.movedCnt(), r.skippedSkuIds(), service.view(id(jwt), channel));
    }

    private static long id(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }
}
