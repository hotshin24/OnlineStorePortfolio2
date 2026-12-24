package com.shop.admin.query;

import com.shop.admin.query.AdminQueryService.Page;
import com.shop.admin.query.AdminQueryService.Paging;
import com.shop.admin.query.AdminQueryService.Result;
import com.shop.admin.query.AdminExcelExporter.Col;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 관리자 결제·환불 조회와 예외 처리함 (구현 IM-495 A·IM-496 A·IM-502 A).
 * <ul>
 *   <li>결제·환불 목록·상세는 주문 조회와 같은 조회 규칙: 사유 머리글, 기간 기본 7일·최대 92일(주문 조회 설정값을 같이 씀, 반영 해석), 번호 조건이면 기간 없음, 쪽 번호.</li>
 *   <li>입금자명·휴대폰 결제 번호·환불 계좌 원문은 가림 해제로만 (PAY_PAYMENT, PII_UNMASK). 상세에는 PG가 준 마스킹 값과 있는지 여부만.</li>
 *   <li>예외 처리함은 이름·연락처를 보이지 않아 접속 기록을 남기지 않는다. 결제 행은 사유의 급한 순서 그룹(PYC-18 A), 취소 행은 환급 기한 순.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class AdminPaymentQueryService {

    private static final String PAY = "PAY_PAYMENT", REFUND = "PAY_REFUND_REQUEST";

    public static final Set<String> PAYMENT_GROUPS = Set.of("DEPOSITOR", "MOBILE_PHONE", "REFUND_ACCOUNT");
    /** 결제 예외 사유의 급한 순서 (돈 → 상태 → 외부 처리 → 문의·기타, PYC-18 A, 관리자 결제 화면 예외 처리함 정렬) */
    static final List<String> PAYMENT_REASON_ORDER = List.of("DEPOSIT_CORRECTION", "DEPOSIT_AMOUNT_MISMATCH", "INQUIRY_LIMIT_EXCEEDED",
            "STATUS_MISMATCH", "PG_CODE_UNMAPPED", "PG_CONSOLE_CANCEL_CHECK_FAILED", "ESCROW_REGISTRATION_FAILED", "CUSTOMER_INQUIRY", "OTHER");
    public static final int EXCEPTION_LIMIT = 200;

    public record PaymentSearch(LocalDate from, LocalDate to, String status, String orderNo, String paymentNo,
                                String memberNo, String method, String purpose, String failureReason, boolean manualOpen, boolean abnormal,
                                String displayStatus) {
        /** 관리자 03 전 호출과 같은 5개 조건 */
        public PaymentSearch(LocalDate from, LocalDate to, String status, String orderNo, String paymentNo) {
            this(from, to, status, orderNo, paymentNo, null, null, null, null, false, false, null);
        }

        /** 표시 상태 조건 전 (IM-949 B 전) */
        public PaymentSearch(LocalDate from, LocalDate to, String status, String orderNo, String paymentNo,
                             String memberNo, String method, String purpose, String failureReason, boolean manualOpen, boolean abnormal) {
            this(from, to, status, orderNo, paymentNo, memberNo, method, purpose, failureReason, manualOpen, abnormal, null);
        }
    }

    /** 환불 요청 목록 조건 (회원번호는 IM-950 A) */
    public record RefundSearch(LocalDate from, LocalDate to, String status, String holdReasonCd, LocalDate dueBy, String orderNo, String memberNo) {
        public RefundSearch(LocalDate from, LocalDate to, String status, String holdReasonCd, LocalDate dueBy, String orderNo) {
            this(from, to, status, holdReasonCd, dueBy, orderNo, null);
        }
    }

    static final AdminExcelExporter.Sheet PAYMENT_SHEET = new AdminExcelExporter.Sheet("PAY_PAYMENT", "payment", List.of(
            new Col("PAYMENT_NO", "결제번호"), new Col("ORDER_NO", "주문번호"), new Col("PAYMENT_SN", "결제 차수"),
            new Col("PAYMENT_PURPOSE_CD", "결제 용도", PAY), new Col("PAYMENT_DISPLAY_STATUS_CD", "결제 상태 (취소 포함)", PAY),
            new Col("PAYMENT_STATUS_CD", "승인 상태", PAY), new Col("PAYMENT_FAILURE_REASON_CD", "실패 사유", PAY), new Col("ABNORMAL_APPROVAL_YN", "이상 승인"),
            new Col("PAYMENT_METHOD_CD", "결제 수단", PAY), new Col("PG_CD", "결제 대행사"), new Col("REQUEST_AMT", "요청 금액"),
            new Col("APPROVED_AMT", "승인 금액"), new Col("PG_CANCELED_AMT", "취소 금액"), new Col("REFUND_PENDING_AMT", "환불 처리 중 금액"),
            new Col("REFUNDABLE_AMT", "환불 가능 잔액"), new Col("CREATED_AT", "결제 생성 일시"), new Col("APPROVED_AT", "승인 일시"),
            new Col("FAILED_AT", "실패 일시"), new Col("EXPIRED_AT", "만료 일시"), new Col("MANUAL_CHECK_REQUIRED_YN", "예외 수동 처리"),
            new Col("MANUAL_CHECK_REASON_CD", "예외 사유", "PAY_PAYMENT_PROCESSING"), new Col("MANUAL_CHECK_RESOLVED_AT", "예외 완료 일시")));
    static final AdminExcelExporter.Sheet REFUND_SHEET = new AdminExcelExporter.Sheet("PAY_PAYMENT", "refund_request", List.of(
            new Col("REFUND_REQUEST_ID", "환불 요청 번호"), new Col("ORDER_NO", "주문번호"), new Col("TARGET_PAYMENT_NO", "대상 결제번호"),
            new Col("PAYMENT_REFUND_REASON_CD", "환불 사유", REFUND), new Col("REFUND_REQUEST_STATUS_CD", "처리 상태", REFUND),
            new Col("REFUND_HOLD_REASON_CD", "보류 사유", REFUND), new Col("REFUND_TOTAL_AMT", "환불 금액 합계"), new Col("PAYMENT_REFUND_AMT", "PG 환불 금액"),
            new Col("POINT_RESTORE_AMT", "적립금 복원"), new Col("DEPOSIT_RESTORE_AMT", "예치금 복원"), new Col("PAYMENT_REFUND_COMPLETED_AMT", "환불 완료 금액"),
            new Col("REQUESTED_AT", "요청 일시"), new Col("REFUND_BASE_DT", "기산일"), new Col("REFUND_DUE_DT", "환급 기한"),
            new Col("COMPLETED_AT", "완료 일시"), new Col("REFUND_HOLD_STARTED_AT", "보류 시작 일시")));

    private final AdminExcelExporter exporter;
    private final AdminPaymentMapper mapper;
    private final AdminQueryProperties props;
    private final FieldCipher cipher;
    private final Clock clock;

    public AdminPaymentQueryService(AdminPaymentMapper mapper, AdminQueryProperties props, FieldCipher cipher, Clock clock, AdminExcelExporter exporter) {
        this.exporter = exporter;
        this.mapper = mapper;
        this.props = props;
        this.cipher = cipher;
        this.clock = clock;
    }

    public Page payments(PaymentSearch s, Paging p) {
        StringBuilder c = new StringBuilder("결제 목록");
        AdminPaymentMapper.Filter f = paymentFilter(s, c);
        int[] pg = paging(p, c);
        long total = mapper.countPayments(f);
        return new Page(pg[0], pg[1], total, total == 0 ? List.of() : mapper.findPayments(f, (pg[0] - 1) * pg[1], pg[1]), c.toString());
    }

    /** 결제 목록 엑셀: 목록과 같은 조건·순서 (구현 IM-650 A) */
    public AdminExcelExporter.File exportPayments(PaymentSearch s, String reason, long adminUserId, String ip) {
        AdminExcelExporter.requireReason(reason);
        StringBuilder c = new StringBuilder("결제 목록");
        AdminPaymentMapper.Filter f = paymentFilter(s, c);
        return exporter.export(PAYMENT_SHEET, reason, c.toString(), mapper.countPayments(f), n -> mapper.findPayments(f, 0, n), adminUserId, ip);
    }

    /** 환불 요청 목록 엑셀 (구현 IM-650 A) */
    public AdminExcelExporter.File exportRefunds(RefundSearch s, String reason, long adminUserId, String ip) {
        AdminExcelExporter.requireReason(reason);
        StringBuilder c = new StringBuilder("환불 요청 목록");
        AdminPaymentMapper.Filter f = refundFilter(s, c);
        return exporter.export(REFUND_SHEET, reason, c.toString(), mapper.countRefunds(f), n -> mapper.findRefunds(f, 0, n), adminUserId, ip);
    }

    private AdminPaymentMapper.Filter paymentFilter(PaymentSearch s, StringBuilder c) {
        AdminPaymentMapper.Filter f = new AdminPaymentMapper.Filter();
        // 결제 상태(표시, 취소 포함)와 승인 결과를 따로 거름 (관리자 32 IM-949 B)
        f.displayStatus = cond(c, "결제 상태", s.displayStatus());
        f.status = cond(c, "승인 결과", s.status());
        f.orderNo = cond(c, "주문번호", s.orderNo());
        f.paymentNo = cond(c, "결제번호", s.paymentNo());
        f.memberNo = cond(c, "회원번호", s.memberNo());
        f.method = cond(c, "수단", s.method());
        f.purpose = cond(c, "용도", s.purpose());
        f.failureReason = cond(c, "실패 사유", s.failureReason());
        f.manualOpen = s.manualOpen();
        if (f.manualOpen) c.append(", 예외 미처리만");
        f.abnormal = s.abnormal();
        if (f.abnormal) c.append(", 이상 승인만");
        period(f, c, "결제 생성 일시", s.from(), s.to(), f.orderNo != null || f.paymentNo != null);
        return f;
    }

    public Result payment(String paymentNo) {
        Map<String, Object> p = mapper.findPayment(paymentNo);
        if (p == null) throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "결제가 없습니다.");
        long paymentId = num(p.get("PAYMENT_ID"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("payment", p);
        body.put("processing", mapper.findPaymentProcessing(paymentId));
        body.put("methodDetail", mapper.findPaymentMethodDetail(paymentId));
        body.put("cancels", mapper.findPaymentCancels(paymentId));
        body.put("refundRequests", mapper.findOrderRefundRequests(num(p.get("ORDER_ID"))));
        return new Result(body, subject(p), null, AdminQueryService.orderCondition(p.get("ORDER_NO"), null));
    }

    /** 가림 해제: DEPOSITOR 입금자명, MOBILE_PHONE 휴대폰 결제 번호, REFUND_ACCOUNT 환불 계좌·예금주 (IM-496 A) */
    public Result unmaskPayment(String paymentNo, Collection<String> groups) {
        Set<String> g = groups(groups);
        Map<String, Object> p = mapper.findPayment(paymentNo);
        if (p == null) throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "결제가 없습니다.");
        long paymentId = num(p.get("PAYMENT_ID"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("paymentNo", paymentNo);
        Map<String, Object> pii = mapper.findPaymentPii(paymentId);
        if (g.contains("DEPOSITOR")) body.put("depositorNm", pii == null ? null : pii.get("DEPOSITOR_NM"));
        if (g.contains("MOBILE_PHONE")) body.put("mobilePhoneNumber", pii == null ? null : decrypt(pii.get("MOBILE_PHONE_NUMBER_ENC")));
        if (g.contains("REFUND_ACCOUNT")) {
            List<Map<String, Object>> accounts = new ArrayList<>();
            for (Map<String, Object> a : mapper.findCancelAccountPii(paymentId)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("cancelNo", a.get("CANCEL_NO"));
                m.put("refundBankCd", a.get("REFUND_BANK_CD"));
                m.put("refundAccountNumber", decrypt(a.get("REFUND_ACCOUNT_NUMBER_ENC")));
                m.put("refundAccountHolderNm", a.get("REFUND_ACCOUNT_HOLDER_NM"));
                accounts.add(m);
            }
            body.put("refundAccounts", accounts);
        }
        body.put("groups", g);
        return new Result(body, subject(p), null, AdminQueryService.orderCondition(p.get("ORDER_NO"), g));
    }

    public Page refunds(RefundSearch s, Paging p) {
        StringBuilder c = new StringBuilder("환불 요청 목록");
        AdminPaymentMapper.Filter f = refundFilter(s, c);
        int[] pg = paging(p, c);
        long total = mapper.countRefunds(f);
        return new Page(pg[0], pg[1], total, total == 0 ? List.of() : mapper.findRefunds(f, (pg[0] - 1) * pg[1], pg[1]), c.toString());
    }

    private AdminPaymentMapper.Filter refundFilter(RefundSearch s, StringBuilder c) {
        AdminPaymentMapper.Filter f = new AdminPaymentMapper.Filter();
        f.status = cond(c, "상태", s.status());
        f.holdReasonCd = cond(c, "보류 사유", s.holdReasonCd());
        f.orderNo = cond(c, "주문번호", s.orderNo());
        f.memberNo = cond(c, "회원번호", s.memberNo());
        if (s.dueBy() != null) {
            f.dueBy = s.dueBy();
            c.append(", 환급 기한≤").append(s.dueBy());
        }
        period(f, c, "요청 일시", s.from(), s.to(), f.orderNo != null || f.dueBy != null || f.holdReasonCd != null);
        // 회원번호만 주면 기간은 결제 목록과 같이 그대로 둠 (한 회원의 여러 건)
        return f;
    }

    public Result refund(long refundRequestId) {
        Map<String, Object> r = mapper.findRefund(refundRequestId);
        if (r == null) throw new BusinessException(ErrorCode.REFUND_REQUEST_NOT_FOUND, "환불 요청이 없습니다.");
        Map<String, Object> body = new LinkedHashMap<>();
        Long memberId = r.get("MEMBER_ID") == null ? null : num(r.remove("MEMBER_ID"));
        body.put("refundRequest", r);
        body.put("cancels", mapper.findRefundCancels(refundRequestId));
        return new Result(body, com.shop.admin.query.PiiAccessLogger.Subject.order(memberId, (String) r.get("ORDER_NO")), null,
                AdminQueryService.orderCondition(r.get("ORDER_NO"), null));
    }

    /** 예외 처리함: 결제 행·취소 행 (처리 완료 포함 선택) */
    public Map<String, Object> exceptions(boolean includeResolved) {
        List<Map<String, Object>> payments = new ArrayList<>(mapper.findPaymentExceptions(includeResolved, EXCEPTION_LIMIT));
        payments.sort(Comparator.<Map<String, Object>>comparingInt(m -> m.get("MANUAL_CHECK_RESOLVED_AT") == null ? 0 : 1)
                .thenComparingInt(m -> {
                    int i = PAYMENT_REASON_ORDER.indexOf(String.valueOf(m.get("MANUAL_CHECK_REASON_CD")));
                    return i < 0 ? PAYMENT_REASON_ORDER.size() : i;
                }));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("payments", payments);
        body.put("cancels", mapper.findCancelExceptions(includeResolved, EXCEPTION_LIMIT));
        return body;
    }

    // ---------------------------------------------------------------- 도우미

    private static com.shop.admin.query.PiiAccessLogger.Subject subject(Map<String, Object> p) {
        Object m = p.get("MEMBER_ID");
        return com.shop.admin.query.PiiAccessLogger.Subject.order(m == null ? null : num(m), (String) p.get("ORDER_NO"));
    }

    private static Set<String> groups(Collection<String> groups) {
        if (groups == null || groups.isEmpty() || !PAYMENT_GROUPS.containsAll(groups))
            throw new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, "가림 해제 묶음은 " + PAYMENT_GROUPS + " 중에서 고릅니다.");
        return Set.copyOf(groups);
    }

    private static String cond(StringBuilder c, String label, String v) {
        String s = v == null || v.isBlank() ? null : v.strip();
        if (s != null) c.append(", ").append(label).append('=').append(s);
        return s;
    }

    /** 주문 조회와 같은 기간 규칙 (IM-317 A): 둘 다 비었고 한 건 조건이면 기간 없음, 아니면 기본 일수, 상한 넘거나 거꾸로면 400 */
    private void period(AdminPaymentMapper.Filter f, StringBuilder c, String label, LocalDate from, LocalDate to, boolean exact) {
        if (from == null && to == null && exact) return;
        int defaultDays = props.orderDefaultDays(), maxDays = props.orderMaxDays();
        LocalDate today = LocalDate.now(clock);
        LocalDate t = to != null ? to : from != null ? from.plusDays(defaultDays - 1) : today;
        LocalDate fr = from != null ? from : t.minusDays(defaultDays - 1);
        if (fr.isAfter(t)) throw new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, "조회 시작일이 종료일보다 늦습니다.");
        if (ChronoUnit.DAYS.between(fr, t) + 1 > maxDays)
            throw new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, label + " 기간은 " + maxDays + "일까지입니다.");
        f.from = fr.atStartOfDay();
        f.to = t.plusDays(1).atStartOfDay();
        c.append(", ").append(label).append('=').append(fr).append('~').append(t);
    }

    private int[] paging(Paging p, StringBuilder c) {
        int page = p.page() == null ? 1 : p.page();
        int size = p.size() == null ? props.pageDefaultSize() : p.size();
        if (page < 1 || size < 1 || size > props.pageMaxSize())
            throw new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, "쪽 번호는 1부터, 쪽 크기는 1~" + props.pageMaxSize() + "입니다.");
        c.append(", 쪽=").append(page).append('/').append(size);
        return new int[]{page, size};
    }

    private String decrypt(Object enc) {
        return enc instanceof byte[] b ? cipher.decryptToString(b) : null;
    }

    private static long num(Object v) {
        return ((Number) v).longValue();
    }
}
