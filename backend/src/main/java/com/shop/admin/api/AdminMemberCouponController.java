package com.shop.admin.api;

import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.PiiQuery;
import com.shop.promotion.domain.PromotionRows.AdminCouponHist;
import com.shop.promotion.service.MemberCouponAdminService;
import com.shop.promotion.service.MemberCouponAdminService.Page;
import com.shop.promotion.service.MemberCouponAdminService.Search;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** 관리자 회원 쿠폰: 목록, 이력, 한 장 회수. 어느 회원이 무엇을 가졌는지는 개인정보 조회라 사유 머리글과 접속 기록이 필요하다 */
@RestController
@RequestMapping("/api/admin/member-coupons")
public class AdminMemberCouponController {

    private final MemberCouponAdminService service;
    private final PiiAccessLogger accessLog;

    public AdminMemberCouponController(MemberCouponAdminService service, PiiAccessLogger accessLog) {
        this.service = service;
        this.accessLog = accessLog;
    }

    public record RevokeRequest(@NotNull Long rowVer, @NotBlank @Size(max = 334) String reason) {}

    @GetMapping
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "READ")
    @PiiQuery(type = "BULK_VIEW")
    public Page list(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestParam(required = false) String memberNo,
                     @RequestParam(required = false) String policyNo, @RequestParam(required = false) String statusCd, @RequestParam(required = false) String issueRouteCd,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                     @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        Page r = service.list(new Search(memberNo, policyNo, statusCd, issueRouteCd, from, to), page, size);
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", "PRM_DISCOUNT_POLICY", PiiAccessLogger.Subject.NONE, r.condition(), (int) r.totalCnt());
        return r;
    }

    @GetMapping("/{id}/history")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "READ")
    @PiiQuery(type = "VIEW")
    public List<AdminCouponHist> history(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        long memberId = service.memberId(id);
        List<AdminCouponHist> r = service.history(id);
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "VIEW", "PRM_DISCOUNT_POLICY", PiiAccessLogger.Subject.member(memberId), null, null);
        return r;
    }

    @PostMapping("/{id}/revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public void revoke(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody RevokeRequest body) {
        service.revoke(p.adminUserId(), id, body.rowVer(), body.reason(), req.getRemoteAddr());
    }
}
