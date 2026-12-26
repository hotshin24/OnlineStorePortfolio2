package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.settlement.BankMapper.BankTx;
import com.shop.settlement.BankService;
import com.shop.settlement.BankService.Uploaded;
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
import java.util.Map;

/** 회사 통장 거래 관리자 API (WC-36 A, WC-37 B). 나온 차이는 차이 건 화면에서 처리한다 */
@RestController
@RequestMapping("/api/admin/settlement-bank")
public class AdminSettlementBankController {

    private static final String LOG = "SCM_SETTLEMENT_RECONCILIATION", TABLE = "SCM_SETTLEMENT_BANK_TRANSACTION";

    private final BankService service;
    private final AdminWorkLog workLog;

    public AdminSettlementBankController(BankService service, AdminWorkLog workLog) {
        this.service = service;
        this.workLog = workLog;
    }

    public record PeriodRequest(@NotNull LocalDate start, @NotNull LocalDate end) {}

    public record PayoutRequest(@NotNull Long pgPayoutId) {}

    public record ReturnedRequest(@NotNull Long depositBankTransactionId) {}

    public record ClassifyRequest(@NotNull String targetCd) {}

    @GetMapping("/transactions/template")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public ResponseEntity<byte[]> template() {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("bank-statement-template.xlsx").build().toString()).header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.APPLICATION_OCTET_STREAM).body(service.template());
    }

    @GetMapping("/transactions")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "READ")
    public Page<BankTx> list(@RequestParam(required = false) String account, @RequestParam(required = false) String status, @RequestParam(required = false) String direction,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                             @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return service.list(account, status, direction, from, to, page, size);
    }

    @PostMapping("/transactions")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public Uploaded upload(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end, @RequestParam MultipartFile file) throws IOException {
        Uploaded u = service.upload(p.adminUserId(), start, end, file.getOriginalFilename(), file.getBytes());
        workLog.done(p, req, LOG, "SCM_SETTLEMENT_EXTERNAL_FILE", u.externalFileId(), "은행 거래 올리기", Map.of("새 거래", u.addedCnt(), "이미 있던 거래", u.skippedCnt()));
        return u;
    }

    @PostMapping("/reconcile")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public void reconcile(@AuthenticationPrincipal AdminPrincipal p, @Valid @RequestBody PeriodRequest b) { service.reconcile(b.start(), b.end(), p.adminUserId(), null); }

    @PostMapping("/transactions/{id}/pg-payout")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public void matchPayout(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody PayoutRequest b) {
        service.matchPgDeposit(id, b.pgPayoutId(), p.adminUserId());
        workLog.done(p, req, LOG, TABLE, id, "PG 입금 직접 맞춤", Map.of("지급", b.pgPayoutId()));
    }

    @PostMapping("/transactions/{id}/returned")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public void returned(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ReturnedRequest b) {
        service.pairReturned(id, b.depositBankTransactionId());
        workLog.done(p, req, LOG, TABLE, id, "되돌아온 송금 묶음", Map.of("입금", b.depositBankTransactionId()));
    }

    @PostMapping("/transactions/{id}/classify")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public void classify(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ClassifyRequest b) {
        service.classify(id, b.targetCd());
        workLog.done(p, req, LOG, TABLE, id, "통장 거래 구분", Map.of("구분", b.targetCd()));
    }
}
