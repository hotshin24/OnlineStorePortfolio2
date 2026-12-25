package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.settlement.AdjustmentRows.Input;
import com.shop.settlement.AdjustmentRows.Options;
import com.shop.settlement.AdjustmentRows.LedgerPage;
import com.shop.settlement.AdjustmentRows.Page;
import com.shop.settlement.AdjustmentRows.View;
import com.shop.settlement.AdjustmentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

/** 손실·조정 요청 관리자 API (IM-1603 A). 재무 담당이 올리고 재무 승인자가 판단한다 (AD-32 A) */
@RestController
@RequestMapping("/api/admin/settlement-adjustments")
public class AdminSettlementAdjustmentController {

    private final AdjustmentService service;
    private final AdminAuthorization authz;
    private final AdminWorkLog workLog;

    public AdminSettlementAdjustmentController(AdjustmentService service, AdminAuthorization authz, AdminWorkLog workLog) {
        this.service = service;
        this.authz = authz;
        this.workLog = workLog;
    }

    public record ApproveRequest(@NotNull Long rowVer, @Size(max = 334) String reasonCn) {}

    public record DecideRequest(@NotNull Long rowVer, @NotBlank @Size(max = 334) String reasonCn) {}

    public record CorrectRequest(@NotBlank @Size(max = 334) String reasonCn) {}

    public record Uploaded(String fileName) {}

    @GetMapping("/options")
    @AdminPermission(menu = "SCM_SETTLEMENT_ADJUSTMENT", action = "READ")
    public Options options() { return service.options(); }

    @GetMapping
    @AdminPermission(menu = "SCM_SETTLEMENT_ADJUSTMENT", action = "READ")
    public Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String status, @RequestParam(required = false) String ym,
                     @RequestParam(defaultValue = "false") boolean mine, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return service.list(status, ym, mine, p.adminUserId(), authz.permissions(p.adminUserId()), page, size);
    }

    /** 승인되어 원장에 들어간 줄. 다른 업무(손실 회수, 추정 운임 차액 등)가 넣은 줄도 함께 나온다 */
    @GetMapping("/ledger")
    @AdminPermission(menu = "SCM_SETTLEMENT_ADJUSTMENT", action = "READ")
    public LedgerPage ledger(@RequestParam(required = false) String ym, @RequestParam(required = false) String type, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return service.ledger(ym, type, page, size);
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "SCM_SETTLEMENT_ADJUSTMENT", action = "READ")
    public View one(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) { return service.one(id, p.adminUserId(), authz.permissions(p.adminUserId())); }

    @PostMapping("/evidence-files")
    @AdminPermission(menu = "SCM_SETTLEMENT_ADJUSTMENT", action = "WRITE")
    public Uploaded upload(@AuthenticationPrincipal AdminPrincipal p, @RequestParam MultipartFile file) throws IOException { return new Uploaded(service.upload(p.adminUserId(), file.getBytes())); }

    @GetMapping("/{id}/evidence-files/{no}")
    @AdminPermission(menu = "SCM_SETTLEMENT_ADJUSTMENT", action = "READ")
    public ResponseEntity<byte[]> evidence(@PathVariable long id, @PathVariable int no) {
        AdjustmentService.File f = service.evidence(id, no);
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(f.name()).build().toString())
                .header("X-Content-Type-Options", "nosniff").contentType(MediaType.APPLICATION_OCTET_STREAM).body(f.bytes());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_SETTLEMENT_ADJUSTMENT", action = "WRITE")
    public View request(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody Input in) {
        return done(p, req, service.request(p.adminUserId(), in), "조정 요청", Map.of("유형", in.adjustmentTypeCd(), "금액", in.adjustmentAmt()));
    }

    @PostMapping("/{id}/corrections")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_SETTLEMENT_ADJUSTMENT", action = "WRITE")
    public View correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody CorrectRequest b) {
        return done(p, req, service.requestCorrection(p.adminUserId(), id, b.reasonCn()), "조정 정정 요청", Map.of("원래요청", id));
    }

    @PostMapping("/{id}/approve")
    @AdminPermission(menu = "SCM_SETTLEMENT_ADJUSTMENT", action = "APPROVE")
    public View approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ApproveRequest b) {
        return done(p, req, id, "조정 승인", Map.of("원장", service.approve(id, p.adminUserId(), b.rowVer(), b.reasonCn())));
    }

    @PostMapping("/{id}/reject")
    @AdminPermission(menu = "SCM_SETTLEMENT_ADJUSTMENT", action = "APPROVE")
    public View reject(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody DecideRequest b) {
        service.reject(id, p.adminUserId(), b.rowVer(), b.reasonCn());
        return done(p, req, id, "조정 반려", Map.of());
    }

    @PostMapping("/{id}/withdraw")
    @AdminPermission(menu = "SCM_SETTLEMENT_ADJUSTMENT", action = "WRITE")
    public View withdraw(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody DecideRequest b) {
        service.withdraw(id, p.adminUserId(), b.rowVer(), b.reasonCn());
        return done(p, req, id, "조정 요청 거둠", Map.of());
    }

    private View done(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, AdjustmentService.MENU, "SCM_SETTLEMENT_ADJUSTMENT_REQUEST", id, work, more);
        return one(p, id);
    }
}
