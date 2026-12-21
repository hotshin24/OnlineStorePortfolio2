package com.shop.admin.api;

import com.shop.admin.service.AdminAccountService;
import com.shop.admin.service.AdminAccountService.*;
import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.PiiQuery;
import jakarta.servlet.http.HttpServletRequest;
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
    private final PiiAccessLogger accessLog;
    private final ActionLogWriter actionLog;
    private final java.time.Clock clock;

    public AdminAccountController(AdminAccountService accounts, PiiAccessLogger accessLog, ActionLogWriter actionLog, java.time.Clock clock) {
        this.accounts = accounts;
        this.accessLog = accessLog;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    /** 바꿀 것만 준다. 이메일 빈 문자열 = 지움 (AD-49 A, 구현 IM-443 A) */
    public record ContactBody(String mobilePhone, String email) {}

    public record ReasonBody(String reasonCd, String reasonCn) {
        Reason reason() {
            return new Reason(reasonCd, reasonCn);
        }
    }

    public record CreateBody(String loginId, String employeeNo, String adminNm, String mobilePhone, String email,
                             List<RoleGrant> roles, List<ScopeGrant> scopes, String reasonCd, String reasonCn) {}

    public record RoleBody(Long adminRoleId, LocalDateTime validFromAt, LocalDateTime validToAt, String reasonCd, String reasonCn) {}

    public record ScopeBody(String scopeTypeCd, String allTargetYn, Long warehouseId, Long brandId, LocalDateTime validFromAt,
                            LocalDateTime validToAt, String reasonCd, String reasonCn) {}

    public record RevokeBody(String revocationReasonCd, String reasonCd, String reasonCn) {}

    /** 유효 종료 일시를 비우면 기한 없음. 유효 시작은 바꿀 때만 */
    public record PeriodBody(LocalDateTime validFromAt, LocalDateTime validToAt, String reasonCd, String reasonCn) {}

    /** 목록: 접속 기록 대량 조회 1행(조건·건수), 사유는 SYSTEM_OPERATION 고정, 권한이 없으면 실패 행 (AD-48 A, 구현 IM-444 A) */
    @GetMapping
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "READ")
    @PiiQuery(type = "BULK_VIEW", fixedReason = "SYSTEM_OPERATION")
    public List<Map<String, Object>> list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String status,
                                          @RequestParam(required = false) String q, @RequestParam(required = false) Integer limit,
                                          HttpServletRequest req) {
        List<Map<String, Object>> rows = accounts.list(status, q, limit);
        String cond = "상태=" + (status == null ? "전체" : status) + ", 검색어=" + (q == null || q.isBlank() ? "없음" : q.trim().length() + "자")
                + ", 건수 상한=" + (limit == null ? 50 : limit);
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", "SYS_ADMIN_USER", PiiAccessLogger.Subject.NONE, cond, rows.size());
        return rows;
    }

    /** 발급·부여 고를 값: 사용 중 역할·창고·브랜드 (구현 IM-724 A). 개인정보 없음이라 접속 기록 없음 */
    @GetMapping("/options")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "READ")
    public Options options() {
        return accounts.options();
    }

    /** 상세: 접속 기록 조회 1행, 정보주체 ADMIN_SELF + 관리자 ID (AD-48 A, 구현 IM-444 A) */
    @GetMapping("/{adminUserId}")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "READ")
    @PiiQuery(type = "VIEW", fixedReason = "SYSTEM_OPERATION")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, HttpServletRequest req) {
        Map<String, Object> out = accounts.detail(adminUserId);
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "VIEW", "SYS_ADMIN_USER", PiiAccessLogger.Subject.admin(adminUserId), null, null);
        return out;
    }

    /** 연락처 변경 (AD-49 A, 구현 IM-443 A). 작업 로그 UPDATE 1행은 커밋 뒤, 바뀐 항목 이름만 */
    @PutMapping("/{adminUserId}/contact")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    @PiiQuery(type = "UPDATE", fixedReason = "SYSTEM_OPERATION")
    public ContactChanged contact(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, @RequestBody ContactBody b,
                                  HttpServletRequest req) {
        ContactChanged c = accounts.changeContact(p.adminUserId(), adminUserId, b.mobilePhone(), b.email());
        actionLog.write(p.adminUserId(), "UPDATE", "SYS_ADMIN_USER", req.getRemoteAddr(),
                "{\"changedItems\": [" + String.join(", ", c.changedItems().stream().map(x -> "\"" + x + "\"").toList()) + "], \"endedSessionCnt\": "
                        + c.endedSessionCnt() + "}", java.time.LocalDateTime.now(clock), "SYS_ADMIN_USER", adminUserId);
        // 개인정보 수정도 접속 기록에 남긴다. 사유는 묻지 않는다 (시스템 SY-9 A, 구현 IM-900 A)
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "UPDATE", "SYS_ADMIN_USER", PiiAccessLogger.Subject.admin(adminUserId), null, null);
        return c;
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
        Granted g = accounts.grantRole(p.adminUserId(), adminUserId, new RoleGrant(b.adminRoleId(), b.validFromAt(), b.validToAt()),
                new Reason(b.reasonCd(), b.reasonCn()));
        return ResponseEntity.status(HttpStatus.CREATED).body(g);
    }

    @PostMapping("/{adminUserId}/roles/{adminUserRoleId}/revoke")
    @AdminPermission(menu = "SYS_ADMIN_USER", action = "WRITE")
    public Changed revokeRole(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long adminUserId, @PathVariable long adminUserRoleId,
                              @RequestBody RevokeBody b) {
        return accounts.revokeRole(p.adminUserId(), adminUserId, adminUserRoleId, b.revocationReasonCd(), new Reason(b.reasonCd(), b.reasonCn()));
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
        return accounts.revokeScope(p.adminUserId(), adminUserId, adminUserScopeId, b.revocationReasonCd(), new Reason(b.reasonCd(), b.reasonCn()));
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
