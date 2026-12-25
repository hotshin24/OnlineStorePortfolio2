package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.ReconRunRow;
import com.shop.inventory.domain.StockExceptionView;
import com.shop.inventory.service.StockExceptionService;
import com.shop.inventory.service.StockExceptionService.Close;
import com.shop.inventory.service.StocktakeService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 재고 예외·대사 실행 관리자 API (구현 IM-300 A). 조회는 재고 현황 권한 (INV_STOCK, READ), 종결은 재고 조정 권한 (INV_STOCK, WRITE).
 * 창고 범위는 대상 현재고의 창고, 입고 예정 대상은 도착 창고 (403 ADMIN_SCOPE_DENIED). 창고를 알 수 없는 대상은 전체 담당만.
 * 현장 발견 등록·실사 조정·관리자 정정은 (INV_STOCK, WRITE), 본문에 요청 관리자를 지정한 승인 호출은 (INV_STOCK, APPROVE)도 확인 (구현 IM-311 A).
 */
@RestController
public class AdminStockExceptionController {

    private final StockExceptionService exceptions;
    private final StocktakeService stocktake;
    private final AdminAuthorization authz;
    private final AdminWorkLog workLog;

    public AdminStockExceptionController(StockExceptionService exceptions, StocktakeService stocktake, AdminAuthorization authz, AdminWorkLog workLog) {
        this.workLog = workLog;
        this.exceptions = exceptions;
        this.stocktake = stocktake;
        this.authz = authz;
    }

    public record CloseRequest(String handlingCn, long rowVer) {}

    public record RegisterRequest(long stockId, long warehouseId, String handlingCn) {}

    public record AdjustBody(int normalDelta, int defectiveDelta, String reasonCd, int expectedNormalQty, int expectedDefectiveQty,
                             String noteCn, Long requestedByAdminUserId) {}

    public record CorrectionBody(long stockCommitmentId, String noteCn, Long requestedByAdminUserId) {}

    @PostMapping("/api/admin/stock-exceptions")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public ResponseEntity<StockExceptionView> register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody RegisterRequest b) {
        authz.requireWarehouses(p.adminUserId(), List.of(b.warehouseId()));
        StocktakeService.RegisterResult r = stocktake.registerFieldDiscovery(b.stockId(), b.warehouseId(), b.handlingCn());
        log(p, req, r.exception().stockExceptionId, "현장 발견 등록", Map.of("현재고ID", b.stockId()));
        return ResponseEntity.status(r.created() ? HttpStatus.CREATED : HttpStatus.OK).body(r.exception());
    }

    @PostMapping("/api/admin/stock-exceptions/{id}/stocktake-adjustment")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StocktakeService.AdjustResult adjust(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody AdjustBody b) {
        scope(p, exceptions.detail(id));
        approver(p, b.requestedByAdminUserId());
        StocktakeService.AdjustResult r = stocktake.adjust(id, new StocktakeService.AdjustRequest(b.normalDelta(), b.defectiveDelta(), b.reasonCd(), b.expectedNormalQty(),
                b.expectedDefectiveQty(), b.noteCn(), b.requestedByAdminUserId()));
        log(p, req, id, "실사 조정", approval(b.requestedByAdminUserId(), Map.of("정상증감", b.normalDelta(), "불량증감", b.defectiveDelta())));
        return r;
    }

    @PostMapping("/api/admin/stock-exceptions/{id}/commitment-correction")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StocktakeService.CorrectionResult correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody CorrectionBody b) {
        scope(p, exceptions.detail(id));
        approver(p, b.requestedByAdminUserId());
        StocktakeService.CorrectionResult r = stocktake.correct(id, b.stockCommitmentId(), b.noteCn(), b.requestedByAdminUserId());
        log(p, req, id, "재고 확보 정정", approval(b.requestedByAdminUserId(), Map.of("재고확보ID", b.stockCommitmentId())));
        return r;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, "INV_STOCK", "INV_STOCK_EXCEPTION", id, work, more);
    }

    private static Map<String, Object> approval(Long requestedByAdminUserId, Map<String, Object> more) {
        Map<String, Object> m = new java.util.LinkedHashMap<>(more);
        if (requestedByAdminUserId != null) m.put("요청관리자ID", requestedByAdminUserId);
        return m;
    }

    private void approver(AdminPrincipal p, Long requestedByAdminUserId) {
        if (requestedByAdminUserId != null) authz.requirePermission(p.adminUserId(), "INV_STOCK", "APPROVE");
    }

    @GetMapping("/api/admin/stock-exceptions")
    @AdminPermission(menu = "INV_STOCK", action = "READ")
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
        if (ids != null && ids.isEmpty()) return List.of();   // 담당 창고가 없으면 빈 목록 (구현 IM-313 A 때 찾은 빈 IN 오류)
        return exceptions.list(type, status, ids, from, to);
    }

    @GetMapping("/api/admin/stock-exceptions/{id}")
    @AdminPermission(menu = "INV_STOCK", action = "READ")
    public StockExceptionView detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        StockExceptionView v = exceptions.detail(id);
        scope(p, v);
        return v;
    }

    @PostMapping("/api/admin/stock-exceptions/{id}/no-adjustment")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockExceptionView noAdjustment(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody CloseRequest b) {
        scope(p, exceptions.detail(id));
        StockExceptionView v = exceptions.close(id, Close.NO_ADJUSTMENT, b.handlingCn(), b.rowVer());
        log(p, req, id, "재고 예외 조정 없음", Map.of());
        return v;
    }

    /** locations: 다시 찾아본 위치 1~10곳 (사용자 조건: 확인 위치를 기록) */
    public record PickShortageCloseRequest(List<String> locations, String handlingCn, long rowVer) {}

    /** 피킹 결품을 다시 찾아도 없을 때 조정 완료로 닫는다. 재고는 결품 때 이미 뺐으므로 바꾸지 않는다 (STB-121) */
    @PostMapping("/api/admin/stock-exceptions/{id}/pick-shortage-close")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockExceptionView pickShortageClose(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody PickShortageCloseRequest b) {
        scope(p, exceptions.detail(id));
        StockExceptionView v = exceptions.closePickShortage(id, b.locations(), b.handlingCn(), b.rowVer());
        log(p, req, id, "피킹 결품 조정 완료", Map.of("결품수량", v.pickShortageQty, "위치", StockExceptionService.checkedLocations(b.locations())));
        return v;
    }

    @PostMapping("/api/admin/stock-exceptions/{id}/resolve")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public StockExceptionView resolve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody CloseRequest b) {
        scope(p, exceptions.detail(id));
        StockExceptionView v = exceptions.close(id, Close.RESOLVED, b.handlingCn(), b.rowVer());
        log(p, req, id, "재고 예외 처리 완료", Map.of());
        return v;
    }

    @GetMapping("/api/admin/stock-reconciliation-runs")
    @AdminPermission(menu = "INV_STOCK", action = "READ")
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
