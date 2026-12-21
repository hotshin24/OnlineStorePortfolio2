package com.shop.admin.api;

import com.shop.admin.query.AdminStockMoveQueryService;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.inventory.service.StockTransferService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * 창고 이동 관리자 API (구현 IM-290 A). 처리는 재고 조정 권한 (INV_STOCK, WRITE), 조회는 재고 현황 권한 (INV_STOCK, READ).
 * 창고 범위: 등록·수정·출발·접수 종료(출발 전 = 등록 취소)는 출발 창고 담당, 도착 검수·접수 종료(출발 뒤)·분실 정리는 도착 창고 담당 (403 ADMIN_SCOPE_DENIED).
 * 도착 검수 요청 키는 머리글 Idempotency-Key(UUID): 새 처리 201, 같은 키 재요청 200.
 */
@RestController
@RequestMapping("/api/admin/stock-transfers")
public class AdminStockTransferController {

    private final StockTransferService transfers;
    private final AdminStockMoveQueryService queries;
    private final AdminAuthorization authz;

    public AdminStockTransferController(StockTransferService transfers, AdminStockMoveQueryService queries, AdminAuthorization authz) {
        this.transfers = transfers;
        this.queries = queries;
        this.authz = authz;
    }

    public record RegisterRequest(@NotNull Long skuId, @NotNull Long fromWarehouseId, @NotNull Long toWarehouseId, @Min(1) int plannedQty, @NotNull LocalDate plannedDt) {}

    public record EditRequest(@Min(1) int plannedQty, @NotNull LocalDate plannedDt, String delayReasonCd, long rowVer) {}

    public record DispatchRequest(@Min(1) int shippedQty) {}

    public record ArrivalRequest(@Min(0) int goodQty, @Min(0) int defectiveQty) {}

    public record LossRequest(String reasonCn, Long requestedByAdminUserId) {}

    @PostMapping
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public ResponseEntity<StockTransferService.TransferView> register(@AuthenticationPrincipal AdminPrincipal p, @Valid @RequestBody RegisterRequest b) {
        authz.requireWarehouses(p.adminUserId(), List.of(b.fromWarehouseId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(transfers.register(b.skuId(), b.fromWarehouseId(), b.toWarehouseId(), b.plannedQty(), b.plannedDt()));
    }

    @PatchMapping("/{id}")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockTransferService.TransferView edit(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @Valid @RequestBody EditRequest b) {
        scope(p, id, false);
        return transfers.edit(id, b.plannedQty(), b.plannedDt(), b.delayReasonCd(), b.rowVer());
    }

    @PostMapping("/{id}/dispatch")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockTransferService.DispatchResult dispatch(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @Valid @RequestBody DispatchRequest b) {
        scope(p, id, false);
        return transfers.dispatch(id, b.shippedQty());
    }

    @PostMapping("/{id}/arrivals")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public ResponseEntity<StockTransferService.ArrivalResult> arrive(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                                                     @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                                     @Valid @RequestBody ArrivalRequest b) {
        scope(p, id, true);
        StockTransferService.ArrivalResult r = transfers.arrive(id, b.goodQty(), b.defectiveQty(), key);
        return ResponseEntity.status(r.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(r);
    }

    @PostMapping("/{id}/close")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockTransferService.CloseResult close(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        StockTransferService.TransferView v = transfers.detail(id).transfer();
        scope(p, id, v.shippedQty() > 0);   // 출발 전 = 등록 취소는 출발 창고, 출발 뒤 = 접수 종료는 도착 창고
        return transfers.close(id);
    }

    /** 도착 수량 정정 (IC-474 A, 구현 IM-895 A): 도착 원장 1행을 올바른 양품·불량으로. 도착 창고 담당 */
    public record ArrivalCorrectionRequest(long ledgerId, int goodQty, int defectiveQty, String reason) {}

    @PostMapping("/{id}/arrival-corrections")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockTransferService.CorrectionResult correctArrival(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                                                @RequestBody ArrivalCorrectionRequest b) {
        scope(p, id, true);
        return transfers.correctArrival(id, b.ledgerId(), b.goodQty(), b.defectiveQty(), b.reason());
    }

    @PostMapping("/{id}/loss-settlement")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockTransferService.LossResult settleLoss(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody LossRequest b) {
        scope(p, id, true);
        if (b.requestedByAdminUserId() != null) authz.requirePermission(p.adminUserId(), "INV_STOCK", "APPROVE");   // 승인 호출 (IM-310 A)
        return transfers.settleLoss(id, b.reasonCn(), b.requestedByAdminUserId());
    }

    /** 목록 (구현 IM-589 A): 상품·창고 이름, 조건, 쪽 번호. 출발·도착 중 하나라도 담당 창고인 이동만 (AD-44 B, IM-313 A) */
    @GetMapping
    @AdminPermission(menu = "INV_STOCK", action = "READ")
    public AdminStockMoveQueryService.Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String status,
                                                @RequestParam(required = false) Long fromWarehouseId, @RequestParam(required = false) Long toWarehouseId,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate plannedFrom,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate plannedTo,
                                                @RequestParam(required = false) String styleNo, @RequestParam(required = false) String skuNo,
                                                @RequestParam(defaultValue = "false") boolean overdue, @RequestParam(defaultValue = "false") boolean lossPending,
                                                @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return queries.transfers(new AdminStockMoveQueryService.TransferSearch(status, fromWarehouseId, toWarehouseId, plannedFrom, plannedTo, styleNo, skuNo,
                overdue, lossPending), page, size, authz.warehouseScopes(p.adminUserId()));
    }

    /** 상세 (구현 IM-589 A): 걸린 주문 확보(주문번호)와 원장 포함 */
    @GetMapping("/{id}")
    @AdminPermission(menu = "INV_STOCK", action = "READ")
    public AdminStockMoveQueryService.TransferDetail detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        long[] w = transfers.warehousesOf(id);
        List<Long> scopes = authz.warehouseScopes(p.adminUserId());
        if (!scopes.contains(-1L) && !scopes.contains(w[0]) && !scopes.contains(w[1]))   // 출발·도착 중 하나라도 담당이면 볼 수 있음 (AD-44 B)
            authz.requireWarehouses(p.adminUserId(), List.of(w[1]));
        return queries.transfer(id);
    }

    private void scope(AdminPrincipal p, long id, boolean destination) {
        long[] w = transfers.warehousesOf(id);
        authz.requireWarehouses(p.adminUserId(), List.of(destination ? w[1] : w[0]));
    }
}
