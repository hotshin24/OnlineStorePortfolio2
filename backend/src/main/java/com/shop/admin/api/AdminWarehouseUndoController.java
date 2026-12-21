package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.delivery.service.DeliveryWarehouses;
import com.shop.delivery.service.DeliveryManualCheckService;
import com.shop.delivery.service.DispatchVoidService;
import com.shop.delivery.service.DispatchVoidService.VoidResult;
import com.shop.delivery.service.WarehouseUndoService;
import com.shop.delivery.service.WarehouseUndoService.CancelResult;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 창고 작업을 바로잡는 관리자 API 9개. 예외 처리 완료 2개(출고·운송장, 구현 IM-894 A)와, 출발 전(구현 IM-801 A): 창고 작업 취소, 출발 전 취소 요청·확정·철회, 송장 재발번.
 * 출발 뒤(구현 IM-826 A, IM-828 A): 출고 확정 무효, 출고 일시 정정.
 * 권한은 출고 처리 (DLV_SHIPMENT, WRITE), 대상의 출고 창고가 담당 범위 안. 사유(1~167자)는 필수이고 관리자 작업 로그에 남긴다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminWarehouseUndoController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final WarehouseUndoService undo;
    private final DeliveryManualCheckService manualChecks;
    private final DispatchVoidService voids;
    private final DeliveryWarehouses warehouses;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminWarehouseUndoController(WarehouseUndoService undo, DeliveryManualCheckService manualChecks, DispatchVoidService voids, DeliveryWarehouses warehouses, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.undo = undo;
        this.manualChecks = manualChecks;
        this.voids = voids;
        this.warehouses = warehouses;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    /** seenReasonCd는 화면에서 본 예외 사유. 다르면 409 */
    public record ManualCheckRequest(@NotBlank String seenReasonCd, @NotBlank @Size(max = 167) String reasonDesc) {}

    public record ManualCheckResult(java.time.LocalDateTime resolvedAt) {}

    public record ReasonRequest(@NotBlank @Size(max = 167) String reasonDesc) {}

    public record CancelRequest(@NotBlank String reasonCd, @NotBlank @Size(max = 167) String reasonDesc) {}

    public record CancelConfirmRequest(@NotNull Boolean cancelWork, @NotBlank @Size(max = 167) String reasonDesc) {}

    public record ReissueRequest(String boxSizeCd, @NotBlank @Size(max = 167) String reasonDesc) {}

    /** waybillIds를 비우면 그 출고의 박스 전부. notPickedUpConfirmed는 택배사 조회에서 집화 전임을 확인했다는 표시 */
    public record DispatchVoidRequest(List<Long> waybillIds, @NotBlank String reasonCd, @NotBlank @Size(max = 167) String reasonDesc,
                                      @NotNull Boolean notPickedUpConfirmed, @NotNull Boolean cancelWork) {}

    public record ShippedAtRequest(@NotNull LocalDateTime shippedAt, @NotBlank @Size(max = 167) String reasonDesc) {}

    /** 창고 작업 취소: 창고 작업 중인 출고 요청을 출고 대기로 (송장·출고 수량이 없을 때만) */
    @PostMapping("/shipment-requests/{id}/work-cancel")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> cancelWork(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ReasonRequest body) {
        scope(p, warehouses.ofRequest(id));
        undo.cancelWork(id, body.reasonDesc());
        log(p, req, "DLV_SHIPMENT_REQUEST", id, "창고 작업 취소", body.reasonDesc(), Map.of());
        return ResponseEntity.noContent().build();
    }

    /** 출발 전 취소 요청: 이때부터 출발 확정을 막는다 */
    @PostMapping("/shipments/{id}/cancel-request")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> requestCancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody CancelRequest body) {
        scope(p, warehouses.ofShipment(id));
        undo.requestCancel(id, body.reasonCd(), body.reasonDesc());
        log(p, req, "DLV_SHIPMENT", id, "출발 전 취소 요청", body.reasonDesc(), Map.of("취소사유코드", body.reasonCd()));
        return ResponseEntity.noContent().build();
    }

    /** 출발 전 취소 요청 철회 */
    @PostMapping("/shipments/{id}/cancel-withdraw")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> withdrawCancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ReasonRequest body) {
        scope(p, warehouses.ofShipment(id));
        undo.withdrawCancel(id, body.reasonDesc());
        log(p, req, "DLV_SHIPMENT", id, "출발 전 취소 철회", body.reasonDesc(), Map.of());
        return ResponseEntity.noContent().build();
    }

    /** 출발 전 취소 확정: 택배사 송장을 모두 취소하고 출고를 닫는다. cancelWork면 출고 요청도 출고 대기로 */
    @PostMapping("/shipments/{id}/cancel-confirm")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public CancelResult confirmCancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody CancelConfirmRequest body) {
        scope(p, warehouses.ofShipment(id));
        CancelResult r = undo.confirmCancel(id, body.cancelWork(), body.reasonDesc());
        log(p, req, "DLV_SHIPMENT", id, "출발 전 취소 확정", body.reasonDesc(),
                Map.of("취소송장수", r.canceledWaybillCnt(), "출고대기로", r.readyRequestIds()));
        return r;
    }

    /** 송장 재발번: 새 운송장을 만들고 이전 송장을 취소한다. 상자 규격을 바꾸면 포장 확인을 다시 해야 한다 */
    @PostMapping("/waybills/{id}/reissue")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<IssuedWaybill> reissue(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ReissueRequest body) {
        scope(p, warehouses.ofWaybill(id));
        IssuedWaybill w = undo.reissue(id, body.boxSizeCd(), body.reasonDesc());
        log(p, req, "DLV_SHIPMENT_WAYBILL", id, "송장 재발번", body.reasonDesc(), Map.of("새운송장ID", w.waybillId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(w);
    }

    /** 출고 확정 무효: 출발로 확정했지만 떠나지 않은 박스의 송장을 취소하고 재고·요청·주문을 함께 되돌린다 */
    @PostMapping("/shipments/{id}/dispatch-void")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public VoidResult voidDispatch(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody DispatchVoidRequest body) {
        scope(p, warehouses.ofShipment(id));
        VoidResult r = voids.voidDispatch(id, body.waybillIds(), body.reasonCd(), body.reasonDesc(), body.notPickedUpConfirmed(), body.cancelWork());
        log(p, req, "DLV_SHIPMENT", id, "출고 확정 무효", body.reasonDesc(),
                Map.of("무효사유코드", body.reasonCd(), "운송장ID", r.voidedWaybillIds(), "출고대기로", r.workCanceledRequestIds()));
        return r;
    }

    /** 출고 일시 정정: 다음 집화에 떠난 출고의 실제 출발 시각을 넣는다 */
    @PostMapping("/shipments/{id}/shipped-at-correction")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> correctShippedAt(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ShippedAtRequest body) {
        scope(p, warehouses.ofShipment(id));
        voids.correctShippedAt(id, body.shippedAt(), body.reasonDesc());
        log(p, req, "DLV_SHIPMENT", id, "출고 일시 정정", body.reasonDesc(), Map.of("출고일시", body.shippedAt().toString()));
        return ResponseEntity.noContent().build();
    }

    /** 출고 예외 처리 완료 */
    @PostMapping("/shipments/{id}/manual-check/resolve")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ManualCheckResult resolveShipmentCheck(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ManualCheckRequest body) {
        scope(p, warehouses.ofShipment(id));
        ManualCheckResult r = new ManualCheckResult(manualChecks.resolveShipment(id, body.seenReasonCd()));
        log(p, req, "DLV_SHIPMENT", id, "출고 예외 처리 완료", body.reasonDesc(), Map.of("예외사유코드", body.seenReasonCd()));
        return r;
    }

    /** 운송장 예외 처리 완료 */
    @PostMapping("/waybills/{id}/manual-check/resolve")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ManualCheckResult resolveWaybillCheck(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ManualCheckRequest body) {
        scope(p, warehouses.ofWaybill(id));
        ManualCheckResult r = new ManualCheckResult(manualChecks.resolveWaybill(id, body.seenReasonCd()));
        log(p, req, "DLV_SHIPMENT_WAYBILL", id, "운송장 예외 처리 완료", body.reasonDesc(), Map.of("예외사유코드", body.seenReasonCd()));
        return r;
    }

    /** 없는 행은 창고 검사를 건너뛰고 서비스가 404를 낸다 */
    private void scope(AdminPrincipal p, Long warehouseId) {
        authz.requireWarehouses(p.adminUserId(), warehouseId == null ? List.of() : List.of(warehouseId));
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String table, long id, String work, String reason, Map<String, Object> more) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", work);
        ref.put("사유", reason.strip());
        ref.putAll(more);
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", "DLV_SHIPMENT", req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), table, id);
    }
}
