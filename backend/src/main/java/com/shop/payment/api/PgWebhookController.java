package com.shop.payment.api;

import com.shop.payment.service.PgWebhookService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * PG 웹훅 수신 (IM-78 A, 7-2 A). 인증 없는 경로이고 수신함에 넣어 커밋한 뒤 바로 200으로 답한다.
 * 결제 결과는 웹훅 본문이 아니라 처리기의 PG 조회로만 바꾸므로 가짜 웹훅이 와도 결과가 바뀌지 않는다.
 */
@RestController
@RequestMapping("/api/pg/webhooks")
public class PgWebhookController {

    private final PgWebhookService service;

    public PgWebhookController(PgWebhookService service) {
        this.service = service;
    }

    @PostMapping("/{pgCd}")
    public ResponseEntity<Void> receive(@PathVariable String pgCd, @RequestBody(required = false) Map<String, Object> body,
                                        @RequestHeader(value = "tosspayments-webhook-transmission-id", required = false) String transmissionId,
                                        @RequestHeader(value = "tosspayments-webhook-transmission-retried-count", required = false) Integer retried,
                                        HttpServletRequest http) {
        service.receive(pgCd, body, new PgWebhookService.Transmission(transmissionId, retried, http.getRemoteAddr()));
        return ResponseEntity.ok().build();
    }
}
