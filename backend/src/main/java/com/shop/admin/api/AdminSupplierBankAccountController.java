package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.service.SupplierBankAccountService;
import com.shop.payable.service.SupplierBankAccountService.AccountForm;
import com.shop.payable.service.SupplierBankAccountService.Verified;
import com.shop.payable.service.SupplierBankAccountService.VerifyForm;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 협력사 지급 계좌 관리자 API (4차, WC-428 C). 등록은 재무 담당(매입·지급 WRITE), 확인은 생산 담당(협력사 WRITE), 승인은 재무 승인자(매입·지급 APPROVE).
 * 세 동작은 다른 요청이고 관리자 번호는 로그인 정보에서만 읽는다. 계좌번호 원문을 돌려주는 API는 없다.
 */
@RestController
@RequestMapping("/api/admin/supplier-bank-accounts")
public class AdminSupplierBankAccountController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record Verify(long rowVer, VerifyForm verification) {}

    public record Ver(long rowVer) {}

    public record VerReason(long rowVer, String reason) {}

    private final SupplierBankAccountService accounts;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminSupplierBankAccountController(SupplierBankAccountService accounts, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.accounts = accounts;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "READ")
    public List<Map<String, Object>> list(@RequestParam(required = false) Long supplierVendorId, @RequestParam(required = false) String statusCd) { return accounts.list(supplierVendorId, statusCd); }

    /** 확인을 기다리는 계좌. 등록한 번호는 가린 값도 없다 */
    @GetMapping("/to-verify")
    @AdminPermission(menu = "SCM_SUPPLIER", action = "WRITE")
    public List<Map<String, Object>> toVerify() { return accounts.list(null, "REGISTERED"); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "WRITE")
    public Map<String, Object> register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody AccountForm b) {
        long id = accounts.register(p.adminUserId(), b);
        log(p, req, "SCM_SUPPLIER_PAYMENT", "CREATE", id, "계좌 등록");
        return Map.of("supplierBankAccountId", id);
    }

    @PostMapping("/{id}/verify")
    @AdminPermission(menu = "SCM_SUPPLIER", action = "WRITE")
    public Map<String, Object> verify(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Verify b) {
        Verified v = accounts.verify(p.adminUserId(), id, b.rowVer(), b.verification(), req.getRemoteAddr());
        if (!v.matched()) throw new BusinessException(ErrorCode.SUPPLIER_BANK_ACCOUNT_NUMBER_MISMATCH,   // 실패 기록은 이미 커밋됐다
                v.triesLeft() == 0 ? "번호가 다릅니다. 5번 틀려 이 계좌를 반려했습니다." : "번호가 다릅니다. " + v.triesLeft() + "번 더 틀리면 반려됩니다.", Map.of("triesLeft", v.triesLeft()));
        log(p, req, "SCM_SUPPLIER", "STATUS_CHANGE", id, "계좌 확인");
        return Map.of("supplierBankAccountId", id, "supplierBankAccountStatusCd", "VERIFIED");
    }

    @PostMapping("/{id}/approve")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "APPROVE")
    public Map<String, Object> approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Ver b) {
        accounts.approve(p.adminUserId(), id, b.rowVer());
        return done(p, req, id, "계좌 승인");
    }

    @PostMapping("/{id}/reject")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "APPROVE")
    public Map<String, Object> reject(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody VerReason b) {
        accounts.reject(id, b.rowVer(), b.reason());
        return done(p, req, id, "계좌 반려");
    }

    /** 멈추기는 재무 담당과 승인자 누구나 바로 */
    @PostMapping("/{id}/suspend")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "READ")
    public Map<String, Object> suspend(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody VerReason b) {
        if (!authz.permissions(p.adminUserId()).contains("SCM_SUPPLIER_PAYMENT:APPROVE")) authz.requirePermission(p.adminUserId(), "SCM_SUPPLIER_PAYMENT", "WRITE");
        accounts.suspend(id, b.rowVer(), b.reason());
        return done(p, req, id, "계좌 중지");
    }

    @PostMapping("/{id}/end")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "APPROVE")
    public Map<String, Object> end(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody VerReason b) {
        accounts.end(id, b.rowVer(), b.reason());
        return done(p, req, id, "계좌 종료");
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, long id, String what) {
        log(p, req, "SCM_SUPPLIER_PAYMENT", "STATUS_CHANGE", id, what);
        return accounts.detail(id);
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String menu, String type, long id, String what) {
        actionLog.write(p.adminUserId(), type, menu, req.getRemoteAddr(), JSON.writeValueAsString(Map.of("action", what)), LocalDateTime.now(clock), "SCM_SUPPLIER_BANK_ACCOUNT", id);
    }
}
