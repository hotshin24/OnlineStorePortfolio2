package com.shop.payment.api;

import com.shop.common.web.BodyLimit;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.pg.TossWebhookSignature;
import com.shop.payment.mapper.PgSettingMapper;
import com.shop.payment.service.PgWebhookService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.Map;

/**
 * PG 웹훅 수신 (IM-78 A, 7-2 A). 인증 없는 경로이고 수신함에 넣어 커밋한 뒤 바로 200으로 답한다.
 * 결제 결과는 웹훅 본문이 아니라 처리기의 PG 조회로만 바꾸므로 가짜 웹훅이 와도 결과가 바뀌지 않는다.
 */
@RestController
@RequestMapping("/api/pg/webhooks")
public class PgWebhookController {

    /**
     * [제안] 토스 문서에는 본문의 최대 크기가 없다 (2026-12-25 확인). 결제 상태 웹훅은 결제 한 건 전체(Payment 객체)이고 취소 이력이 부분 취소마다 는다.
     * 적힌 최대 길이로 어림하면 metadata(값 2,000자 5개)가 한글로 약 31KB, 취소 한 번이 1~2KB라 64KB는 빠듯하다. 진짜 웹훅을 거절하면 7번 뒤 끊기므로 넉넉히 둔다
     */
    private static final int MAX_BYTES = 256 * 1024;

    private final PgWebhookService service;
    @Value("${SHOP_TOSS_WEBHOOK_SECURITY_KEY:}") private String webhookSecurityKey = "";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final PgSettingMapper vendors;

    public PgWebhookController(PgWebhookService service, PgSettingMapper vendors) {
        this.service = service;
        this.vendors = vendors;
    }

    @PostMapping("/{pgCd}")
    @BodyLimit(MAX_BYTES)
    public ResponseEntity<Void> receive(@PathVariable String pgCd, @RequestBody(required = false) String rawBody,
                                        @RequestHeader(value = "tosspayments-webhook-signature", required = false) String signature,
                                        @RequestHeader(value = "tosspayments-webhook-transmission-time", required = false) String transmissionTime,
                                        @RequestHeader(value = "tosspayments-webhook-transmission-id", required = false) String transmissionId,
                                        @RequestHeader(value = "tosspayments-webhook-transmission-retried-count", required = false) Integer retried,
                                        HttpServletRequest http) {
        if (pgCd == null || !vendors.existsPgVendor(pgCd))
            throw new BusinessException(ErrorCode.PG_WEBHOOK_INVALID, "수신 가능한 PG 업체가 아닙니다.");
        if ("TOSS_PAYMENTS".equals(pgCd) && !TossWebhookSignature.valid(webhookSecurityKey, rawBody, transmissionTime, signature, Clock.systemUTC()))
            throw new BusinessException(ErrorCode.PG_WEBHOOK_INVALID, "웹훅 서명을 확인할 수 없습니다.");
        Map<String, Object> body;
        try { body = rawBody == null ? null : JSON.readValue(rawBody, new TypeReference<Map<String, Object>>() {}); }
        catch (RuntimeException e) { throw new BusinessException(ErrorCode.PG_WEBHOOK_INVALID, "웹훅 형식이 올바르지 않습니다."); }
        service.receive(pgCd, body, new PgWebhookService.Transmission(transmissionId, retried, http.getRemoteAddr(), "TOSS_PAYMENTS".equals(pgCd) && !webhookSecurityKey.isBlank()));
        return ResponseEntity.ok().build();
    }
}
