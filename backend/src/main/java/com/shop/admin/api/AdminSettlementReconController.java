package com.shop.admin.api;

import com.shop.admin.web.*;
import com.shop.settlement.SettlementReconService;
import com.shop.settlement.SettlementReconService.*;
import com.shop.settlement.SettlementReconMapper.*;
import com.shop.settlement.PgSettlementService.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.LocalDate;
import java.util.Map;

/** 화면 공통 주소. 적재·대사 규칙은 기존 PG/은행 서비스가 맡는다 (WC-24·27·36). */
@RestController
@RequestMapping("/api/admin")
public class AdminSettlementReconController {
    private final SettlementReconService service;
    private final AdminWorkLog workLog;
    public AdminSettlementReconController(SettlementReconService service, AdminWorkLog workLog) {
        this.service = service; this.workLog = workLog;
    }
    @GetMapping("/settlement-files/options")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "READ")
    public Options options() { return service.options(); }
    @GetMapping("/settlement-files")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "READ")
    public Page<FileRow> files(@RequestParam(required = false) String type, @RequestParam(required = false) String status,
                               @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return service.files(type, status, page, size);
    }
    @PostMapping("/settlement-files")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public Uploaded upload(@AuthenticationPrincipal AdminPrincipal principal, HttpServletRequest req,
                           @RequestPart("info") FileInfo info, @RequestPart("file") MultipartFile file) throws IOException {
        Uploaded uploaded = service.upload(principal.adminUserId(), info, file.getOriginalFilename(), file.getBytes());
        workLog.done(principal, req, "SCM_SETTLEMENT_RECONCILIATION", "SCM_SETTLEMENT_EXTERNAL_FILE", uploaded.externalFileId(), "정산 파일 올리기", Map.of("줄", uploaded.lineCnt()));
        return uploaded;
    }
    @GetMapping("/settlement-runs")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "READ")
    public Page<RunRow> runs(@RequestParam(required = false) String kind, @RequestParam(required = false) String status,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                             @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return service.runs(kind, status, from, to, page, size);
    }
    @GetMapping("/bank-transactions")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "READ")
    public Page<BankRow> bank(@RequestParam(required = false) String direction, @RequestParam(required = false) String match,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                             @RequestParam(defaultValue = "false") boolean unidentified,
                             @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return service.bank(direction, match, from, to, unidentified, page, size);
    }
}
