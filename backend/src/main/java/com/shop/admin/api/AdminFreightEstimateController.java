package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.importing.service.CargoQueryService;
import com.shop.landedcost.service.FreightEstimateService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 배의 운임 추정 (WC-454 조건부 A). 넣기와 거두기는 메뉴 SCM_IMPORT_COST의 WRITE와 담당 브랜드.
 * <p>승인은 같은 메뉴의 APPROVE이고 재무 승인자와 최고 관리자가 갖는다(WC-456 A). 권한 행은 27번의 V 파일로 온다. 행이 생기기 전에는 누구도 승인하지 못해 403이고, 추정이 원가에 들어가지 않는다.
 */
@RestController
@RequestMapping("/api/admin/cargo-shipments/{shipmentId}/freight-estimate")
public class AdminFreightEstimateController {

    private static final String MENU = "SCM_IMPORT_COST";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record Approval(String documentNo, BigDecimal pendingAmt) {}

    public record Reason(String reason) {}

    private final FreightEstimateService estimates;
    private final CargoQueryService queries;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminFreightEstimateController(FreightEstimateService estimates, CargoQueryService queries, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.estimates = estimates;
        this.queries = queries;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public Map<String, Object> view(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long shipmentId) { return estimates.view(shipmentId, p.adminUserId()); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> request(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long shipmentId, @RequestParam String landedCostTypeCd, @RequestParam String documentKind,
                                       @RequestParam String documentNo, @RequestParam BigDecimal freightAmt, @RequestPart(name = "document", required = false) MultipartFile document) throws IOException {
        authz.requireBrands(p.adminUserId(), queries.brandsOfShipment(shipmentId));
        Map<String, Object> r = estimates.request(p.adminUserId(), shipmentId, new FreightEstimateService.Form(landedCostTypeCd, documentKind, documentNo, freightAmt), document == null ? null : document.getBytes());
        log(p, req, "CREATE", shipmentId, "운임 추정 등록", documentNo, freightAmt, null);
        return r;
    }

    @PostMapping("/approve")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "APPROVE")
    public Map<String, Object> approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long shipmentId, @RequestBody Approval b) {
        BigDecimal amt = estimates.approve(p.adminUserId(), shipmentId, b.documentNo(), b.pendingAmt());
        log(p, req, "STATUS_CHANGE", shipmentId, "운임 추정 승인", b.documentNo(), amt, null);
        return Map.of("approvedAmt", amt);
    }

    @PostMapping("/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "APPROVE")
    public void reject(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long shipmentId, @RequestBody Reason b) {
        String why = why(b);
        log(p, req, "STATUS_CHANGE", shipmentId, "운임 추정 반려", null, estimates.remove(p.adminUserId(), shipmentId, true, why), why);
    }

    @PostMapping("/withdraw")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public void withdraw(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long shipmentId, @RequestBody Reason b) {
        authz.requireBrands(p.adminUserId(), queries.brandsOfShipment(shipmentId));
        String why = why(b);
        log(p, req, "STATUS_CHANGE", shipmentId, "운임 추정 거둠", null, estimates.remove(p.adminUserId(), shipmentId, false, why), why);
    }

    @GetMapping("/document")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public ResponseEntity<byte[]> document(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long shipmentId) {
        byte[] body = estimates.file(shipmentId);
        log(p, req, "DATA_EXPORT", shipmentId, "운임 추정 증빙 열람", null, null, null);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).header("Content-Disposition", "attachment; filename=\"freight_estimate_" + shipmentId + ".pdf\"")
                .header("X-Content-Type-Options", "nosniff").header("Cache-Control", "no-store").body(body);
    }

    private static String why(Reason b) {
        String s = b.reason() == null ? "" : b.reason().strip();
        if (s.isEmpty() || s.length() > 167) throw new com.shop.common.web.BusinessException(com.shop.common.web.ErrorCode.INVALID_REQUEST, "까닭은 1~167자입니다.");
        return s;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, long shipmentId, String what, String documentNo, BigDecimal amt, String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("작업", what);
        if (documentNo != null) m.put("문서번호", documentNo);
        if (amt != null) m.put("금액", amt);
        if (reason != null) m.put("까닭", reason);
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(m), LocalDateTime.now(clock), "SCM_CARGO_SHIPMENT", shipmentId);
    }
}
