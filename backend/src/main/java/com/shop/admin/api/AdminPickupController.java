package com.shop.admin.api;

import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.PiiQuery;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.pickup.mapper.PickupQueryMapper;
import com.shop.pickup.service.PickupBookingService;
import com.shop.pickup.service.PickupBookingService.Booking;
import com.shop.pickup.service.PickupBookingService.Box;
import com.shop.pickup.service.PickupCountService;
import com.shop.pickup.service.PickupFreightService;
import com.shop.pickup.service.PickupManualCheckService;
import com.shop.pickup.service.PickupCountService.CountLine;
import com.shop.pickup.service.PickupQueryService;
import com.shop.pickup.service.PickupRequestService;
import com.shop.pickup.service.PickupRequestService.Sender;
import com.shop.pickup.service.PickupResult;
import com.shop.pickup.service.PickupTrackingService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 관리자 배송 회수 API (2차 배송, 계약 docs/db/2차구현/API계약_배송회수.md). 메뉴 DLV_SHIPMENT, 조회 READ·처리 WRITE, 도착 창고가 담당 범위 안.
 * 상세만 보내는 사람의 가린 이름과 연락처가 있어 열람 사유를 받고 접속 기록을 남긴다. 처리는 모두 관리자 작업 로그에 남긴다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminPickupController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final PickupQueryService queries;
    private final PickupQueryMapper find;
    private final PickupRequestService requests;
    private final PickupBookingService bookings;
    private final PickupTrackingService tracking;
    private final PickupCountService counts;
    private final PickupFreightService freight;
    private final PickupManualCheckService checks;
    private final AdminAuthorization authz;
    private final PiiAccessLogger accessLog;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminPickupController(PickupQueryService queries, PickupQueryMapper find, PickupRequestService requests, PickupBookingService bookings, PickupTrackingService tracking,
                                 PickupCountService counts, PickupFreightService freight, PickupManualCheckService checks, AdminAuthorization authz, PiiAccessLogger accessLog, ActionLogWriter actionLog, Clock clock) {
        this.queries = queries;
        this.find = find;
        this.requests = requests;
        this.bookings = bookings;
        this.tracking = tracking;
        this.counts = counts;
        this.freight = freight;
        this.checks = checks;
        this.authz = authz;
        this.accessLog = accessLog;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    // 서비스가 값의 모양을 다시 확인한다. 여기서는 빠진 칸만 막는다
    public record CreateRequest(@NotBlank String claimNo, LocalDate desiredPickupDt, String requestNote) {}
    public record SenderRequest(String name, String mobilePhone, String postalCode, String roadAddress, String lotNumberAddress, String legalDongCd, String detailAddress,
                                String placeCd, String requestNote, @NotNull Long rowVersion) {}
    /** reasonCd: ADDRESS_CHANGED 회수지 변경(비우면 이것), OTHER 그 밖 */
    public record BookingCancelRequest(String reasonCd, @NotBlank @Size(max = 167) String reasonDesc) {}
    /** reasonCd: CUSTOMER_SEND 고객 직접 발송, OTHER 그 밖(비우면 이것) */
    public record CancelRequest(String reasonCd, @NotBlank @Size(max = 167) String reasonDesc, @NotNull Long rowVersion) {}
    public record ReasonRequest(@NotBlank @Size(max = 167) String reasonDesc) {}
    public record BookRequest(@NotNull List<Long> pickupRequestIds, @NotNull List<Box> boxes, String overLimitReason) {}
    public record BoxesRequest(List<Box> boxes) {}
    public record ArrivalRequest(@NotNull LocalDateTime arrivedAt, @NotBlank @Size(max = 167) String basis, @NotNull Long rowVersion) {}
    public record WeightRequest(@NotNull Integer weightGram, @NotNull Long rowVersion) {}
    public record CountRequest(@NotBlank String methodCd, @NotNull List<CountLine> lines, @NotNull Long rowVersion) {}
    public record CorrectionRequest(@NotNull Integer countedQty, @NotBlank @Size(max = 167) String reason, @NotNull Long rowVersion) {}
    public record DifferenceRequest(int courierLostQty, int notPackedQty, int otherBoxQty, String reason, @NotNull Long rowVersion) {}
    public record VersionRequest(@NotNull Long rowVersion) {}
    public record ExcessRequest(@NotBlank String handlingCd, @NotNull Long rowVersion) {}
    public record UnmaskRequest(@NotNull List<String> groups) {}
    public record ResolveRequest(@NotBlank String seenReasonCd, @NotBlank @Size(max = 167) String reasonDesc, @NotNull Long rowVersion) {}
    public record Created(long pickupRequestId) {}

    // ---------------------------------------------------------------- 조회

    @GetMapping("/pickup-requests")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public PickupQueryService.Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String status, @RequestParam(required = false) String reason,
                                        @RequestParam(required = false) Long warehouseId, @RequestParam(required = false) String claimNo, @RequestParam(required = false) String orderNo,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                        @RequestParam(defaultValue = "false") boolean openOnly, @RequestParam(defaultValue = "false") boolean manualOpen,
                                        @RequestParam(defaultValue = "false") boolean overdue, @RequestParam(defaultValue = "false") boolean countWaiting,
                                        @RequestParam(defaultValue = "false") boolean resultPending, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return queries.list(new PickupQueryService.Search(status, reason, warehouseId, claimNo, orderNo, from, to, openOnly, manualOpen, overdue, countWaiting, resultPending),
                page, size, scopes(p));
    }

    @GetMapping("/pickup-requests/counts")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public Map<String, Object> counts(@AuthenticationPrincipal AdminPrincipal p) {
        return queries.counts(scopes(p));
    }

    @GetMapping("/pickup-waybills/by-tracking-no")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public Map<String, Object> byTrackingNo(@AuthenticationPrincipal AdminPrincipal p, @RequestParam String trackingNo) {
        return queries.byTrackingNo(trackingNo, scopes(p));
    }

    @GetMapping("/pickup-requests/{id}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        try {
            scope(p, find.warehouseOfRequest(id));
        } catch (BusinessException e) {
            if (e.code() == ErrorCode.ADMIN_SCOPE_DENIED) accessLog.denied(req, p.adminUserId(), p.adminSessionId(), "VIEW", "DLV_SHIPMENT");
            throw e;
        }
        PickupQueryService.Detail d = queries.detail(id);
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "VIEW", "DLV_SHIPMENT", PiiAccessLogger.Subject.order(d.memberId(), d.orderNo()), "order=" + d.orderNo(), null);
        return d.body();
    }

    @PostMapping("/pickup-requests/{id}/unmask")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "PII_UNMASK")
    @PiiQuery(type = "UNMASK")
    public Map<String, Object> unmask(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody UnmaskRequest b) {
        try {
            scope(p, find.warehouseOfRequest(id));
        } catch (BusinessException e) {
            if (e.code() == ErrorCode.ADMIN_SCOPE_DENIED) accessLog.denied(req, p.adminUserId(), p.adminSessionId(), "UNMASK", "DLV_SHIPMENT");
            throw e;
        }
        PickupQueryService.Detail d = queries.unmask(id, b.groups());
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "UNMASK", "DLV_SHIPMENT", PiiAccessLogger.Subject.order(d.memberId(), d.orderNo()),
                "order=" + d.orderNo() + ", groups=" + new java.util.TreeSet<>(b.groups()), null);
        return d.body();
    }

    // ---------------------------------------------------------------- 예외 처리함

    @PostMapping("/pickup-requests/{id}/manual-check/resolve")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult resolveRequest(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ResolveRequest b) {
        scope(p, find.warehouseOfRequest(id));
        PickupResult r = checks.resolveRequest(id, b.seenReasonCd(), b.rowVersion());
        log(p, req, "DLV_PICKUP_REQUEST", id, "회수 예외 처리 완료", b.reasonDesc(), Map.of("예외사유코드", b.seenReasonCd()));
        return r;
    }

    @PostMapping("/pickup-waybills/{id}/manual-check/resolve")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult resolveWaybill(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ResolveRequest b) {
        scope(p, find.warehouseOfWaybill(id));
        PickupResult r = checks.resolveWaybill(id, b.seenReasonCd(), b.rowVersion());
        log(p, req, "DLV_PICKUP_WAYBILL", id, "회수 박스 예외 처리 완료", b.reasonDesc(), Map.of("예외사유코드", b.seenReasonCd()));
        return r;
    }

    // ---------------------------------------------------------------- 회수 요청

    @PostMapping("/pickup-requests")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Created> create(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @Valid @RequestBody CreateRequest b) {
        scope(p, find.warehouseOfClaim(b.claimNo()));
        long id = requests.create(b.claimNo(), b.desiredPickupDt(), b.requestNote());
        log(p, req, "DLV_PICKUP_REQUEST", id, "회수 요청 만들기", null, Map.of("클레임번호", b.claimNo()));
        return ResponseEntity.status(HttpStatus.CREATED).body(new Created(id));
    }

    @PutMapping("/pickup-requests/{id}/sender")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult sender(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody SenderRequest b) {
        scope(p, find.warehouseOfRequest(id));
        PickupResult r = requests.changeSender(id, new Sender(b.name(), b.mobilePhone(), b.postalCode(), b.roadAddress(), b.lotNumberAddress(), b.legalDongCd(), b.detailAddress(),
                b.placeCd(), b.requestNote()), b.rowVersion());
        log(p, req, "DLV_PICKUP_REQUEST", id, "회수지 변경", null, Map.of());   // 값은 남기지 않는다
        return r;
    }

    @PostMapping("/pickup-requests/{id}/cancel")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult cancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody CancelRequest b) {
        scope(p, find.warehouseOfRequest(id));
        PickupResult r = requests.cancel(id, b.reasonCd() == null ? "OTHER" : b.reasonCd(), b.reasonDesc(), b.rowVersion());
        log(p, req, "DLV_PICKUP_REQUEST", id, "회수 요청 취소", b.reasonDesc(), Map.of());
        return r;
    }

    // ---------------------------------------------------------------- 택배 접수

    @PostMapping("/pickups")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Booking> book(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @Valid @RequestBody BookRequest b) {
        List<Long> ids = b.pickupRequestIds().stream().filter(Objects::nonNull).toList();
        authz.requireWarehouses(p.adminUserId(), ids.stream().map(find::warehouseOfRequest).filter(Objects::nonNull).toList());
        Booking r = bookings.book(ids, b.boxes(), b.overLimitReason());
        log(p, req, "DLV_PICKUP", r.pickupId(), "회수 택배 접수", b.overLimitReason(), Map.of("회수요청ID", ids, "결과확인중", r.resultPending()));
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    @PostMapping("/pickups/{id}/result-check")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Booking checkResult(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody(required = false) BoxesRequest b) {
        scope(p, find.warehouseOfPickup(id));
        Booking r = bookings.checkResult(id, b == null ? null : b.boxes());
        log(p, req, "DLV_PICKUP", id, "회수 접수 결과 확인", null, Map.of("결과확인중", r.resultPending()));
        return r;
    }

    @PostMapping("/pickups/{id}/resend")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Booking resend(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody BoxesRequest b) {
        scope(p, find.warehouseOfPickup(id));
        Booking r = bookings.resend(id, b.boxes());
        log(p, req, "DLV_PICKUP", id, "회수 접수 다시 보내기", null, Map.of("결과확인중", r.resultPending()));
        return r;
    }

    @PostMapping("/pickups/{id}/not-booked")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult notBooked(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ReasonRequest b) {
        scope(p, find.warehouseOfPickup(id));
        PickupResult r = bookings.notBooked(id, b.reasonDesc());
        log(p, req, "DLV_PICKUP", id, "택배사에 접수되지 않음 확인", b.reasonDesc(), Map.of());
        return r;
    }

    @PostMapping("/pickups/{id}/cancel")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult cancelBooking(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody BookingCancelRequest b) {
        scope(p, find.warehouseOfPickup(id));
        PickupResult r = bookings.cancelBooking(id, b.reasonCd() == null ? "ADDRESS_CHANGED" : b.reasonCd(), b.reasonDesc());
        log(p, req, "DLV_PICKUP", id, "회수 접수 취소", b.reasonDesc(), Map.of());
        return r;
    }

    // ---------------------------------------------------------------- 박스

    @PostMapping("/pickup-waybills/{id}/tracking-refresh")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult refresh(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        scope(p, find.warehouseOfWaybill(id));
        PickupResult r = tracking.refresh(id);
        log(p, req, "DLV_PICKUP_WAYBILL", id, "택배사 기록 다시 읽기", null, Map.of());
        return r;
    }

    @PostMapping("/pickup-waybills/{id}/weight")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult weight(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody WeightRequest b) {
        scope(p, find.warehouseOfWaybill(id));
        PickupResult r = freight.measure(id, b.weightGram(), b.rowVersion());
        log(p, req, "DLV_PICKUP_WAYBILL", id, "회수 박스 무게", null, Map.of("그램", b.weightGram()));
        return r;
    }

    @PostMapping("/pickup-waybills/{id}/arrival")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult arrival(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ArrivalRequest b) {
        scope(p, find.warehouseOfWaybill(id));
        PickupResult r = counts.arrive(id, b.arrivedAt(), b.basis(), b.rowVersion(), p.adminUserId());
        log(p, req, "DLV_PICKUP_WAYBILL", id, "회수 박스 도착 입력", b.basis(), Map.of("도착일시", b.arrivedAt().toString()));
        return r;
    }

    @PostMapping("/pickup-waybills/{id}/count")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult count(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody CountRequest b) {
        scope(p, find.warehouseOfWaybill(id));
        PickupResult r = counts.count(id, b.methodCd(), b.lines(), b.rowVersion(), p.adminUserId());
        log(p, req, "DLV_PICKUP_WAYBILL", id, "회수 수량 세기", null, Map.of("센수량", b.lines()));
        return r;
    }

    @PostMapping("/pickup-waybills/{id}/items/{itemId}/count-correction")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @PathVariable long itemId, @Valid @RequestBody CorrectionRequest b) {
        scope(p, find.warehouseOfWaybill(id));
        PickupResult r = counts.correct(id, itemId, b.countedQty(), b.reason(), b.rowVersion(), p.adminUserId());
        log(p, req, "DLV_PICKUP_WAYBILL", id, "회수 센 수량 정정", b.reason(), Map.of("요청상품ID", itemId, "고친수량", b.countedQty()));
        return r;
    }

    @PostMapping("/pickup-waybills/{id}/items/{itemId}/difference")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult difference(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @PathVariable long itemId, @Valid @RequestBody DifferenceRequest b) {
        scope(p, find.warehouseOfWaybill(id));
        PickupResult r = counts.resolve(id, itemId, b.courierLostQty(), b.notPackedQty(), b.otherBoxQty(), b.reason(), b.rowVersion(), p.adminUserId());
        log(p, req, "DLV_PICKUP_WAYBILL", id, "회수 부족 원인 확정", b.reason() == null || b.reason().isBlank() ? null : b.reason(),
                Map.of("요청상품ID", itemId, "택배사분실", b.courierLostQty(), "고객이넣지않음", b.notPackedQty(), "다른박스", b.otherBoxQty()));
        return r;
    }

    @PostMapping("/pickup-waybills/{id}/loss-confirmation")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult confirmLoss(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody VersionRequest b) {
        scope(p, find.warehouseOfWaybill(id));
        PickupResult r = counts.confirmLoss(id, b.rowVersion(), p.adminUserId());
        log(p, req, "DLV_PICKUP_WAYBILL", id, "회수 박스 분실 확정", null, Map.of());
        return r;
    }

    @PostMapping("/pickup-request-items/{id}/excess-handling")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public PickupResult excess(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ExcessRequest b) {
        scope(p, find.warehouseOfItem(id));
        PickupResult r = counts.handleExcess(id, b.handlingCd(), b.rowVersion(), p.adminUserId());
        log(p, req, "DLV_PICKUP_REQUEST_ITEM", id, "더 온 상품 처리", null, Map.of("처리코드", b.handlingCd()));
        return r;
    }

    // ---------------------------------------------------------------- 도우미

    /** 담당 창고. 전체 담당이면 null */
    private List<Long> scopes(AdminPrincipal p) {
        List<Long> s = authz.warehouseScopes(p.adminUserId());
        return s.contains(-1L) ? null : s;
    }

    /** 없는 행은 창고 검사를 건너뛰고 서비스가 404를 낸다 */
    private void scope(AdminPrincipal p, Long warehouseId) {
        authz.requireWarehouses(p.adminUserId(), warehouseId == null ? List.of() : List.of(warehouseId));
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String table, long id, String work, String reason, Map<String, Object> more) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", work);
        if (reason != null) ref.put("사유", reason.strip());
        ref.putAll(more);
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", "DLV_SHIPMENT", req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), table, id);
    }
}
