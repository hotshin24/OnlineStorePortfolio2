package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.admin.service.AdminAuthorization;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.supply.service.SupplyStockService;
import com.shop.supply.service.SupplyTransferService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 운영자재 창고 이동 (재고 IC-603 A). 보냄과 취소는 보내는 창고 담당, 받음과 분실 정리는 받는 창고 담당 */
@RestController
@RequestMapping("/api/admin/supply-transfers")
public class AdminSupplyTransferController {

    private static final String MENU = "INV_STOCK";

    private final SupplyTransferService transfers;
    private final SupplyStockService stocks;
    private final AdminAuthorization authz;
    private final AdminWorkLog workLog;

    public AdminSupplyTransferController(SupplyTransferService transfers, SupplyStockService stocks, AdminAuthorization authz, AdminWorkLog workLog) {
        this.transfers = transfers;
        this.stocks = stocks;
        this.authz = authz;
        this.workLog = workLog;
    }

    public record Receive(@NotNull Integer qty, String note) {}

    public record Correction(@NotNull Integer qty, String reason) {}

    /** inTransitQty는 화면에서 본 이동 중 수량. 기준을 넘으면 승인 관리자가 요청 관리자를 지정해 부른다 */
    public record Loss(@NotNull Integer inTransitQty, String reason, Long requestedByAdminUserId) {}

    public record Reason(String reason) {}

    @GetMapping
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(defaultValue = "false") boolean openOnly) {
        List<Long> scopes = authz.warehouseScopes(p.adminUserId());
        return transfers.list(scopes.contains(-1L) ? null : scopes, openOnly);
    }

    @GetMapping("/{no}")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String no) {
        Map<String, Object> t = transfers.detail(no);
        List<Long> scopes = authz.warehouseScopes(p.adminUserId());
        if (!scopes.contains(-1L) && !scopes.contains(id(t, "fromWarehouseId"))) authz.requireWarehouses(p.adminUserId(), List.of(id(t, "toWarehouseId")));
        return t;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> send(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody SupplyTransferService.Send b) {
        authz.requireWarehouses(p.adminUserId(), List.of(stocks.warehouseOf(b.fromSupplyStockId())));
        return log(p, req, transfers.send(b), "운영자재 이동 보냄", Map.of("수량", b.qty()));
    }

    /** 도착. 머리글 Idempotency-Key(UUID): 새로 받으면 201, 같은 키를 다시 보내면 200 */
    @PostMapping("/{no}/arrivals")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<Map<String, Object>> receive(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no,
                                                       @RequestHeader(value = "Idempotency-Key", required = false) String key, @Valid @RequestBody Receive b) {
        scope(p, no, "toWarehouseId");
        SupplyTransferService.Received r = transfers.receive(no, b.qty(), uuid(key), b.note());
        if (r.replayed()) return ResponseEntity.ok(r.transfer());
        return ResponseEntity.status(HttpStatus.CREATED).body(log(p, req, r.transfer(), "운영자재 이동 받음", Map.of("수량", b.qty())));
    }

    @PostMapping("/{no}/arrivals/{ledgerId}/correction")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @PathVariable long ledgerId, @Valid @RequestBody Correction b) {
        scope(p, no, "toWarehouseId");
        return log(p, req, transfers.correct(no, ledgerId, b.qty(), b.reason()), "운영자재 이동 도착 정정", Map.of("원장ID", ledgerId, "수량", b.qty()));
    }

    @PostMapping("/{no}/loss")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> loss(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no,
                                    @RequestHeader(value = "Idempotency-Key", required = false) String key, @Valid @RequestBody Loss b) {
        scope(p, no, "toWarehouseId");
        if (b.requestedByAdminUserId() != null) authz.requirePermission(p.adminUserId(), MENU, "APPROVE");
        return log(p, req, transfers.settleLoss(no, b.inTransitQty(), b.reason(), b.requestedByAdminUserId(), uuid(key)), "운영자재 이동 분실 정리", Map.of("수량", b.inTransitQty()));
    }

    @PostMapping("/{no}/cancel")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> cancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @RequestBody Reason b) {
        scope(p, no, "fromWarehouseId");
        return log(p, req, transfers.cancel(no, b.reason()), "운영자재 이동 취소", Map.of());
    }

    private Map<String, Object> log(AdminPrincipal p, HttpServletRequest req, Map<String, Object> t, String work, Map<String, Object> more) {
        Map<String, Object> m = new java.util.LinkedHashMap<>(more);
        m.put("이동번호", t.get("stockTransferNo"));
        workLog.done(p, req, MENU, "INV_SUPPLY_STOCK", id(t, "fromSupplyStockId"), work, m);
        return t;
    }

    private void scope(AdminPrincipal p, String no, String side) { authz.requireWarehouses(p.adminUserId(), List.of(id(transfers.detail(no), side))); }

    private static long id(Map<String, Object> t, String key) { return ((Number) t.get(key)).longValue(); }

    private static String uuid(String key) {
        try {
            return UUID.fromString(key).toString();
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.SUPPLY_INPUT_INVALID, "머리글 Idempotency-Key에 UUID를 넣어 주세요.");
        }
    }
}
