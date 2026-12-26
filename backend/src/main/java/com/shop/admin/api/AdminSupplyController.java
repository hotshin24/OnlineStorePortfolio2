package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.supply.service.SupplyItemService;
import com.shop.supply.service.SupplyStockService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 운영자재(포장재, 수선 부자재) 품목과 창고별 재고 API (4차). 메뉴 INV_STOCK. 재고는 담당 창고만 보이고 고친다. 끝난 변경마다 작업 로그 1행 */
@RestController
@RequestMapping("/api/admin")
public class AdminSupplyController {

    private static final String MENU = "INV_STOCK";

    private final SupplyItemService items;
    private final SupplyStockService stocks;
    private final com.shop.supply.service.SupplyDisposalService disposals;
    private final AdminAuthorization authz;
    private final AdminWorkLog workLog;

    public AdminSupplyController(SupplyItemService items, SupplyStockService stocks, com.shop.supply.service.SupplyDisposalService disposals, AdminAuthorization authz, AdminWorkLog workLog) {
        this.items = items;
        this.stocks = stocks;
        this.disposals = disposals;
        this.authz = authz;
        this.workLog = workLog;
    }

    public record RowVer(@NotNull Long rowVer) {}

    public record Stop(@NotNull Long rowVer, String reasonCd, String reason) {}

    public record Open(@NotNull Long warehouseId, @NotNull Long supplyItemId, @NotNull Integer openingQty, LocalDate businessDt, Integer reorderPointQty, Integer orderLotQty, Long warehouseLocationId) {}

    public record Correction(@NotNull Integer qty, String reason) {}

    @GetMapping("/supply-items")
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> items(@RequestParam(required = false) String type, @RequestParam(required = false) String useYn, @RequestParam(required = false) String q) {
        return items.list(type, useYn, q);
    }

    @PostMapping("/supply-items")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody SupplyItemService.NewItem b) {
        long id = items.register(b);
        return item(p, req, id, "운영자재 품목 등록", Map.of());
    }

    @PutMapping("/supply-items/{id}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> edit(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody SupplyItemService.EditItem b) {
        items.edit(id, b);
        return item(p, req, id, "운영자재 품목 수정", Map.of());
    }

    @Transactional
    @PostMapping("/supply-items/{id}/start")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> start(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody RowVer b) {
        items.start(id, b.rowVer());
        return item(p, req, id, "운영자재 품목 사용 시작", Map.of());
    }

    @Transactional
    @PostMapping("/supply-items/{id}/stop")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> stop(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody Stop b) {
        items.stop(id, b.rowVer(), b.reasonCd(), b.reason());
        return item(p, req, id, "운영자재 품목 사용 중지", Map.of("사유", b.reasonCd()));
    }

    @GetMapping("/supply-stocks")
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> stocks(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String type, @RequestParam(defaultValue = "false") boolean lowOnly) {
        List<Long> scopes = authz.warehouseScopes(p.adminUserId());
        return stocks.stocks(scopes.contains(-1L) ? null : scopes, type, lowOnly);
    }

    @PostMapping("/supply-stocks")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> open(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @Valid @RequestBody Open b) {
        authz.requireWarehouses(p.adminUserId(), List.of(b.warehouseId()));
        long id = stocks.open(b.warehouseId(), b.supplyItemId(), b.openingQty(), b.businessDt(), b.reorderPointQty(), b.orderLotQty(), b.warehouseLocationId());
        workLog.done(p, req, MENU, "INV_SUPPLY_STOCK", id, "운영자재 재고 시작", Map.of("기초수량", b.openingQty()));
        return Map.of("supplyStockId", id);
    }

    @PutMapping("/supply-stocks/{id}")
    @AdminPermission(menu = MENU, action = "WRITE")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void settings(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody SupplyStockService.Settings b) {
        scope(p, id);
        stocks.edit(id, b);
        workLog.done(p, req, MENU, "INV_SUPPLY_STOCK", id, "운영자재 재고 기준 수정", Map.of());
    }

    @PostMapping("/supply-stocks/{id}/count")
    @AdminPermission(menu = MENU, action = "WRITE")
    public SupplyStockService.Counted count(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody SupplyStockService.Count b) {
        scope(p, id);
        if (b.requestedByAdminUserId() != null) authz.requirePermission(p.adminUserId(), MENU, "APPROVE");   // 승인 호출 (IM-303 A와 같은 방식)
        SupplyStockService.Counted r = stocks.count(id, b);
        workLog.done(p, req, MENU, "INV_SUPPLY_STOCK", id, "운영자재 실사", Map.of("장부", b.seenQty(), "센수량", b.countedQty()));
        return r;
    }

    /** 폐기. disposal: {seenQty, qty, reason, requestedByAdminUserId}, evidence: 폐기 확인서 PDF. 승인 관리자가 요청 관리자를 지정해 넣는다 */
    @PostMapping("/supply-stocks/{id}/disposal")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = MENU, action = "APPROVE")
    public com.shop.supply.service.SupplyDisposalService.Disposed dispose(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                                                          @RequestPart("disposal") com.shop.supply.service.SupplyDisposalService.Disposal b,
                                                                          @RequestPart("evidence") org.springframework.web.multipart.MultipartFile evidence) throws java.io.IOException {
        scope(p, id);
        var r = disposals.dispose(id, b, evidence.getBytes());
        workLog.done(p, req, MENU, "INV_SUPPLY_STOCK", id, "운영자재 폐기", Map.of("처분", r.disposalNo(), "수량", b.qty()));
        return r;
    }

    @GetMapping("/supply-stocks/{id}/ledgers")
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> ledgers(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestParam(required = false) Long before) {
        scope(p, id);
        return stocks.ledgers(id, before);
    }

    @PostMapping("/supply-stocks/{id}/ledgers/{ledgerId}/correction")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @PathVariable long ledgerId, @Valid @RequestBody Correction b) {
        scope(p, id);
        Long repost = stocks.correct(id, ledgerId, b.qty(), b.reason());
        workLog.done(p, req, MENU, "INV_SUPPLY_STOCK", id, "운영자재 원장 정정", Map.of("원장ID", ledgerId, "수량", b.qty()));
        return repost == null ? Map.of() : Map.of("supplyLedgerId", repost);
    }

    private Map<String, Object> item(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, MENU, "SCM_SUPPLY_ITEM", id, work, more);
        return items.item(id);
    }

    private void scope(AdminPrincipal p, long id) { authz.requireWarehouses(p.adminUserId(), List.of(stocks.warehouseOf(id))); }
}
