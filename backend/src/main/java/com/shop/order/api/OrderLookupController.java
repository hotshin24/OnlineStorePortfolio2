package com.shop.order.api;

import com.shop.order.service.OrderLookupService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 로그인 없는 주문 조회 (고객 16 Track Your Order, 구현 IM-954 A). 이메일이 주소 기록에 남지 않게 POST 본문으로 받는다. */
@RestController
@RequestMapping("/api/orders")
public class OrderLookupController {

    public record OrderLookupRequest(@NotBlank @Size(max = 30) String orderNo, @NotBlank @Size(max = 10) String postalCode,
                                @NotBlank @Size(max = 254) String email) {}

    private final OrderLookupService service;

    public OrderLookupController(OrderLookupService service) {
        this.service = service;
    }

    /** 주문번호·배송지 우편번호·이메일이 모두 맞으면 상태와 송장. 하나라도 틀리면 404 ORDER_NOT_FOUND, 30분에 10번 틀리면 429 ORDER_LOOKUP_LIMIT_EXCEEDED */
    @PostMapping("/lookup")
    public ResponseEntity<OrderLookupService.OrderLookupResult> lookup(@Valid @RequestBody OrderLookupRequest body, HttpServletRequest http) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.lookup(body.orderNo(), body.postalCode(), body.email(), http.getRemoteAddr()));
    }
}
