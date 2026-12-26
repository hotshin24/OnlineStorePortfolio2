package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.settlement.PgSettlementMapper.ExternalFile;
import com.shop.settlement.PgSettlementMapper.FeeContract;
import com.shop.settlement.PgSettlementMapper.Payout;
import com.shop.settlement.PgSettlementService;
import com.shop.settlement.PgSettlementService.ContractInput;
import com.shop.settlement.PgSettlementService.Page;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** PG 정산 자료 관리자 API (WC-24 A, WC-25 C, WC-35 A). 나온 차이는 차이 건 화면에서 처리한다 */
@RestController
@RequestMapping("/api/admin/settlement-pg")
public class AdminSettlementPgController {

    private static final String LOG = "SCM_SETTLEMENT_RECONCILIATION";

    private final PgSettlementService service;
    private final AdminWorkLog workLog;

    public AdminSettlementPgController(PgSettlementService service, AdminWorkLog workLog) {
        this.service = service;
        this.workLog = workLog;
    }

    public record EndRequest(@NotNull LocalDate applyEndDt, @NotNull Long rowVer) {}

    public record Created(long id) {}

    @GetMapping("/files/template")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public ResponseEntity<byte[]> template() { return xlsx("pg-settlement-template.xlsx", service.template()); }

    @GetMapping("/files")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "READ")
    public Page<ExternalFile> files(@RequestParam(required = false) Long vendorId, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) { return service.files(vendorId, page, size); }

    @GetMapping("/files/{id}")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "READ")
    public ExternalFile file(@PathVariable long id) { return service.file(id); }

    @GetMapping("/files/{id}/original")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "EXPORT")
    public ResponseEntity<byte[]> original(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        byte[] body = service.original(id);
        workLog.done(p, req, LOG, "SCM_SETTLEMENT_EXTERNAL_FILE", id, "PG 정산 원본 내려받기", Map.of());
        return xlsx("pg-settlement-" + id + ".xlsx", body);
    }

    @PostMapping("/files")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public ExternalFile upload(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestParam long vendorId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
                               @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end, @RequestParam MultipartFile file) throws IOException {
        long id = service.upload(p.adminUserId(), vendorId, start, end, file.getOriginalFilename(), file.getBytes());
        ExternalFile f = service.file(id);
        workLog.done(p, req, LOG, "SCM_SETTLEMENT_EXTERNAL_FILE", id, "PG 정산 파일 올리기", Map.of("차수", f.fileSn, "줄", f.lineCnt));
        return f;
    }

    @PostMapping("/files/{id}/reconcile")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public ExternalFile reconcile(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        long run = service.reconcile(id, p.adminUserId());
        workLog.done(p, req, LOG, "SCM_SETTLEMENT_EXTERNAL_FILE", id, "PG 정산 다시 대사", Map.of("실행", run));
        return service.file(id);
    }

    @GetMapping("/payouts")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "READ")
    public Page<Payout> payouts(@RequestParam(required = false) Long vendorId, @RequestParam(required = false) String status, @RequestParam(defaultValue = "1") int page,
                                @RequestParam(defaultValue = "50") int size) {
        return service.payoutList(vendorId, status, page, size);
    }

    @GetMapping("/fee-contracts")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "READ")
    public List<FeeContract> contracts(@RequestParam long vendorId) { return service.contracts(vendorId); }

    @PostMapping("/fee-contracts")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public Created addContract(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody ContractInput in) {
        long id = service.addContract(in);
        workLog.done(p, req, LOG, "SCM_SETTLEMENT_PG_FEE_CONTRACT", id, "PG 수수료 계약 등록", Map.of("수단", in.paymentMethodCd(), "수수료율", in.feeRt()));
        return new Created(id);
    }

    @PostMapping("/fee-contracts/{id}/end")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public void endContract(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody EndRequest b) {
        service.endContract(id, b.applyEndDt(), b.rowVer());
        workLog.done(p, req, LOG, "SCM_SETTLEMENT_PG_FEE_CONTRACT", id, "PG 수수료 계약 끝냄", Map.of("종료일", b.applyEndDt().toString()));
    }

    private static ResponseEntity<byte[]> xlsx(String name, byte[] body) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString()).header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.APPLICATION_OCTET_STREAM).body(body);
    }
}
