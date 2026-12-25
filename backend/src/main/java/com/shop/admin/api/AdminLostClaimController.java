package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.order.service.LostClaimService;
import com.shop.order.service.LostClaimService.Detail;
import com.shop.order.service.LostClaimService.Page;
import com.shop.order.service.LostClaimService.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 오지 않은 반품 상품의 심사 (클레임 CL-220 A). 담당 창고의 회수만. 결정은 승인 권한이 있고 요청하지 않은 관리자만 */
@RestController
@RequestMapping("/api/admin/lost-claims")
public class AdminLostClaimController {

    /** @param opinion ACCEPT 고객의 말을 받아들임, REJECT 받아들이지 않음. rowVersion은 반품 신청의 행 버전 */
    public record ReviewRequest(String basis, String evidence, @NotNull @jakarta.validation.constraints.Pattern(regexp = "ACCEPT|REJECT") String opinion, @NotNull Long rowVersion) {}
    public record DecideRequest(String reason, @NotNull Long rowVersion) {}
    /** @param internalOpinion 관리자만 보는 심사 의견 @param customerReason 고객에게 그대로 가는 까닭 */
    public record RejectRequest(String internalOpinion, String customerReason, @NotNull Long rowVersion) {}
    public record ObjectionRequest(String content, @NotNull Long rowVersion) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final LostClaimService service;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminLostClaimController(LostClaimService service, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.service = service;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String stage, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        List<Long> s = authz.warehouseScopes(p.adminUserId());
        return service.list(stage, page, size, s.contains(-1L) ? null : s);
    }

    @GetMapping("/{claimItemId}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public Detail detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long claimItemId) {
        scope(p, claimItemId);
        return service.detail(claimItemId, p.adminUserId());
    }

    @PostMapping("/{claimItemId}/review-requests")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result request(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long claimItemId, @Valid @RequestBody ReviewRequest b) {
        scope(p, claimItemId);
        return log(p, req, "심사 요청", service.request(claimItemId, b.basis(), b.evidence(), b.opinion().equals("ACCEPT"), b.rowVersion()));
    }

    /** 회사가 저절로 먼저 환불하지 않게 멈추고 심사로 보낸다 (CL-234 A) */
    @PostMapping("/{claimItemId}/hold")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result hold(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long claimItemId, @Valid @RequestBody DecideRequest b) {
        scope(p, claimItemId);
        return log(p, req, "보류", service.hold(claimItemId, b.reason(), b.rowVersion()));
    }

    @PostMapping("/{claimItemId}/approve")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "APPROVE")
    public Result approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long claimItemId, @Valid @RequestBody DecideRequest b) {
        scope(p, claimItemId);
        return log(p, req, "승인", service.approve(claimItemId, b.reason(), b.rowVersion()));
    }

    @PostMapping("/{claimItemId}/reject")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "APPROVE")
    public Result reject(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long claimItemId, @Valid @RequestBody RejectRequest b) {
        scope(p, claimItemId);
        return log(p, req, "거절", service.reject(claimItemId, b.internalOpinion(), b.customerReason(), b.rowVersion()));
    }

    @PostMapping("/{claimItemId}/objections")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result object(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long claimItemId, @Valid @RequestBody ObjectionRequest b) {
        scope(p, claimItemId);
        return log(p, req, "이의 접수", service.object(claimItemId, b.content(), b.rowVersion()));
    }

    private void scope(AdminPrincipal p, long claimItemId) { authz.requireWarehouses(p.adminUserId(), List.of(service.warehouseOf(claimItemId))); }

    private Result log(AdminPrincipal p, HttpServletRequest req, String work, Result r) {
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", "DLV_SHIPMENT", req.getRemoteAddr(), JSON.writeValueAsString(Map.of("작업", "오지 않은 반품 상품 " + work)), LocalDateTime.now(clock), "CLM_CLAIM_ITEM", r.claimItemId());
        return r;
    }
}
