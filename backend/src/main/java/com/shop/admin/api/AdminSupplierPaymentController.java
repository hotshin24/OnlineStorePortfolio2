package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.payable.service.PayableQueryService;
import com.shop.payable.service.PurchaseLedgerService;
import com.shop.payable.service.PayableQueryService.Page;
import com.shop.payable.service.SupplierPaymentService;
import com.shop.payable.service.InspectionDecisionService;
import com.shop.payable.service.SupplierRefundService;
import com.shop.payable.service.SupplierPaymentService.Evidence;
import com.shop.payable.service.SupplierPaymentService.PaymentForm;
import com.shop.payable.service.SupplierPaymentService.Quote;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 협력사 대금 관리자 API (4차, WC-436 A). 메뉴 SCM_SUPPLIER_PAYMENT: 재무 담당은 작성과 요청(WRITE), 재무 승인자는 승인과 송금 결과(APPROVE).
 * 이 API는 돈을 보내지 않는다. 다시 보내기와 은행 대사 완료로 바꾸는 API도 두지 않는다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminSupplierPaymentController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MENU = "SCM_SUPPLIER_PAYMENT";

    public record Edit(long rowVer, PaymentForm payment) {}

    public record Confirm(long rowVer, Evidence evidence) {}

    public record Ver(long rowVer) {}

    public record Request(long rowVer, Long supplierBankAccountId) {}

    public record Split(int qty) {}

    public record VerReason(long rowVer, String reason) {}

    /** checkedAtBank: 은행 거래 내역을 직접 봤다는 표시. 참이 아니면 거절 */
    public record Result(long rowVer, String reason, boolean checkedAtBank) {}

    private final SupplierPaymentService payments;
    private final PayableQueryService queries;
    private final PurchaseLedgerService ledger;
    private final SupplierRefundService refunds;
    private final InspectionDecisionService decisions;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminSupplierPaymentController(SupplierPaymentService payments, PayableQueryService queries, PurchaseLedgerService ledger, SupplierRefundService refunds, InspectionDecisionService decisions, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.payments = payments;
        this.queries = queries;
        this.ledger = ledger;
        this.refunds = refunds;
        this.decisions = decisions;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping("/purchase-ledger/payable-suppliers")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "READ")
    public List<Map<String, Object>> payableSuppliers() {
        return queries.payableSuppliers();
    }

    @GetMapping("/purchase-ledger/payable")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "READ")
    public Map<String, Object> payable(@RequestParam long supplierId) {
        return queries.payable(supplierId);
    }

    /** 발주 줄마다 받은 수량, 검수, 불량, 대체 납품과 치른 금액, 남은 금액 */
    @GetMapping("/purchase-ledger/settlement")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "READ")
    public List<Map<String, Object>> settlement(@RequestParam long supplierId, @RequestParam(required = false) String purchaseOrderNo) {
        return queries.settlement(supplierId, purchaseOrderNo);
    }

    /** 검수한 수량만 먼저 치르려고 대금을 나눈다. 돌려주는 purchaseLedgerIds 셋을 함께 담는다 */
    @PostMapping("/purchase-ledger/{ledgerId}/split")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "WRITE")
    public ResponseEntity<Map<String, Object>> split(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long ledgerId, @RequestBody Split b) {
        List<Long> ids = ledger.split(ledgerId, b.qty());
        actionLog.write(p.adminUserId(), "CREATE", MENU, req.getRemoteAddr(), JSON.writeValueAsString(Map.of("작업", "대금 나누기", "수량", b.qty(), "원장", ids)), LocalDateTime.now(clock), "SCM_PURCHASE_LEDGER", ledgerId);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("purchaseLedgerIds", ids));
    }

    /** 협력사가 돌려준 돈을 은행 증빙과 함께 적는다. 같은 입금은 409, 돌려받을 돈보다 많으면 409와 refundableAmt (WC-446 A) */
    @PostMapping("/purchase-ledger/supplier-refunds")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "WRITE")
    public ResponseEntity<Map<String, Object>> refund(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestParam long supplierVendorId, @RequestParam(defaultValue = "KRW") String currencyCd,
                                                      @RequestParam BigDecimal amt, @RequestParam BigDecimal receivedAmt, @RequestParam LocalDateTime receivedAt, @RequestParam String companyAccountCd,
                                                      @RequestParam String bankTransactionNo, @RequestParam String counterpartLast4, @RequestPart(name = "bankProof", required = false) MultipartFile bankProof) throws IOException {
        long id = refunds.record(new SupplierRefundService.RefundForm(supplierVendorId, currencyCd, amt, receivedAmt, receivedAt, companyAccountCd, bankTransactionNo, counterpartLast4), bankProof == null ? null : bankProof.getBytes());
        ledgerLog(p, req, "CREATE", id, Map.of("작업", "협력사 반환", "금액", amt, "입금액", receivedAmt));
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("purchaseLedgerId", id));
    }

    /** 잘못 적은 반환을 뒤집는다. 까닭은 작업 로그에 남는다 */
    @PostMapping("/purchase-ledger/supplier-refunds/{ledgerId}/reverse")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "WRITE")
    public Map<String, Object> reverseRefund(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long ledgerId, @RequestBody VerReason b) {
        if (b.reason() == null || b.reason().isBlank() || b.reason().length() > 167) throw new com.shop.common.web.BusinessException(com.shop.common.web.ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID, "뒤집는 까닭은 1~167자입니다.");
        refunds.reverse(ledgerId);
        ledgerLog(p, req, "STATUS_CHANGE", ledgerId, Map.of("작업", "협력사 반환 뒤집기", "까닭", b.reason().strip()));
        return Map.of("purchaseLedgerId", ledgerId);
    }

    /** 반환의 은행 증빙 PDF. 재무 메뉴를 볼 수 있는 관리자만, 열 때마다 지문을 비교하고 작업 로그를 남긴다 (WC-452 A) */
    @GetMapping("/purchase-ledger/{ledgerId}/bank-proof")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "READ")
    public ResponseEntity<byte[]> refundProof(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long ledgerId) {
        byte[] body = refunds.bankProof(ledgerId);
        ledgerLog(p, req, "DATA_EXPORT", ledgerId, Map.of("작업", "은행 증빙 열람"));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).header("Content-Disposition", "attachment; filename=\"refund_" + ledgerId + ".pdf\"")
                .header("X-Content-Type-Options", "nosniff").header("Cache-Control", "no-store").body(body);
    }

    /** 납품의 검수 대금 판단 목록 (WC-440 A) */
    @GetMapping("/purchase-ledger/deliveries/{deliveryReceiptId}/decisions")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "READ")
    public Map<String, Object> decisions(@PathVariable long deliveryReceiptId) { return decisions.list(deliveryReceiptId); }

    /** 판단을 끝에 더한다. 부르는 사람이 승인자이고, 본문의 담당자는 이 메뉴의 쓰기 권한이 있는 다른 사람이다 */
    @PostMapping("/purchase-ledger/deliveries/{deliveryReceiptId}/decisions")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "APPROVE")
    public ResponseEntity<Map<String, Object>> decide(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long deliveryReceiptId, @RequestParam String kind,
                                                      @RequestParam(required = false) Integer qty, @RequestParam(required = false) String decision, @RequestParam(required = false) String faultCd, @RequestParam String reason,
                                                      @RequestParam(required = false) Integer reversedSn, @RequestParam long handledByAdminUserId, @RequestPart(name = "evidence", required = false) MultipartFile evidence) throws IOException {
        authz.requirePermission(handledByAdminUserId, MENU, "WRITE");
        int sn = decisions.record(p.adminUserId(), deliveryReceiptId, new InspectionDecisionService.DecisionForm(kind, qty, decision, faultCd, reason, reversedSn, handledByAdminUserId), evidence == null ? null : evidence.getBytes());
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", MENU, req.getRemoteAddr(), JSON.writeValueAsString(Map.of("작업", "검수 대금 판단", "종류", kind, "순번", sn, "담당자", handledByAdminUserId)), LocalDateTime.now(clock), "SCM_DELIVERY_RECEIPT", deliveryReceiptId);
        return ResponseEntity.status(HttpStatus.CREATED).body(decisions.list(deliveryReceiptId));
    }

    @GetMapping("/purchase-ledger/deliveries/{deliveryReceiptId}/decisions/{sn}/evidence")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "READ")
    public ResponseEntity<byte[]> decisionEvidence(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long deliveryReceiptId, @PathVariable int sn) {
        byte[] body = decisions.evidence(deliveryReceiptId, sn);
        actionLog.write(p.adminUserId(), "DATA_EXPORT", MENU, req.getRemoteAddr(), JSON.writeValueAsString(Map.of("작업", "판단 증빙 열람", "순번", sn)), LocalDateTime.now(clock), "SCM_DELIVERY_RECEIPT", deliveryReceiptId);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).header("Content-Disposition", "attachment; filename=\"decision_" + deliveryReceiptId + "_" + sn + ".pdf\"")
                .header("X-Content-Type-Options", "nosniff").header("Cache-Control", "no-store").body(body);
    }

    private void ledgerLog(AdminPrincipal p, HttpServletRequest req, String type, long ledgerId, Map<String, Object> what) {
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(what), LocalDateTime.now(clock), "SCM_PURCHASE_LEDGER", ledgerId);
    }

    /** status: OPEN(처음 값) | ALL | 상태 값. dueWithinDays: 법정 기한이 며칠 안이거나 지난 것 */
    @GetMapping("/supplier-payments")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "READ")
    public Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String no, @RequestParam(required = false) Long supplierId,
                     @RequestParam(defaultValue = "OPEN") String status, @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                     @RequestParam(defaultValue = "false") boolean waitingForMe, @RequestParam(required = false) Integer dueWithinDays,
                     @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return queries.payments(no, supplierId, status, from, to, waitingForMe ? p.adminUserId() : null, dueWithinDays, page, size);
    }

    @GetMapping("/supplier-payments/{paymentNo}")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "READ")
    public Map<String, Object> payment(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String paymentNo) {
        return view(p, paymentNo);
    }

    /** 저장하지 않는 미리 계산. 공급가액, 제안 세액, 법정 기한. paymentNo: 고치는 중인 지급 (그 지급에 담긴 대금은 담기지 않은 것으로 센다) */
    @PostMapping("/supplier-payments/quote")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "WRITE")
    public Quote quote(@RequestBody PaymentForm b, @RequestParam(required = false) String paymentNo) {
        return payments.quote(b, paymentNo);
    }

    @PostMapping("/supplier-payments")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "WRITE")
    public ResponseEntity<Map<String, Object>> create(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody PaymentForm b) {
        return ResponseEntity.status(HttpStatus.CREATED).body(done(p, req, "CREATE", payments.create(b), "지급 작성"));
    }

    @PutMapping("/supplier-payments/{paymentNo}")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "WRITE")
    public Map<String, Object> edit(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo, @RequestBody Edit b) {
        payments.edit(paymentNo, b.rowVer(), b.payment());
        return done(p, req, "UPDATE", paymentNo, "담을 대금 다시 고름");
    }

    @PostMapping("/supplier-payments/{paymentNo}/supplier-confirmation")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "WRITE")
    public Map<String, Object> confirm(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo, @RequestBody Confirm b) {
        payments.confirmBySupplier(paymentNo, b.rowVer(), b.evidence());
        return done(p, req, "STATUS_CHANGE", paymentNo, "협력사 확인과 세금계산서");
    }

    @PostMapping("/supplier-payments/{paymentNo}/reopen")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "WRITE")
    public Map<String, Object> reopen(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo, @RequestBody VerReason b) {
        payments.reopen(paymentNo, b.rowVer(), b.reason());
        return done(p, req, "STATUS_CHANGE", paymentNo, "작성으로 되돌림");
    }

    @PostMapping("/supplier-payments/{paymentNo}/request")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "WRITE")
    public Map<String, Object> request(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo, @RequestBody Request b) {
        payments.request(p.adminUserId(), paymentNo, b.rowVer(), b.supplierBankAccountId());
        return done(p, req, "STATUS_CHANGE", paymentNo, "지급 요청");
    }

    @PostMapping("/supplier-payments/{paymentNo}/cancel")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "WRITE")
    public Map<String, Object> cancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo, @RequestBody VerReason b) {
        payments.cancel(paymentNo, b.rowVer(), b.reason());
        return done(p, req, "STATUS_CHANGE", paymentNo, "지급 취소");
    }

    @PostMapping("/supplier-payments/{paymentNo}/retry")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "WRITE")
    public Map<String, Object> retry(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo, @RequestBody Ver b) {
        payments.retryFromConfirmed(paymentNo, b.rowVer());
        return done(p, req, "STATUS_CHANGE", paymentNo, "실패한 송금을 협력사 확인으로");
    }

    @PostMapping("/supplier-payments/{paymentNo}/approve")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "APPROVE")
    public Map<String, Object> approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo, @RequestBody Ver b) {
        payments.approve(p.adminUserId(), paymentNo, b.rowVer());
        return done(p, req, "STATUS_CHANGE", paymentNo, "지급 승인");
    }

    @PostMapping("/supplier-payments/{paymentNo}/send-back")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "APPROVE")
    public Map<String, Object> sendBack(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo, @RequestBody VerReason b) {
        payments.sendBack(p.adminUserId(), paymentNo, b.rowVer(), b.reason());
        return done(p, req, "STATUS_CHANGE", paymentNo, "돌려보냄");
    }

    /** 이체 번호를 받는다. 번호는 시작한 사람의 응답에만 있다 */
    @PostMapping("/supplier-payments/{paymentNo}/transfer")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "APPROVE")
    public Map<String, Object> transfer(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo, @RequestBody Ver b) {
        payments.startTransfer(p.adminUserId(), paymentNo, b.rowVer());
        return done(p, req, "STATUS_CHANGE", paymentNo, "송금 시작");
    }

    @PostMapping("/supplier-payments/{paymentNo}/transfer/paid")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "APPROVE")
    public Map<String, Object> paid(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo, @RequestParam long rowVer,
                                    @RequestParam(defaultValue = "false") boolean checkedAtBank, @RequestPart(name = "bankProof", required = false) MultipartFile bankProof, @RequestParam(required = false) BigDecimal paidKrwAmt) throws IOException {
        payments.complete(p.adminUserId(), paymentNo, rowVer, checkedAtBank, bankProof == null ? null : bankProof.getBytes(), paidKrwAmt);
        return done(p, req, "STATUS_CHANGE", paymentNo, "나간 것을 확인함");
    }

    /** 완료 때 올린 은행 증거 PDF */
    @GetMapping("/supplier-payments/{paymentNo}/bank-proof")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "READ")
    public ResponseEntity<byte[]> bankProof(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo) {
        byte[] body = payments.bankProof(paymentNo);
        done(p, req, "DATA_EXPORT", paymentNo, "은행 증거 열람");
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).header("Content-Disposition", "attachment; filename=\"" + paymentNo + "_bank.pdf\"")
                .header("X-Content-Type-Options", "nosniff").header("Cache-Control", "no-store").body(body);
    }

    @PostMapping("/supplier-payments/{paymentNo}/transfer/unknown")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "APPROVE")
    public Map<String, Object> unknown(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo, @RequestBody VerReason b) {
        payments.markUnknown(p.adminUserId(), paymentNo, b.rowVer(), b.reason());
        return done(p, req, "STATUS_CHANGE", paymentNo, "결과 불명");
    }

    @PostMapping("/supplier-payments/{paymentNo}/transfer/failed")
    @AdminPermission(menu = "SCM_SUPPLIER_PAYMENT", action = "APPROVE")
    public Map<String, Object> failed(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo, @RequestBody Result b) {
        payments.fail(p.adminUserId(), paymentNo, b.rowVer(), b.reason(), b.checkedAtBank());
        return done(p, req, "STATUS_CHANGE", paymentNo, "나가지 않았거나 돌아옴");
    }

    // ---------------------------------------------------------------- 도우미

    private Map<String, Object> view(AdminPrincipal p, String paymentNo) {
        List<String> can = authz.permissions(p.adminUserId());
        return queries.payment(paymentNo, p.adminUserId(), can.contains(MENU + ":WRITE"), can.contains(MENU + ":APPROVE"));
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, String type, String paymentNo, String what) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("작업", what);
        m.put("지급", paymentNo);
        Map<String, Object> v = view(p, paymentNo);
        if ("NETTING".equals(v.get("supplierPaymentTypeCd")) && Boolean.TRUE.equals(v.get("lateInterestArisen"))) m.put("지난 법정 기한", v.get("legalDueDt").toString());
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(m), LocalDateTime.now(clock), "SCM_SUPPLIER_PAYMENT", queries.paymentId(paymentNo));
        return v;
    }
}
