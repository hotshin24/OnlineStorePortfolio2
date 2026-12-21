package com.shop.admin.api;

import com.shop.admin.domain.AdminRoleRows.PermissionRow;
import com.shop.admin.domain.AdminRoleRows.RoleRow;
import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminRoleService;
import com.shop.admin.service.AdminRoleService.PermissionsSaved;
import com.shop.admin.service.AdminRoleService.Review;
import com.shop.admin.service.AdminRoleService.RoleDetail;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 역할·권한과 접근 권한 정기 점검 API 10개 (관리자 AD-12 A·AD-19 A·AD-25 A, 구현 IM-448 A).
 * 역할 조회·점검 대상 조회는 (SYS_ADMIN_ROLE, READ), 역할 만들기·수정·사용 중지·재개·권한 표 저장은 (SYS_ADMIN_ROLE, WRITE),
 * 점검 완료는 개인정보 보호 담당이 가진 (SYS_PII_ACCESS_LOG, WRITE) (구현 IM-447 A, 점검자와 피점검자를 나눔 AD-41 A).
 */
@RestController
@RequestMapping("/api/admin")
public class AdminRoleController {

    public record CreateBody(String roleCd, String roleNm, String roleDesc, String reasonCd, String reasonCn) {}

    public record InfoBody(String roleNm, String roleDesc) {}

    public record ReasonBody(String reasonCd, String reasonCn) {}

    public record PermissionsBody(List<Long> permissionIds, String reasonCd, String reasonCn) {}

    public record ReviewBody(String memoCn) {}

    private final AdminRoleService roles;
    private final ActionLogWriter actionLog;
    private final Clock clock;
    private final com.shop.admin.AdminPolicy policy;

    public AdminRoleController(AdminRoleService roles, ActionLogWriter actionLog, Clock clock, com.shop.admin.AdminPolicy policy) {
        this.policy = policy;
        this.roles = roles;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping("/admin-roles")
    @AdminPermission(menu = "SYS_ADMIN_ROLE", action = "READ")
    public List<RoleRow> list() {
        return roles.roles();
    }

    @GetMapping("/admin-roles/{adminRoleId}")
    @AdminPermission(menu = "SYS_ADMIN_ROLE", action = "READ")
    public RoleDetail detail(@PathVariable long adminRoleId) {
        return roles.role(adminRoleId);
    }

    @GetMapping("/admin-permissions")
    @AdminPermission(menu = "SYS_ADMIN_ROLE", action = "READ")
    public List<PermissionRow> permissions() {
        return roles.permissions();
    }

    @PostMapping("/admin-roles")
    @AdminPermission(menu = "SYS_ADMIN_ROLE", action = "WRITE")
    public ResponseEntity<RoleRow> create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody CreateBody b) {
        return ResponseEntity.status(HttpStatus.CREATED).body(roles.create(p.adminUserId(), b.roleCd(), b.roleNm(), b.roleDesc(), b.reasonCd(), b.reasonCn()));
    }

    /** 이름·설명 수정: 작업 로그 UPDATE (바뀐 항목 이름, 구현 IM-445 A) */
    @PutMapping("/admin-roles/{adminRoleId}")
    @AdminPermission(menu = "SYS_ADMIN_ROLE", action = "WRITE")
    public RoleDetail update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminRoleId, @RequestBody InfoBody b, HttpServletRequest req) {
        List<String> changed = roles.updateInfo(adminRoleId, b.roleNm(), b.roleDesc());
        actionLog.write(p.adminUserId(), "UPDATE", "SYS_ADMIN_ROLE", req.getRemoteAddr(),
                "{\"changedItems\": [" + String.join(", ", changed.stream().map(x -> "\"" + x + "\"").toList()) + "]}", now(), "SYS_ADMIN_ROLE", adminRoleId);
        return roles.role(adminRoleId);
    }

    @PostMapping("/admin-roles/{adminRoleId}/stop")
    @AdminPermission(menu = "SYS_ADMIN_ROLE", action = "WRITE")
    public RoleRow stop(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminRoleId, @RequestBody ReasonBody b) {
        return roles.stop(p.adminUserId(), adminRoleId, b.reasonCd(), b.reasonCn());
    }

    /** 재개: 권한 변경 이력 ROLE_RESUMED (관리자 AD-52 A, 전에는 작업 로그 STATUS_CHANGE IM-445 A). 본문은 없어도 됨 */
    @PostMapping("/admin-roles/{adminRoleId}/resume")
    @AdminPermission(menu = "SYS_ADMIN_ROLE", action = "WRITE")
    public RoleRow resume(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminRoleId, @RequestBody(required = false) ReasonBody b) {
        return roles.resume(p.adminUserId(), adminRoleId, b == null ? null : b.reasonCd(), b == null ? null : b.reasonCn());
    }

    @PutMapping("/admin-roles/{adminRoleId}/permissions")
    @AdminPermission(menu = "SYS_ADMIN_ROLE", action = "WRITE")
    public PermissionsSaved savePermissions(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminRoleId, @RequestBody PermissionsBody b) {
        return roles.savePermissions(p.adminUserId(), adminRoleId, b.permissionIds(), b.reasonCd(), b.reasonCn());
    }

    @GetMapping("/permission-review")
    @AdminPermission(menu = "SYS_ADMIN_ROLE", action = "READ")
    public Review review() {
        return roles.review();
    }

    /** 점검 완료: 관리자 작업 로그 PERMISSION_REVIEW 1행, 대상 없음 (AD-25 A, 구현 IM-447 A) */
    @PostMapping("/permission-review/complete")
    @AdminPermission(menu = "SYS_PII_ACCESS_LOG", action = "WRITE")
    public ResponseEntity<Map<String, Object>> complete(@AuthenticationPrincipal AdminPrincipal p, @RequestBody(required = false) ReviewBody b,
                                                        HttpServletRequest req) {
        Review r = roles.review();
        String memo = b == null || b.memoCn() == null || b.memoCn().isBlank() ? null : b.memoCn().trim();
        if (memo != null && memo.length() > 500) memo = memo.substring(0, 500);
        LocalDateTime at = now();
        String json = "{\"targetCnt\": " + r.targets().size() + ", \"adminCnt\": " + r.adminCnt() + ", \"piiHolderCnt\": " + r.piiHolderCnt()
                + ", \"isolationHolderCnt\": " + r.isolationHolderCnt() + ", \"memo\": " + (memo == null ? "null" : "\"" + memo.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"") + "}";
        actionLog.write(p.adminUserId(), "PERMISSION_REVIEW", "SYS_ADMIN_ROLE", req.getRemoteAddr(), json, at);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("reviewedAt", at, "targetCnt", r.targets().size(),
                "nextDueDt", at.toLocalDate().plusMonths(policy.permissionReviewCycleMonths())));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }
}
