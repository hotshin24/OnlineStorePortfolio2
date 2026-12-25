package com.shop.payable.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.domain.PurchaseLedgerRow;
import com.shop.payable.mapper.PayableMapper;
import com.shop.payable.mapper.PayableRowMapper;
import com.shop.sourcing.mapper.SourcingRowMapper;
import com.shop.sourcing.service.SourcingFiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 다 치른 뒤 불량이 나와 협력사가 돌려준 돈 (WC-446 A, WC-452 A). 돈은 이미 우리 계좌에 들어왔고, 여기서는 그 사실을 은행 증빙과 함께 원장에 적기만 한다.
 * 원래 지급과 차감 줄은 고치지 않는다. 입금마다 한 줄이고 같은 입금은 두 번 적히지 않는다. 합이 0원이 된 줄들은 "서로 지움" 지급으로 닫는다.
 * 외화는 돌려받은 날의 원화가 산 날과 달라 서로 지움의 원화 합이 0이 되지 않으므로 아직 받지 않는다.
 */
@Service
public class SupplierRefundService {

    /**
     * @param amt               원장에 적는 금액. 부가세를 뺀 값
     * @param receivedAmt       통장에 실제로 들어온 금액. 부가세 포함
     * @param companyAccountCd  받은 회사 계좌 (공통코드 COMPANY_BANK_ACCOUNT)
     * @param bankTransactionNo 은행이 준 거래번호. 은행이 다르면 같은 번호가 있을 수 있어 계좌와 함께 센다
     * @param counterpartLast4  보낸 계좌의 뒤 네 자리만
     */
    public record RefundForm(Long supplierVendorId, String currencyCd, BigDecimal amt, BigDecimal receivedAmt, LocalDateTime receivedAt, String companyAccountCd, String bankTransactionNo, String counterpartLast4) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final PayableMapper mapper;
    private final PayableRowMapper rows;
    private final SourcingRowMapper suppliers;
    private final PurchaseLedgerService ledger;
    private final SourcingFiles files;
    private final Clock clock;

    public SupplierRefundService(PayableMapper mapper, PayableRowMapper rows, SourcingRowMapper suppliers, PurchaseLedgerService ledger, SourcingFiles files, Clock clock) {
        this.mapper = mapper;
        this.rows = rows;
        this.suppliers = suppliers;
        this.ledger = ledger;
        this.files = files;
        this.clock = clock;
    }

    @Transactional
    public long record(RefundForm f, byte[] bankProof) {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (f == null || f.supplierVendorId() == null) throw invalid("협력사를 골라 주세요.");
        if (!"KRW".equals(f.currencyCd())) throw invalid("지금은 원화로 돌려받은 돈만 적을 수 있습니다.");
        if (!won(f.amt())) throw invalid("돌려받은 금액(부가세를 뺀 값)은 1원 이상입니다.");
        if (!won(f.receivedAmt()) || f.receivedAmt().compareTo(f.amt()) < 0) throw invalid("통장에 들어온 금액은 부가세를 뺀 금액과 같거나 커야 합니다.");
        if (f.receivedAmt().subtract(f.amt()).compareTo(f.amt().divide(BigDecimal.TEN, 0, java.math.RoundingMode.UP)) > 0) throw invalid("부가세가 돌려받은 금액의 10%보다 큽니다. 금액을 확인해 주세요.");
        if (f.receivedAt() == null || f.receivedAt().isAfter(now)) throw invalid("입금 일시는 지금까지여야 합니다.");
        String tx = f.bankTransactionNo() == null ? "" : f.bankTransactionNo().strip().toUpperCase(Locale.ROOT);
        if (!tx.matches("[0-9A-Z-]{1,40}")) throw invalid("은행 거래번호는 영문, 숫자, - 40자까지입니다.");
        if (f.counterpartLast4() == null || !f.counterpartLast4().matches("[0-9]{4}")) throw invalid("보낸 계좌는 뒤 네 자리만 적어 주세요.");
        if (f.companyAccountCd() == null || mapper.countCompanyAccount(f.companyAccountCd()) != 1) throw invalid("받은 회사 계좌를 골라 주세요.");
        if (suppliers.lockSuppliers(List.of(f.supplierVendorId())).isEmpty()) throw invalid("협력사가 없습니다.");   // 같은 협력사의 반환 둘이 남은 금액을 함께 보지 않게
        String key = "SUPPLIER_REFUND:" + f.companyAccountCd() + ":" + tx;
        for (Long same = mapper.findLedgerIdOfKey(key); same != null; same = mapper.findLedgerIdOfKey(key)) {
            if (mapper.findReversalId(same) == null) throw new BusinessException(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT, "이미 적은 입금입니다.", Map.of("purchaseLedgerId", same));
            key = "SUPPLIER_REFUND:" + f.companyAccountCd() + ":" + tx + ":" + same;   // 잘못 적어 뒤집은 입금을 바르게 다시 적음
        }
        BigDecimal left = refundable(f.supplierVendorId());
        if (f.amt().compareTo(left) > 0) throw new BusinessException(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT, "돌려받을 금액보다 많습니다.", Map.of("refundableAmt", left));
        long basis = mapper.findRefundBasisId(f.supplierVendorId(), "KRW");
        mapper.shareOrderOfLedger(basis);   // 새 행의 외래 키가 볼 발주를 원장보다 먼저
        PurchaseLedgerRow b = rows.lockPurchaseLedgers(List.of(basis)).getFirst();
        if (f.amt().compareTo(refundable(f.supplierVendorId())) > 0) throw new BusinessException(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT, "그사이 돌려받을 금액이 바뀌었습니다. 다시 열어 주세요.");
        SourcingFiles.Stored file = files.putPdf("supplier-refund", bankProof);
        PurchaseLedgerRow r = new PurchaseLedgerRow();
        r.ledgerKeyVal = key;
        r.purchaseLedgerEventCd = "SUPPLIER_REFUND";
        r.supplierVendorId = b.supplierVendorId;
        r.purchaseOrderLineId = b.purchaseOrderLineId;   // 가장 오래된 차감의 발주 줄. 여러 줄의 차감을 한 번에 돌려받아도 입금은 한 줄이다
        r.ledgerQty = BigDecimal.ZERO;
        r.currencyCd = "KRW";
        r.foreignAmt = f.amt();
        r.krwAmt = f.amt();
        r.occurredAt = f.receivedAt();
        r.subcontractActAppliedYn = b.subcontractActAppliedYn;
        ObjectNode e = JSON.createObjectNode();
        e.put("fileRef", file.path());
        e.put("sha256", HexFormat.of().formatHex(file.sha256()));
        e.put("receivedAmt", f.receivedAmt().longValueExact());
        e.put("receivedAt", f.receivedAt().toString());
        e.put("companyAccountCd", f.companyAccountCd());
        e.put("counterpartLast4", f.counterpartLast4());
        r.bankEvidenceJson = JSON.writeValueAsString(e);
        rows.insertPurchaseLedger(r);
        return r.purchaseLedgerId;
    }

    /** 잘못 적은 입금을 뒤집는다. 행과 증빙은 고치지 않고 그대로 남는다. 바른 값은 새로 적는다 */
    @Transactional
    public void reverse(long purchaseLedgerId) {
        mapper.shareOrderOfLedger(purchaseLedgerId);
        List<PurchaseLedgerRow> l = rows.lockPurchaseLedgers(List.of(purchaseLedgerId));
        if (l.isEmpty() || !"SUPPLIER_REFUND".equals(l.getFirst().purchaseLedgerEventCd)) throw invalid("협력사 반환이 아닙니다.");
        if (l.getFirst().supplierPaymentId != null) throw new BusinessException(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT, "서로 지움에 담긴 입금입니다. 그 지급을 먼저 취소하세요. 이미 끝났으면 되돌릴 수 없습니다.");
        if (mapper.findReversalId(purchaseLedgerId) != null) throw new BusinessException(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT, "이미 뒤집은 입금입니다.");
        ledger.reverse(l.getFirst(), LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
    }

    /** 은행 증빙 파일. 열 때마다 받을 때의 지문과 비교한다. 다르면 열지 않는다 */
    @Transactional(readOnly = true)
    public byte[] bankProof(long purchaseLedgerId) {
        String json = mapper.findBankEvidence(purchaseLedgerId);
        if (json == null) throw invalid("은행 증빙이 있는 줄이 아닙니다.");
        JsonNode e = JSON.readTree(json);
        return checked(files.read(e.get("fileRef").asString()), e.get("sha256").asString());
    }

    public static byte[] checked(byte[] body, String sha256) {
        try {
            if (HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body)).equalsIgnoreCase(sha256)) return body;
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        throw new BusinessException(ErrorCode.PAYABLE_EVIDENCE_TAMPERED, "보관한 파일이 받을 때와 다릅니다. 열지 않았습니다. 보안 담당에게 알려 주세요.");
    }

    private BigDecimal refundable(long supplierId) {
        return mapper.findRefundable(supplierId).stream().filter(m -> "KRW".equals(m.get("CURRENCY_CD"))).map(m -> new BigDecimal(m.get("AMT").toString())).findFirst().orElse(BigDecimal.ZERO).max(BigDecimal.ZERO);
    }

    private static boolean won(BigDecimal v) { return v != null && v.signum() > 0 && v.stripTrailingZeros().scale() <= 0 && v.precision() - v.scale() <= 14; }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID, m); }
}
