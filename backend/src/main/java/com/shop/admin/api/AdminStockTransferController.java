package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.inventory.service.StockTransferService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * 창고 이동 관리자 API (구현 IM-290 A). 처리는 재고 조정 권한 (STOCK_ADJUST, WRITE), 조회는 재고 현황 권한 (STOCK, READ).
 * 창고 범위: 등록·수정·출발·접수 종료(출발 전 = 등록 취소)는 출발 창고 담당, 도착 검수·접수 종료(출발 뒤)·분실 정리는 도착 창고 담당 (403 ADMIN_SCOPE_DENIED).
 * 도착 검수 요청 키는 머리글 Idempotency-Key(UUID): 새 처리 201, 같은 키 재요청 200.
 */
@RestController
@RequestMapping("/api/admin/stock-transfers")
public class AdminStockTransferController {

    private final StockTransferService transfers;
    private final AdminAuthorization authz;

    public AdminStockTransferController(StockTransferService transfers, AdminAuthorization authz) {
        this.transfers = transfers;
        this.authz = authz;
    }

    public record RegisterRequest(@NotNull Long skuId, @NotNull Long fromWarehouseId, @NotNull Long toWarehouseId, @Min(1) int plannedQty, @NotNull LocalDate plannedDt) {}

    public record EditRequest(@Min(1) int plannedQty, @NotNull LocalDate plannedDt, String delayReasonCd, long rowVer) {}

    public record DispatchRequest(@Min(1) int shippedQty) {}

    public record ArrivalRequest(@Min(0) int goodQty, @Min(0) int defectiveQty) {}

    public record LossRequest(String reasonCn, Long requestedAdminId) {}

    @PostMapping
    @AdminPermission(menu = "STOCK_ADJUST", action = "WRITE")
    public ResponseEntity<StockTransferService.TransferView> register(@AuthenticationPrincipal AdminPrincipal p, @Valid @RequestBody RegisterRequest b) {
        authz.requireWarehouses(p.adminUserId(), List.of(b.fromWarehouseId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(transfers.register(b.skuId(), b.fromWarehouseId(), b.toWarehouseId(), b.plannedQty(), b.plannedDt()));
    }

    @PatchMapping("/{id}")
    @AdminPermission(menu = "STOCK_ADJUST", action = "WRITE")
    public StockTransferService.TransferView edit(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @Valid @RequestBody EditRequest b) {
        scope(p, id, false);
        return transfers.edit(id, b.plannedQty(), b.plannedDt(), b.delayReasonCd(), b.rowVer());
    }

    @PostMapping("/{id}/dispatch")
    @AdminPermission(menu = "STOCK_ADJUST", action = "WRITE")
    public StockTransferService.DispatchResult dispatch(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @Valid @RequestBody DispatchRequest b) {
        scope(p, id, false);
        return transfers.dispatch(id, b.shippedQty());
    }

    @PostMapping("/{id}/arrivals")
    @AdminPermission(menu = "STOCK_ADJUST", action = "WRITE")
    public ResponseEntity<StockTransferService.ArrivalResult> arrive(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                                                     @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                                     @Valid @RequestBody ArrivalRequest b) {
        scope(p, id, true);
        StockTransferService.ArrivalResult r = transfers.arrive(id, b.goodQty(), b.defectiveQty(), key);
        return ResponseEntity.status(r.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(r);
    }

    @PostMapping("/{id}/close")
    @AdminPermission(menu = "STOCK_ADJUST", action = "WRITE")
    public StockTransferService.CloseResult close(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        StockTransferService.TransferView v = transfers.detail(id).transfer();
        scope(p, id, v.shippedQty() > 0);   // 출발 전 = 등록 취소는 출발 창고, 출발 뒤 = 접수 종료는 도착 창고
        return transfers.close(id);
    }

    @PostMapping("/{id}/loss-settlement")
    @AdminPermission(menu = "STOCK_ADJUST", action = "WRITE")
    public StockTransferService.LossResult settleLoss(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody LossRequest b) {
        scope(p, id, true);
        if (b.requestedAdminId() != null) authz.requirePermission(p.adminUserId(), "STOCK_ADJUST", "APPROVE");   // 승인 호출 (IM-310 A)
        return transfers.settleLoss(id, b.reasonCn(), b.requestedAdminId());
    }

    @GetMapping
    @AdminPermission(menu = "STOCK", action = "READ")
    public List<StockTransferService.TransferView> list(@RequestParam(required = false) String status, @RequestParam(defaultValue = "false") boolean overdue,
                                                        @RequestParam(defaultValue = "100") int limit) {
        return transfers.list(status, overdue, null, limit);
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "STOCK", action = "READ")
    public StockTransferService.Detail detail(@PathVariable long id) {
        return transfers.detail(id);
    }

    private void scope(AdminPrincipal p, long id, boolean destination) {
        long[] w = transfers.warehousesOf(id);
        authz.requireWarehouses(p.adminUserId(), List.of(destination ? w[1] : w[0]));
    }
}
