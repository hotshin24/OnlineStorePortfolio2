package com.shop.payable.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.payable.domain.PurchaseLedgerRow;
import com.shop.payable.domain.VendorReturnRow;
import com.shop.payable.mapper.PayableMapper;
import com.shop.payable.mapper.PayableRowMapper;
import com.shop.warehouse.service.ReceiptOutcomeHandler.Line;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 매입 확정 원장 (WC-240 A, WC-407 A). 갚을 돈이 생기거나 줄 때마다 1행이고, 고치거나 지우지 않는다. 틀리면 뒤집은 행을 더한다.
 * 바뀌는 칸은 지급 번호 하나뿐이다: 비어 있을 때만 채우고, 지급을 취소할 때 비운다.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class PurchaseLedgerService {

    private final PayableMapper mapper;
    private final PayableRowMapper rows;

    public PurchaseLedgerService(PayableMapper mapper, PayableRowMapper rows) {
        this.mapper = mapper;
        this.rows = rows;
    }

    /** 매입 확정. 원장 키가 하나뿐이라 같은 입고 줄이 두 번 들어가지 않는다 */
    public void confirm(Line l, LocalDateTime arrivedAt) {
        PurchaseLedgerRow r = new PurchaseLedgerRow();
        r.ledgerKeyVal = "CONFIRM:RECEIPT:" + l.receiptLineId();
        r.purchaseLedgerEventCd = "CONFIRM";
        r.supplierVendorId = l.supplierVendorId();
        r.purchaseOrderLineId = l.purchaseOrderLineId();
        r.inboundPlanId = l.inboundPlanId();
        r.receiptLineId = l.receiptLineId();
        r.ledgerQty = BigDecimal.valueOf(l.receivedQty());
        r.currencyCd = "KRW";
        r.krwAmt = l.unitPriceAmt().multiply(r.ledgerQty).setScale(0, RoundingMode.HALF_UP);
        r.foreignAmt = r.krwAmt;
        r.occurredAt = arrivedAt;
        r.subcontractActAppliedYn = l.subcontractActApplied() ? "Y" : "N";
        rows.insertPurchaseLedger(r);
    }

    /** 입고 정정으로 되돌려진 줄의 확정을 뒤집는다. 대체 납품처럼 확정이 없던 줄이면 할 일이 없다 */
    public void reverseReceiptLine(long receiptLineId, LocalDateTime now) {
        List<String> returns = mapper.findLiveReturnsOfLine(receiptLineId);
        if (!returns.isEmpty())
            throw new BusinessException(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT, "이 물건에 걸린 업체 반품이 있어 정정할 수 없습니다. 먼저 취소하세요: " + String.join(", ", returns));
        Long id = mapper.findConfirmIdOfLine(receiptLineId);
        if (id != null) reverse(rows.lockPurchaseLedgers(List.of(id)).getFirst(), now);
    }

    static String deductKey(long vendorReturnId, int sn) { return "DEDUCT:RETURN:" + vendorReturnId + ":" + sn; }

    /** 협력사와 합의한 차감. 원장에는 음수로 넣는다. 키가 하나뿐이라 같은 반품을 두 번 깎지 않는다 */
    void deduct(VendorReturnRow v, long inboundPlanId, int sn, BigDecimal amt, LocalDateTime noticeIssuedAt, String conditionKey, String noticeFile, LocalDateTime now) {
        PurchaseLedgerRow r = new PurchaseLedgerRow();
        r.ledgerKeyVal = deductKey(v.vendorReturnId, sn);
        r.purchaseLedgerEventCd = "DEDUCTION";
        r.supplierVendorId = v.supplierVendorId;
        r.purchaseOrderLineId = v.purchaseOrderLineId;
        r.inboundPlanId = inboundPlanId;
        r.ledgerQty = BigDecimal.valueOf(-v.returnQty);
        r.currencyCd = v.currencyCd;
        r.krwAmt = amt.negate();
        r.foreignAmt = r.krwAmt;
        r.occurredAt = now;
        r.deductionReasonCd = "DEFECT";
        r.vendorReturnId = v.vendorReturnId;
        r.supplierAgreedAt = v.supplierAgreedAt;
        r.subcontractActAppliedYn = v.subcontractActAppliedYn;
        r.deductionNoticeIssuedAt = noticeIssuedAt;
        r.deductionConditionKeyVal = conditionKey;
        r.deductionNoticeFileUrl = noticeFile;
        rows.insertPurchaseLedger(r);
    }

    /** 금액과 수량을 다시 계산하지 않고 그대로 뒤집는다. 원래 행이 이미 지급에 담겼어도 그 지급은 건드리지 않고, 뒤집은 행이 다음 지급에 담긴다 */
    void reverse(PurchaseLedgerRow o, LocalDateTime now) {
        PurchaseLedgerRow r = new PurchaseLedgerRow();
        r.ledgerKeyVal = "CORRECTION:" + o.purchaseLedgerId;
        r.purchaseLedgerEventCd = "CORRECTION";
        r.originalPurchaseLedgerId = o.purchaseLedgerId;
        r.supplierVendorId = o.supplierVendorId;
        r.purchaseOrderLineId = o.purchaseOrderLineId;
        r.inboundPlanId = o.inboundPlanId;
        r.receiptLineId = o.receiptLineId;
        r.ledgerQty = o.ledgerQty.negate();
        r.currencyCd = o.currencyCd;
        r.foreignAmt = o.foreignAmt.negate();
        r.krwAmt = o.krwAmt.negate();
        r.occurredAt = now;
        r.subcontractActAppliedYn = o.subcontractActAppliedYn;
        rows.insertPurchaseLedger(r);
    }

    // ---------------------------------------------------------------- 지급에 담기

    /** 번호 순으로 잠그고 이 협력사의 지급에 담을 수 있는지 본다. 하나라도 안 되면 409와 그 줄들 */
    List<PurchaseLedgerRow> lockForPayment(long supplierVendorId, Collection<Long> ledgerIds) {
        TreeSet<Long> ids = new TreeSet<>(ledgerIds);
        List<PurchaseLedgerRow> locked = rows.lockPurchaseLedgers(ids);
        if (locked.size() != ids.size() || locked.stream().anyMatch(r -> r.supplierVendorId != supplierVendorId))
            throw new BusinessException(ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID, "이 협력사의 대금이 아닌 것이 있습니다.");
        if (locked.stream().anyMatch(r -> !"KRW".equals(r.currencyCd))) throw new BusinessException(ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID, "지금은 원화 대금만 지급할 수 있습니다.");
        List<Long> taken = locked.stream().filter(r -> r.supplierPaymentId != null).map(r -> r.purchaseLedgerId).toList();
        if (!taken.isEmpty()) throw blocked("다른 지급에 이미 담긴 대금이 있습니다.", taken);
        requireInspected(ids);
        List<Long> alone = mapper.findUnpairedIds(ids);
        if (!alone.isEmpty()) throw blocked("정정된 대금은 원래 줄과 되돌린 줄을 함께 담아야 합니다.", alone);
        return locked;
    }

    /**
     * 검수가 덜 끝난 물건의 대금은 담지 못한다. 사용자 확인 대기 중인 규칙이라 이 검사 하나로 떼어 두었다. 답이 "담아도 됨"이면 이 메서드와
     * PayableMapper.xml의 blockedReason만 고친다.
     */
    void requireInspected(Collection<Long> ledgerIds) {
        List<Map<String, Object>> open = mapper.findUninspected(ledgerIds);
        if (open.isEmpty()) return;
        long left = open.stream().mapToLong(m -> ((Number) m.get("UNINSPECTED_QTY")).longValue()).sum();
        throw new BusinessException(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT, "검수가 끝나지 않은 물건이 있습니다. 검수 전 " + left + "장", Map.of("ledgers", CamelRows.all(open)));
    }

    void attach(Collection<PurchaseLedgerRow> ledgers, long supplierPaymentId) {
        for (PurchaseLedgerRow r : ledgers) {
            r.supplierPaymentId = supplierPaymentId;
            if (mapper.attachToPayment(r) != 1) throw blocked("다른 지급에 이미 담긴 대금이 있습니다.", List.of(r.purchaseLedgerId));
        }
    }

    /** 지급에 담긴 행을 번호 순으로 잠근다. 지급 건보다 먼저 부른다 */
    List<PurchaseLedgerRow> lockOfPayment(long supplierPaymentId) {
        return lockOfPayment(supplierPaymentId, List.of());
    }

    /** 다시 고를 때: 담긴 행과 새로 고른 행을 한 번에 번호 순으로 잠그고, 담긴 행만 돌려준다 */
    List<PurchaseLedgerRow> lockOfPayment(long supplierPaymentId, Collection<Long> alsoIds) {
        TreeSet<Long> ids = new TreeSet<>(mapper.findLedgerIdsOfPayment(supplierPaymentId));
        ids.addAll(alsoIds);
        return ids.isEmpty() ? List.of() : rows.lockPurchaseLedgers(ids).stream().filter(r -> r.supplierPaymentId != null && r.supplierPaymentId == supplierPaymentId).toList();
    }

    void release(Collection<PurchaseLedgerRow> ledgers) {
        for (PurchaseLedgerRow r : ledgers) mapper.releaseFromPayment(r);
    }

    private static BusinessException blocked(String m, List<Long> ids) {
        return new BusinessException(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT, m, Map.of("ledgers", ids.stream().map(i -> Map.of("purchaseLedgerId", i)).toList()));
    }
}
