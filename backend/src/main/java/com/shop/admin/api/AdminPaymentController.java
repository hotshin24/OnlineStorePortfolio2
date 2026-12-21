package com.shop.admin.api;

import com.shop.admin.query.AdminExcelExporter;
import com.shop.admin.query.AdminPaymentQueryService;
import com.shop.admin.query.AdminQueryService.Page;
import com.shop.admin.query.AdminQueryService.Paging;
import com.shop.admin.query.AdminQueryService.Result;
import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.PiiQuery;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.mapper.RefundMapper;
import com.shop.payment.service.PaymentExceptionService;
import com.shop.payment.service.WebhookReviewService;
import com.shop.payment.service.PaymentExceptionService.ManualConfirm;
import com.shop.payment.service.RefundProcessor;
import com.shop.payment.service.RefundProcessor.ManualResult;
import com.shop.payment.service.RefundProcessor.Rejudged;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 관리자 결제·환불 조회와 예외 처리 API 13개 (결제 PYC-19 A·PYC-48 A·PYC-166 A~PYC-171 A, 구현 IM-495 A~IM-502 A).
 * <ul>
 *   <li>조회 6개 (PAY_PAYMENT, READ / 가림 해제 PII_UNMASK): 결제·환불 목록·상세는 사유 머리글과 접속 기록(목록 BULK_VIEW, 상세 VIEW), 예외 처리함은 기록 없음.</li>
 *   <li>처리 7개 (PAY_PAYMENT, WRITE): 결제 PG 재조회·수동 확정, 취소 재전송·완료 확정·실패 확정, 환불 요청 다시 판정.
 *       본문에 화면에서 본 상태(다르면 409)와 메모(1~167자, 재조회는 선택). 끝나면 관리자 작업 로그 STATUS_CHANGE 1행 (IM-501 A).</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin")
public class AdminPaymentController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record UnmaskRequest(List<String> groups) {}

    public record ManualConfirmBody(String resultCd, String failureReasonCd, Long approvedAmt, LocalDateTime approvedAt, String pgTransactionNo,
                                    String memo, String seenStatusCd) {}

    public record CancelBody(String memo, String seenStatusCd, String pgCancelTransactionNo) {}

    public record RejudgeBody(String memo, String seenStatusCd) {}

    public record InquireBody(String memo) {}

    public record WebhookBody(String memo) {}

    private final AdminPaymentQueryService queries;
    private final PaymentExceptionService exceptions;
    private final RefundProcessor refunds;
    private final RefundMapper refundMapper;
    private final WebhookReviewService webhooks;
    private final PiiAccessLogger accessLog;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminPaymentController(AdminPaymentQueryService queries, PaymentExceptionService exceptions, RefundProcessor refunds,
                                  RefundMapper refundMapper, PiiAccessLogger accessLog, ActionLogWriter actionLog, Clock clock, WebhookReviewService webhooks) {
        this.webhooks = webhooks;
        this.queries = queries;
        this.exceptions = exceptions;
        this.refunds = refunds;
        this.refundMapper = refundMapper;
        this.accessLog = accessLog;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 조회 (IM-496 A)

    @GetMapping("/payments")
    @AdminPermission(menu = "PAY_PAYMENT", action = "READ")
    @PiiQuery(type = "BULK_VIEW")
    public Page payments(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                         @RequestParam(required = false) String status, @RequestParam(required = false) String orderNo,
                         @RequestParam(required = false) String paymentNo,
                         @RequestParam(required = false) String memberNo, @RequestParam(required = false) String method,
                         @RequestParam(required = false) String purpose, @RequestParam(required = false) String failureReason,
                         @RequestParam(defaultValue = "false") boolean manualOpen, @RequestParam(defaultValue = "false") boolean abnormal,
                         @RequestParam(required = false) String displayStatus,
                         @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        Page r = queries.payments(new AdminPaymentQueryService.PaymentSearch(from, to, status, orderNo, paymentNo,
                memberNo, method, purpose, failureReason, manualOpen, abnormal, displayStatus), new Paging(page, size));
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", "PAY_PAYMENT", PiiAccessLogger.Subject.NONE, r.condition(), (int) r.totalCnt());
        return r;
    }

    @GetMapping("/payments/{paymentNo}")
    @AdminPermission(menu = "PAY_PAYMENT", action = "READ")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> payment(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo) {
        return logged(req, p, "VIEW", queries.payment(paymentNo));
    }

    @PostMapping("/payments/{paymentNo}/unmask")
    @AdminPermission(menu = "PAY_PAYMENT", action = "PII_UNMASK")
    @PiiQuery(type = "UNMASK")
    public Map<String, Object> unmask(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo,
                                      @RequestBody UnmaskRequest b) {
        return logged(req, p, "UNMASK", queries.unmaskPayment(paymentNo, b.groups()));
    }

    @GetMapping("/refund-requests")
    @AdminPermission(menu = "PAY_PAYMENT", action = "READ")
    @PiiQuery(type = "BULK_VIEW")
    public Page refundRequests(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                               @RequestParam(required = false) String status, @RequestParam(required = false) String holdReasonCd,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueBy,
                               @RequestParam(required = false) String orderNo, @RequestParam(required = false) String memberNo,
                               @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        Page r = queries.refunds(new AdminPaymentQueryService.RefundSearch(from, to, status, holdReasonCd, dueBy, orderNo, memberNo), new Paging(page, size));
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", "PAY_PAYMENT", PiiAccessLogger.Subject.NONE, r.condition(), (int) r.totalCnt());
        return r;
    }

    @GetMapping("/refund-requests/{refundRequestId}")
    @AdminPermission(menu = "PAY_PAYMENT", action = "READ")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> refundRequest(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long refundRequestId) {
        return logged(req, p, "VIEW", queries.refund(refundRequestId));
    }

    // ---------------------------------------------------------------- 엑셀 (구현 IM-650 A~IM-653 A): 화면 목록과 같은 조건, 사유 필수, 이름·회원 번호 없음

    @GetMapping("/payments/export")
    @AdminPermission(menu = "PAY_PAYMENT", action = "EXPORT")
    public ResponseEntity<byte[]> exportPayments(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                         @RequestParam(required = false) String excelReason,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                         @RequestParam(required = false) String status, @RequestParam(required = false) String orderNo,
                         @RequestParam(required = false) String paymentNo,
                         @RequestParam(required = false) String memberNo, @RequestParam(required = false) String method,
                         @RequestParam(required = false) String purpose, @RequestParam(required = false) String failureReason,
                         @RequestParam(defaultValue = "false") boolean manualOpen, @RequestParam(defaultValue = "false") boolean abnormal,
                         @RequestParam(required = false) String displayStatus) {
        return xlsx(queries.exportPayments(new AdminPaymentQueryService.PaymentSearch(from, to, status, orderNo, paymentNo,
                memberNo, method, purpose, failureReason, manualOpen, abnormal, displayStatus), excelReason, p.adminUserId(), req.getRemoteAddr()));
    }

    @GetMapping("/refund-requests/export")
    @AdminPermission(menu = "PAY_PAYMENT", action = "EXPORT")
    public ResponseEntity<byte[]> exportRefundRequests(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                               @RequestParam(required = false) String excelReason,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                               @RequestParam(required = false) String status, @RequestParam(required = false) String holdReasonCd,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueBy, @RequestParam(required = false) String orderNo,
                               @RequestParam(required = false) String memberNo) {
        return xlsx(queries.exportRefunds(new AdminPaymentQueryService.RefundSearch(from, to, status, holdReasonCd, dueBy, orderNo, memberNo),
                excelReason, p.adminUserId(), req.getRemoteAddr()));
    }

    static ResponseEntity<byte[]> xlsx(AdminExcelExporter.File f) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(f.fileName(), StandardCharsets.UTF_8).build().toString())
                .body(f.body());
    }

    /** 예외 처리함: 이름·연락처를 보이지 않아 접속 기록 없음 (IM-496 A) */
    @GetMapping("/payment-exceptions")
    @AdminPermission(menu = "PAY_PAYMENT", action = "READ")
    public Map<String, Object> paymentExceptions(@RequestParam(defaultValue = "false") boolean includeResolved) {
        return queries.exceptions(includeResolved);
    }

    // ---------------------------------------------------------------- 처리 (IM-497 A~IM-501 A)

    @PostMapping("/payments/{paymentNo}/inquire")
    @AdminPermission(menu = "PAY_PAYMENT", action = "WRITE")
    public PaymentExceptionService.Done inquire(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo,
                                                @RequestBody(required = false) InquireBody b) {
        PaymentExceptionService.Done d = exceptions.inquire(p.adminUserId(), paymentNo);
        log(p, req, "PAY_PAYMENT", d.paymentId(), ref("PG 재조회", d.paymentStatusCd(), d.note(), b == null ? null : b.memo()));
        return d;
    }

    @PostMapping("/payments/{paymentNo}/manual-confirm")
    @AdminPermission(menu = "PAY_PAYMENT", action = "WRITE")
    public PaymentExceptionService.Done manualConfirm(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String paymentNo,
                                                      @RequestBody ManualConfirmBody b) {
        PaymentExceptionService.Done d = exceptions.manualConfirm(p.adminUserId(), paymentNo,
                new ManualConfirm(b.resultCd(), b.failureReasonCd(), b.approvedAmt(), b.approvedAt(), b.pgTransactionNo(), b.memo(), b.seenStatusCd()));
        Map<String, Object> ref = ref("수동 확정 " + b.resultCd(), d.paymentStatusCd(), d.note(), b.memo());
        ref.put("before", b.seenStatusCd());
        if ("APPROVED".equals(b.resultCd())) ref.put("approvedAmt", b.approvedAmt());
        log(p, req, "PAY_PAYMENT", d.paymentId(), ref);
        return d;
    }

    @PostMapping("/payment-cancels/{cancelNo}/resend")
    @AdminPermission(menu = "PAY_PAYMENT", action = "WRITE")
    public ManualResult resend(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String cancelNo, @RequestBody CancelBody b) {
        long id = cancelId(cancelNo);
        memo(b.memo());
        ManualResult r = refunds.resend(id, p.adminUserId(), b.seenStatusCd());
        log(p, req, "PAY_PAYMENT_REFUND", id, cancelRef("운영자 재전송", b, r));
        return r;
    }

    @PostMapping("/payment-cancels/{cancelNo}/confirm-completed")
    @AdminPermission(menu = "PAY_PAYMENT", action = "WRITE")
    public ManualResult confirmCompleted(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String cancelNo,
                                         @RequestBody CancelBody b) {
        long id = cancelId(cancelNo);
        memo(b.memo());
        ManualResult r = refunds.confirmCompleted(id, p.adminUserId(), b.pgCancelTransactionNo(), b.seenStatusCd());
        Map<String, Object> ref = cancelRef("완료 확정", b, r);
        ref.put("pgCancelTransactionNo", b.pgCancelTransactionNo());
        log(p, req, "PAY_PAYMENT_REFUND", id, ref);
        return r;
    }

    @PostMapping("/payment-cancels/{cancelNo}/confirm-failed")
    @AdminPermission(menu = "PAY_PAYMENT", action = "WRITE")
    public ManualResult confirmFailed(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String cancelNo,
                                      @RequestBody CancelBody b) {
        long id = cancelId(cancelNo);
        memo(b.memo());
        ManualResult r = refunds.confirmFailed(id, p.adminUserId(), b.seenStatusCd());
        log(p, req, "PAY_PAYMENT_REFUND", id, cancelRef("실패 확정", b, r));
        return r;
    }

    @PostMapping("/refund-requests/{refundRequestId}/rejudge")
    @AdminPermission(menu = "PAY_PAYMENT", action = "WRITE")
    public Rejudged rejudge(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long refundRequestId,
                            @RequestBody RejudgeBody b) {
        memo(b.memo());
        Rejudged r = refunds.rejudge(refundRequestId, b.seenStatusCd());
        Map<String, Object> ref = ref("환불 요청 다시 판정", r.refundRequestStatusCd(), r.shortageAmt() > 0 ? "부족 금액 " + r.shortageAmt() : null, b.memo());
        ref.put("before", b.seenStatusCd());
        log(p, req, "PAY_REFUND_REQUEST", refundRequestId, ref);
        return r;
    }

    // ---------------------------------------------------------------- 운영 검토가 필요한 웹훅 (결제 PYC-130 A). 이름·연락처가 없어 접속 기록 없음

    /** 운영 검토 필요 웹훅 목록. includeResolved면 이미 처리한 것도 */
    @GetMapping("/pg-webhooks/reviews")
    @AdminPermission(menu = "PAY_PAYMENT", action = "READ")
    public List<Map<String, Object>> webhookReviews(@RequestParam(defaultValue = "false") boolean includeResolved) {
        return webhooks.list(includeResolved);
    }

    /** 웹훅 재처리: 다음 자동 처리 때 처음부터 다시 조회·반영 */
    @PostMapping("/pg-webhooks/{id}/reprocess")
    @AdminPermission(menu = "PAY_PAYMENT", action = "WRITE")
    public WebhookReviewService.Done reprocessWebhook(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody WebhookBody b) {
        memo(b.memo());
        return webhook(p, req, "웹훅 재처리", webhooks.reprocess(id, p.adminUserId()), b.memo());
    }

    /** 웹훅 종결: 처리하지 않고 무시로 끝냄 */
    @PostMapping("/pg-webhooks/{id}/dismiss")
    @AdminPermission(menu = "PAY_PAYMENT", action = "WRITE")
    public WebhookReviewService.Done dismissWebhook(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody WebhookBody b) {
        memo(b.memo());
        return webhook(p, req, "웹훅 종결", webhooks.dismiss(id, p.adminUserId()), b.memo());
    }

    private WebhookReviewService.Done webhook(AdminPrincipal p, HttpServletRequest req, String work, WebhookReviewService.Done d, String memo) {
        Map<String, Object> ref = ref(work, d.after(), d.reasonCd(), memo);
        ref.put("before", d.before());
        log(p, req, "PAY_PG_WEBHOOK_INBOX", d.webhookInboxId(), ref);
        return d;
    }

    // ---------------------------------------------------------------- 도우미

    private long cancelId(String cancelNo) {
        Long id = refundMapper.findCancelIdByNo(cancelNo);
        if (id == null) throw new BusinessException(ErrorCode.PAYMENT_CANCEL_NOT_FOUND, "결제 취소가 없습니다.");
        return id;
    }

    private static void memo(String memo) {
        if (memo == null || memo.isBlank() || memo.strip().length() > 167)
            throw new BusinessException(ErrorCode.PAYMENT_MANUAL_INPUT_INVALID, "처리 메모(1~167자)가 필요합니다.");
    }

    private static Map<String, Object> ref(String work, String after, String note, String memo) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("작업", work);
        m.put("after", after);
        if (note != null) m.put("note", note);
        if (memo != null && !memo.isBlank()) m.put("memo", memo.strip());
        return m;
    }

    private static Map<String, Object> cancelRef(String work, CancelBody b, ManualResult r) {
        Map<String, Object> m = ref(work, r.paymentRefundProcessStatusCd(), null, b.memo());
        m.put("before", b.seenStatusCd());
        m.put("refundRequestId", r.refund().refundRequestId());
        m.put("refundRequestStatusCd", r.refund().refundRequestStatusCd());
        return m;
    }

    private Map<String, Object> logged(HttpServletRequest req, AdminPrincipal p, String type, Result r) {
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), type, "PAY_PAYMENT", r.subject(), r.condition(), null);
        return r.body();
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String table, long id, Map<String, Object> ref) {
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", "PAY_PAYMENT", req.getRemoteAddr(), JSON.writeValueAsString(ref),
                LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS), table, id);
    }
}
