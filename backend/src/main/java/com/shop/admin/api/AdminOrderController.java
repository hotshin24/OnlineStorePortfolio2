package com.shop.admin.api;

import com.shop.admin.query.AdminQueryService;
import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.PiiQuery;
import com.shop.admin.query.PiiAccessLogger;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderHoldService;
import com.shop.order.service.OrderHoldService.Done;
import com.shop.order.service.OrderHoldService.Requester;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 관리자 주문 보류·해제와 배송지 변경 API (주문 7-6 A, OC-224 C, 관리자 AD-50 A, 구현 IM-409 A). 권한 (ORD_ORDER, WRITE).
 * 응답은 관리자 주문 상세(가린 값만). 변경 API라 조회 사유 머리글은 받지 않고 접속 기록도 남기지 않는다(IM-409 A).
 * 작업 로그(SYS_ADMIN_ACTION_LOG)는 변경 트랜잭션이 끝난 뒤 1행: 보류·해제는 STATUS_CHANGE + 사유·메모, 배송지는 UPDATE + 바뀐 항목 이름·메모 (IM-403 A, IM-405 A).
 */
@RestController
@RequestMapping("/api/admin/orders/{orderNo}")
public class AdminOrderController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** 요청자·접수 경로는 생략하면 ADMIN·INTERNAL (구현 IM-455 A) */
    public record HoldBody(@NotBlank String holdReasonCd, @Size(max = 200) String memo, String requesterTypeCd, String requestChannelCd,
                           @NotNull Long rowVersion) {}

    public record ReleaseBody(@NotBlank String releaseReasonCd, @Size(max = 200) String memo, String requesterTypeCd, String requestChannelCd,
                              @NotNull Long rowVersion) {}

    /** 요청자·접수 경로·본인 확인 방법 필수 (구현 IM-455 A) */
    public record AddressBody(@NotNull @Valid OrderCreateRequest.Address address, @Size(max = 200) String memo, String requesterTypeCd,
                              String requestChannelCd, String requesterVerificationMethodCd, @NotNull Long rowVersion) {}

    private final OrderHoldService holds;
    private final AdminQueryService queries;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    private final PiiAccessLogger accessLog;

    public AdminOrderController(OrderHoldService holds, AdminQueryService queries, ActionLogWriter actionLog, Clock clock, PiiAccessLogger accessLog) {
        this.accessLog = accessLog;
        this.holds = holds;
        this.queries = queries;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @PostMapping("/hold")
    @AdminPermission(menu = "ORD_ORDER", action = "WRITE")
    public Map<String, Object> hold(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo,
                                    @Valid @RequestBody HoldBody b) {
        Done d = holds.hold(orderNo, b.holdReasonCd(), b.memo(), new Requester(b.requesterTypeCd(), b.requestChannelCd(), null), b.rowVersion());
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", "주문 보류");
        ref.put("holdReasonCd", b.holdReasonCd());
        ref.put("memo", b.memo());
        ref.put("heldShipmentRequestCnt", d.shipmentRequestCnt());
        log(p, req, "STATUS_CHANGE", ref, d.orderId());
        return queries.order(orderNo).body();
    }

    @PostMapping("/hold/release")
    @AdminPermission(menu = "ORD_ORDER", action = "WRITE")
    public Map<String, Object> release(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo,
                                       @Valid @RequestBody ReleaseBody b) {
        Done d = holds.release(orderNo, b.releaseReasonCd(), b.memo(), new Requester(b.requesterTypeCd(), b.requestChannelCd(), null), b.rowVersion(),
                p.adminUserId());
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", "주문 보류 해제");
        ref.put("releaseReasonCd", b.releaseReasonCd());
        ref.put("memo", b.memo());
        ref.put("releasedShipmentHoldCnt", d.shipmentRequestCnt());
        log(p, req, "STATUS_CHANGE", ref, d.orderId());
        return queries.order(orderNo).body();
    }

    @PutMapping("/delivery-address")
    @AdminPermission(menu = "ORD_ORDER", action = "WRITE")
    @PiiQuery(type = "UPDATE", fixedReason = "ORDER_DELIVERY")
    public Map<String, Object> changeAddress(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo,
                                             @Valid @RequestBody AddressBody b) {
        Done d = holds.changeAddress(orderNo, b.address(), b.memo(),
                new Requester(b.requesterTypeCd(), b.requestChannelCd(), b.requesterVerificationMethodCd()), b.rowVersion());
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", "배송지 변경");
        ref.put("changedItems", d.changedItems());   // 바꾸기 전 값은 처리 기록에만 암호화해 남긴다 (IM-405 A, IM-456 A)
        ref.put("memo", b.memo());
        log(p, req, "UPDATE", ref, d.orderId());
        // 개인정보 수정도 접속 기록에 남긴다. 사유는 묻지 않고 일에 맞게 채운다 (시스템 SY-9 A, 구현 IM-900 A)
        AdminQueryService.Result o = queries.order(orderNo);
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "UPDATE", "ORD_ORDER", o.subject(), o.condition(), null);
        return o.body();
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String typeCd, Map<String, Object> ref, long orderId) {
        actionLog.write(p.adminUserId(), typeCd, "ORD_ORDER", req.getRemoteAddr(), JSON.writeValueAsString(ref),
                LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS), "ORD_ORDER", orderId);
    }
}
