package com.shop.admin.api;

import com.shop.admin.query.AdminStockMoveQueryService;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.inventory.service.StockTransferService;
import jakarta.servlet.http.HttpServletRequest;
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
import java.util.Map;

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
    private final AdminWorkLog workLog;

    public AdminStockTransferController(StockTransferService transfers, AdminStockMoveQueryService queries, AdminAuthorization authz, AdminWorkLog workLog) {
        this.workLog = workLog;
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
    public ResponseEntity<StockTransferService.TransferView> register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @Valid @RequestBody RegisterRequest b) {
        authz.requireWarehouses(p.adminUserId(), List.of(b.fromWarehouseId()));
        StockTransferService.TransferView v = transfers.register(b.skuId(), b.fromWarehouseId(), b.toWarehouseId(), b.plannedQty(), b.plannedDt());
        log(p, req, v.inboundPlanId(), "창고 이동 등록", Map.of("SKU_ID", b.skuId(), "예정수량", b.plannedQty()));
        return ResponseEntity.status(HttpStatus.CREATED).body(v);
    }

    @PatchMapping("/{id}")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockTransferService.TransferView edit(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody EditRequest b) {
        scope(p, id, false);
        StockTransferService.TransferView v = transfers.edit(id, b.plannedQty(), b.plannedDt(), b.delayReasonCd(), b.rowVer());
        log(p, req, id, "창고 이동 수정", Map.of("예정수량", b.plannedQty(), "예정일자", b.plannedDt().toString()));
        return v;
    }

    @PostMapping("/{id}/dispatch")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockTransferService.DispatchResult dispatch(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody DispatchRequest b) {
        scope(p, id, false);
        StockTransferService.DispatchResult r = transfers.dispatch(id, b.shippedQty());
        log(p, req, id, "창고 이동 출발", Map.of("출발수량", b.shippedQty()));
        return r;
    }

    @PostMapping("/{id}/arrivals")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public ResponseEntity<StockTransferService.ArrivalResult> arrive(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                                                     @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                                     @Valid @RequestBody ArrivalRequest b) {
        scope(p, id, true);
        StockTransferService.ArrivalResult r = transfers.arrive(id, b.goodQty(), b.defectiveQty(), key);
        if (!r.replayed()) log(p, req, id, "창고 이동 도착 검수", Map.of("정상", b.goodQty(), "불량", b.defectiveQty()));
        return ResponseEntity.status(r.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(r);
    }

    /** 취소될 주문이 있으면 화면에서 본 취소 수량이 있어야 닫는다. 없거나 다르면 409 TRANSFER_SHORTAGE_UNCONFIRMED와 cancelQty (STB-109) */
    public record CloseRequest(Integer cancelQty) {}

    @PostMapping("/{id}/close")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockTransferService.CloseResult close(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                                  @RequestBody(required = false) CloseRequest b) {
        StockTransferService.TransferView v = transfers.detail(id).transfer();
        scope(p, id, v.shippedQty() > 0);   // 출발 전 = 등록 취소는 출발 창고, 출발 뒤 = 접수 종료는 도착 창고
        StockTransferService.CloseResult r = transfers.close(id, b == null ? null : b.cancelQty());
        log(p, req, id, v.shippedQty() > 0 ? "창고 이동 접수 종료" : "창고 이동 등록 취소", b == null || b.cancelQty() == null ? Map.of() : Map.of("취소수량", b.cancelQty()));
        return r;
    }

    /** 도착 수량 정정 (IC-474 A, 구현 IM-895 A): 도착 원장 1행을 올바른 양품·불량으로. 도착 창고 담당 */
    public record ArrivalCorrectionRequest(long ledgerId, int goodQty, int defectiveQty, String reason) {}

    @PostMapping("/{id}/arrival-corrections")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockTransferService.CorrectionResult correctArrival(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                                                @RequestBody ArrivalCorrectionRequest b) {
        scope(p, id, true);
        StockTransferService.CorrectionResult r = transfers.correctArrival(id, b.ledgerId(), b.goodQty(), b.defectiveQty(), b.reason());
        log(p, req, id, "창고 이동 도착 정정", Map.of("원장ID", b.ledgerId(), "정상", b.goodQty(), "불량", b.defectiveQty()));
        return r;
    }

    /** 취소 확정(기본)이나 접수 종료(closing=true)를 지금 하면 취소될 주문과 수량 (대기-58 B, STB-109). 저장하지 않는다 */
    @GetMapping("/{id}/shortage-preview")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockTransferService.ShortagePreview previewShortage(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestParam(defaultValue = "false") boolean closing) {
        scope(p, id, true);
        return transfers.previewShortage(id, closing);
    }

    /** cancelQty는 화면에서 본 취소 수량. 지금과 다르면 409와 지금 수량 */
    public record ShortageConfirmRequest(@Min(0) int cancelQty, String reason) {}

    @PostMapping("/{id}/shortage-confirmation")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockTransferService.ShortageResult confirmShortage(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                                               @Valid @RequestBody ShortageConfirmRequest b) {
        scope(p, id, true);
        StockTransferService.ShortageResult r = transfers.confirmShortage(id, b.cancelQty(), b.reason());
        log(p, req, id, "창고 이동 부족분 취소 확정", Map.of("취소수량", b.cancelQty()));
        return r;
    }

    @PostMapping("/{id}/loss-settlement")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockTransferService.LossResult settleLoss(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody LossRequest b) {
        scope(p, id, true);
        if (b.requestedByAdminUserId() != null) authz.requirePermission(p.adminUserId(), "INV_STOCK", "APPROVE");   // 승인 호출 (IM-310 A)
        StockTransferService.LossResult r = transfers.settleLoss(id, b.reasonCn(), b.requestedByAdminUserId());
        log(p, req, id, "창고 이동 분실 정리", b.requestedByAdminUserId() == null ? Map.of() : Map.of("요청관리자ID", b.requestedByAdminUserId()));
        return r;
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
                                                @RequestParam(defaultValue = "false") boolean decisionPending,
                                                @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return queries.transfers(new AdminStockMoveQueryService.TransferSearch(status, fromWarehouseId, toWarehouseId, plannedFrom, plannedTo, styleNo, skuNo,
                overdue, lossPending, decisionPending), page, size, authz.warehouseScopes(p.adminUserId()));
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

    private void log(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, "INV_STOCK", "INV_INBOUND_PLAN", id, work, more);
    }

    private void scope(AdminPrincipal p, long id, boolean destination) {
        long[] w = transfers.warehousesOf(id);
        authz.requireWarehouses(p.adminUserId(), List.of(destination ? w[1] : w[0]));
    }
}
