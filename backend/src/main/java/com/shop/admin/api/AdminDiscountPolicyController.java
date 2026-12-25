package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.promotion.mapper.PromotionMapper.PolicySearch;
import com.shop.promotion.service.CouponIssueService;
import com.shop.promotion.service.CouponIssueService.Granted;
import com.shop.promotion.service.DiscountPolicyService;
import com.shop.promotion.service.DiscountPolicyService.Checked;
import com.shop.promotion.service.DiscountPolicyService.AdminDetail;
import com.shop.promotion.service.DiscountPolicyService.Detail;
import com.shop.promotion.service.DiscountPolicyService.Page;
import com.shop.promotion.service.DiscountPolicyService.PolicyInput;
import com.shop.promotion.service.DiscountPolicyService.Stopped;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 관리자 쿠폰 할인 정책 API. MD가 등록하고 가격 결재 역할이 결재하며 고객 응대는 조회만 한다 (AD-59 A).
 * 권한 행은 시드(15번)가 넣는다. 그 행이 없는 DB에서는 최고 관리자를 포함해 모두 403이다.
 */
@RestController
@RequestMapping("/api/admin/discount-policies")
public class AdminDiscountPolicyController {

    private final DiscountPolicyService service;
    private final CouponIssueService issue;
    private final AdminAuthorization authz;

    public AdminDiscountPolicyController(DiscountPolicyService service, CouponIssueService issue, AdminAuthorization authz) {
        this.service = service;
        this.issue = issue;
        this.authz = authz;
    }

    public record UpdateRequest(@NotNull Long rowVer, @NotNull PolicyInput policy) {}

    public record ChangeRequest(@NotNull Long rowVer, @NotNull DiscountPolicyService.RunningInput policy) {}

    public record DecisionRequest(@NotNull Long rowVer, @Size(max = 334) String comment) {}

    /** 사유 코드와 설명 모두 필수 (PM-187 B) */
    public record RejectRequest(@NotNull Long rowVer, @NotBlank String reasonCd, @NotBlank @Size(max = 334) String comment) {}

    public record StopRequest(@NotNull Long rowVer, @NotBlank String reasonCd, @Size(max = 334) String detail, boolean revokeIssued) {}

    /** @param requestKey 화면이 만든 키. 같은 키로 다시 보내면 이미 받은 회원에게 또 주지 않는다 */
    public record GrantRequest(@NotNull UUID requestKey, @NotEmpty @Size(max = 100) List<@NotBlank String> memberNos, @NotBlank @Size(max = 167) String reason) {}

    @GetMapping
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "READ")
    public Page list(@RequestParam(required = false) String type, @RequestParam(required = false) String approvalStatus, @RequestParam(required = false) String displayStatus,
                     @RequestParam(required = false) String keyword, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                     @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return service.list(new PolicySearch(type, approvalStatus, displayStatus, keyword == null || keyword.isBlank() ? null : keyword.strip(),
                from == null ? null : from.atStartOfDay(), to == null ? null : to.plusDays(1).atStartOfDay()), page, size);
    }

    @GetMapping("/{policyNo}")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "READ")
    public AdminDetail detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String policyNo) {
        return view(p, service.detail(policyNo));
    }

    /** 저장 전 확인: 결재가 필요한지와 까닭, 최대 비용. 입력이 틀리면 저장할 때와 같은 오류 */
    @PostMapping("/check")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Checked check(@RequestBody PolicyInput body) {
        return service.check(body);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public AdminDetail create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody PolicyInput body, HttpServletRequest req) {
        return view(p, service.create(p.adminUserId(), body, req.getRemoteAddr()));
    }

    @PutMapping("/{policyNo}")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public AdminDetail update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String policyNo, @Valid @RequestBody UpdateRequest body, HttpServletRequest req) {
        return view(p, service.update(p.adminUserId(), policyNo, body.rowVer(), body.policy(), req.getRemoteAddr()));
    }

    /** 시작 뒤 수정. 결재가 필요한 변경은 409 DISCOUNT_POLICY_STATE */
    @PostMapping("/{policyNo}/change")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public AdminDetail change(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String policyNo, @Valid @RequestBody ChangeRequest body, HttpServletRequest req) {
        return view(p, service.change(p.adminUserId(), policyNo, body.rowVer(), body.policy(), req.getRemoteAddr()));
    }

    @PostMapping("/{policyNo}/approve")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "APPROVE")
    public AdminDetail approve(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String policyNo, @Valid @RequestBody DecisionRequest body, HttpServletRequest req) {
        return view(p, service.approve(p.adminUserId(), policyNo, body.rowVer(), body.comment(), req.getRemoteAddr()));
    }

    @PostMapping("/{policyNo}/reject")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "APPROVE")
    public AdminDetail reject(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String policyNo, @Valid @RequestBody RejectRequest body, HttpServletRequest req) {
        return view(p, service.reject(p.adminUserId(), policyNo, body.rowVer(), body.reasonCd(), body.comment(), req.getRemoteAddr()));
    }

    @PostMapping("/{policyNo}/revoke-request")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public AdminDetail revokeRequest(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String policyNo, @Valid @RequestBody DecisionRequest body, HttpServletRequest req) {
        return view(p, service.revokeRequest(p.adminUserId(), policyNo, body.rowVer(), req.getRemoteAddr()));
    }

    @PostMapping("/{policyNo}/stop")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Stopped stop(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String policyNo, @Valid @RequestBody StopRequest body, HttpServletRequest req) {
        // 이미 준 쿠폰까지 거두는 중지는 회수 권한도 있어야 한다 (AD-61 A)
        if (body.revokeIssued()) authz.requirePermission(p.adminUserId(), "PRM_MEMBER_COUPON", "APPROVE");
        return service.stop(p.adminUserId(), policyNo, body.rowVer(), body.reasonCd(), body.detail(), body.revokeIssued(), req.getRemoteAddr());
    }

    @PostMapping("/{policyNo}/grants")
    @AdminPermission(menu = "PRM_MEMBER_COUPON", action = "WRITE")
    public List<Granted> grant(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String policyNo, @Valid @RequestBody GrantRequest body, HttpServletRequest req) {
        return issue.grant(p.adminUserId(), policyNo, body.requestKey(), body.memberNos(), body.reason(), req.getRemoteAddr());
    }

    private AdminDetail view(AdminPrincipal p, Detail d) {
        return service.withActions(d, p.adminUserId(), authz.permissions(p.adminUserId()));
    }
}
