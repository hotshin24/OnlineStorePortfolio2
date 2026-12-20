package com.shop.member.api;

import com.shop.common.web.SalesChannel;
import com.shop.member.service.MemberAddressService;
import com.shop.member.service.MemberAddressService.Book;
import com.shop.member.service.MemberAddressService.Detail;
import com.shop.member.service.MemberAddressService.Input;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/**
 * 내 배송지 주소록 (고객 17 Address Book, 회원 배송지 1차 C-311 A, 구현 IM-955 A).
 * 회원은 토큰의 회원 ID로만 찾고(법률 L7-3), 다른 회원의 배송지 ID는 404. 판매 채널 헤더는 다른 회원 API처럼 필수.
 */
@RestController
@RequestMapping("/api/members/me/addresses")
public class MeAddressController {

    private final MemberAddressService service;

    public MeAddressController(MemberAddressService service) {
        this.service = service;
    }

    public record Created(long deliveryAddressId) {}

    /** 목록: 기본 배송지 먼저, 그다음 최근 사용 순 (C-57 A). 휴대폰은 가림 */
    @GetMapping
    public Book list(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt) {
        return service.list(memberId(jwt));
    }

    /** 한 건 원문 (수정 창·주문서 채우기) */
    @GetMapping("/{id}")
    public Detail get(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return service.get(memberId(jwt), id);
    }

    /** 등록 201. 20개(정책값 DELIVERY_ADDRESS_MAX_COUNT)를 넘으면 409 DELIVERY_ADDRESS_LIMIT_EXCEEDED (C-64) */
    @PostMapping
    public ResponseEntity<Created> create(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                          @Valid @RequestBody Input body) {
        return ResponseEntity.status(201).body(new Created(service.create(memberId(jwt), body)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Void> update(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt,
                                       @PathVariable long id, @Valid @RequestBody Input body) {
        service.update(memberId(jwt), id, body);
        return ResponseEntity.noContent().build();
    }

    /** 기본 배송지를 지우면 남은 것 중 최근 사용이 가장 늦은 것이 기본이 된다 (C-58 A) */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        service.delete(memberId(jwt), id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/default")
    public ResponseEntity<Void> makeDefault(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        service.makeDefault(memberId(jwt), id);
        return ResponseEntity.noContent().build();
    }

    private static long memberId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
