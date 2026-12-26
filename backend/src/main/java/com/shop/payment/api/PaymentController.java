package com.shop.payment.api;

import com.shop.common.web.SalesChannel;
import com.shop.payment.domain.PaymentView;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentFailRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/**
 * 회원 주문 결제 (IM-57 A): 결제 시작(결제 행 생성, 결제창을 여는 값) · 승인 요청(결제창 인증 성공 뒤) · 실패 통지(결제창 이탈·실패 뒤) · 조회.
 * 결제 시작은 판매 채널 헤더(IM-36 A)와 결제 요청 키 헤더 Idempotency-Key(3-4 A)를 받고, 새로 만들면 201, 같은 키 재요청이면 200.
 */
@RestController
@RequestMapping("/api/members")
public class PaymentController {

    public static final String REQUEST_KEY_HEADER = "Idempotency-Key";

    private final PaymentService service;

    public PaymentController(PaymentService service) {
        this.service = service;
    }

    @org.springframework.beans.factory.annotation.Value("${shop.payment.pg.client:fake}")
    private String pgClientType = "fake";

    @org.springframework.beans.factory.annotation.Value("${SHOP_TOSS_CLIENT_KEY:}")
    private String tossClientKey = "";

    @GetMapping("/payments/pg-config")
    public java.util.Map<String, Object> pgConfig() {
        boolean toss = "toss-test".equals(pgClientType);
        var config = new java.util.LinkedHashMap<String, Object>();
        config.put("pg", toss ? "TOSS_TEST" : "FAKE");
        config.put("availablePaymentMethods", java.util.List.of("CARD", "EASY_PAY"));
        config.put("availableEasyPayProviders", toss
                ? java.util.List.of("TOSS_PAY", "NAVER_PAY", "SAMSUNG_PAY", "APPLE_PAY")
                : java.util.List.of("TOSS_PAY", "NAVER_PAY", "SAMSUNG_PAY", "APPLE_PAY", "KAKAO_PAY", "PAYCO"));
        if (toss) {
            config.put("clientKey", tossClientKey);
            config.put("applePayRequiresSafari", true);
        }
        return config;
    }

    @PostMapping("/orders/{orderNo}/payments")
    public ResponseEntity<PaymentView> start(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo,
                                             @RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                             @RequestHeader(value = REQUEST_KEY_HEADER, required = false) String requestKey,
                                             @Valid @RequestBody PaymentStartRequest body, HttpServletRequest http) {
        long memberId = Long.parseLong(jwt.getSubject());
        PaymentService.StartResult r = service.start(memberId, orderNo, channel, requestKey, http.getRemoteAddr(), body);
        return ResponseEntity.status(r.created() ? HttpStatus.CREATED : HttpStatus.OK).body(service.view(memberId, r.paymentNo()));
    }

    @PostMapping("/payments/{paymentNo}/confirm")
    public PaymentView confirm(@AuthenticationPrincipal Jwt jwt, @PathVariable String paymentNo, @Valid @RequestBody PaymentConfirmRequest body) {
        return service.confirm(Long.parseLong(jwt.getSubject()), paymentNo, body);
    }

    @PostMapping("/payments/{paymentNo}/fail")
    public PaymentView fail(@AuthenticationPrincipal Jwt jwt, @PathVariable String paymentNo, @Valid @RequestBody PaymentFailRequest body) {
        return service.fail(Long.parseLong(jwt.getSubject()), paymentNo, body);
    }

    @GetMapping("/payments/{paymentNo}")
    public PaymentView view(@AuthenticationPrincipal Jwt jwt, @PathVariable String paymentNo) {
        return service.view(Long.parseLong(jwt.getSubject()), paymentNo);
    }
}
