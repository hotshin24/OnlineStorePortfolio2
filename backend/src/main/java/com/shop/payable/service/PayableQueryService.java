package com.shop.payable.service;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.history.StatusHistRow;
import com.shop.common.history.StatusHistory;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.importing.service.ExchangeRateService;
import com.shop.common.web.ErrorCode;
import com.shop.payable.mapper.PayableMapper;
import com.shop.payable.mapper.PayableMapper.PaymentFilter;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.HashMap;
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
    private final AccountProofCheckRules proofs;
    private final PolicyValues policy;
    private final Clock clock;

    public PayableQueryService(PayableMapper mapper, StatusHistory statusHistory, AccountProofCheckRules proofs, PolicyValues policy, Clock clock) {
        this.mapper = mapper;
        this.statusHistory = statusHistory;
        this.proofs = proofs;
        this.policy = policy;
        this.clock = clock;
    }

    /** 협력사마다 지금 담을 수 있는 금액, 검수 전이라 담지 못하는 금액, 가장 가까운 법정 기한. 기한은 검수와 상관없이 받은 날부터 센다 */
    public List<Map<String, Object>> payableSuppliers() {
        List<Map<String, Object>> all = CamelRows.all(mapper.findPayableSuppliers());
        for (Map<String, Object> s : all) {
            Map<String, Object> p = payable(((Number) s.get("supplierVendorId")).longValue());
            for (String k : List.of("payableAmt", "uninspectedAmt", "amounts", "nearestLegalDueDt", "legalOverdue")) s.put(k, p.get(k));
        }
        return all;
    }

    /**
     * 이 협력사의 아직 지급에 담지 않은 대금. 줄마다 payableQty(지금 담을 수 있는 수량), deemedQty(그 가운데 합격 간주), preselect(미리 골라 둘 줄: 검수를 마친 확정, 승인된 차감, 정정 짝), blockedReason(null이면 그대로 담음), legalDueDt.
     * deliveries는 납품마다 받은 수량, 검수한 수량, 불량(undecided는 아직 정하지 않은 것), deemed(합격 간주: 검수 전인데 통지 기한이 지남), 이미 담긴 수량
     */
    public Map<String, Object> payable(long supplierId) {
        List<Map<String, Object>> ls = CamelRows.all(mapper.findPayable(supplierId));
        Integer day = mapper.findAgreedInvoiceDay(supplierId);
        int days = policy.number(PolicyKey.SOURCING_SUBCONTRACT_PAYMENT_DUE_DAYS), noticeDays = policy.number(PolicyKey.SOURCING_INSPECTION_NOTICE_DUE_DAYS);
        LocalDate today = LocalDate.now(clock), nearest = null;
        Map<Object, DeliveryQty> ds = new LinkedHashMap<>();
        if (!ls.isEmpty()) for (Map<String, Object> m : mapper.deliveriesOf(ls.stream().map(l -> ((Number) l.get("purchaseLedgerId")).longValue()).toList())) ds.put(m.get("DELIVERY_KEY"), DeliveryQty.of(m, today, noticeDays));
        Map<Object, BigDecimal> left = new HashMap<>();
        ds.forEach((k, d) -> left.put(k, BigDecimal.valueOf(d.payable() - d.inPayment())));
        Map<Object, BigDecimal> real = new HashMap<>();   // 실제로 검수해서 담을 수 있는 수량
        ds.forEach((k, d) -> real.put(k, BigDecimal.valueOf(d.payable() - d.deemed() - d.inPayment())));
        for (Map<String, Object> l : ls)   // 이미 담긴 대금을 되돌린 줄을 함께 담으면 그만큼 자리가 난다
            if (l.get("originalPaymentNo") != null && l.get("deliveryKey") != null) for (Map<Object, BigDecimal> x : List.of(left, real)) x.merge(l.get("deliveryKey"), dec(l, "ledgerQty").negate(), BigDecimal::add);
        Map<Object, BigDecimal> can = new java.util.TreeMap<>(), wait = new java.util.TreeMap<>();   // 통화마다
        for (Map<String, Object> l : ls) {
            BigDecimal qty = dec(l, "ledgerQty"), amt = dec(l, "foreignAmt"), ok = qty, deemed = BigDecimal.ZERO;
            boolean live = "CONFIRM".equals(l.get("purchaseLedgerEventCd")) && l.get("correctedByLedgerId") == null && l.get("deliveryKey") != null;
            if (live) {
                ok = qty.min(left.get(l.get("deliveryKey"))).max(BigDecimal.ZERO);
                left.merge(l.get("deliveryKey"), ok.negate(), BigDecimal::add);
                deemed = ok.subtract(real.get(l.get("deliveryKey")).max(BigDecimal.ZERO)).max(BigDecimal.ZERO);
                real.merge(l.get("deliveryKey"), ok.negate(), BigDecimal::add);
            }
            BigDecimal part = ok.compareTo(qty) == 0 ? amt : amt.multiply(ok).divide(qty, ExchangeRateService.digits((String) l.get("currencyCd")), RoundingMode.HALF_UP);
            can.merge(l.get("currencyCd"), part, BigDecimal::add);
            wait.merge(l.get("currencyCd"), amt.subtract(part), BigDecimal::add);
            l.put("payableQty", ok);
            l.put("deemedQty", deemed);
            l.put("preselect", ok.compareTo(qty) == 0 && deemed.signum() == 0);
            l.put("blockedReason", ok.compareTo(qty) == 0 ? null : n(qty) + "장 가운데 " + n(ok) + "장을 담을 수 있습니다. 나머지는 검수 전이거나 정하지 않은 불량입니다.");
            LocalDate due = "CONFIRM".equals(l.get("purchaseLedgerEventCd")) && "Y".equals(l.get("subcontractActAppliedYn")) && l.get("arrivedAt") instanceof LocalDateTime at
                    ? PaymentDue.of(List.of(at.toLocalDate()), day, days).legalDueDt() : null;
            l.put("legalDueDt", due);
            if (due != null && live && (nearest == null || due.isBefore(nearest))) nearest = due;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("nearestLegalDueDt", nearest);
        out.put("legalOverdue", nearest != null && nearest.isBefore(today));
        out.put("payableAmt", can.getOrDefault("KRW", BigDecimal.ZERO));   // 원화만. 외화는 amounts
        out.put("uninspectedAmt", wait.getOrDefault("KRW", BigDecimal.ZERO));
        Map<Object, BigDecimal> back = new HashMap<>();
        for (Map<String, Object> m : mapper.findRefundable(supplierId)) back.put(m.get("CURRENCY_CD"), new BigDecimal(m.get("AMT").toString()).max(BigDecimal.ZERO));
        // refundableAmt: 협력사에게 돌려받을 수 있는 돈 = 닫지 않은 차감과 되돌린 줄 - 이미 돌려받은 돈 (WC-446 A)
        out.put("amounts", can.keySet().stream().map(c -> Map.of("currencyCd", c, "payableAmt", can.get(c), "uninspectedAmt", wait.get(c), "refundableAmt", back.getOrDefault(c, BigDecimal.ZERO))).toList());
        out.put("deliveries", ds);
        out.put("ledgers", ls);
        return out;
    }

    /** 발주 줄마다 받은 수량, 검수한 수량, 검수 전, 불량, 대체 납품 수량과 매입, 차감, 치른 금액, 처리 중, 남은 금액 (세금 제외) */
    public List<Map<String, Object>> settlement(long supplierId, String orderNo) { return CamelRows.all(mapper.findSettlement(supplierId, orderNo)); }

    private static BigDecimal dec(Map<String, Object> m, String k) { return new BigDecimal(m.get(k).toString()); }

    private static String n(BigDecimal q) { return q.stripTrailingZeros().toPlainString(); }

    /** @param dueWithinDays 법정 기한이 며칠 안이거나 지난 것만. 없으면 null */
    public Page payments(String no, Long supplierId, String status, LocalDate from, LocalDate to, Long approver, Integer dueWithinDays, int page, int size) {
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        LocalDate today = LocalDate.now(clock);
        PaymentFilter f = new PaymentFilter(no == null || no.isBlank() ? null : no.strip(), supplierId, status, from, to, approver, dueWithinDays == null ? null : today.plusDays(Math.clamp(dueWithinDays, 0, 60)));
        List<Map<String, Object>> items = CamelRows.all(mapper.findPayments(f, s, (long) (p - 1) * s));
        for (Map<String, Object> x : items) {
            nettingDue(x);
            deadline(x, today);
        }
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
        nettingDue(d);
        deadline(d, LocalDate.now(clock));
        // 이체 번호는 송금을 시작한 사람만 본다. 응답이 끊겨 다시 열어도 같은 번호가 보인다
        StatusHistRow sending = d.get("transferReferenceNo") == null ? null : statusHistory.last("SCM_SUPPLIER_PAYMENT", id, "SUPPLIER_PAYMENT_STATUS_CD", "SENDING");
        boolean mySending = sending != null && String.valueOf(me).equals(sending.getCreatedBy());
        d.put("transferStartedByMe", mySending);
        if (!mySending) d.remove("transferReferenceNo");
        List<Map<String, Object>> ls = CamelRows.all(mapper.findLedgersOfPayment(id));
        d.put("ledgers", ls);
        LocalDate today = LocalDate.now(clock);
        int noticeDays = policy.number(PolicyKey.SOURCING_INSPECTION_NOTICE_DUE_DAYS);
        List<DeliveryQty> ds = ls.isEmpty() ? List.of() : mapper.deliveriesOf(ls.stream().map(l -> ((Number) l.get("purchaseLedgerId")).longValue()).toList()).stream().map(m -> DeliveryQty.of(m, today, noticeDays)).toList();
        d.put("deemedQty", ds.stream().mapToLong(DeliveryQty::deemedInPayment).sum());
        // 담은 뒤에 정정된 대금. 이 지급의 금액은 그대로이고 차이는 다음 지급에 담긴다
        d.put("correctedLedgerCnt", ls.stream().filter(l -> l.get("correctedByLedgerId") != null && ls.stream().noneMatch(x -> l.get("correctedByLedgerId").equals(x.get("purchaseLedgerId")))).count());
        d.put("statusHistory", CamelRows.all(mapper.findPaymentHist(id)));
        if (d.get("transferAttempt") instanceof ArrayNode tried) names(tried);

        Object by = d.get("requestedByAdminUserId");
        String mine = by != null && ((Number) by).longValue() == me ? MINE : null;
        Map<String, String> a = new LinkedHashMap<>();
        if (canWrite) {
            if ("DRAFT".equals(st)) a.put("edit", null);
            if (Set.of("DRAFT", "SUPPLIER_CONFIRMED").contains(st)) a.put("confirmBySupplier", null);
            if ("SUPPLIER_CONFIRMED".equals(st)) {
                a.put("request", ds.stream().anyMatch(x -> x.after() > x.payable()) ? "담은 뒤 검수나 입고가 바뀌어 담을 수 있는 수량보다 많습니다. 다시 열어 대금을 골라 주세요." : null);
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
            if (Set.of("SENDING", "RESULT_UNKNOWN", "PAID").contains(st) && !"NETTING".equals(d.get("supplierPaymentTypeCd"))) a.put("fail", mine);
        }
        Boolean failed = proofs.paymentFailed(id);   // 승인한 계좌나 금액과 다름. 키가 없어 볼 수 없으면 null (WC-457 A)
        d.put("accountProofFailed", failed);
        if (!Boolean.FALSE.equals(failed)) for (String k : List.of("approve", "startTransfer"))
            if (a.containsKey(k)) a.put(k, failed == null ? "계좌를 확인하는 키가 서버에 없어 처리할 수 없습니다." : AccountProof.BLOCKED);
        if (Boolean.TRUE.equals(failed) && a.containsKey("sendBack")) a.put("sendBack", "승인한 때와 달라진 지급입니다. 되살리지 말고 취소한 뒤 새 지급을 만드세요.");
        d.put("actions", a);
        return d;
    }

    /** 끝난 송금 시도에 사람 이름을 붙인다 (저장된 값은 번호뿐이다) */
    private void names(ArrayNode attempts) {
        Map<Long, String> names = new LinkedHashMap<>();
        for (JsonNode a : attempts) ((ObjectNode) a).remove("evidenceFilePath");   // 서버 경로는 화면에 주지 않는다. 파일은 은행 증거 API로 받는다
        for (JsonNode a : attempts) for (String who : List.of("startedBy", "confirmedBy")) {
            JsonNode id = a.get(who + "AdminUserId");
            if (id != null && !id.isNull()) ((ObjectNode) a).put(who + "AdminNm", names.computeIfAbsent(id.asLong(), mapper::findAdminNm));
        }
    }

    /** 서로 지움은 기한 칸이 비어 있다. 담은 대금에서 다시 세어, 기한을 넘긴 사실이 가려지지 않게 한다 */
    private void nettingDue(Map<String, Object> p) {
        if (!"NETTING".equals(p.get("supplierPaymentTypeCd"))) return;
        List<Long> ids = mapper.findLedgersOfPayment(paymentId((String) p.get("supplierPaymentNo"))).stream().map(l -> ((Number) l.get("PURCHASE_LEDGER_ID")).longValue()).toList();
        PaymentDue due = ids.isEmpty() ? null : PaymentDue.of(mapper.findSubcontractReceiptDates(ids), mapper.findAgreedInvoiceDay(((Number) p.get("supplierVendorId")).longValue()), policy.number(PolicyKey.SOURCING_SUBCONTRACT_PAYMENT_DUE_DAYS));
        if (due != null) p.put("legalDueDt", due.legalDueDt());
    }

    private static void deadline(Map<String, Object> p, LocalDate today) {
        Object due = p.get("legalDueDt");
        boolean open = !Set.of("PAID", "RECONCILED", "CANCELED").contains((String) p.get("supplierPaymentStatusCd"));
        p.put("legalDueRemainingDays", due == null || !open ? null : java.time.temporal.ChronoUnit.DAYS.between(today, LocalDate.parse(due.toString())));
        // 법정 기한을 넘기면 지연 이자가 생긴다. 이자율은 공식 고시를 확인하기 전이라 금액은 계산하지 않고, 원금 지급은 막지 않는다 (기준값-4차 조건부 A)
        LocalDate until = p.get("paidAt") instanceof LocalDateTime at ? at.toLocalDate() : today;
        p.put("lateInterestArisen", "Y".equals(p.get("subcontractActAppliedYn")) && due != null && !"CANCELED".equals(p.get("supplierPaymentStatusCd")) && LocalDate.parse(due.toString()).isBefore(until));
        // 외화를 보낸 날의 환율: 실제 나간 원화 ÷ 외화 (WC-451 조건부 A)
        if (!"KRW".equals(p.get("currencyCd")) && p.get("paidAt") != null && p.get("paymentKrwAmt") != null)
            p.put("paidRateVal", dec(p, "paymentKrwAmt").divide(dec(p, "paymentForeignAmt"), 6, RoundingMode.HALF_UP));
    }
}
