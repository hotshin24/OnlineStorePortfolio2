package com.shop.order.api;

import com.shop.common.web.SalesChannel;
import com.shop.order.domain.OrderSummary;
import com.shop.order.domain.OrderView;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCancelService;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.OrderQueryService;
import com.shop.order.service.PurchaseConfirmService;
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
    private final PurchaseConfirmService confirm;
    private final OrderCancelService cancel;

    public OrderController(OrderCreateService create, OrderQueryService query, PurchaseConfirmService confirm, OrderCancelService cancel) {
        this.cancel = cancel;
        this.create = create;
        this.query = query;
        this.confirm = confirm;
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

    /** 주문서 금액 미리 보기 (구현 IM-490 A): 저장 없이 주문 생성과 같은 계산. 응답 paymentAmt·appliedTermsVer를 주문 생성에 그대로 보낸다 */
    @PostMapping("/quote")
    public OrderCreateService.Quote quote(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                          @Valid @RequestBody OrderCreateService.QuoteRequest body) {
        return create.quote(Long.parseLong(jwt.getSubject()), channel, body);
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

    /** 송장 하나의 추적 기록, 최신부터. 출고 송장과 반품 회수 송장을 같은 주소로 읽는다 */
    @GetMapping("/{orderNo}/waybills/{trackingNo}/events")
    public com.shop.delivery.service.CustomerShipmentQuery.EventPage waybillEvents(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo, @PathVariable String trackingNo,
                                                                                   @RequestParam(defaultValue = "10") int size, @RequestParam(required = false) Long cursor) {
        return query.waybillEvents(Long.parseLong(jwt.getSubject()), orderNo, trackingNo, size, cursor);
    }

    /**
     * 고객 출고 전 주문 전체 취소 (주문 OC-370 A, 구현 IM-388 A). 본문 없음, 응답은 취소된 주문 상세(200).
     * 이미 고객 취소로 끝난 주문이면 그대로 200, 창고 작업이 시작됐거나 결제 전이면 409 ORDER_NOT_CANCELABLE.
     */
    @PostMapping("/{orderNo}/cancel")
    public OrderView cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo) {
        long memberId = Long.parseLong(jwt.getSubject());
        cancel.cancelByCustomer(memberId, orderNo);
        return query.detail(memberId, orderNo);
    }

    /** 고객 구매 확정 (IM-112 A). 배송 완료 상태만, 이미 확정이면 그대로 200. 응답은 주문 상세 */
    @PostMapping("/{orderNo}/items/{orderItemNo}/purchase-confirmation")
    public OrderView confirmPurchase(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo, @PathVariable String orderItemNo) {
        long memberId = Long.parseLong(jwt.getSubject());
        confirm.confirmByCustomer(memberId, orderNo, orderItemNo);
        return query.detail(memberId, orderNo);
    }
}
