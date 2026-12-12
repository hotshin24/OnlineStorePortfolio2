package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.ReconRunRow;
import com.shop.inventory.domain.StockExceptionView;
import com.shop.inventory.service.StockExceptionService;
import com.shop.inventory.service.StockExceptionService.Close;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 재고 예외·대사 실행 관리자 API (구현 IM-300 A). 조회는 재고 현황 권한 (STOCK, READ), 종결은 재고 조정 권한 (STOCK_ADJUST, WRITE).
 * 창고 범위는 대상 현재고의 창고, 입고 예정 대상은 도착 창고 (403 ADMIN_SCOPE_DENIED). 창고를 알 수 없는 대상은 전체 담당만.
 */
@RestController
public class AdminStockExceptionController {

    private final StockExceptionService exceptions;
    private final AdminAuthorization authz;

    public AdminStockExceptionController(StockExceptionService exceptions, AdminAuthorization authz) {
        this.exceptions = exceptions;
        this.authz = authz;
    }

    public record CloseRequest(String handlingCn, long rowVer) {}

    @GetMapping("/api/admin/stock-exceptions")
    @AdminPermission(menu = "STOCK", action = "READ")
    public List<StockExceptionView> list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String type,
                                         @RequestParam(required = false) String status, @RequestParam(required = false) Long warehouseId,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        List<Long> scopes = authz.warehouseScopes(p.adminUserId());
        List<Long> ids;
        if (warehouseId != null) {
            authz.requireWarehouses(p.adminUserId(), List.of(warehouseId));
            ids = List.of(warehouseId);
        } else ids = scopes.contains(-1L) ? null : scopes;
        return exceptions.list(type, status, ids, from, to);
    }

    @GetMapping("/api/admin/stock-exceptions/{id}")
    @AdminPermission(menu = "STOCK", action = "READ")
    public StockExceptionView detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        StockExceptionView v = exceptions.detail(id);
        scope(p, v);
        return v;
    }

    @PostMapping("/api/admin/stock-exceptions/{id}/no-adjustment")
    @AdminPermission(menu = "STOCK_ADJUST", action = "WRITE")
    public StockExceptionView noAdjustment(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody CloseRequest b) {
        scope(p, exceptions.detail(id));
        return exceptions.close(id, Close.NO_ADJUSTMENT, b.handlingCn(), b.rowVer());
    }

    @PostMapping("/api/admin/stock-exceptions/{id}/resolve")
    @AdminPermission(menu = "STOCK_ADJUST", action = "WRITE")
    public StockExceptionView resolve(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody CloseRequest b) {
        scope(p, exceptions.detail(id));
        return exceptions.close(id, Close.RESOLVED, b.handlingCn(), b.rowVer());
    }

    @GetMapping("/api/admin/stock-reconciliation-runs")
    @AdminPermission(menu = "STOCK", action = "READ")
    public List<ReconRunRow> runs(@RequestParam(required = false) String type,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return exceptions.runs(type, from, to);
    }

    private void scope(AdminPrincipal p, StockExceptionView v) {
        if (v.warehouseId != null) {
            authz.requireWarehouses(p.adminUserId(), List.of(v.warehouseId));
        } else if (!authz.warehouseScopes(p.adminUserId()).contains(-1L)) {
            throw new BusinessException(ErrorCode.ADMIN_SCOPE_DENIED, "창고를 알 수 없는 재고 예외는 전체 담당만 봅니다.");
        }
    }
}
