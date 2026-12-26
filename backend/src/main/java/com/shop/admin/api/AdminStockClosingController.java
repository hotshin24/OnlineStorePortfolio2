package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.closing.ClosingMapper.Row;
import com.shop.closing.ClosingService;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 재고 월 마감 (AD-63 A). 가마감과 마감은 WRITE, 마감 수정(다시 열기)의 승인은 APPROVE이고 요청한 관리자는 승인하지 못한다.
 * 회사 전체의 재고를 묶는 일이라 창고 하나만 맡은 관리자는 볼 수만 있다.
 * <p>결산 확정은 C33-022에 따라 기존 APPROVE 권한으로 연다. 별도 권한명(NS-131)은 확정 대기다.</p>
 */
@RestController
@RequestMapping("/api/admin/stock-closings")
public class AdminStockClosingController {

    private static final String MENU = "INV_MONTHLY_CLOSING", TABLE = "INV_MONTHLY_CLOSING";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyyMM");

    private final ClosingService service;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminStockClosingController(ClosingService service, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.service = service;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    public record CloseRequest(String note) {}
    /** @param requestedByAdminUserId 다시 열기를 요청한 관리자. 승인하는 관리자가 적는다 */
    public record RevisionRequest(Long requestedByAdminUserId, String reason) {}

    @GetMapping
    @AdminPermission(menu = MENU, action = "READ")
    public List<Row> months() { return service.months(); }

    /** 마감하기 전에 볼 대사 */
    @GetMapping("/{ym}/reconciliation")
    @AdminPermission(menu = MENU, action = "READ")
    public ClosingService.Reconciliation reconciliation(@PathVariable String ym) { return service.reconcile(parse(ym)); }

    @PostMapping("/{ym}/pre-close")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Row preClose(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String ym) {
        requireAllWarehouses(p.adminUserId());
        return logged(p, req, service.preClose(parse(ym), p.adminUserId()), "가마감", null, null);
    }

    @PostMapping("/{ym}/pre-close/cancel")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Row cancelPreClose(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String ym) {
        requireAllWarehouses(p.adminUserId());
        return logged(p, req, service.cancelPreClose(parse(ym), p.adminUserId()), "가마감 취소", null, null);
    }

    @PostMapping("/{ym}/close")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Row close(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String ym, @RequestBody CloseRequest b) {
        requireAllWarehouses(p.adminUserId());
        return logged(p, req, service.close(parse(ym), b.note(), p.adminUserId()), "마감", b.note(), null);
    }

    @PostMapping("/{ym}/revision")
    @AdminPermission(menu = MENU, action = "APPROVE")
    public Row allowRevision(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String ym, @RequestBody RevisionRequest b) {
        requireAllWarehouses(p.adminUserId());
        if (b.requestedByAdminUserId() == null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "다시 열기를 요청한 관리자를 적어 주세요.");
        if (!authz.permissions(b.requestedByAdminUserId()).contains(MENU + ":WRITE") || !authz.warehouseScopes(b.requestedByAdminUserId()).contains(-1L))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "요청한 관리자에게 월 마감 권한이 없습니다.");
        return logged(p, req, service.allowRevision(parse(ym), b.reason(), b.requestedByAdminUserId(), p.adminUserId()), "마감 수정 승인", b.reason(), b.requestedByAdminUserId());
    }

    @PostMapping("/{ym}/finalize")
    @AdminPermission(menu = MENU, action = "APPROVE")
    public Row finalizeMonth(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String ym) {
        requireAllWarehouses(p.adminUserId());
        return logged(p, req, service.finalizeMonth(parse(ym), p.adminUserId()), "결산 확정", null, null);
    }

    private void requireAllWarehouses(long adminId) {
        if (!authz.warehouseScopes(adminId).contains(-1L)) throw new BusinessException(ErrorCode.ADMIN_SCOPE_DENIED, "모든 창고를 맡은 관리자만 할 수 있습니다.");
    }

    private Row logged(AdminPrincipal p, HttpServletRequest req, Row r, String work, String reason, Long requester) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", work);
        ref.put("연월", r.closingYm);
        if (reason != null) ref.put("사유", reason);
        if (requester != null) ref.put("요청 관리자", requester);
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", MENU, req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS), TABLE, r.monthlyClosingId);
        return r;
    }

    private static YearMonth parse(String ym) {
        try {
            return YearMonth.parse(ym, YM);
        } catch (DateTimeException e) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "연월은 202612처럼 적어 주세요.");
        }
    }
}
