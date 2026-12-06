package com.shop.order.api;

import com.shop.common.web.SalesChannel;
import com.shop.order.domain.OrderSummary;
import com.shop.order.domain.OrderView;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.OrderQueryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * 회원 주문 (IM-44 B). 주문 생성은 판매 채널 헤더(IM-36 A)와 주문 요청 키 헤더 Idempotency-Key(IM-51 A)를 받는다.
 * 새로 만들면 201, 같은 키·같은 내용의 재요청이면 기존 주문을 200으로 돌려준다.
 */
@RestController
@RequestMapping("/api/members/orders")
public class OrderController {

    public static final String REQUEST_KEY_HEADER = "Idempotency-Key";

    private final OrderCreateService create;
    private final OrderQueryService query;

    public OrderController(OrderCreateService create, OrderQueryService query) {
        this.create = create;
        this.query = query;
    }

    @PostMapping
    public ResponseEntity<OrderView> create(@AuthenticationPrincipal Jwt jwt,
                                            @RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                            @RequestHeader(value = REQUEST_KEY_HEADER, required = false) String requestKey,
                                            @Valid @RequestBody OrderCreateRequest body, HttpServletRequest http) {
        long memberId = Long.parseLong(jwt.getSubject());
        OrderCreateService.Result r = create.create(memberId, channel, requestKey, http.getRemoteAddr(), body);
        return ResponseEntity.status(r.created() ? HttpStatus.CREATED : HttpStatus.OK).body(query.detail(memberId, r.orderNo()));
    }

    @GetMapping
    public List<OrderSummary> list(@AuthenticationPrincipal Jwt jwt,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return query.list(Long.parseLong(jwt.getSubject()), from, to);
    }

    @GetMapping("/{orderNo}")
    public OrderView detail(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo) {
        return query.detail(Long.parseLong(jwt.getSubject()), orderNo);
    }
}
