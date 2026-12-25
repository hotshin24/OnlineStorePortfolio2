package com.shop.payable.service;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.history.StatusHistRow;
import com.shop.common.history.StatusHistory;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.payable.mapper.PayableMapper;
import com.shop.payable.mapper.PayableMapper.PaymentFilter;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 갚을 돈과 지급 조회. actions의 값이 null이면 할 수 있고, 글이면 막힌 까닭이고, 키가 없으면 보이지 않는 일이다 */
@Service
public class PayableQueryService {

    public record Page(int page, int size, long totalCnt, Map<String, Object> alerts, List<Map<String, Object>> items) {}

    private static final String MINE = "내가 요청한 지급입니다.";

    private final PayableMapper mapper;
    private final StatusHistory statusHistory;
    private final PolicyValues policy;
    private final Clock clock;

    public PayableQueryService(PayableMapper mapper, StatusHistory statusHistory, PolicyValues policy, Clock clock) {
        this.mapper = mapper;
        this.statusHistory = statusHistory;
        this.policy = policy;
        this.clock = clock;
    }

    /** 협력사마다 담을 수 있는 금액과 검수 전이라 담지 못하는 금액, 가장 가까운 법정 기한 */
    public List<Map<String, Object>> payableSuppliers() {
        List<Map<String, Object>> all = CamelRows.all(mapper.findPayableSuppliers());
        for (Map<String, Object> s : all) {
            long id = ((Number) s.get("supplierVendorId")).longValue();
            s.put("nearestLegalDueDt", due(id, mapper.findPayable(id)));
        }
        return all;
    }

    /** 이 협력사의 아직 지급에 담지 않은 대금. blockedReason이 null이면 담을 수 있다 */
    public Map<String, Object> payable(long supplierId) {
        List<Map<String, Object>> raw = mapper.findPayable(supplierId), ls = CamelRows.all(raw);
        for (Map<String, Object> l : ls) l.put("blockedReason", blockedReason(l));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("nearestLegalDueDt", due(supplierId, raw));
        out.put("ledgers", ls);
        return out;
    }

    /** 검수 전 규칙은 사용자 확인 대기. 답이 바뀌면 PurchaseLedgerService.requireInspected와 함께 고친다 */
    private static String blockedReason(Map<String, Object> l) {
        long left = ((Number) l.get("uninspectedQty")).longValue();
        return left > 0 ? "검수 전 " + left + "장. 검수를 마치면 담을 수 있습니다." : null;
    }

    private LocalDate due(long supplierId, List<Map<String, Object>> ledgers) {
        List<Long> ids = ledgers.stream().map(l -> ((Number) l.get("PURCHASE_LEDGER_ID")).longValue()).toList();
        if (ids.isEmpty()) return null;
        PaymentDue d = PaymentDue.of(mapper.findSubcontractReceiptDates(ids), mapper.findAgreedInvoiceDay(supplierId), policy.number(PolicyKey.SOURCING_SUBCONTRACT_PAYMENT_DUE_DAYS));
        return d == null ? null : d.legalDueDt();
    }

    /** @param dueWithinDays 법정 기한이 며칠 안이거나 지난 것만. 없으면 null */
    public Page payments(String no, Long supplierId, String status, LocalDate from, LocalDate to, Long approver, Integer dueWithinDays, int page, int size) {
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        LocalDate today = LocalDate.now(clock);
        PaymentFilter f = new PaymentFilter(no == null || no.isBlank() ? null : no.strip(), supplierId, status, from, to, approver, dueWithinDays == null ? null : today.plusDays(Math.clamp(dueWithinDays, 0, 60)));
        List<Map<String, Object>> items = CamelRows.all(mapper.findPayments(f, s, (long) (p - 1) * s));
        for (Map<String, Object> x : items) deadline(x, today);
        return new Page(p, s, mapper.countPayments(f), CamelRows.one(mapper.findPaymentAlerts(today)), items);
    }

    public long paymentId(String paymentNo) {
        Long id = mapper.findPaymentId(paymentNo);
        if (id == null) throw new BusinessException(ErrorCode.SUPPLIER_PAYMENT_NOT_FOUND, "지급이 없습니다: " + paymentNo);
        return id;
    }

    public Map<String, Object> payment(String paymentNo, long me, boolean canWrite, boolean canApprove) {
        long id = paymentId(paymentNo);
        Map<String, Object> d = CamelRows.one(mapper.findPayment(id));
        String st = (String) d.get("supplierPaymentStatusCd");
        deadline(d, LocalDate.now(clock));
        // 이체 번호는 송금을 시작한 사람만 본다. 응답이 끊겨 다시 열어도 같은 번호가 보인다
        StatusHistRow sending = d.get("transferReferenceNo") == null ? null : statusHistory.last("SCM_SUPPLIER_PAYMENT", id, "SUPPLIER_PAYMENT_STATUS_CD", "SENDING");
        boolean mySending = sending != null && String.valueOf(me).equals(sending.getCreatedBy());
        d.put("transferStartedByMe", mySending);
        if (!mySending) d.remove("transferReferenceNo");
        List<Map<String, Object>> ls = CamelRows.all(mapper.findLedgersOfPayment(id));
        d.put("ledgers", ls);
        // 담은 뒤에 정정된 대금. 이 지급의 금액은 그대로이고 차이는 다음 지급에 담긴다
        d.put("correctedLedgerCnt", ls.stream().filter(l -> l.get("correctedByLedgerId") != null && ls.stream().noneMatch(x -> l.get("correctedByLedgerId").equals(x.get("purchaseLedgerId")))).count());
        d.put("statusHistory", CamelRows.all(mapper.findPaymentHist(id)));

        Object by = d.get("requestedByAdminUserId");
        String mine = by != null && ((Number) by).longValue() == me ? MINE : null;
        Map<String, String> a = new LinkedHashMap<>();
        if (canWrite) {
            if ("DRAFT".equals(st)) a.put("edit", null);
            if (Set.of("DRAFT", "SUPPLIER_CONFIRMED").contains(st)) a.put("confirmBySupplier", null);
            if ("SUPPLIER_CONFIRMED".equals(st)) {
                a.put("request", ls.stream().anyMatch(l -> blockedReason(l) != null) ? "검수가 끝나지 않은 물건이 있습니다." : null);
                a.put("reopen", null);
            }
            if (Set.of("DRAFT", "SUPPLIER_CONFIRMED", "REQUESTED", "APPROVED").contains(st)) a.put("cancel", null);
            if ("FAILED".equals(st)) a.put("retry", null);
        }
        if (canApprove) {
            if ("REQUESTED".equals(st)) a.put("approve", mine);
            if (Set.of("REQUESTED", "APPROVED").contains(st)) a.put("sendBack", mine);
            if ("APPROVED".equals(st)) a.put("startTransfer", mine);
            if (Set.of("SENDING", "RESULT_UNKNOWN").contains(st)) a.put("complete", mine);
            if ("SENDING".equals(st)) a.put("markUnknown", mine);
            if (Set.of("SENDING", "RESULT_UNKNOWN", "PAID").contains(st)) a.put("fail", mine);
        }
        d.put("actions", a);
        return d;
    }

    private static void deadline(Map<String, Object> p, LocalDate today) {
        Object due = p.get("legalDueDt");
        boolean open = !Set.of("PAID", "RECONCILED", "CANCELED").contains((String) p.get("supplierPaymentStatusCd"));
        p.put("legalDueRemainingDays", due == null || !open ? null : java.time.temporal.ChronoUnit.DAYS.between(today, LocalDate.parse(due.toString())));
    }
}
