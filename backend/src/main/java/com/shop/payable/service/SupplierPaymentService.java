package com.shop.payable.service;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.history.StatusHistRow;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.domain.PurchaseLedgerRow;
import com.shop.payable.domain.SupplierPaymentRow;
import com.shop.payable.mapper.PayableMapper;
import com.shop.payable.mapper.PayableRowMapper;
import com.shop.sourcing.domain.SupplierRow;
import com.shop.sourcing.mapper.SourcingMapper;
import com.shop.sourcing.service.SourcingFiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 협력사 지급 (WC-436 A, WC-408 A, WC-432 A, WC-268 A). 원화만. <b>돈을 보내는 코드는 없다.</b> 사람이 기업 뱅킹에서 보내고, 여기에는 그 앞뒤의 상태와 근거만 남긴다.
 * <pre>작성 → 협력사 확인 → 지급 요청 → 승인 → 송금 중 → 지급 완료 | 결과 불명 | 송금 실패</pre>
 * <ul>
 *   <li>요청한 사람은 승인, 송금 시작, 결과 기록을 하지 못한다.</li>
 *   <li>결과를 모르면 완료나 실패로만 갈 수 있다. 다시 보내는 길은 실패를 확인하고 요청과 승인을 새로 받는 것뿐이다.</li>
 *   <li>잠금: 협력사(FOR SHARE) → 매입 원장(번호 순) → 지급 건. 담긴 원장을 바꾸지 않는 일은 지급 건만 잠근다.</li>
 * </ul>
 */
@Service
public class SupplierPaymentService {

    /** @param seenSupplyAmt 화면에서 본 공급가액. 서버가 센 값과 다르면 409 */
    public record PaymentForm(Long supplierVendorId, String supplierPaymentTypeCd, LocalDate agreedPaymentDt, List<Long> purchaseLedgerIds, BigDecimal seenSupplyAmt) {}

    public record Evidence(String evidenceTypeCd, String evidenceNo, LocalDate evidenceIssuedDt, BigDecimal vatAmt, String vatBasisCn) {}

    /** 저장하지 않는 미리 계산. 금액은 currencyCd의 통화이고, 외화면 세액이 없고 ledgerTotalKrwAmt가 매입 때의 원화 합계다 */
    public record Quote(BigDecimal supplyAmt, BigDecimal suggestedVatAmt, BigDecimal paymentAmt, boolean subcontractActApplied, String dueBaseTypeCd, LocalDate dueBaseDt, LocalDate legalDueDt,
                        BigDecimal purchasedAmt, BigDecimal deductedAmt, long deemedQty, List<Item> items, Object receivingAccount, String currencyCd, BigDecimal ledgerTotalKrwAmt) {}

    /** 지급에 들어가는 줄 하나: 매입 확정, 되돌린 것, 합의한 차감 */
    public record Item(long purchaseLedgerId, String eventCd, BigDecimal qty, BigDecimal krwAmt, Long vendorReturnId, BigDecimal foreignAmt) {}

    private static final String TABLE = "SCM_SUPPLIER_PAYMENT", STATUS = "SUPPLIER_PAYMENT_STATUS_CD";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final BigDecimal TEN = BigDecimal.TEN;

    private final PayableMapper mapper;
    private final PayableRowMapper rows;
    private final PurchaseLedgerService ledger;
    private final SourcingMapper suppliers;
    private final StatusHistory statusHistory;
    private final NamedLock names;
    private final PolicyValues policy;
    private final SourcingFiles files;
    private final SupplierBankAccountService accounts;
    private final AccountProof proof;
    private final Clock clock;

    public SupplierPaymentService(PayableMapper mapper, PayableRowMapper rows, PurchaseLedgerService ledger, SourcingMapper suppliers, StatusHistory statusHistory, NamedLock names,
                                  PolicyValues policy, SourcingFiles files, SupplierBankAccountService accounts, AccountProof proof, Clock clock) {
        this.mapper = mapper;
        this.rows = rows;
        this.ledger = ledger;
        this.suppliers = suppliers;
        this.statusHistory = statusHistory;
        this.names = names;
        this.policy = policy;
        this.files = files;
        this.accounts = accounts;
        this.proof = proof;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 작성

    /** 저장하지 않는 미리 계산. paymentNo를 주면 그 지급을 고칠 때의 금액이다: 고치기와 똑같이 담긴 것을 풀고 다시 담아 계산한 뒤, 트랜잭션을 되돌려 아무것도 남기지 않는다 */
    @Transactional
    public Quote quote(PaymentForm f, String paymentNo) {
        supplier(f);
        if (paymentNo != null) {
            long id = id(paymentNo);
            ledger.release(ledger.lockOfPayment(id, ids(f)));
            SupplierPaymentRow p = rows.lockSupplierPayments(List.of(id)).getFirst();
            if (!"DRAFT".equals(p.supplierPaymentStatusCd)) throw conflict("작성 중인 지급만 고칠 수 있습니다.", p.supplierPaymentStatusCd);
            if (!p.supplierVendorId.equals(f.supplierVendorId())) throw invalid("협력사는 바꿀 수 없습니다. 이 지급을 취소하고 새로 작성하세요.");
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
        List<PurchaseLedgerRow> ls = ledger.lockForPayment(f.supplierVendorId(), ids(f));
        boolean netting = "NETTING".equals(f.supplierPaymentTypeCd());
        BigDecimal supply = total(ls, netting), vat = netting ? refundedVat(ls) : won(ls) ? suggestedVat(supply) : BigDecimal.ZERO;
        PaymentDue due = due(f.supplierVendorId(), ls);
        return new Quote(supply, vat, netting ? supply : supply.add(vat), due != null, due == null ? null : due.baseTypeCd(), due == null ? null : due.baseDt(), due == null ? null : due.legalDueDt(),
                ls.stream().filter(r -> !"DEDUCTION".equals(r.purchaseLedgerEventCd)).map(r -> r.foreignAmt).reduce(BigDecimal.ZERO, BigDecimal::add),
                ls.stream().filter(r -> "DEDUCTION".equals(r.purchaseLedgerEventCd)).map(r -> r.foreignAmt).reduce(BigDecimal.ZERO, BigDecimal::add), ledger.deemedQty(ids(f)),
                ls.stream().map(r -> new Item(r.purchaseLedgerId, r.purchaseLedgerEventCd, r.ledgerQty, r.krwAmt, r.vendorReturnId, r.foreignAmt)).toList(), null, ls.getFirst().currencyCd, krwTotal(ls));   // 수취 계좌는 계좌 표가 생기면 가린 값으로
    }

    @Transactional
    public String create(PaymentForm f) {
        supplier(f);
        List<PurchaseLedgerRow> ls = ledger.lockForPayment(f.supplierVendorId(), ids(f));
        LocalDateTime now = now();
        SupplierPaymentRow p = new SupplierPaymentRow();
        p.supplierVendorId = f.supplierVendorId();
        p.supplierPaymentStatusCd = "DRAFT";
        fill(p, f, ls);
        String prefix = "SP" + now.format(DateTimeFormatter.ofPattern("yyMM")) + "-";
        names.lock(List.of("SUPPLIER_PAYMENT_NO:" + prefix));
        p.supplierPaymentNo = next(prefix, mapper.maxPaymentNo(prefix));
        rows.insertSupplierPayment(p);
        ledger.attach(ls, p.supplierPaymentId);
        statusHistory.record(TABLE, p.supplierPaymentId, STATUS, null, "DRAFT", "지급 작성" + deemed(ls), now);
        return p.supplierPaymentNo;
    }

    /** 담을 대금을 다시 고른다. 작성 상태에서만. 담았던 것을 모두 풀고 새로 담는다 */
    @Transactional
    public void edit(String paymentNo, long rowVer, PaymentForm f) {
        supplier(f);
        long id = id(paymentNo);
        ledger.release(ledger.lockOfPayment(id, ids(f)));
        List<PurchaseLedgerRow> ls = ledger.lockForPayment(f.supplierVendorId(), ids(f));
        SupplierPaymentRow p = lock(id, rowVer, "DRAFT");
        if (!p.supplierVendorId.equals(f.supplierVendorId())) throw invalid("협력사는 바꿀 수 없습니다. 이 지급을 취소하고 새로 작성하세요.");
        fill(p, f, ls);
        rows.updateSupplierPayment(p);
        ledger.attach(ls, id);
    }

    private void fill(SupplierPaymentRow p, PaymentForm f, List<PurchaseLedgerRow> ls) {
        if (f.supplierPaymentTypeCd() == null || !Set.of("MONTHLY", "BALANCE", "NETTING").contains(f.supplierPaymentTypeCd())) throw invalid("종류는 월 정산, 잔금, 서로 지움입니다. 선급과 지연 이자는 아직 열지 않았습니다.");
        if (f.agreedPaymentDt() == null) throw invalid("약정 지급일을 넣어 주세요.");
        boolean netting = "NETTING".equals(f.supplierPaymentTypeCd());
        BigDecimal supply = total(ls, netting);
        if (netting && !won(ls)) throw invalid("서로 지움은 원화 대금만 됩니다.");
        if (f.seenSupplyAmt() == null || f.seenSupplyAmt().compareTo(supply) != 0)
            throw new BusinessException(ErrorCode.SUPPLIER_PAYMENT_AMOUNT_CHANGED, "그사이 대금이 바뀌었습니다. 금액을 다시 확인해 주세요.", Map.of("supplyAmt", supply));
        PaymentDue due = due(p.supplierVendorId, ls);
        if (!netting && due != null && f.agreedPaymentDt().isAfter(due.legalDueDt())) throw invalid("약정 지급일은 법정 기한 " + due.legalDueDt() + "보다 늦을 수 없습니다.");
        p.supplierPaymentTypeCd = f.supplierPaymentTypeCd();
        p.agreedPaymentDt = f.agreedPaymentDt();   // 서로 지움도 실제로 합의한 날 그대로
        p.currencyCd = ls.getFirst().currencyCd;
        p.paymentMeansCd = won(ls) ? "BANK_TRANSFER" : "TELEGRAPHIC_TRANSFER";
        p.ledgerTotalKrwAmt = krwTotal(ls);
        p.paymentForeignAmt = supply;   // 원화면 세금계산서를 넣으면 세액까지 더한 금액으로 바뀐다
        p.paymentKrwAmt = null;
        p.subcontractActAppliedYn = due == null ? "N" : "Y";
        if (netting) due = null;   // 보내는 돈이 없어 기한 세 칸은 비운다. 기한이 지난 대금이 들어 있으면 조회가 다시 세어 보이고 이력과 작업 로그에 남는다 (10번)
        p.dueBaseTypeCd = due == null ? null : due.baseTypeCd();
        p.dueBaseDt = due == null ? null : due.baseDt();
        p.legalDueDt = due == null ? null : due.legalDueDt();
    }

    // ---------------------------------------------------------------- 협력사 확인, 요청, 승인

    /** 협력사가 금액에 동의했고 세금계산서를 받았다. 이미 확인한 지급이면 세금계산서만 고친다 */
    @Transactional
    public void confirmBySupplier(String paymentNo, long rowVer, Evidence e) {
        if (e == null || e.evidenceTypeCd() == null || !Set.of("TAX_INVOICE", "INVOICE_EXEMPT", "FOREIGN_INVOICE").contains(e.evidenceTypeCd())) throw invalid("증빙은 전자 세금계산서, 계산서(면세), 해외 인보이스입니다.");
        boolean foreign = "FOREIGN_INVOICE".equals(e.evidenceTypeCd());
        LocalDateTime now = now();
        String no = e.evidenceNo() == null ? "" : e.evidenceNo().strip();
        if (!no.matches(foreign ? "[0-9A-Za-z/._-]{1,40}" : "[0-9A-Za-z-]{1,40}")) throw invalid("증빙 번호는 영문, 숫자, - 40자까지입니다. 해외 인보이스는 / . _ 도 됩니다.");
        if ("TAX_INVOICE".equals(e.evidenceTypeCd()) && !no.replace("-", "").matches("[0-9A-Za-z]{24}")) throw invalid("전자 세금계산서 승인번호는 24자리입니다.");
        if (e.evidenceIssuedDt() == null || e.evidenceIssuedDt().isAfter(now.toLocalDate())) throw invalid("증빙 작성 일자는 오늘까지여야 합니다.");
        if (foreign && (e.vatAmt() != null || e.vatBasisCn() != null)) throw invalid("해외 인보이스에는 세액을 넣지 않습니다. 수입 부가세는 통관에 적습니다.");
        if (!foreign && e.vatAmt() == null) throw invalid("세금계산서에 적힌 세액을 넣어 주세요. 없으면 0입니다.");
        if (!foreign && (e.vatAmt().signum() < 0 || e.vatAmt().stripTrailingZeros().scale() > 0 || e.vatAmt().precision() - e.vatAmt().scale() > 15)) throw invalid("세액은 0 이상의 원 단위 금액입니다.");
        String why = e.vatBasisCn() == null || e.vatBasisCn().isBlank() ? null : text(e.vatBasisCn(), "세액이 다른 까닭", 334);
        String key = (foreign ? no : no.replace("-", "")).toUpperCase(java.util.Locale.ROOT);
        long id = id(paymentNo);
        Long owner = foreign ? ((Number) mapper.findPayment(id).get("SUPPLIER_VENDOR_ID")).longValue() : null;   // 인보이스 번호는 협력사마다 따로 매긴다
        names.lock(List.of("SUPPLIER_EVIDENCE:" + (foreign ? owner + ":" : "") + key));
        SupplierPaymentRow p = lock(id, rowVer, "DRAFT", "SUPPLIER_CONFIRMED");
        if (foreign == "KRW".equals(p.currencyCd)) throw invalid("원화 지급에는 세금계산서나 계산서를, 외화 지급에는 해외 인보이스를 넣습니다.");
        if ("INVOICE_EXEMPT".equals(e.evidenceTypeCd()) && e.vatAmt().signum() != 0) throw invalid("면세 계산서의 세액은 0입니다.");
        boolean netting = "NETTING".equals(p.supplierPaymentTypeCd);
        if (netting) {   // 돌려받은 세액. 통장에 들어온 돈에서 부가세를 뺀 금액을 뺀 것과 같아야 한다
            BigDecimal back = refundedVat(ledger.lockOfPayment(id));
            if (why == null && e.vatAmt().compareTo(back) != 0) throw invalid("협력사가 돌려준 세액은 " + back.toPlainString() + "원입니다. 다르면 까닭을 적어 주세요.");
            if (why == null && e.vatAmt().signum() != 0) why = "협력사가 돌려준 세액";
        }
        if ("TAX_INVOICE".equals(e.evidenceTypeCd()) && e.vatAmt().compareTo(suggestedVat(p.ledgerTotalKrwAmt)) != 0 && why == null)
            throw invalid("세액이 공급가액의 10%(원 미만 버림)와 다릅니다. 까닭을 적어 주세요.");
        String other = mapper.findPaymentNoOfEvidence(key, p.supplierPaymentId, owner);
        if (other != null) throw conflict("이 증빙은 다른 지급에 이미 썼습니다: " + other);
        p.evidenceTypeCd = e.evidenceTypeCd();
        p.evidenceNo = key;
        p.evidenceIssuedDt = e.evidenceIssuedDt();
        if (!foreign) {
            p.supplyAmt = p.ledgerTotalKrwAmt;
            p.vatAmt = e.vatAmt();
            p.vatBasisCn = why;
            p.paymentKrwAmt = netting ? BigDecimal.ZERO : p.supplyAmt.add(p.vatAmt);
            p.paymentForeignAmt = p.paymentKrwAmt;
        }
        if ("DRAFT".equals(p.supplierPaymentStatusCd)) move(p, "SUPPLIER_CONFIRMED", "협력사 확인", now);
        else rows.updateSupplierPayment(p);
    }

    /** 담은 대금을 고치려고 작성으로 되돌린다. 세금계산서도 비운다 (금액이 바뀌면 다시 받아야 한다) */
    @Transactional
    public void reopen(String paymentNo, long rowVer, String reason) {
        SupplierPaymentRow p = lock(id(paymentNo), rowVer, "SUPPLIER_CONFIRMED");
        p.evidenceTypeCd = null;
        p.evidenceNo = null;
        p.evidenceIssuedDt = null;
        p.supplyAmt = null;
        p.vatAmt = null;
        p.vatBasisCn = null;
        p.paymentKrwAmt = null;
        if ("KRW".equals(p.currencyCd)) p.paymentForeignAmt = p.ledgerTotalKrwAmt;
        move(p, "DRAFT", text(reason, "되돌리는 까닭", 167), now());
    }

    /** 그때 승인된 계좌를 함께 적는다. 계좌가 뒤에 바뀌어도 이 지급의 계좌는 저절로 바뀌지 않는다. supplierBankAccountId가 비었으면 그 통화의 승인된 계좌가 하나일 때만 그것 */
    @Transactional
    public void request(long adminUserId, String paymentNo, long rowVer, Long supplierBankAccountId) {
        long id = id(paymentNo);
        Map<String, Object> at = mapper.findPayment(id);
        boolean netting = "NETTING".equals(at.get("SUPPLIER_PAYMENT_TYPE_CD"));
        if (netting && supplierBankAccountId != null) throw invalid("서로 지움은 보내는 돈이 없어 계좌를 적지 않습니다.");
        AccountProof.Account account = netting ? null : accounts.use(((Number) at.get("SUPPLIER_VENDOR_ID")).longValue(), (String) at.get("CURRENCY_CD"), supplierBankAccountId);
        List<PurchaseLedgerRow> ls = ledger.lockOfPayment(id);
        SupplierPaymentRow p = lock(id, rowVer, "SUPPLIER_CONFIRMED");
        if (total(ls, netting).compareTo("KRW".equals(p.currencyCd) ? p.ledgerTotalKrwAmt : p.paymentForeignAmt) != 0) throw new IllegalStateException("담은 대금의 합계가 다름: " + paymentNo);
        ledger.requirePayable(ls.stream().map(r -> r.purchaseLedgerId).toList());   // 담은 뒤 검수를 정정해 다시 남을 수 있다
        LocalDateTime now = now();
        p.supplierBankAccountId = account == null ? null : account.id();
        p.requestedByAdminUserId = adminUserId;
        p.requestedAt = now;
        move(p, "REQUESTED", (netting ? "서로 지움 요청" : "지급 요청") + deemed(ls), now);
        if (account != null) proof.paymentRequested(p, account);
    }

    @Transactional
    public void approve(long adminUserId, String paymentNo, long rowVer) {
        long id = id(paymentNo);
        AccountProof.Account account = accountOf(id);
        List<PurchaseLedgerRow> ls = ledger.lockOfPayment(id);
        SupplierPaymentRow p = lock(id, rowVer, "REQUESTED");
        boolean netting = "NETTING".equals(p.supplierPaymentTypeCd);
        if (!netting) {
            requireAccount(p, account);
            proof.requirePayment(p, account, "PAYMENT_REQUESTED");
        } else if (total(ls, true).signum() != 0) throw new IllegalStateException("서로 지움의 합이 0이 아님: " + paymentNo);
        requireOther(p, adminUserId);
        ledger.requirePayable(ls.stream().map(r -> r.purchaseLedgerId).toList());   // 담은 뒤 검수를 정정해 수량이 줄었을 수 있다
        LocalDateTime now = now();
        p.approvedByAdminUserId = adminUserId;
        p.approvedAt = now;
        move(p, "APPROVED", "승인" + deemed(ls), now);
        if (!netting) {
            proof.paymentApproved(p, account);
            return;
        }
        p.paidAt = now;   // 보내는 돈이 없어 승인하면 끝난다. 이체 번호와 송금 기록은 없다 (WC-446 A)
        p.paidByAdminUserId = adminUserId;
        PaymentDue due = due(p.supplierVendorId, ls);
        move(p, "PAID", "서로 지움을 닫음. 보낸 돈은 없음" + (due != null && due.legalDueDt().isBefore(now.toLocalDate()) ? ". 법정 기한(" + due.legalDueDt() + ")이 지난 대금이 들어 있음" : ""), now);
    }

    /** 요청을 돌려보내거나 승인을 되돌린다. 요청자와 승인자 칸을 비우고, 누가 했었는지는 상태 이력에 남는다 */
    @Transactional
    public void sendBack(long adminUserId, String paymentNo, long rowVer, String reason) {
        SupplierPaymentRow p = lock(id(paymentNo), rowVer, "REQUESTED", "APPROVED");
        requireOther(p, adminUserId);
        if (proof.tampered(p)) throw conflict("요청하거나 승인한 때와 달라진 지급입니다. 되살리지 말고 취소한 뒤 새 지급을 만드세요.", p.supplierPaymentStatusCd);
        proof.paymentMoved(p, "PAYMENT_CLEARED");
        clearApproval(p);
        move(p, "SUPPLIER_CONFIRMED", text(reason, "돌려보내는 까닭", 167), now());
    }

    @Transactional
    public void cancel(String paymentNo, long rowVer, String reason) {
        long id = id(paymentNo);
        List<PurchaseLedgerRow> ls = ledger.lockOfPayment(id);
        SupplierPaymentRow p = lock(id, rowVer, "DRAFT", "SUPPLIER_CONFIRMED", "REQUESTED", "APPROVED");
        ledger.release(ls);
        proof.paymentMoved(p, "PAYMENT_CANCELED");
        move(p, "CANCELED", text(reason, "취소 까닭", 167), now());
    }

    // ---------------------------------------------------------------- 송금 (사람이 은행에서 보낸다)

    /** 이체 번호를 정한다. 두 사람이 함께 눌러도 한 사람만 되고, 번호는 시작한 사람에게만 보인다 */
    @Transactional
    public void startTransfer(long adminUserId, String paymentNo, long rowVer) {
        long id = id(paymentNo);
        AccountProof.Account account = accountOf(id);
        List<PurchaseLedgerRow> ls = ledger.lockOfPayment(id);
        SupplierPaymentRow p = lock(id, rowVer, "APPROVED");
        requireAccount(p, account);
        proof.requirePayment(p, account, "PAYMENT_APPROVED");   // 이체 번호를 만들기 바로 전에 다시 견준다 (WC-457 A)
        requireOther(p, adminUserId);
        ledger.requirePayable(ls.stream().map(r -> r.purchaseLedgerId).toList());   // 담은 뒤 검수를 정정해 수량이 줄었을 수 있다
        Set<String> used = new HashSet<>();   // 성공한 뒤 은행이 돌려보내면 한 이체 번호에 기록이 둘이라, 기록 수가 아니라 번호 수로 센다
        for (JsonNode a : attempts(p)) used.add(a.get("transferReferenceNo").asString());
        int tried = used.size();
        if (tried >= 99) throw conflict("송금 시도가 너무 많습니다. 이 지급을 취소하고 새로 작성하세요.");
        p.transferReferenceNo = tried == 0 ? p.supplierPaymentNo : p.supplierPaymentNo + "-" + (tried + 1);
        move(p, "SENDING", "송금 시작 " + p.transferReferenceNo, now());
        proof.paymentStarted(p, account, adminUserId);
    }

    /** 은행에서 나간 것을 사람이 직접 보고 적는다. 은행 내역과 맞춘 완료(RECONCILED)와는 다른 상태다 */
    @Transactional
    public void complete(long adminUserId, String paymentNo, long rowVer, boolean checkedAtBank, byte[] bankProof, BigDecimal paidKrwAmt) {
        requireChecked(checkedAtBank);
        if (bankProof == null || bankProof.length == 0) throw invalid("은행에서 나간 것을 보여 주는 파일(PDF)이 있어야 완료로 적을 수 있습니다.");
        SupplierPaymentRow p = lock(id(paymentNo), rowVer, "SENDING", "RESULT_UNKNOWN");
        requireOther(p, adminUserId);
        LocalDateTime now = now();
        if ("KRW".equals(p.currencyCd)) {
            if (paidKrwAmt != null && paidKrwAmt.compareTo(p.paymentKrwAmt) != 0) throw invalid("은행에서 나간 금액이 지급 금액과 다릅니다.");
        } else {   // 은행이 바꿔 보낸 실제 원화. 매입 때의 원화와 다른 만큼이 환차손익이다
            if (paidKrwAmt == null || paidKrwAmt.signum() <= 0 || paidKrwAmt.stripTrailingZeros().scale() > 0 || paidKrwAmt.compareTo(new BigDecimal("1000000000000")) > 0) throw invalid("은행에서 실제로 나간 원화 금액을 넣어 주세요.");
            p.paymentKrwAmt = paidKrwAmt;
        }
        SourcingFiles.Stored f = files.putPdf("payment-evidence", bankProof);
        ended(p, "PAID", null, f, adminUserId, now);
        p.paidAt = now;
        p.paidByAdminUserId = adminUserId;
        move(p, "PAID", "은행에서 나간 것을 확인함. 증거 파일 SHA-256 " + HexFormat.of().formatHex(f.sha256()), now);
    }

    @Transactional
    public void markUnknown(long adminUserId, String paymentNo, long rowVer, String reason) {
        SupplierPaymentRow p = lock(id(paymentNo), rowVer, "SENDING");
        requireOther(p, adminUserId);
        move(p, "RESULT_UNKNOWN", text(reason, "결과를 모르는 까닭", 167), now());
    }

    /** 나가지 않았거나 은행이 돌려보냈다. 끝난 시도를 기록 끝에 더하고, 앞의 기록은 고치지 않는다 */
    @Transactional
    public void fail(long adminUserId, String paymentNo, long rowVer, String reason, boolean checkedAtBank) {
        requireChecked(checkedAtBank);
        String why = text(reason, "실패한 까닭", 167);
        SupplierPaymentRow p = lock(id(paymentNo), rowVer, "SENDING", "RESULT_UNKNOWN", "PAID");
        if ("NETTING".equals(p.supplierPaymentTypeCd)) throw conflict("서로 지움은 보낸 돈이 없어 돌아올 수 없습니다.");
        requireOther(p, adminUserId);
        LocalDateTime now = now();
        ended(p, "PAID".equals(p.supplierPaymentStatusCd) ? "RETURNED" : "FAILED", why, null, adminUserId, now);
        p.paidAt = null;
        p.paidByAdminUserId = null;
        if (!"KRW".equals(p.currencyCd)) p.paymentKrwAmt = null;
        move(p, "FAILED", why, now);
    }

    /** 실패한 지급을 협력사 확인으로. 요청과 승인을 처음부터 다시 받아야 다시 보낼 수 있다 */
    @Transactional
    public void retryFromConfirmed(String paymentNo, long rowVer) {
        SupplierPaymentRow p = lock(id(paymentNo), rowVer, "FAILED");
        proof.paymentMoved(p, "PAYMENT_CLEARED");
        clearApproval(p);
        p.transferReferenceNo = null;
        move(p, "SUPPLIER_CONFIRMED", "실패한 송금을 다시 준비", now());
    }

    // ---------------------------------------------------------------- 도우미

    private void supplier(PaymentForm f) {
        if (f == null || f.supplierVendorId() == null) throw invalid("협력사를 골라 주세요.");
        SupplierRow s = suppliers.shareSupplier(f.supplierVendorId());
        if (s == null) throw invalid("협력사가 없습니다.");
        if ("TERMINATED".equals(s.tradeStatusCd)) throw conflict("거래를 끝낸 협력사입니다.");
    }

    private static Collection<Long> ids(PaymentForm f) {
        List<Long> ids = f.purchaseLedgerIds();
        if (ids == null || ids.isEmpty() || ids.size() > 500 || ids.stream().anyMatch(Objects::isNull)) throw invalid("지급할 대금을 1~500건 골라 주세요.");
        return ids;
    }

    /** 완료 때 올린 은행 증거. 은행이 돌려보내 다시 보낸 지급이면 마지막 것 */
    @Transactional(readOnly = true)
    public byte[] bankProof(String paymentNo) {
        String path = null, hash = null;
        Object tried = mapper.findPayment(id(paymentNo)).get("TRANSFER_ATTEMPT_JSON");
        if (tried != null) for (JsonNode a : JSON.readTree(tried.toString())) if (a.get("evidenceFilePath") != null) {
            path = a.get("evidenceFilePath").asString();
            hash = a.get("evidenceSha256").asString();
        }
        if (path == null) throw invalid("은행 증거 파일이 없습니다.");
        return SupplierRefundService.checked(files.read(path), hash);
    }

    private String deemed(List<PurchaseLedgerRow> ls) {
        long q = ledger.deemedQty(ls.stream().map(r -> r.purchaseLedgerId).toList());
        return q == 0 ? "" : " (검수 전 합격 간주 " + q + "장 포함, 하도급법 9조 2항)";
    }

    private static BigDecimal total(List<PurchaseLedgerRow> ls, boolean netting) {
        BigDecimal t = ls.stream().map(r -> r.foreignAmt).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (netting && t.signum() != 0) throw conflict("서로 지움은 고른 줄의 합이 0원일 때만 됩니다. 지금 합은 " + t.stripTrailingZeros().toPlainString() + "원입니다.");
        if (netting) return BigDecimal.ZERO;
        if (t.signum() <= 0) throw conflict("고른 대금의 합계가 " + t.toPlainString() + " " + ls.getFirst().currencyCd + "이라 지급을 만들 수 없습니다. 다음 지급에 함께 담으세요.");
        return t;
    }

    /** 담은 협력사 반환에서 통장에 들어온 돈 - 부가세를 뺀 금액 */
    private static BigDecimal refundedVat(List<PurchaseLedgerRow> ls) {
        return ls.stream().filter(r -> r.bankEvidenceJson != null).map(r -> new BigDecimal(JSON.readTree(r.bankEvidenceJson).get("receivedAmt").asString()).subtract(r.krwAmt)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal krwTotal(List<PurchaseLedgerRow> ls) { return ls.stream().map(r -> r.krwAmt).reduce(BigDecimal.ZERO, BigDecimal::add); }

    private static boolean won(List<PurchaseLedgerRow> ls) { return "KRW".equals(ls.getFirst().currencyCd); }

    private PaymentDue due(long supplierId, List<PurchaseLedgerRow> ls) {
        return PaymentDue.of(mapper.findSubcontractReceiptDates(ls.stream().map(r -> r.purchaseLedgerId).toList()), mapper.findAgreedInvoiceDay(supplierId),
                policy.number(PolicyKey.SOURCING_SUBCONTRACT_PAYMENT_DUE_DAYS));
    }

    /** 공급가액의 10%, 원 미만 버림 (WC-408 A) */
    static BigDecimal suggestedVat(BigDecimal supply) {
        return supply.divide(TEN, 0, RoundingMode.FLOOR);
    }

    /** 끝난 송금 시도를 기록 끝에 더한다. 앞의 기록은 고치지 않는다. result: PAID, FAILED, RETURNED */
    private void ended(SupplierPaymentRow p, String result, String reason, SourcingFiles.Stored evidence, long adminUserId, LocalDateTime now) {
        StatusHistRow started = statusHistory.last(TABLE, p.supplierPaymentId, STATUS, "SENDING");
        ArrayNode all = attempts(p);
        ObjectNode a = all.addObject();
        a.put("transferReferenceNo", p.transferReferenceNo);
        a.put("startedAt", started.changedAt.toString());
        a.put("startedByAdminUserId", Long.parseLong(started.getCreatedBy()));
        a.put("endedAt", now.toString());
        a.put("result", result);
        if (reason != null) a.put("reason", reason);
        a.put("confirmedByAdminUserId", adminUserId);
        if (evidence != null) {
            a.put("evidenceFilePath", evidence.path());
            a.put("evidenceSha256", HexFormat.of().formatHex(evidence.sha256()));
        }
        p.transferAttemptJson = JSON.writeValueAsString(all);
    }

    private static ArrayNode attempts(SupplierPaymentRow p) {
        return p.transferAttemptJson == null ? JSON.createArrayNode() : (ArrayNode) JSON.readTree(p.transferAttemptJson);
    }

    /** 적힌 계좌가 아직 승인 상태인지 보고 잡는다. 아니면 409 */
    private AccountProof.Account accountOf(long id) {
        Map<String, Object> at = mapper.findPayment(id);
        if (at.get("SUPPLIER_BANK_ACCOUNT_ID") == null) return null;   // 요청 전이거나 돌려보낸 지급. 아래 상태 검사가 거절한다
        return accounts.use(((Number) at.get("SUPPLIER_VENDOR_ID")).longValue(), (String) at.get("CURRENCY_CD"), ((Number) at.get("SUPPLIER_BANK_ACCOUNT_ID")).longValue());
    }

    private static void requireAccount(SupplierPaymentRow p, AccountProof.Account account) {
        if (p.supplierBankAccountId == null || account == null || p.supplierBankAccountId != account.id()) throw conflict("지급의 계좌가 그사이 바뀌었습니다. 다시 열어 주세요.", p.supplierPaymentStatusCd);
    }

    static void clearApproval(SupplierPaymentRow p) {
        p.requestedByAdminUserId = null;
        p.requestedAt = null;
        p.approvedByAdminUserId = null;
        p.approvedAt = null;
        p.supplierBankAccountId = null;   // 다시 요청할 때 그때 승인된 계좌를 적는다
    }

    private static void requireOther(SupplierPaymentRow p, long adminUserId) {
        if (p.requestedByAdminUserId != null && p.requestedByAdminUserId == adminUserId) throw new BusinessException(ErrorCode.SUPPLIER_PAYMENT_SELF_APPROVAL, "내가 요청한 지급입니다. 다른 사람이 처리해야 합니다.");
    }

    private static void requireChecked(boolean checked) {
        if (!checked) throw invalid("은행 거래 내역을 직접 확인한 뒤 표시해 주세요.");
    }

    private long id(String paymentNo) {
        Long id = mapper.findPaymentId(paymentNo);
        if (id == null) throw new BusinessException(ErrorCode.SUPPLIER_PAYMENT_NOT_FOUND, "지급이 없습니다: " + paymentNo);
        return id;
    }

    private SupplierPaymentRow lock(long id, long rowVer, String... allowed) {
        SupplierPaymentRow p = rows.lockSupplierPayments(List.of(id)).getFirst();
        if (!List.of(allowed).contains(p.supplierPaymentStatusCd)) throw conflict("지금 상태에서는 할 수 없습니다. 다시 열어 확인해 주세요.", p.supplierPaymentStatusCd);
        if (p.rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 열어 주세요.");
        return p;
    }

    private void move(SupplierPaymentRow p, String next, String reason, LocalDateTime now) {
        String before = p.supplierPaymentStatusCd;
        p.supplierPaymentStatusCd = next;
        rows.updateSupplierPayment(p);
        statusHistory.record(TABLE, p.supplierPaymentId, STATUS, before, next, reason, now);
    }

    private static String next(String prefix, String max) {
        int n = max == null ? 1 : Integer.parseInt(max.substring(prefix.length())) + 1;
        if (n > 9999) throw conflict("이번 달 지급 번호를 다 썼습니다.");
        return prefix + String.format("%04d", n);
    }

    private static String text(String v, String what, int max) {
        String s = v == null ? "" : v.strip();
        if (s.isEmpty() || s.length() > max) throw invalid(what + "은(는) 1~" + max + "자입니다.");
        return s;
    }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID, m); }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT, m); }

    private static BusinessException conflict(String m, String status) { return new BusinessException(ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT, m, Map.of("supplierPaymentStatusCd", status)); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
