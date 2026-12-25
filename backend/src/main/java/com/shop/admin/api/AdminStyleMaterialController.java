package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.api.PdfDownload;
import com.shop.product.service.FunctionalClaimService;
import com.shop.product.service.StyleAdminService;
import com.shop.product.service.StyleFabricService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/** 상품의 원단과 기능성 표시 (PC-401 A). 담당 브랜드 안에서만. 확인과 승인은 적은 사람이 아닌 승인 권한자 */
@RestController
@RequestMapping("/api/admin/styles/{styleId}")
public class AdminStyleMaterialController {

    public record Version(Integer rowVersion) {}
    /** checks: 성적서와 견준 네 가지. 모두 true여야 하고, 승인하는 사람이 먼저 성적서를 열어야 한다 */
    public record Approve(Integer rowVersion, FunctionalClaimService.Checks checks) {}
    public record Reject(Integer rowVersion, String reason) {}
    public record Stop(Integer rowVersion, String reason, String detail) {}

    private final StyleFabricService fabrics;
    private final FunctionalClaimService claims;
    private final StyleAdminService styles;
    private final AdminAuthorization authz;

    public AdminStyleMaterialController(StyleFabricService fabrics, FunctionalClaimService claims, StyleAdminService styles, AdminAuthorization authz) {
        this.fabrics = fabrics;
        this.claims = claims;
        this.styles = styles;
        this.authz = authz;
    }

    private void scope(AdminPrincipal p, long styleId) {
        Long brand = styles.brandOfStyle(styleId);
        if (brand == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "스타일이 없습니다: " + styleId);
        authz.requireBrands(p.adminUserId(), List.of(brand));
    }

    // ---- 원단

    @GetMapping("/fabrics")
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public Map<String, Object> fabrics(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId) {
        scope(p, styleId);
        return fabrics.list(styleId);
    }

    /** 한 자리의 줄을 통째로 */
    @PutMapping("/fabrics")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> saveFabrics(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @RequestBody StyleFabricService.SaveInput b) {
        scope(p, styleId);
        fabrics.save(styleId, b, p.adminUserId());
        return fabrics.list(styleId);
    }

    /** stoppedClaims: 원단이 달라져 내린 기능성 표시. 다시 보이려면 새로 적어 승인받는다 */
    @PostMapping("/fabrics/verify")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public Map<String, Object> verifyFabrics(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @RequestBody StyleFabricService.VerifyInput b) {
        scope(p, styleId);
        List<Long> stopped = fabrics.verify(styleId, b, p.adminUserId());
        Map<String, Object> x = fabrics.list(styleId);
        x.put("stoppedClaims", stopped);
        return x;
    }

    @PostMapping("/fabrics/end")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public Map<String, Object> endFabrics(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @RequestBody StyleFabricService.VerifyInput b) {
        scope(p, styleId);
        fabrics.end(styleId, b, p.adminUserId());
        return fabrics.list(styleId);
    }

    /** 완제품 시험성적서. 돌려준 path를 저장할 때 finishedEvidence로 보낸다 */
    @PostMapping("/fabrics/evidence")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> uploadEvidence(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @RequestPart MultipartFile file) {
        scope(p, styleId);
        return Map.of("path", fabrics.upload(styleId, file));
    }

    @GetMapping("/fabrics/{id}/evidence")
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public ResponseEntity<byte[]> evidence(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @PathVariable long id) {
        scope(p, styleId);
        return PdfDownload.of(fabrics.evidence(styleId, id), "style-fabric-" + id + ".pdf");
    }

    // ---- 기능성 표시

    @GetMapping("/claims")
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public Map<String, Object> claims(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId) {
        scope(p, styleId);
        return claims.list(styleId, p.adminUserId());
    }

    /** 돌려준 path를 적거나 고칠 때 report로 보낸다 */
    @PostMapping("/claims/reports")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> uploadReport(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @RequestPart MultipartFile file) {
        scope(p, styleId);
        return Map.of("path", claims.upload(styleId, file));
    }

    @GetMapping("/claims/{id}/report")
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public ResponseEntity<byte[]> report(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @PathVariable long id) {
        scope(p, styleId);
        return PdfDownload.of(claims.report(styleId, id, p.adminUserId()), "test-report-" + id + ".pdf");
    }

    @PostMapping("/claims")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createClaim(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @RequestBody FunctionalClaimService.Input b) {
        scope(p, styleId);
        claims.create(styleId, b, p.adminUserId());
        return claims.list(styleId, p.adminUserId());
    }

    @PutMapping("/claims/{id}")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> updateClaim(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @PathVariable long id, @RequestBody FunctionalClaimService.Input b) {
        scope(p, styleId);
        claims.update(styleId, id, b, p.adminUserId());
        return claims.list(styleId, p.adminUserId());
    }

    @DeleteMapping("/claims/{id}")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> deleteClaim(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @PathVariable long id, @RequestParam Integer rowVersion) {
        scope(p, styleId);
        claims.delete(styleId, id, rowVersion, p.adminUserId());
        return claims.list(styleId, p.adminUserId());
    }

    @PostMapping("/claims/{id}/review-request")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> requestReview(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @PathVariable long id, @RequestBody Version b) {
        scope(p, styleId);
        claims.requestReview(styleId, id, b.rowVersion(), p.adminUserId());
        return claims.list(styleId, p.adminUserId());
    }

    @PostMapping("/claims/{id}/approve")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public Map<String, Object> approve(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @PathVariable long id, @RequestBody Approve b) {
        scope(p, styleId);
        claims.approve(styleId, id, b.rowVersion(), b.checks(), p.adminUserId());
        return claims.list(styleId, p.adminUserId());
    }

    @PostMapping("/claims/{id}/reject")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public Map<String, Object> reject(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @PathVariable long id, @RequestBody Reject b) {
        scope(p, styleId);
        claims.reject(styleId, id, b.rowVersion(), b.reason(), p.adminUserId());
        return claims.list(styleId, p.adminUserId());
    }

    /** 근거가 모자란 표시를 급히 내리는 일이라 승인 권한을 기다리지 않는다 */
    @PostMapping("/claims/{id}/stop")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> stop(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @PathVariable long id, @RequestBody Stop b) {
        scope(p, styleId);
        claims.stopByAdmin(styleId, id, b.rowVersion(), b.reason(), b.detail(), p.adminUserId());
        return claims.list(styleId, p.adminUserId());
    }
}
