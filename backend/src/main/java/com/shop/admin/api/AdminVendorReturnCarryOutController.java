package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.payable.service.VendorReturnService;
import com.shop.payable.service.VendorReturnService.LotOut;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 승인된 업체 반품을 물류가 내보낸다 (4차, WC-411 A, 2026-12-25 사용자 답). 메뉴 SCM_WAREHOUSE_WORK와 담당 창고만. 대금은 보이지 않는다 */
@RestController
@RequestMapping("/api/admin/vendor-return-carry-outs")
public class AdminVendorReturnCarryOutController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MENU = "SCM_WAREHOUSE_WORK";

    public record CarryOut(long rowVer, List<LotOut> lots) {}

    private final VendorReturnService returns;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminVendorReturnCarryOutController(VendorReturnService returns, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.returns = returns;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "READ")
    public List<Map<String, Object>> waiting(@AuthenticationPrincipal AdminPrincipal p) {
        List<Long> w = authz.warehouseScopes(p.adminUserId());
        return returns.carryOutWaiting(w.contains(-1L) ? null : w.isEmpty() ? List.of(0L) : w);
    }

    @GetMapping("/{returnNo}")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "READ")
    public Map<String, Object> view(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String returnNo) {
        authz.requireWarehouses(p.adminUserId(), List.of(returns.warehouseOf(returnNo)));
        return returns.carryOutView(returnNo);
    }

    /** carryOut: {rowVer, lots[{stockLotId, fromWarehouseLocationId, qty}]}, evidence: 인계 확인 PDF */
    @PostMapping("/{returnNo}")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public ResponseEntity<Map<String, Object>> carryOut(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String returnNo, @RequestPart("carryOut") CarryOut b,
                                                        @RequestPart("evidence") MultipartFile evidence) throws IOException {
        authz.requireWarehouses(p.adminUserId(), List.of(returns.warehouseOf(returnNo)));
        String no = returns.carryOut(p.adminUserId(), returnNo, b.rowVer(), b.lots(), evidence.getBytes());
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", MENU, req.getRemoteAddr(), JSON.writeValueAsString(Map.of("작업", "업체 반품 반출", "반품", returnNo, "처분", no)), LocalDateTime.now(clock));
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("disposalNo", no));
    }
}
