package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.freebie.FreebieStockService;
import com.shop.freebie.FreebieStockMapper.Stock;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/freebie-stocks")
public class AdminFreebieStockController {
    private static final String MENU = "INV_STOCK";
    private final FreebieStockService stocks;
    private final AdminAuthorization authz;
    private final AdminWorkLog log;
    public AdminFreebieStockController(FreebieStockService stocks, AdminAuthorization authz, AdminWorkLog log) {
        this.stocks = stocks; this.authz = authz; this.log = log;
    }
    public record Open(long warehouseId, long freebieItemId, int normalQty, int defectiveQty, LocalDate businessDt) {}
    public record StockView(long freebieStockId, long warehouseId, long freebieItemId, int normalQty, int defectiveQty, int reservedQty, int safetyStockQty) {
        static StockView of(Stock s) { return new StockView(s.freebieStockId, s.warehouseId, s.freebieItemId, s.normalQty, s.defectiveQty, s.reservedQty, s.safetyStockQty); }
    }
    @GetMapping @AdminPermission(menu = MENU, action = "READ")
    public List<StockView> list(@AuthenticationPrincipal AdminPrincipal p) {
        var scopes = authz.warehouseScopes(p.adminUserId()); return stocks.stocks(scopes.contains(-1L) ? null : scopes).stream().map(StockView::of).toList();
    }
    @PostMapping @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Long> open(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody Open b) {
        authz.requireWarehouses(p.adminUserId(), List.of(b.warehouseId()));
        long id = stocks.open(b.warehouseId(), b.freebieItemId(), b.normalQty(), b.defectiveQty(), b.businessDt());
        done(p, req, id, "사은품 기초 재고 등록"); return Map.of("freebieStockId", id);
    }
    @PostMapping("/{id}/count") @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> count(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody FreebieStockService.Count b) {
        authz.requireWarehouses(p.adminUserId(), List.of(stocks.warehouseOf(id)));
        if (b.requestedByAdminUserId() != null) authz.requirePermission(p.adminUserId(), MENU, "APPROVE");
        Long ledger = stocks.count(id, b, p.adminUserId()); done(p, req, id, "사은품 실사 조정");
        return ledger == null ? Map.of() : Map.of("freebieLedgerId", ledger);
    }
    private void done(AdminPrincipal p, HttpServletRequest req, long id, String work) { log.done(p, req, MENU, "INV_FREEBIE_STOCK", id, work, Map.of()); }
}
