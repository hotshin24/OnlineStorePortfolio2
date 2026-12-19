package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.mapper.StockSetupMapper;
import com.shop.inventory.service.StockDefectService;
import com.shop.inventory.service.StockDefectService.Kind;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * 불량 전환·해제·정정 관리자 API (구현 IM-855 A·IM-856 A). 재고 쓰기 권한 (INV_STOCK, WRITE) + 담당 창고(403 ADMIN_SCOPE_DENIED), 승인 없음, 작업 로그를 남긴다.
 * 전환·해제는 머리글 Idempotency-Key(UUID)가 필요하고 새 처리는 201, 같은 키 재요청은 200이다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminStockDefectController {

    private static final String MENU = "INV_STOCK";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final StockDefectService defects;
    private final StockSetupMapper stocks;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminStockDefectController(StockDefectService defects, StockSetupMapper stocks, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.defects = defects;
        this.stocks = stocks;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    public record TransferRequest(int qty, String defectReasonCd, String reasonNoteCn) {}

    public record ReleaseRequest(int qty, String reasonNoteCn) {}

    public record CorrectionRequest(int qty, String reasonNoteCn) {}

    /** 정상 → 불량 */
    @PostMapping("/stocks/{stockId}/defect-transfers")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<StockDefectService.Result> transfer(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long stockId,
                                                              @RequestHeader(value = "Idempotency-Key", required = false) String key, @RequestBody TransferRequest b) {
        return move(p, req, Kind.DEFECT_TRANSFER, stockId, b.qty(), b.defectReasonCd(), b.reasonNoteCn(), key);
    }

    /** 불량 → 정상 (재검수로 판정을 되돌림) */
    @PostMapping("/stocks/{stockId}/defect-releases")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<StockDefectService.Result> release(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long stockId,
                                                             @RequestHeader(value = "Idempotency-Key", required = false) String key, @RequestBody ReleaseRequest b) {
        return move(p, req, Kind.DEFECT_RELEASE, stockId, b.qty(), null, b.reasonNoteCn(), key);
    }

    /** 수량 정정. qty 0이면 그 처리를 취소 */
    @PostMapping("/stock-defects/{ledgerId}/correction")
    @AdminPermission(menu = MENU, action = "WRITE")
    public StockDefectService.Corrected correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long ledgerId, @RequestBody CorrectionRequest b) {
        authz.requireWarehouses(p.adminUserId(), List.of(defects.warehouseOf(ledgerId)));
        StockDefectService.Corrected c = defects.correct(ledgerId, b.qty(), b.reasonNoteCn());
        log(p, req, "UPDATE", "INV_STOCK_LEDGER", ledgerId, Map.of("작업", "불량 전환·해제 정정", "현재고 ID", c.stockId(), "전", c.beforeQty(), "후", c.afterQty()));
        return c;
    }

    private ResponseEntity<StockDefectService.Result> move(AdminPrincipal p, HttpServletRequest req, Kind kind, long stockId, int qty, String defectReasonCd,
                                                           String note, String key) {
        Long wh = stocks.findWarehouseOfStock(stockId);
        if (wh == null) throw new BusinessException(ErrorCode.STOCK_NOT_FOUND, "없는 현재고입니다: " + stockId);
        authz.requireWarehouses(p.adminUserId(), List.of(wh));
        StockDefectService.Result r = defects.move(kind, stockId, qty, defectReasonCd, note, key);
        if (!r.replayed()) log(p, req, "CREATE", "INV_STOCK", stockId, Map.of("작업", kind == Kind.DEFECT_TRANSFER ? "불량 전환" : "불량 해제", "수량", qty, "원장 ID", r.stockLedgerId()));
        return ResponseEntity.status(r.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(r);
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String table, long id, Map<String, Object> ref) {
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS), table, id);
    }
}
