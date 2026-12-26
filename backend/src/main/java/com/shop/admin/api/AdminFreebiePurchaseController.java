package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.freebie.FreebiePurchaseService;
import com.shop.freebie.FreebiePurchaseMapper.Plan;
import com.shop.freebie.FreebieStockService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminFreebiePurchaseController {
    private static final String MENU = "INV_STOCK";
    private final FreebiePurchaseService purchases;
    private final FreebieStockService stocks;
    private final AdminAuthorization authz;
    private final AdminWorkLog log;
    public AdminFreebiePurchaseController(FreebiePurchaseService purchases, FreebieStockService stocks, AdminAuthorization authz, AdminWorkLog log) {
        this.purchases = purchases; this.stocks = stocks; this.authz = authz; this.log = log;
    }
    @GetMapping("/freebie-purchases") @AdminPermission(menu = MENU, action = "READ")
    public List<Plan> list(@AuthenticationPrincipal AdminPrincipal p) {
        var scopes = authz.warehouseScopes(p.adminUserId()); return purchases.plans(scopes.contains(-1L) ? null : scopes);
    }
    @PostMapping("/freebie-stocks/{id}/purchases") @AdminPermission(menu = MENU, action = "WRITE")
    public Plan plan(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody FreebiePurchaseService.NewPlan b) {
        authz.requireWarehouses(p.adminUserId(), List.of(stocks.warehouseOf(id)));
        Plan r = purchases.plan(id, b); done(p, req, r.inboundPlanId, "사은품 구매 예정 등록"); return r;
    }
    @PostMapping("/freebie-purchases/{id}/receive") @AdminPermission(menu = MENU, action = "WRITE")
    public Plan receive(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody FreebiePurchaseService.Receive b) {
        authz.requireWarehouses(p.adminUserId(), List.of(purchases.warehouseOf(id)));
        Plan r = purchases.receive(id, b); done(p, req, id, "사은품 구매 입고"); return r;
    }
    private void done(AdminPrincipal p, HttpServletRequest req, long id, String work) { log.done(p, req, MENU, "INV_INBOUND_PLAN", id, work, Map.of()); }
}
