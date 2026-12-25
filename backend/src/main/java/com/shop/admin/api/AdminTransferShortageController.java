package com.shop.admin.api;

import com.shop.admin.query.AdminStockMoveQueryService;
import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.inventory.service.StockTransferService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 창고 이동에서 모자란 물건 때문에 주문을 취소할지 정하는 API (대기-58 B, 이동불량 B, STB-109). 권한 (ORD_ORDER, READ·WRITE).
 * 물류 담당은 도착과 불량만 적고(AdminStockTransferController), 취소는 주문 담당이 여기서 확정한다. 도착을 적은 관리자는 확정하지 못한다.
 * 개인정보를 읽지 않아 조회 사유와 접속 기록이 없다.
 */
@RestController
@RequestMapping("/api/admin/orders/transfer-shortages")
public class AdminTransferShortageController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** cancelQty는 화면에서 본 취소 수량. closing이면 나머지가 더 오지 않는다고 본다 */
    public record ConfirmRequest(@Min(0) int cancelQty, Boolean closing, String reason) {}

    private final StockTransferService transfers;
    private final AdminStockMoveQueryService queries;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminTransferShortageController(StockTransferService transfers, AdminStockMoveQueryService queries, ActionLogWriter actionLog, Clock clock) {
        this.transfers = transfers;
        this.queries = queries;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping
    @AdminPermission(menu = "ORD_ORDER", action = "READ")
    public AdminStockMoveQueryService.Page list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return queries.shortages(page, size);
    }

    @GetMapping("/{inboundPlanId}")
    @AdminPermission(menu = "ORD_ORDER", action = "READ")
    public Map<String, Object> preview(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long inboundPlanId, @RequestParam(defaultValue = "false") boolean closing) {
        return queries.shortage(inboundPlanId, transfers.previewShortage(inboundPlanId, closing), transfers::shipDueDates, transfers.confirmBlockedReason(inboundPlanId, p.adminUserId()));
    }

    @PostMapping("/{inboundPlanId}/confirm")
    @AdminPermission(menu = "ORD_ORDER", action = "WRITE")
    public StockTransferService.ShortageResult confirm(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long inboundPlanId,
                                                       @Valid @RequestBody ConfirmRequest b) {
        boolean closing = Boolean.TRUE.equals(b.closing());
        StockTransferService.ShortageResult r = transfers.confirmShortage(inboundPlanId, b.cancelQty(), closing, b.reason());
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", "창고 이동 부족분 취소 확정");
        ref.put("취소수량", b.cancelQty());
        ref.put("더오지않음", closing);
        ref.put("사유", b.reason().strip());
        actionLog.write(p.adminUserId(), "APPROVE", "ORD_ORDER", req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS), "INV_INBOUND_PLAN", inboundPlanId);
        return r;
    }
}
