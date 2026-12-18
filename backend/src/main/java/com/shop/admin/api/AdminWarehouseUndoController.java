package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.delivery.service.DeliveryWarehouses;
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
 * 출발 전 되돌리기 관리자 API 5개 (구현 IM-801 A): 창고 작업 취소, 출발 전 취소 요청·확정·철회, 송장 재발번.
 * 권한은 출고 처리 (DLV_SHIPMENT, WRITE), 대상의 출고 창고가 담당 범위 안. 사유(1~167자)는 필수이고 관리자 작업 로그에 남긴다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminWarehouseUndoController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final WarehouseUndoService undo;
    private final DeliveryWarehouses warehouses;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminWarehouseUndoController(WarehouseUndoService undo, DeliveryWarehouses warehouses, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.undo = undo;
        this.warehouses = warehouses;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    public record ReasonRequest(@NotBlank @Size(max = 167) String reasonDesc) {}

    public record CancelRequest(@NotBlank String reasonCd, @NotBlank @Size(max = 167) String reasonDesc) {}

    public record CancelConfirmRequest(@NotNull Boolean cancelWork, @NotBlank @Size(max = 167) String reasonDesc) {}

    public record ReissueRequest(String boxSizeCd, @NotBlank @Size(max = 167) String reasonDesc) {}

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
        log(p, req, "DLV_WAYBILL", id, "송장 재발번", body.reasonDesc(), Map.of("새운송장ID", w.waybillId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(w);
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
