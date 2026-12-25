package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.supply.service.SupplyPurchaseService;
import com.shop.supply.service.SupplyStockService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 운영자재 구매 입고 API (4차): 예정 → 받음(여러 번) → 끝. 메뉴 INV_STOCK, 담당 창고만. 끝난 변경마다 작업 로그 1행 */
@RestController
@RequestMapping("/api/admin")
public class AdminSupplyPurchaseController {

    private static final String MENU = "INV_STOCK";

    private final SupplyPurchaseService purchases;
    private final SupplyStockService stocks;
    private final AdminAuthorization authz;
    private final AdminWorkLog workLog;

    public AdminSupplyPurchaseController(SupplyPurchaseService purchases, SupplyStockService stocks, AdminAuthorization authz, AdminWorkLog workLog) {
        this.purchases = purchases;
        this.stocks = stocks;
        this.authz = authz;
        this.workLog = workLog;
    }

    public record Stop(long rowVer, String reason) {}

    public record Correction(int qty, String reason) {}

    @GetMapping("/supply-purchases")
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(defaultValue = "false") boolean openOnly) {
        List<Long> scopes = authz.warehouseScopes(p.adminUserId());
        return purchases.list(scopes.contains(-1L) ? null : scopes, openOnly);
    }

    @GetMapping("/supply-purchases/{planId}")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long planId) {
        scope(p, planId);
        return purchases.detail(planId);
    }

    @PostMapping("/supply-stocks/{supplyStockId}/purchases")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> plan(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long supplyStockId, @RequestBody SupplyPurchaseService.Plan b) {
        authz.requireWarehouses(p.adminUserId(), List.of(stocks.warehouseOf(supplyStockId)));
        Map<String, Object> r = purchases.plan(supplyStockId, b);
        return log(p, req, ((Number) r.get("inboundPlanId")).longValue(), r, "운영자재 구매 예정", Map.of("수량", b.qty()));
    }

    @PutMapping("/supply-purchases/{planId}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> change(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long planId, @RequestBody SupplyPurchaseService.Change b) {
        scope(p, planId);
        return log(p, req, planId, purchases.change(planId, b), "운영자재 구매 예정 변경", Map.of("수량", b.plannedQty()));
    }

    @PostMapping("/supply-purchases/{planId}/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> receive(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long planId, @RequestBody SupplyPurchaseService.Receipt b) {
        scope(p, planId);
        return log(p, req, planId, purchases.receive(planId, b), "운영자재 구매 입고", Map.of("수량", b.qty()));
    }

    @PostMapping("/supply-purchases/{planId}/receipts/{receiptId}/correction")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long planId, @PathVariable long receiptId, @RequestBody Correction b) {
        scope(p, planId);
        return log(p, req, planId, purchases.correct(planId, receiptId, b.qty(), b.reason()), "운영자재 구매 입고 정정", Map.of("수량", b.qty()));
    }

    @PostMapping("/supply-purchases/{planId}/stop")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> stop(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long planId, @RequestBody Stop b) {
        scope(p, planId);
        return log(p, req, planId, purchases.stop(planId, b.rowVer(), b.reason()), "운영자재 구매 예정 닫음", Map.of());
    }

    private void scope(AdminPrincipal p, long planId) { authz.requireWarehouses(p.adminUserId(), List.of(purchases.warehouseOf(planId))); }

    private Map<String, Object> log(AdminPrincipal p, HttpServletRequest req, long planId, Map<String, Object> r, String what, Map<String, Object> more) {
        workLog.done(p, req, MENU, "INV_INBOUND_PLAN", planId, what, more);
        return r;
    }
}
