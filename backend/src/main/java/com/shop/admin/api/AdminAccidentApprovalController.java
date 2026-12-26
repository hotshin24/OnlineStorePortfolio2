package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.courier.domain.AccidentApprovalRow;
import com.shop.courier.service.AccidentApprovalQueryService;
import com.shop.courier.service.AccidentApprovalQueryService.Detail;
import com.shop.courier.service.AccidentApprovalQueryService.Page;
import com.shop.courier.service.AccidentApprovalQueryService.Search;
import com.shop.courier.service.AccidentApprovalService;
import com.shop.courier.service.AccidentApprovalService.Outcome;
import com.shop.courier.service.AccidentQueryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 배송 사고 승인 대기 목록과 결정 (배송 DC-281 A). 메뉴 DLV_SHIPMENT, 담당 창고의 박스만.
 * 승인과 반려는 APPROVE 권한이 필요하며 요청자는 결정하지 못한다. 금액 승인 다섯 유형은 과거 청구자도 제외한다. 최고 관리자도 같다.
 */
@RestController
@RequestMapping("/api/admin/accident-approvals")
public class AdminAccidentApprovalController {

    public record DecideRequest(String reason, @NotNull Long rowVersion) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AccidentApprovalService service;
    private final AccidentApprovalQueryService find;
    private final AccidentQueryService accidents;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminAccidentApprovalController(AccidentApprovalService service, AccidentApprovalQueryService find, AccidentQueryService accidents, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.service = service;
        this.find = find;
        this.accidents = accidents;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public Page list(@AuthenticationPrincipal AdminPrincipal p, Search s) { return find.list(s, scopes(p), p.adminUserId(), approver(p)); }

    @GetMapping("/pending-count")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public Map<String, Long> pendingCount(@AuthenticationPrincipal AdminPrincipal p) { return Map.of("pendingCnt", find.pendingCount(scopes(p))); }

    @GetMapping("/{id}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public Detail detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        scope(p, id);
        return find.detail(id, p.adminUserId(), approver(p));
    }

    /** 증빙은 승인 권한이 있는 사람과 요청한 본인만 연다. 연 것도 작업 로그에 남긴다 */
    @GetMapping("/{id}/evidence/{n}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public ResponseEntity<byte[]> evidence(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @PathVariable int n) {
        AccidentApprovalRow r = scope(p, id);
        if (r.requestedByAdminUserId != p.adminUserId() && !approver(p)) throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "증빙은 승인 권한이 있는 관리자와 요청한 관리자만 볼 수 있습니다.");
        var f = find.evidence(id, n);
        log(p, req, id, "증빙 열기 " + n, null);
        MediaType type = f.path().endsWith(".pdf") ? MediaType.APPLICATION_PDF : f.path().endsWith(".png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG;
        return ResponseEntity.ok().contentType(type).header("X-Content-Type-Options", "nosniff").header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"approval-" + id + "-" + n + f.path().substring(f.path().lastIndexOf('.')) + "\"").body(f.body());
    }

    /** 그사이 사고가 바뀌었으면 200에 statusCd = INVALIDATED와 까닭을 돌려준다 */
    @PostMapping("/{id}/approve")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "APPROVE")
    public Outcome approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody DecideRequest b) {
        scope(p, id);
        return done(p, req, "승인", b.reason(), service.approve(id, b.reason(), b.rowVersion()));
    }

    @PostMapping("/{id}/reject")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "APPROVE")
    public Outcome reject(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody DecideRequest b) {
        scope(p, id);
        return done(p, req, "반려", b.reason(), service.reject(id, b.reason(), b.rowVersion()));
    }

    @PostMapping("/{id}/withdraw")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Outcome withdraw(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody DecideRequest b) {
        scope(p, id);
        return done(p, req, "철회", b.reason(), service.withdraw(id, b.reason(), b.rowVersion()));
    }

    private boolean approver(AdminPrincipal p) { return authz.permissions(p.adminUserId()).contains("DLV_SHIPMENT:APPROVE"); }

    private List<Long> scopes(AdminPrincipal p) {
        List<Long> s = authz.warehouseScopes(p.adminUserId());
        return s.contains(-1L) ? null : s;
    }

    private AccidentApprovalRow scope(AdminPrincipal p, long id) {
        AccidentApprovalRow r = find.row(id);
        authz.requireWarehouses(p.adminUserId(), List.of(accidents.warehouseOfAccident(r.kind(), r.accidentId())));
        return r;
    }

    private Outcome done(AdminPrincipal p, HttpServletRequest req, String work, String reason, Outcome r) {
        log(p, req, r.approvalRequestId(), r.statusCd().equals("INVALIDATED") ? work + " → 무효" : work, r.statusCd().equals("INVALIDATED") ? r.reason() : reason);
        return r;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, long id, String work, String reason) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", "배송 사고 승인 요청 " + work);
        if (reason != null) ref.put("사유", reason.strip());
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", "DLV_SHIPMENT", req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), "DLV_ACCIDENT_APPROVAL_REQUEST", id);
    }
}
