package com.shop.payable.service;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.importing.service.CargoOutcomeHandler;
import com.shop.importing.service.ExchangeRateService;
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
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private final PolicyValues policy;
    private final ExchangeRateService rates;
    private final Clock clock;

    public PurchaseLedgerService(PayableMapper mapper, PayableRowMapper rows, PolicyValues policy, ExchangeRateService rates, Clock clock) {
        this.mapper = mapper;
        this.rows = rows;
        this.policy = policy;
        this.rates = rates;
        this.clock = clock;
    }

    /** 입고 때의 매입 확정: 국내 납품과 관세 지급 인도(DDP). FOB·CIF는 출항 때 이미 확정됐다. 원장 키가 하나뿐이라 같은 입고 줄이 두 번 들어가지 않는다 */
    public void confirm(Line l, LocalDateTime arrivedAt) {
        if (Set.of("FOB", "CIF").contains(l.incotermsCd())) return;
        PurchaseLedgerRow r = confirmed("CONFIRM:RECEIPT:" + l.receiptLineId(), l.supplierVendorId(), l.purchaseOrderLineId(), l.inboundPlanId(), l.subcontractActApplied(), l.currencyCd(), l.unitPriceAmt(), l.receivedQty(), arrivedAt);
        r.receiptLineId = l.receiptLineId();
        rows.insertPurchaseLedger(r);
    }

    /** 출항 때의 매입 확정 (FOB·CIF, WC-240 A). 환율은 출항한 날의 매매기준율이다 */
    void confirmShipped(CargoOutcomeHandler.Line l, LocalDateTime departedAt) { shipped(l, departedAt, "CONFIRM:SHIPMENT:" + l.cargoShipmentItemId()); }

    /** 출항 일시나 실은 수량을 고침: 앞의 확정을 그대로 뒤집고 맞는 값으로 다시 확정한다 */
    void correctShipped(CargoOutcomeHandler.Line l, LocalDateTime departedAt, LocalDateTime now) {
        List<Long> ids = mapper.findLiveConfirmIdsOfShipmentItem(l.cargoShipmentItemId());
        if (ids.isEmpty()) throw new IllegalStateException("매입 확정이 없는 선적 상품을 고침: " + l.cargoShipmentItemId());
        for (PurchaseLedgerRow r : rows.lockPurchaseLedgers(ids)) reverse(r, now);
        shipped(l, departedAt, "CONFIRM:SHIPMENT:" + l.cargoShipmentItemId() + ":" + ids.getLast());
    }

    private void shipped(CargoOutcomeHandler.Line l, LocalDateTime departedAt, String key) {
        PurchaseLedgerRow r = confirmed(key, l.supplierVendorId(), l.purchaseOrderLineId(), l.inboundPlanId(), false, l.currencyCd(), l.unitPriceAmt(), l.shippedQty(), departedAt);   // 하도급법은 국내 거래에만 적용된다
        r.cargoShipmentItemId = l.cargoShipmentItemId();
        rows.insertPurchaseLedger(r);
    }

    private PurchaseLedgerRow confirmed(String key, long supplierId, long orderLineId, long planId, boolean subcontract, String currency, BigDecimal unitPrice, int qty, LocalDateTime at) {
        PurchaseLedgerRow r = new PurchaseLedgerRow();
        r.ledgerKeyVal = key;
        r.purchaseLedgerEventCd = "CONFIRM";
        r.supplierVendorId = supplierId;
        r.purchaseOrderLineId = orderLineId;
        r.inboundPlanId = planId;
        r.ledgerQty = BigDecimal.valueOf(qty);
        r.currencyCd = currency;
        r.foreignAmt = ExchangeRateService.amount(currency, unitPrice, r.ledgerQty);
        r.exchangeRateVal = "KRW".equals(currency) ? null : rates.base(currency, at.toLocalDate()).perUnit();
        r.krwAmt = r.exchangeRateVal == null ? r.foreignAmt : ExchangeRateService.krw(r.foreignAmt, r.exchangeRateVal);
        r.occurredAt = at;
        r.subcontractActAppliedYn = subcontract ? "Y" : "N";
        return r;
    }

    /** 입고 정정으로 되돌려진 줄의 확정을 뒤집는다. 대체 납품처럼 확정이 없던 줄이면 할 일이 없다 */
    public void reverseReceiptLine(long receiptLineId, LocalDateTime now) {
        List<String> returns = mapper.findLiveReturnsOfLine(receiptLineId);
        if (!returns.isEmpty())
            throw new BusinessException(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT, "이 물건에 걸린 업체 반품이 있어 정정할 수 없습니다. 먼저 취소하세요: " + String.join(", ", returns));
        List<Long> ids = mapper.findLiveConfirmIdsOfLine(receiptLineId);   // 나눠 담으려고 쪼갠 줄이면 여러 행
        if (!ids.isEmpty()) for (PurchaseLedgerRow r : rows.lockPurchaseLedgers(ids)) reverse(r, now);
    }

    static String deductKey(long vendorReturnId, int sn) { return "DEDUCT:RETURN:" + vendorReturnId + ":" + sn; }

    /** 협력사와 합의한 차감. 원장에는 음수로 넣는다. 키가 하나뿐이라 같은 반품을 두 번 깎지 않는다. 감액 서면은 그때의 것을 복사해 남긴다 */
    void deduct(VendorReturnRow v, long inboundPlanId, int sn, BigDecimal amt, BigDecimal purchaseRate, LocalDateTime now) {
        PurchaseLedgerRow r = new PurchaseLedgerRow();
        r.ledgerKeyVal = deductKey(v.vendorReturnId, sn);
        r.purchaseLedgerEventCd = "DEDUCTION";
        r.supplierVendorId = v.supplierVendorId;
        r.purchaseOrderLineId = v.purchaseOrderLineId;
        r.inboundPlanId = inboundPlanId;
        r.ledgerQty = BigDecimal.valueOf(-v.returnQty);
        r.currencyCd = v.currencyCd;
        r.foreignAmt = amt.negate();
        if ("KRW".equals(v.currencyCd)) r.krwAmt = r.foreignAmt;
        else {   // 산 날의 환율로 원가를 바로잡는다. 치른 날과의 차이(환차손익)는 정산의 다른 줄이다 (WC-451 조건부 A)
            if (purchaseRate == null) throw new IllegalStateException("매입 환율이 없음: 반품 " + v.vendorReturnId);
            r.exchangeRateVal = purchaseRate;
            r.krwAmt = ExchangeRateService.krw(amt, purchaseRate).negate();
        }
        r.occurredAt = now;
        r.deductionReasonCd = "DEFECT";
        r.vendorReturnId = v.vendorReturnId;
        r.supplierAgreedAt = v.supplierAgreedAt;
        r.subcontractActAppliedYn = v.subcontractActAppliedYn;
        r.deductionNoticeIssuedAt = v.deductionNoticeIssuedAt;
        r.deductionConditionKeyVal = v.deductionConditionKeyVal;
        r.deductionNoticeFileUrl = v.deductionNoticeFileUrl;
        rows.insertPurchaseLedger(r);
    }

    /** 금액과 수량을 다시 계산하지 않고 그대로 뒤집는다. 원래 행이 이미 지급에 담겼어도 그 지급은 건드리지 않고, 뒤집은 행이 다음 지급에 담긴다 */
    long reverse(PurchaseLedgerRow o, LocalDateTime now) {
        PurchaseLedgerRow r = new PurchaseLedgerRow();
        r.ledgerKeyVal = "CORRECTION:" + o.purchaseLedgerId;
        r.purchaseLedgerEventCd = "CORRECTION";
        r.originalPurchaseLedgerId = o.purchaseLedgerId;
        r.supplierVendorId = o.supplierVendorId;
        r.purchaseOrderLineId = o.purchaseOrderLineId;
        r.inboundPlanId = o.inboundPlanId;
        r.receiptLineId = o.receiptLineId;
        r.cargoShipmentItemId = o.cargoShipmentItemId;
        r.exchangeRateVal = o.exchangeRateVal;
        r.ledgerQty = o.ledgerQty.negate();
        r.currencyCd = o.currencyCd;
        r.foreignAmt = o.foreignAmt.negate();
        r.krwAmt = o.krwAmt.negate();
        r.occurredAt = now;
        r.subcontractActAppliedYn = o.subcontractActAppliedYn;
        rows.insertPurchaseLedger(r);
        return r.purchaseLedgerId;
    }

    /**
     * 검수한 수량만 먼저 치르려고 대금 한 줄을 둘로 나눈다 (부분 지급, 2026-12-25 사용자 답). 원래 행을 뒤집고 [나눈 수량, 나머지] 두 행을 같은 입고 줄로 다시 적는다.
     * 나머지 금액은 원래 금액에서 뺀 값이라 합계가 1원도 달라지지 않는다. 물건을 산 날은 그대로이므로 세 행 모두 원래 일시로 적는다.
     *
     * @return 이번 지급에 함께 담을 행 번호: 원래 행, 뒤집은 행, 나눈 행
     */
    @Transactional
    public List<Long> split(long purchaseLedgerId, int qty) {
        // 새 원장 행을 넣을 때 외래 키 확인이 발주 줄, 입고 줄, 입고 예정을 공유로 잠근다. 입고 정정은 그것들을 먼저 잡고 원장을 뒤에 잡으므로 여기서도 같은 순서로 먼저 잡는다 (23번이 찾은 교착)
        mapper.shareOrderOfLedger(purchaseLedgerId);
        mapper.shareReceiptLineOfLedger(purchaseLedgerId);
        mapper.sharePlanOfLedger(purchaseLedgerId);
        List<PurchaseLedgerRow> found = rows.lockPurchaseLedgers(List.of(purchaseLedgerId));
        if (found.isEmpty() || !"CONFIRM".equals(found.getFirst().purchaseLedgerEventCd) || (found.getFirst().receiptLineId == null) == (found.getFirst().cargoShipmentItemId == null)) throw new BusinessException(ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID, "나눌 수 있는 대금이 아닙니다.");
        PurchaseLedgerRow o = found.getFirst();
        if (o.supplierPaymentId != null) throw blocked("이미 지급에 담긴 대금입니다.", List.of(o.purchaseLedgerId));
        if (!(o.receiptLineId != null ? mapper.findLiveConfirmIdsOfLine(o.receiptLineId) : mapper.findLiveConfirmIdsOfShipmentItem(o.cargoShipmentItemId)).contains(o.purchaseLedgerId)) throw blocked("이미 나눴거나 정정된 대금입니다. 목록을 다시 열어 주세요.", List.of(o.purchaseLedgerId));
        BigDecimal part = BigDecimal.valueOf(qty), rest = o.ledgerQty.subtract(part);
        if (qty < 1 || rest.signum() <= 0) throw new BusinessException(ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID, "나눌 수량은 1장 이상이고 전체 " + o.ledgerQty.stripTrailingZeros().toPlainString() + "장보다 적어야 합니다.");
        BigDecimal amt = o.foreignAmt.multiply(part).divide(o.ledgerQty, ExchangeRateService.digits(o.currencyCd), RoundingMode.HALF_UP);
        BigDecimal krw = o.exchangeRateVal == null ? amt : splitKrw(o.foreignAmt, o.krwAmt, o.exchangeRateVal, amt);
        long back = reverse(o, o.occurredAt), first = piece(o, 1, part, amt, krw);
        piece(o, 2, rest, o.foreignAmt.subtract(amt), o.krwAmt.subtract(krw));
        requirePayable(List.of(o.purchaseLedgerId, back, first));   // 담을 수 있는 수량보다 많이 나누면 모두 되돌린다
        return List.of(o.purchaseLedgerId, back, first);
    }

    /**
     * 나눈 앞쪽의 원화. 두 조각 모두 외화 x 환율과 1원 넘게 다르지 않게 원래 행의 끝수 차이를 반씩 나눈다. 나머지는 원래 원화에서 빼므로 합은 1원도 달라지지 않는다.
     * 원래 행의 차이가 1원 안이면 몇 번을 더 나눠도 지켜진다
     */
    static BigDecimal splitKrw(BigDecimal foreign, BigDecimal krw, BigDecimal rate, BigDecimal part) {
        BigDecimal off = krw.subtract(foreign.multiply(rate));
        return part.multiply(rate).add(off.divide(BigDecimal.valueOf(2))).setScale(0, RoundingMode.HALF_UP);
    }

    private long piece(PurchaseLedgerRow o, int sn, BigDecimal qty, BigDecimal amt, BigDecimal krw) {
        PurchaseLedgerRow r = new PurchaseLedgerRow();
        r.ledgerKeyVal = (o.receiptLineId != null ? "CONFIRM:RECEIPT:" + o.receiptLineId : "CONFIRM:SHIPMENT:" + o.cargoShipmentItemId) + ":" + o.purchaseLedgerId + ":" + sn;
        r.purchaseLedgerEventCd = "CONFIRM";
        r.supplierVendorId = o.supplierVendorId;
        r.purchaseOrderLineId = o.purchaseOrderLineId;
        r.inboundPlanId = o.inboundPlanId;
        r.receiptLineId = o.receiptLineId;
        r.cargoShipmentItemId = o.cargoShipmentItemId;
        r.exchangeRateVal = o.exchangeRateVal;
        r.ledgerQty = qty;
        r.currencyCd = o.currencyCd;
        r.krwAmt = krw;
        r.foreignAmt = amt;
        r.occurredAt = o.occurredAt;
        r.subcontractActAppliedYn = o.subcontractActAppliedYn;
        rows.insertPurchaseLedger(r);
        return r.purchaseLedgerId;
    }

    // ---------------------------------------------------------------- 지급에 담기

    /** 번호 순으로 잠그고 이 협력사의 지급에 담을 수 있는지 본다. 하나라도 안 되면 409와 그 줄들 */
    List<PurchaseLedgerRow> lockForPayment(long supplierVendorId, Collection<Long> ledgerIds) {
        TreeSet<Long> ids = new TreeSet<>(ledgerIds);
        TreeSet<Long> all = ids.isEmpty() ? ids : new TreeSet<>(mapper.findIdsToLock(ids));
        List<PurchaseLedgerRow> locked = all.isEmpty() ? List.of() : rows.lockPurchaseLedgers(all).stream().filter(r -> ids.contains(r.purchaseLedgerId)).toList();
        if (locked.size() != ids.size() || locked.stream().anyMatch(r -> r.supplierVendorId != supplierVendorId))
            throw new BusinessException(ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID, "이 협력사의 대금이 아닌 것이 있습니다.");
        if (locked.stream().map(r -> r.currencyCd).distinct().count() > 1) throw new BusinessException(ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID, "통화가 다른 대금은 지급을 따로 만들어 주세요.");
        List<Long> taken = locked.stream().filter(r -> r.supplierPaymentId != null).map(r -> r.purchaseLedgerId).toList();
        if (!taken.isEmpty()) throw blocked("다른 지급에 이미 담긴 대금이 있습니다.", taken);
        requirePayable(ids);
        List<Long> alone = mapper.findUnpairedIds(ids);
        if (!alone.isEmpty()) throw blocked("정정된 대금은 원래 줄과 되돌린 줄을 함께 담아야 합니다.", alone);
        List<Long> minus = mapper.findLeftOutMinusIds(ids);
        if (!minus.isEmpty()) throw blocked("같은 발주 줄에 깎거나 되돌릴 금액이 남아 있습니다. 함께 담아 주세요.", minus);
        return locked;
    }

    /**
     * 납품마다 지급에 담는 수량(이미 담긴 것 포함)이 담을 수 있는 수량(DeliveryQty.payable)을 넘지 못한다. 정정으로 줄어든 납품에서 새 줄만 골라 더 치르는 것도 여기서 막힌다.
     * 입고 한 줄이 원장 여러 행으로 나뉠 수 있어 행이 아니라 납품으로 센다.
     */
    void requirePayable(Collection<Long> ledgerIds) {
        List<DeliveryQty> over = deliveries(ledgerIds).stream().filter(d -> d.after() > d.payable()).toList();
        if (!over.isEmpty())
            throw new BusinessException(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT, "담을 수 있는 수량보다 " + over.stream().mapToLong(d -> d.after() - d.payable()).sum() + "장 많습니다. 검수한 수량만 나눠 담고, 불량은 업체 반품으로 먼저 정해 주세요.",
                    Map.of("deliveries", over));
    }

    /** 이 대금에 든 합격 간주 수량. 상태 이력에 적어 실제 검수 합격과 구분해 남긴다 */
    long deemedQty(Collection<Long> ledgerIds) { return deliveries(ledgerIds).stream().mapToLong(DeliveryQty::deemedInPayment).sum(); }

    private List<DeliveryQty> deliveries(Collection<Long> ledgerIds) {
        LocalDate today = LocalDate.now(clock);
        int days = policy.number(PolicyKey.SOURCING_INSPECTION_NOTICE_DUE_DAYS);
        return mapper.deliveriesOf(ledgerIds).stream().map(m -> DeliveryQty.of(m, today, days)).toList();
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
