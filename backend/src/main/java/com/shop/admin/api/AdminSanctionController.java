package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.sanction.SanctionGuard;
import com.shop.member.sanction.SanctionRow;
import com.shop.member.sanction.SanctionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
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
 * 회원 제재 (2차 회원, C-314 A, C-315 A). 메뉴 MBR_SANCTION.
 * 고객 응대가 걸고 요청하며 최고 관리자가 승인한다. 요청한 사람은 누구든 승인하지 못한다 (AD-58 고친 A, 권한 행 V67).
 */
@RestController
public class AdminSanctionController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final SanctionService service;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminSanctionController(SanctionService service, ActionLogWriter actionLog, Clock clock) {
        this.service = service;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    public record VersionRequest(@NotNull Long rowVersion) {}
    public record RejectRequest(String reason, @NotNull Long rowVersion) {}
    public record ReleaseRequest(String reasonCd, String reasonDesc, @NotNull Long rowVersion) {}

    @GetMapping("/api/admin/sanctions")
    @AdminPermission(menu = "MBR_SANCTION", action = "READ")
    public SanctionService.Page list(@RequestParam(required = false) String status, @RequestParam(required = false) String type,
                                     @RequestParam(defaultValue = "false") boolean releaseRequested, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.list(status, type, releaseRequested, page, size);
    }

    @GetMapping("/api/admin/members/{memberNo}/sanctions")
    @AdminPermission(menu = "MBR_SANCTION", action = "READ")
    public List<SanctionRow> ofMember(@PathVariable String memberNo) { return service.ofMember(memberNo); }

    /** 전체 정지와 무기한 제한은 승인 대기로, 나머지는 바로 적용된다 */
    @PostMapping("/api/admin/members/{memberNo}/sanctions")
    @AdminPermission(menu = "MBR_SANCTION", action = "WRITE")
    public ResponseEntity<SanctionService.Result> request(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String memberNo,
                                                          @RequestBody SanctionService.Request b) {
        if (SanctionGuard.CONNECTED.stream().noneMatch(t -> t.name().equals(b.type())))
            throw new BusinessException(ErrorCode.SANCTION_INPUT_INVALID, "지금은 주문, 결제, 전체 이용만 제한할 수 있습니다.");
        SanctionService.Result r = service.request(memberNo, b, p.adminUserId());
        log(p, req, r.sanctionId(), b.previousId() == null ? "제재 걸기" : "제재 바꾸기", null);
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    @PostMapping("/api/admin/sanctions/{id}/approve")
    @AdminPermission(menu = "MBR_SANCTION", action = "APPROVE")
    public SanctionService.Result approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody VersionRequest b) {
        SanctionService.Result r = service.approve(id, b.rowVersion(), p.adminUserId());
        log(p, req, id, "제재 승인", null);
        return r;
    }

    @PostMapping("/api/admin/sanctions/{id}/reject")
    @AdminPermission(menu = "MBR_SANCTION", action = "APPROVE")
    public SanctionService.Result reject(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody RejectRequest b) {
        if (b.reason() == null || b.reason().isBlank() || b.reason().strip().length() > 167) throw new BusinessException(ErrorCode.SANCTION_INPUT_INVALID, "반려하는 까닭을 적어 주세요(167자까지).");
        SanctionService.Result r = service.reject(id, b.rowVersion());
        log(p, req, id, "제재 반려", b.reason());
        return r;
    }

    @PostMapping("/api/admin/sanctions/{id}/release")
    @AdminPermission(menu = "MBR_SANCTION", action = "WRITE")
    public SanctionService.Result release(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ReleaseRequest b) {
        SanctionService.Result r = service.release(id, b.reasonCd(), b.reasonDesc(), b.rowVersion());
        log(p, req, id, "제재 풀기", b.reasonCd());
        return r;
    }

    /** 전체 정지와 무기한 제한을 풀어 달라는 요청. 다른 관리자가 승인해야 풀린다 (AD-58 고친 A, C-325 A) */
    @PostMapping("/api/admin/sanctions/{id}/release-request")
    @AdminPermission(menu = "MBR_SANCTION", action = "WRITE")
    public SanctionService.Result requestRelease(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ReleaseRequest b) {
        SanctionService.Result r = service.requestRelease(id, b.reasonCd(), b.reasonDesc(), b.rowVersion(), p.adminUserId());
        log(p, req, id, "제재 해제 요청", b.reasonCd());
        return r;
    }

    @PostMapping("/api/admin/sanctions/{id}/release-approve")
    @AdminPermission(menu = "MBR_SANCTION", action = "APPROVE")
    public SanctionService.Result approveRelease(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody VersionRequest b) {
        SanctionService.Result r = service.approveRelease(id, b.rowVersion(), p.adminUserId());
        log(p, req, id, "제재 해제 승인", null);
        return r;
    }

    @PostMapping("/api/admin/sanctions/{id}/release-reject")
    @AdminPermission(menu = "MBR_SANCTION", action = "APPROVE")
    public SanctionService.Result rejectRelease(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody RejectRequest b) {
        SanctionService.Result r = service.rejectRelease(id, b.reason(), b.rowVersion());
        log(p, req, id, "제재 해제 거절", b.reason());
        return r;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, long id, String work, String reason) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", work);
        if (reason != null) ref.put("사유", reason.strip());
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", "MBR_SANCTION", req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), "MBR_SANCTION", id);
    }
}
