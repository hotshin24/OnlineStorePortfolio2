package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.delivery.domain.NonOrderRecipient;
import com.shop.delivery.service.DelayNoticeService;
import com.shop.delivery.service.DeliveryWarehouses;
import com.shop.delivery.service.NonOrderShipmentService;
import com.shop.delivery.service.NonOrderShipmentService.Created;
import com.shop.delivery.service.NonOrderShipmentService.Input;
import com.shop.delivery.service.NonOrderShipmentService.Line;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 비주문 출고 요청(협찬·임직원 샘플·기타) 등록·취소·상품 찾기 (구현 IM-835 A, IM-866~IM-869)와 배송 지연 안내 다시 보내기 (배송 DC-232 B).
 * 권한은 출고 처리 (DLV_SHIPMENT, WRITE), 출고 창고가 담당 범위 안. 작업 로그에는 받는 사람 값을 남기지 않는다.
 */
@RestController
@RequestMapping("/api/admin/shipment-requests")
public class AdminNonOrderShipmentController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final NonOrderShipmentService nonOrders;
    private final DelayNoticeService delays;
    private final DeliveryWarehouses warehouses;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminNonOrderShipmentController(NonOrderShipmentService nonOrders, DelayNoticeService delays, DeliveryWarehouses warehouses,
                                           AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.nonOrders = nonOrders;
        this.delays = delays;
        this.warehouses = warehouses;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    public record LineRequest(@NotNull Long skuId, @Min(1) @Max(999) int qty) {}

    public record RecipientRequest(@NotBlank String recipientNm, @NotBlank String mobilePhone, @NotBlank String postalCode, @NotBlank String roadAddr,
                                   String lotNumberAddr, @NotBlank String detailAddress, String deliveryPlaceCd, String deliveryRequest) {}

    /** memberNo는 받는 사람이 회원일 때, targetDt를 비우면 등록일 + 3영업일 (DC-235 B) */
    public record CreateRequest(@NotBlank String typeCd, @NotBlank @Size(max = 167) String reasonDesc, String memberNo, LocalDate targetDt,
                                @NotNull @Valid RecipientRequest recipient, @NotEmpty @Size(max = 50) List<@Valid LineRequest> lines) {}

    public record ReasonRequest(@NotBlank @Size(max = 167) String reasonDesc) {}

    public record DelayNoticeResult(int noticeSeq) {}

    @GetMapping("/non-order/skus")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public List<Map<String, Object>> skus(@RequestParam String no) {
        return nonOrders.skus(no);
    }

    /** 새로 만들면 201, 같은 요청 키로 이미 만들었으면 200 */
    @PostMapping("/non-order")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Created> create(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestHeader("Idempotency-Key") UUID key,
                                          @Valid @RequestBody CreateRequest body) {
        authz.requireWarehouses(p.adminUserId(), Collections.singletonList(warehouses.fulfillment()));
        RecipientRequest r = body.recipient();
        Created c = nonOrders.create(key, new Input(body.typeCd(), body.reasonDesc(), body.memberNo(), body.targetDt(),
                new NonOrderRecipient(r.recipientNm(), r.mobilePhone(), r.postalCode(), r.roadAddr(), r.lotNumberAddr(), r.detailAddress(), r.deliveryPlaceCd(), r.deliveryRequest()),
                body.lines().stream().map(l -> new Line(l.skuId(), l.qty())).toList()));
        if (!c.created()) return ResponseEntity.ok(c);
        log(p, req, c.shipmentRequestId(), "CREATE", "비주문 출고 등록", body.reasonDesc(), Map.of("유형코드", body.typeCd(), "상품수", body.lines().size()));
        return ResponseEntity.status(HttpStatus.CREATED).body(c);
    }

    @PostMapping("/{id}/non-order-cancel")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> cancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ReasonRequest body) {
        scope(p, id);
        nonOrders.cancel(id, body.reasonDesc());
        log(p, req, id, "STATUS_CHANGE", "비주문 출고 취소", body.reasonDesc(), Map.of());
        return ResponseEntity.noContent().build();
    }

    /** 누가 보냈는지는 발송 행의 생성자에 남는다 (계약 서면 다시 보내기와 같음) */
    @PostMapping("/{id}/delay-notice")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<DelayNoticeResult> delayNotice(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestParam int seenCnt) {
        scope(p, id);
        return ResponseEntity.status(HttpStatus.CREATED).body(new DelayNoticeResult(delays.resend(id, seenCnt)));
    }

    private void scope(AdminPrincipal p, long id) {
        authz.requireWarehouses(p.adminUserId(), Collections.singletonList(warehouses.ofRequest(id)));
    }

    private void log(AdminPrincipal p, HttpServletRequest req, long id, String type, String work, String reason, Map<String, Object> more) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", work);
        ref.put("사유", reason.strip());
        ref.putAll(more);
        actionLog.write(p.adminUserId(), type, "DLV_SHIPMENT", req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), "DLV_SHIPMENT_REQUEST", id);
    }
}
