package com.shop.admin.api;

import com.shop.admin.query.AdminQueryService;
import com.shop.admin.query.AdminQueryService.Page;
import com.shop.admin.query.AdminQueryService.Paging;
import com.shop.admin.query.AdminQueryService.Result;
import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.PiiQuery;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 관리자 주문·회원·출고 조회 API 9개 (구현 IM-319 A, 질문 때 "8개"로 적었으나 출고 가림 해제까지 세면 9개).
 * <ul>
 *   <li>권한은 메뉴의 READ·PII_UNMASK (AD-36 A~AD-39 A): 주문 ORD_ORDER, 회원 MBR_MEMBER, 출고 DLV_SHIPMENT.</li>
 *   <li>모든 API가 개인정보를 담아 머리글 X-Access-Reason(기타면 X-Access-Reason-Desc)이 필수다(없으면 400, IM-315 A).</li>
 *   <li>응답을 만든 뒤 접속 기록 1행: 목록 BULK_VIEW, 상세 VIEW, 가림 해제 UNMASK (IM-318 A·IM-320 A). 권한·담당 범위 거부는 실패 행.</li>
 *   <li>출고는 담당 창고 범위를 조회에도 적용한다 (AD-44 B). 주문·회원은 범위가 없다 (AD-38 A).</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin")
public class AdminQueryController {

    public record UnmaskRequest(List<String> groups) {}

    private final AdminQueryService queries;
    private final PiiAccessLogger accessLog;
    private final AdminAuthorization authz;

    public AdminQueryController(AdminQueryService queries, PiiAccessLogger accessLog, AdminAuthorization authz) {
        this.queries = queries;
        this.accessLog = accessLog;
        this.authz = authz;
    }

    // ---------------------------------------------------------------- 주문

    @GetMapping("/orders")
    @AdminPermission(menu = "ORD_ORDER", action = "READ")
    @PiiQuery(type = "BULK_VIEW")
    public Page orders(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                       @RequestParam(required = false) String status, @RequestParam(required = false) String orderNo,
                       @RequestParam(required = false) String memberNo, @RequestParam(required = false) String recipientPhone,
                       @RequestParam(required = false) String ordererPhone,
                       @RequestParam(defaultValue = "false") boolean holdOnly, @RequestParam(required = false) Integer supplyDueDays,
                       @RequestParam(defaultValue = "false") boolean guestOnly, @RequestParam(required = false) String salesChannel,
                       @RequestParam(defaultValue = "false") boolean resaleOnly,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate paidFrom,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate paidTo,
                       @RequestParam(defaultValue = "false") boolean excludeTest,
                       @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        // 보류 중·공급 기한 n영업일 이내·비회원·판매 채널 조건 (구현 IM-555 A)
        Page r = queries.orders(new AdminQueryService.OrderSearch(from, to, status, orderNo, memberNo, recipientPhone, ordererPhone,
                holdOnly, supplyDueDays, guestOnly, salesChannel, resaleOnly, paidFrom, paidTo, excludeTest), new Paging(page, size));
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", "ORD_ORDER", PiiAccessLogger.Subject.NONE, r.condition(), (int) r.totalCnt());
        return r;
    }

    @GetMapping("/orders/{orderNo}")
    @AdminPermission(menu = "ORD_ORDER", action = "READ")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> order(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo) {
        return logged(req, p, "VIEW", "ORD_ORDER", queries.order(orderNo));
    }

    @PostMapping("/orders/{orderNo}/unmask")
    @AdminPermission(menu = "ORD_ORDER", action = "PII_UNMASK")
    @PiiQuery(type = "UNMASK")
    public Map<String, Object> unmaskOrder(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo,
                                           @RequestBody UnmaskRequest b) {
        return unmasked(req, p, "ORD_ORDER", () -> queries.unmaskOrder(orderNo, b.groups(), p.adminUserId()));
    }

    // ---------------------------------------------------------------- 회원

    @GetMapping("/members")
    @AdminPermission(menu = "MBR_MEMBER", action = "READ")
    @PiiQuery(type = "BULK_VIEW")
    public Page members(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                        @RequestParam(required = false) String status, @RequestParam(required = false) String memberNo,
                        @RequestParam(required = false) String email, @RequestParam(required = false) String phone,
                        @RequestParam(required = false) String name, @RequestParam(required = false) String grade,
                        @RequestParam(defaultValue = "false") boolean excludeTest,
                        @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        Page r = queries.members(new AdminQueryService.MemberSearch(from, to, status, memberNo, email, phone, name, grade, excludeTest), new Paging(page, size));
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", "MBR_MEMBER", PiiAccessLogger.Subject.NONE, r.condition(), (int) r.totalCnt());
        return r;
    }

    @GetMapping("/members/{memberNo}")
    @AdminPermission(menu = "MBR_MEMBER", action = "READ")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> member(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String memberNo) {
        return logged(req, p, "VIEW", "MBR_MEMBER", queries.member(memberNo));
    }

    @PostMapping("/members/{memberNo}/unmask")
    @AdminPermission(menu = "MBR_MEMBER", action = "PII_UNMASK")
    @PiiQuery(type = "UNMASK")
    public Map<String, Object> unmaskMember(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String memberNo,
                                            @RequestBody UnmaskRequest b) {
        return logged(req, p, "UNMASK", "MBR_MEMBER", queries.unmaskMember(memberNo, b.groups()));
    }

    // ---------------------------------------------------------------- 출고 (출고 요청 단위, 담당 창고 범위)

    @GetMapping("/shipments")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    @PiiQuery(type = "BULK_VIEW")
    public Page shipments(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                          @RequestParam(required = false) String status, @RequestParam(required = false) Long warehouseId,
                          @RequestParam(required = false) String orderNo, @RequestParam(required = false) String shipmentNo,
                          @RequestParam(required = false) String trackingNo,
                          @RequestParam(required = false) String reason, @RequestParam(required = false) String serviceType,
                          @RequestParam(defaultValue = "false") boolean holdOnly, @RequestParam(defaultValue = "false") boolean openOnly,
                          @RequestParam(defaultValue = "false") boolean overdue, @RequestParam(defaultValue = "false") boolean dueSoon,
                          @RequestParam(defaultValue = "false") boolean shortageOnly,
                          @RequestParam(defaultValue = "false") boolean cancelStalled, @RequestParam(defaultValue = "false") boolean dispatchStalled,
                          @RequestParam(defaultValue = "false") boolean cutoffMissed, @RequestParam(defaultValue = "false") boolean missingOpen,
                          @RequestParam(required = false) String sort,
                          @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        List<Long> scopes = authz.warehouseScopes(p.adminUserId());
        if (warehouseId != null) scoped(req, p, "BULK_VIEW", warehouseId);
        Page r = queries.shipments(new AdminQueryService.ShipmentSearch(from, to, status, warehouseId, orderNo, shipmentNo, trackingNo,
                        reason, serviceType, holdOnly, openOnly, overdue, dueSoon, shortageOnly, cancelStalled, dispatchStalled, cutoffMissed, sort, missingOpen),
                new Paging(page, size), scopes.contains(-1L) ? null : scopes);
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", "DLV_SHIPMENT", PiiAccessLogger.Subject.NONE, r.condition(), (int) r.totalCnt());
        return r;
    }

    /** 출고 정체 건수 (관리자 24 IM-811 B): 홈 카드용, 담당 창고만. 이름·연락처가 없어 열람 사유·접속 기록 없음 */
    @GetMapping("/shipments/stall-counts")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public AdminQueryService.StallCounts shipmentStallCounts(@AuthenticationPrincipal AdminPrincipal p) {
        List<Long> scopes = authz.warehouseScopes(p.adminUserId());
        return queries.shipmentStallCounts(scopes.contains(-1L) ? null : scopes);
    }

    /** 출고 목록 엑셀 (구현 IM-650 A~IM-653 A): 화면 목록과 같은 조건, 담당 창고만, 사유 필수. 개인정보가 없어 접속 기록 없음 */
    @GetMapping("/shipments/export")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "EXPORT")
    public ResponseEntity<byte[]> exportShipments(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                          @RequestParam(required = false) String excelReason,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                          @RequestParam(required = false) String status, @RequestParam(required = false) Long warehouseId,
                          @RequestParam(required = false) String orderNo, @RequestParam(required = false) String shipmentNo,
                          @RequestParam(required = false) String trackingNo,
                          @RequestParam(required = false) String reason, @RequestParam(required = false) String serviceType,
                          @RequestParam(defaultValue = "false") boolean holdOnly, @RequestParam(defaultValue = "false") boolean openOnly,
                          @RequestParam(defaultValue = "false") boolean overdue, @RequestParam(defaultValue = "false") boolean dueSoon,
                          @RequestParam(defaultValue = "false") boolean shortageOnly,
                          @RequestParam(defaultValue = "false") boolean cancelStalled, @RequestParam(defaultValue = "false") boolean dispatchStalled,
                          @RequestParam(defaultValue = "false") boolean cutoffMissed, @RequestParam(defaultValue = "false") boolean missingOpen,
                          @RequestParam(required = false) String sort) {
        if (warehouseId != null) authz.requireWarehouses(p.adminUserId(), List.of(warehouseId));
        List<Long> scopes = authz.warehouseScopes(p.adminUserId());
        return AdminPaymentController.xlsx(queries.exportShipments(new AdminQueryService.ShipmentSearch(from, to, status, warehouseId, orderNo, shipmentNo, trackingNo,
                        reason, serviceType, holdOnly, openOnly, overdue, dueSoon, shortageOnly, cancelStalled, dispatchStalled, cutoffMissed, sort, missingOpen),
                excelReason, scopes.contains(-1L) ? null : scopes, p.adminUserId(), req.getRemoteAddr()));
    }

    @GetMapping("/shipments/{shipmentRequestId}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> shipment(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long shipmentRequestId) {
        scoped(req, p, "VIEW", queries.shipmentTarget(shipmentRequestId).warehouseId());
        return logged(req, p, "VIEW", "DLV_SHIPMENT", queries.shipment(shipmentRequestId));
    }

    @PostMapping("/shipments/{shipmentRequestId}/unmask")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "PII_UNMASK")
    @PiiQuery(type = "UNMASK")
    public Map<String, Object> unmaskShipment(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long shipmentRequestId,
                                              @RequestBody UnmaskRequest b) {
        scoped(req, p, "UNMASK", queries.shipmentTarget(shipmentRequestId).warehouseId());
        return unmasked(req, p, "DLV_SHIPMENT", () -> queries.unmaskShipment(shipmentRequestId, b.groups(), p.adminUserId()));
    }

    // ---------------------------------------------------------------- 도우미

    private Map<String, Object> logged(HttpServletRequest req, AdminPrincipal p, String type, String screen, Result r) {
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), type, screen, r.subject(), r.condition(), null);
        return r.body();
    }

    /** 분리 보관된 주문을 최고 관리자가 아닌 사람이 풀려고 하면 실패 접속 기록(NO_PERMISSION)을 남기고 403 (IM-864 B) */
    private Map<String, Object> unmasked(HttpServletRequest req, AdminPrincipal p, String screen, java.util.function.Supplier<Result> work) {
        Result r;
        try {
            r = work.get();
        } catch (BusinessException e) {
            if (e.code() == ErrorCode.ADMIN_PERMISSION_DENIED) accessLog.denied(req, p.adminUserId(), p.adminSessionId(), "UNMASK", screen);
            throw e;
        }
        return logged(req, p, "UNMASK", screen, r);
    }

    /** 담당 창고 밖이면 접속 기록 실패 행(NO_PERMISSION)을 남기고 403 (IM-320 A, IM-321 A) */
    private void scoped(HttpServletRequest req, AdminPrincipal p, String type, Long warehouseId) {
        try {
            authz.requireWarehouses(p.adminUserId(), warehouseId == null ? List.of() : List.of(warehouseId));
        } catch (BusinessException e) {
            if (e.code() == ErrorCode.ADMIN_SCOPE_DENIED) accessLog.denied(req, p.adminUserId(), p.adminSessionId(), type, "DLV_SHIPMENT");
            throw e;
        }
    }
}
