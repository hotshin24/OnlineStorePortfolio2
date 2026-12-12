package com.shop.admin.api;

import com.shop.admin.service.AdminAccountService;
import com.shop.admin.service.AdminAccountService.*;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 관리자 계정 관리 API 13개 (구현 결정 IM-211 A). 조회는 (SYS_ADMIN_USER, READ), 나머지는 (SYS_ADMIN_USER, WRITE) (IM-203 A).
 * 관리자 정지 해제는 최고 관리자 역할을 서비스가 따로 본다 (IM-204 A). 담당 범위 검사는 하지 않는다 (계정은 창고·브랜드 데이터가 아님).
 */
@RestController
@RequestMapping("/api/admin/admin-users")
public class AdminAccountController {

    private final AdminAccountService accounts;

    public AdminAccountController(AdminAccountService accounts) {
        this.accounts = accounts;
    }

    public record ReasonBody(String reasonCd, String reasonCn) {
        Reason reason() {
            return new Reason(reasonCd, reasonCn);
        }
    }

    public record CreateBody(String loginId, String employeeNo, String adminNm, String mobilePhone, String email,
                             List<RoleGrant> roles, List<ScopeGrant> scopes, String reasonCd, String reasonCn) {}

    public record RoleBody(Long roleId, LocalDateTime validFromAt, LocalDateTime validToAt, String reasonCd, String reasonCn) {}

    public record ScopeBody(String scopeTypeCd, String allTargetYn, Long warehouseId, Long brandId, LocalDateTime validFromAt,
                            LocalDateTime validToAt, String reasonCd, String reasonCn) {}

    public record RevokeBody(String revokeReasonCd, String reasonCd, String reasonCn) {}

    /** 유효 종료 일시를 비우면 기한 없음. 유효 시작은 바꿀 때만 */
    public record PeriodBody(LocalDateTime validFromAt, LocalDateTime validToAt, String reasonCd, String reasonCn) {}

    @GetMapping
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "READ")
    public List<Map<String, Object>> list(@RequestParam(required = false) String status, @RequestParam(required = false) String q,
                                          @RequestParam(required = false) Integer limit) {
        return accounts.list(status, q, limit);
    }

    @GetMapping("/{adminUserId}")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "READ")
    public Map<String, Object> detail(@PathVariable long adminUserId) {
        return accounts.detail(adminUserId);
    }

    @PostMapping
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    public ResponseEntity<Created> create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody CreateBody b) {
        Created c = accounts.create(p.adminUserId(), new CreateInput(b.loginId(), b.employeeNo(), b.adminNm(), b.mobilePhone(), b.email(),
                b.roles(), b.scopes(), b.reasonCd(), b.reasonCn()));
        return ResponseEntity.status(HttpStatus.CREATED).body(c);
    }

    @PostMapping("/{adminUserId}/roles")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    public ResponseEntity<Granted> grantRole(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, @RequestBody RoleBody b) {
        Granted g = accounts.grantRole(p.adminUserId(), adminUserId, new RoleGrant(b.roleId(), b.validFromAt(), b.validToAt()),
                new Reason(b.reasonCd(), b.reasonCn()));
        return ResponseEntity.status(HttpStatus.CREATED).body(g);
    }

    @PostMapping("/{adminUserId}/roles/{adminUserRoleId}/revoke")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    public Changed revokeRole(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, @PathVariable long adminUserRoleId,
                              @RequestBody RevokeBody b) {
        return accounts.revokeRole(p.adminUserId(), adminUserId, adminUserRoleId, b.revokeReasonCd(), new Reason(b.reasonCd(), b.reasonCn()));
    }

    @PutMapping("/{adminUserId}/roles/{adminUserRoleId}/period")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    public Granted changeRolePeriod(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, @PathVariable long adminUserRoleId,
                                    @RequestBody PeriodBody b) {
        return accounts.changeRolePeriod(p.adminUserId(), adminUserId, adminUserRoleId, b.validFromAt(), b.validToAt(),
                new Reason(b.reasonCd(), b.reasonCn()));
    }

    @PostMapping("/{adminUserId}/scopes")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    public ResponseEntity<Granted> grantScope(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, @RequestBody ScopeBody b) {
        Granted g = accounts.grantScope(p.adminUserId(), adminUserId,
                new ScopeGrant(b.scopeTypeCd(), b.allTargetYn(), b.warehouseId(), b.brandId(), b.validFromAt(), b.validToAt()),
                new Reason(b.reasonCd(), b.reasonCn()));
        return ResponseEntity.status(HttpStatus.CREATED).body(g);
    }

    @PostMapping("/{adminUserId}/scopes/{adminUserScopeId}/revoke")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    public Changed revokeScope(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, @PathVariable long adminUserScopeId,
                               @RequestBody RevokeBody b) {
        return accounts.revokeScope(p.adminUserId(), adminUserId, adminUserScopeId, b.revokeReasonCd(), new Reason(b.reasonCd(), b.reasonCn()));
    }

    @PutMapping("/{adminUserId}/scopes/{adminUserScopeId}/period")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    public Granted changeScopePeriod(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, @PathVariable long adminUserScopeId,
                                     @RequestBody PeriodBody b) {
        return accounts.changeScopePeriod(p.adminUserId(), adminUserId, adminUserScopeId, b.validFromAt(), b.validToAt(),
                new Reason(b.reasonCd(), b.reasonCn()));
    }

    @PostMapping("/{adminUserId}/suspend")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    public Changed suspend(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, @RequestBody ReasonBody b) {
        return accounts.suspend(p.adminUserId(), adminUserId, b.reason());
    }

    @PostMapping("/{adminUserId}/unlock")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    public Changed unlock(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, @RequestBody ReasonBody b) {
        return accounts.unlock(p.adminUserId(), adminUserId, b.reason());
    }

    @PostMapping("/{adminUserId}/password-reset")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    public Changed resetPassword(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, @RequestBody ReasonBody b) {
        return accounts.resetPassword(p.adminUserId(), adminUserId, b.reason());
    }

    @PostMapping("/{adminUserId}/retire")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    public Retired retire(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, @RequestBody(required = false) ReasonBody b) {
        return accounts.retire(p.adminUserId(), adminUserId, new Reason("RETIRED", b == null ? null : b.reasonCn()));
    }
}
