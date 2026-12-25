package com.shop.sourcing.service;

import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.IdRow;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.ProductionPlanRow;
import com.shop.inventory.service.ProductionInboundService;
import com.shop.inventory.service.ProductionInboundService.NewPlan;
import com.shop.sourcing.domain.PurchaseOrderDocumentRow;
import com.shop.sourcing.domain.PurchaseOrderLineRow;
import com.shop.sourcing.domain.PurchaseOrderRow;
import com.shop.sourcing.domain.SupplierRow;
import com.shop.sourcing.mapper.SourcingMapper;
import com.shop.sourcing.mapper.SourcingRowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.shop.importing.service.ExchangeRateService;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 생산 발주: 작성, 결재, 확정, 취소 (WC-214 A~WC-224 A, WC-406 A, WC-415 A, WC-435 A).
 * <ul>
 *   <li>작성 중 → 결재 대기 → 확정 → 입고 완료. 받은 것이 없을 때만 취소. 결재자가 돌려보내거나 쓴 사람이 거두면 작성 중으로 간다.</li>
 *   <li>작성 중인 발주, 줄, 발주서 조건은 쓴 사람만 고치고 결재를 올린 뒤에는 아무도 고치지 못한다. 고친 사람이 결재하는 길을 막는 규칙이다.</li>
 *   <li>확정 한 번에 발주서 1판 발급과 줄마다의 입고 예정이 함께 된다. 잠금은 협력사(공유) → 생산 계획 → 발주 → 입고 예정·현재고.</li>
 *   <li>국내 원화 발주는 생산 계획 없이 낼 수 있고, 외화나 해외 인도(FOB·CIF·DDP) 발주는 승인된 생산 계획이 있어야 한다. 해외 인도는 외화로만 한다.
 *       환율은 확정할 때 그날의 매매기준율을 복사한다. 작성 중에는 화면에 보일 어림값이다 (WC-232 A, WC-413 A).</li>
 *   <li>임가공, 선급, 자재 발주는 아직 열지 않았다. 400 PURCHASE_ORDER_NOT_OPENED.</li>
 * </ul>
 */
@Service
public class PurchaseOrderService {

    public record LineForm(Long skuId, String supplierItemNo, BigDecimal orderQty, BigDecimal unitPriceAmt) {}

    public record Deduction(String key, String content) {}

    public record TermsForm(String inspectionMethodCn, String paymentMethodCn, List<Deduction> deductions, String priceLinkageCd, String priceLinkageReasonCn, JsonNode priceLinkage,
                            String issueMethodCd, String signMethodCd) {}

    public record OrderForm(Long supplierVendorId, String styleNo, String productionMethodCd, String manufacturingCountryCd, String supplierStyleNo, LocalDate dueDt, Long deliveryWarehouseId,
                            String paymentTermCd, Integer paymentDayCnt, List<LineForm> lines, TermsForm terms,
                            String purchaseOrderTypeCd, String currencyCd, String incotermsCd, BigDecimal prepaymentRt, Long productionPlanId) {}

    /** 쓴 사람이 거둔 것과 결재자가 돌려보낸 것은 상태 변화가 같아 이 문구로 가른다 */
    static final String WITHDRAWN = "쓴 사람이 결재를 거둠";
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final BigDecimal MAX_QTY = new BigDecimal(1_000_000);
    private static final DateTimeFormatter YYMM = DateTimeFormatter.ofPattern("yyMM");

    private final SourcingMapper mapper;
    private final SourcingRowMapper rows;
    private final ProductionInboundService inbound;
    private final SourcingFiles files;
    private final StatusHistory statusHistory;
    private final NamedLock names;
    private final ExchangeRateService rates;
    private final ObjectProvider<ProductionPlanGate> plans;
    private final Clock clock;

    public PurchaseOrderService(SourcingMapper mapper, SourcingRowMapper rows, ProductionInboundService inbound, SourcingFiles files, StatusHistory statusHistory,
                                NamedLock names, ExchangeRateService rates, ObjectProvider<ProductionPlanGate> plans, Clock clock) {
        this.mapper = mapper;
        this.rows = rows;
        this.inbound = inbound;
        this.files = files;
        this.statusHistory = statusHistory;
        this.names = names;
        this.rates = rates;
        this.plans = plans;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 작성

    @Transactional
    public String create(long adminUserId, OrderForm f) {
        requireOpened(f);
        SupplierRow sp = f.supplierVendorId() == null ? null : mapper.shareSupplier(f.supplierVendorId());
        requireActive(sp);
        requirePlan(f);
        PurchaseOrderRow o = new PurchaseOrderRow();
        o.purchaseOrderTypeCd = "PRODUCTION";
        o.purchaseOrderStatusCd = "DRAFT";
        o.writtenByAdminUserId = adminUserId;
        o.manufactureEntrustYn = "Y";
        List<PurchaseOrderLineRow> lines = fill(o, f, sp);
        LocalDateTime now = now();
        String prefix = "PO" + now.format(YYMM) + "-";
        names.lock(List.of("PURCHASE_ORDER_NO:" + prefix));
        o.purchaseOrderNo = next(prefix, mapper.maxOrderNo(prefix));
        rows.insertPurchaseOrder(o);
        saveLines(o, lines);
        PurchaseOrderDocumentRow d = new PurchaseOrderDocumentRow();
        d.purchaseOrderId = o.purchaseOrderId;
        d.documentVer = 1;
        d.documentKindCd = "INITIAL";
        d.documentStatusCd = "DRAFT";
        d.subcontractActAppliedYn = o.subcontractActAppliedYn;
        terms(d, f.terms());
        rows.insertPurchaseOrderDocument(d);
        statusHistory.record("SCM_PURCHASE_ORDER", o.purchaseOrderId, "PURCHASE_ORDER_STATUS_CD", null, "DRAFT", "발주 작성", now);
        return o.purchaseOrderNo;
    }

    @Transactional
    public void edit(long adminUserId, String orderNo, long rowVer, OrderForm f) {
        requireOpened(f);
        SupplierRow sp = f.supplierVendorId() == null ? null : mapper.shareSupplier(f.supplierVendorId());
        requireActive(sp);
        requirePlan(f);
        PurchaseOrderRow o = lockDraft(adminUserId, orderNo, rowVer);
        List<PurchaseOrderLineRow> lines = fill(o, f, sp);
        rows.updatePurchaseOrder(o);
        mapper.deleteLines(o.purchaseOrderId);
        saveLines(o, lines);
        PurchaseOrderDocumentRow d = document(o, 1);
        d.subcontractActAppliedYn = o.subcontractActAppliedYn;
        terms(d, f.terms());
        saveDraft(d);
    }

    /** 발주서 파일. 1판은 작성 중인 발주를 쓴 사람이, 변경 판은 그 변경을 올린 사람이 (변경 서비스가 부른다) */
    @Transactional
    public void putFile(long adminUserId, String orderNo, byte[] pdf) {
        PurchaseOrderRow o = lockDraft(adminUserId, orderNo, null);
        storeFile(document(o, 1), orderNo, pdf);
    }

    void storeFile(PurchaseOrderDocumentRow d, String orderNo, byte[] pdf) {
        SourcingFiles.Stored s = files.putPdf("purchase-orders/" + orderNo, pdf);
        d.fileUrl = s.path();
        d.fileHash = s.sha256();
        saveDraft(d);
    }

    // ---------------------------------------------------------------- 결재

    @Transactional
    public void submit(long adminUserId, String orderNo, long rowVer) {
        PurchaseOrderRow o = lockDraft(adminUserId, orderNo, rowVer);
        requireTerms(document(o, 1));
        transition(o, "APPROVAL_PENDING", "결재 올림", now());
    }

    @Transactional
    public void withdraw(long adminUserId, String orderNo, long rowVer) {
        PurchaseOrderRow o = lock(orderNo, rowVer);
        requireStatus(o, "APPROVAL_PENDING");
        requireWriter(o, adminUserId);
        transition(o, "DRAFT", WITHDRAWN, now());
    }

    @Transactional
    public void sendBack(long adminUserId, String orderNo, long rowVer, String reason) {
        PurchaseOrderRow o = lock(orderNo, rowVer);
        requireStatus(o, "APPROVAL_PENDING");
        if (o.writtenByAdminUserId == adminUserId) throw selfApproval("내가 작성한 발주입니다. 고치려면 결재를 거두세요.");
        transition(o, "DRAFT", text(reason, "돌려보내는 까닭"), now());
    }

    /** 확정: 발주서 1판 발급 + 입고 예정 생성 (WC-217 A, WC-222 A, IC-531 A) */
    @Transactional
    public void confirm(long adminUserId, String orderNo, long rowVer) {
        Map<String, Object> ref = refOf(orderNo);
        SupplierRow sp = mapper.shareSupplier(((Number) ref.get("SUPPLIER_VENDOR_ID")).longValue());
        Long planId = ref.get("PRODUCTION_PLAN_ID") == null ? null : ((Number) ref.get("PRODUCTION_PLAN_ID")).longValue();
        if (planId != null) gate().requireApproved(planId, ((Number) ref.get("STYLE_ID")).longValue());
        PurchaseOrderRow o = lock(orderNo, rowVer);
        if (!java.util.Objects.equals(o.productionPlanId, planId)) throw conflict("발주가 방금 바뀌었습니다. 다시 열어 주세요.");
        requireStatus(o, "APPROVAL_PENDING");
        if (o.writtenByAdminUserId == adminUserId) throw selfApproval("내가 작성한 발주입니다. 다른 결재자가 확정해야 합니다.");
        requireActive(sp);
        requireProductionInfo(o);
        LocalDateTime now = now();
        o.subcontractActAppliedYn = subcontract(sp);   // 확정 때의 사본 (WC-258 A)
        PurchaseOrderDocumentRow d = document(o, 1);
        d.subcontractActAppliedYn = o.subcontractActAppliedYn;
        requireTerms(d);
        issue(d, adminUserId, now);
        List<PurchaseOrderLineRow> lines = rows.lockPurchaseOrderLines(mapper.findLineIds(o.purchaseOrderId));
        if (!"KRW".equals(o.currencyCd)) {   // 확정한 날의 매매기준율을 복사한다
            rate(o, now.toLocalDate());
            for (PurchaseOrderLineRow l : lines) {
                price(o, l, l.unitPriceAmt);
                rows.updatePurchaseOrderLine(l);
            }
            totals(o, lines);
        }
        inbound.createPlans(lines.stream().map(l -> new NewPlan(l.purchaseOrderLineId, l.skuId, l.orderQty.intValueExact())).toList(),
                o.deliveryWarehouseId, o.dueDt, o.writtenByAdminUserId, now);
        o.approvedByAdminUserId = adminUserId;
        o.approvedAt = now;
        o.confirmedAt = now;
        transition(o, "CONFIRMED", "발주 확정, 발주서 1판 발급", now);
        if (planId != null) gate().ordered(planId);
    }

    /** 확정 전 취소. 확정한 발주는 발주 변경 "발주 취소"로만 한다 (양쪽 합의와 결재가 남게) */
    @Transactional
    public void cancel(long adminUserId, String orderNo, long rowVer, String reason) {
        PurchaseOrderRow o = lock(orderNo, rowVer);
        if (!Set.of("DRAFT", "APPROVAL_PENDING").contains(o.purchaseOrderStatusCd)) throw conflict("확정한 발주는 발주 변경에서 취소합니다.");
        requireWriter(o, adminUserId);
        LocalDateTime now = now();
        o.canceledAt = now;
        o.cancelReasonCn = text(reason, "취소 사유");
        transition(o, "CANCELED", o.cancelReasonCn, now);
    }

    /** 발급한 판의 서명과 수신 일시 (WC-222 A). 이미 적은 일시를 바꾸려면 까닭이 있어야 한다. 까닭은 컨트롤러가 작업 로그에 남긴다 */
    @Transactional
    public void sign(String orderNo, int ver, LocalDateTime companySignedAt, LocalDateTime supplierSignedAt, LocalDateTime supplierReceivedAt, String reason) {
        PurchaseOrderRow o = lock(orderNo, null);
        PurchaseOrderDocumentRow d = document(o, ver);
        if (!"ISSUED".equals(d.documentStatusCd)) throw conflict("지금 효력이 있는 발주서에만 적을 수 있습니다.");
        LocalDateTime now = now();
        for (LocalDateTime t : new LocalDateTime[]{companySignedAt, supplierSignedAt, supplierReceivedAt})
            if (t != null && t.isAfter(now)) throw invalid("앞날의 일시는 적을 수 없습니다.");
        boolean changed = changed(d.companySignedAt, companySignedAt) || changed(d.supplierSignedAt, supplierSignedAt) || changed(d.supplierReceivedAt, supplierReceivedAt);
        if (changed && (reason == null || reason.isBlank())) throw invalid("이미 적은 일시를 고치려면 까닭이 필요합니다.");
        d.companySignedAt = companySignedAt;
        d.supplierSignedAt = supplierSignedAt;
        d.supplierReceivedAt = supplierReceivedAt;
        if (mapper.signDocument(d) == 0) throw conflict("지금 효력이 있는 발주서에만 적을 수 있습니다.");
    }

    private static boolean changed(LocalDateTime was, LocalDateTime now) {
        return was != null && !was.equals(now);
    }

    // ---------------------------------------------------------------- 입고가 부르는 곳

    /** 입고·검수 처리가 발주를 먼저 잠근다. 번호 순 */
    @Transactional
    public List<PurchaseOrderRow> lockOrders(java.util.Collection<Long> orderIds) {
        return orderIds.isEmpty() ? List.of() : rows.lockPurchaseOrders(new java.util.TreeSet<>(orderIds));
    }

    /**
     * 받은 수량을 발주 줄에 옮기고 발주 상태를 다시 정한다: 모든 줄이 입고 + 취소 = 발주이고, 끝나지 않은 입고 작업과 정하지 않은 처리 대기 물건이 없으면 입고 완료 (WC-224 A).
     * 입고 정정으로 다시 모자라면 확정으로 돌아간다(반영 해석: 잘못 센 수량을 고칠 길을 남긴다).
     */
    @Transactional
    public void refreshReceived(PurchaseOrderRow o, LocalDateTime now) {
        if (!Set.of("CONFIRMED", "RECEIVED").contains(o.purchaseOrderStatusCd)) return;
        List<PurchaseOrderLineRow> lines = rows.lockPurchaseOrderLines(mapper.findLineIds(o.purchaseOrderId));
        Map<Long, Integer> got = inbound.lockPlansOfLines(lines.stream().map(l -> l.purchaseOrderLineId).toList()).stream()
                .collect(Collectors.groupingBy(p -> p.purchaseOrderLineId, Collectors.summingInt((ProductionPlanRow p) -> p.receivedQty)));
        boolean done = true;
        for (PurchaseOrderLineRow l : lines) {
            BigDecimal r = BigDecimal.valueOf(got.getOrDefault(l.purchaseOrderLineId, 0));
            if (l.receivedQty.compareTo(r) != 0) {
                l.receivedQty = r;
                rows.updatePurchaseOrderLine(l);
            }
            done &= r.add(l.canceledQty).compareTo(l.orderQty) == 0;
        }
        String next = done && mapper.countOpenReceipts(o.purchaseOrderId) == 0 ? "RECEIVED" : "CONFIRMED";
        if (!next.equals(o.purchaseOrderStatusCd)) transition(o, next, "RECEIVED".equals(next) ? "모든 줄의 입고가 끝남" : "입고 정정으로 남은 수량이 생김", now);
    }

    // ---------------------------------------------------------------- 공통 (변경 서비스도 쓴다)

    PurchaseOrderRow lock(String orderNo, Long rowVer) {
        Long id = mapper.findOrderId(orderNo);
        List<PurchaseOrderRow> l = id == null ? List.of() : rows.lockPurchaseOrders(List.of(id));
        if (l.isEmpty()) throw notFound("발주가 없습니다: " + orderNo);
        if (rowVer != null && l.getFirst().rowVer.longValue() != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 열어 주세요.");
        return l.getFirst();
    }

    private PurchaseOrderRow lockDraft(long adminUserId, String orderNo, Long rowVer) {
        PurchaseOrderRow o = lock(orderNo, rowVer);
        requireStatus(o, "DRAFT");
        requireWriter(o, adminUserId);
        return o;
    }

    void transition(PurchaseOrderRow o, String next, String reason, LocalDateTime now) {
        String before = o.purchaseOrderStatusCd;
        o.purchaseOrderStatusCd = next;
        rows.updatePurchaseOrder(o);
        o.rowVer++;
        statusHistory.record("SCM_PURCHASE_ORDER", o.purchaseOrderId, "PURCHASE_ORDER_STATUS_CD", before, next, reason, now);
    }

    PurchaseOrderDocumentRow document(PurchaseOrderRow o, int ver) {
        Long id = mapper.findDocumentId(o.purchaseOrderId, ver);
        if (id == null) throw notFound("발주서 " + ver + "판이 없습니다.");
        return rows.lockPurchaseOrderDocuments(List.of(id)).getFirst();
    }

    void saveDraft(PurchaseOrderDocumentRow d) {
        if (rows.updatePurchaseOrderDocumentDraft(d) == 0) throw conflict("발급한 발주서는 고칠 수 없습니다. 조건이 바뀌면 발주 변경으로 새 판을 만드세요.");
        d.rowVer++;
    }

    void issue(PurchaseOrderDocumentRow d, long adminUserId, LocalDateTime now) {
        d.documentStatusCd = "ISSUED";
        d.issuedAt = now;
        d.issuedByAdminUserId = adminUserId;
        saveDraft(d);
    }

    void supersede(long orderId) {
        Long id = mapper.findIssuedDocumentId(orderId);
        if (id != null && mapper.supersedeDocument(id, new IdRow(id)) == 0) throw conflict("발주서가 다른 처리에서 바뀌었습니다.");
    }

    /** 발급에 필요한데 빈 칸 (하도급법 3조, WC-259 A, WC-260 A). 화면의 안내와 결재 거절이 같은 목록을 쓴다 */
    static List<String> missingTerms(String fileUrl, String issueMethodCd, String signMethodCd, boolean subcontract, String inspection, String payment, String linkage) {
        List<String> m = new ArrayList<>();
        if (fileUrl == null) m.add("file");
        if (issueMethodCd == null) m.add("issueMethodCd");
        if (signMethodCd == null) m.add("signMethodCd");
        if (subcontract && inspection == null) m.add("inspectionMethodCn");
        if (subcontract && payment == null) m.add("paymentMethodCn");
        if (subcontract && linkage == null) m.add("priceLinkageCd");
        return m;
    }

    void requireTerms(PurchaseOrderDocumentRow d) {
        List<String> m = missingTerms(d.fileUrl, d.issueMethodCd, d.signMethodCd, "Y".equals(d.subcontractActAppliedYn), d.inspectionMethodCn, d.paymentMethodCn, d.priceLinkageCd);
        if (!m.isEmpty()) throw new BusinessException(ErrorCode.PURCHASE_ORDER_TERMS_MISSING, "발주서에 빠진 조건이 있습니다.", Map.of("missing", m));
    }

    static void terms(PurchaseOrderDocumentRow d, TermsForm t) {
        if (t == null) return;
        d.inspectionMethodCn = blank(t.inspectionMethodCn(), 334, "검사 방법과 시기");
        d.paymentMethodCn = blank(t.paymentMethodCn(), 334, "대금 지급 방법과 기일");
        d.issueMethodCd = in(t.issueMethodCd(), Set.of("E_CONTRACT", "EMAIL", "PAPER"), "발급 방법");
        d.signMethodCd = in(t.signMethodCd(), Set.of("E_SIGNATURE", "SEAL"), "서명 방법");
        d.priceLinkageCd = in(t.priceLinkageCd(), Set.of("LINKED", "EXEMPT_90_DAYS", "EXEMPT_100M", "NOT_LINKED_AGREED"), "하도급 대금 연동");
        d.priceLinkageReasonCn = blank(t.priceLinkageReasonCn(), 334, "미연동 사유");
        d.priceLinkageJson = t.priceLinkage() == null || t.priceLinkage().isNull() || t.priceLinkage().isEmpty() ? null : t.priceLinkage().toString();
        if ("NOT_LINKED_AGREED".equals(d.priceLinkageCd) != (d.priceLinkageReasonCn != null)) throw invalid("미연동 합의일 때만 사유를 적습니다.");
        if ("LINKED".equals(d.priceLinkageCd) != (d.priceLinkageJson != null)) throw invalid("연동일 때만 연동 조건을 적습니다.");
        if (t.deductions() == null || t.deductions().isEmpty()) d.deductionConditionJson = null;
        else {
            if (t.deductions().size() > 20) throw invalid("감액 조건은 20개까지입니다.");
            Set<String> keys = new HashSet<>();
            for (Deduction x : t.deductions()) {
                if (x.key() == null || !x.key().matches("[A-Z][A-Z0-9_]{0,29}") || !keys.add(x.key())) throw invalid("감액 조건의 키는 겹치지 않는 영문 대문자 30자까지입니다.");
                text(x.content(), "감액 조건 내용");
            }
            d.deductionConditionJson = JSON.writeValueAsString(t.deductions());
        }
    }

    /**
     * 생산 발주를 확정하려면 있어야 하는 것. 국내 원화 발주는 생산 계획 없이 확정한다 (대기-50 조건부 A, 2026-12-25). 외화 발주는 작성할 때부터 필수다.
     * 계획 기능을 열면 그 시작 시각 뒤에 확정하는 발주부터 계획이 필수가 된다: 그때 이 메서드만 고친다.
     */
    private void requireProductionInfo(PurchaseOrderRow o) {
        if (o.styleId == null || o.productionMethodCd == null || o.manufacturingCountryCd == null) throw conflict("스타일, 생산 방식, 제조국이 있어야 확정할 수 있습니다.");
        Object notice = mapper.findStyle(null, o.styleId).get("MANUFACTURING_COUNTRY_JSON");
        boolean listed = false;
        if (notice != null) for (JsonNode n : JSON.readTree(notice.toString())) listed |= n.asString().equals(o.manufacturingCountryCd);
        if (!listed) throw conflict("상품 고시의 제조국에 " + o.manufacturingCountryCd + "이(가) 없습니다. 상품 고시를 먼저 고쳐 주세요.");   // WC-235 A, PC-341 A
    }

    /**
     * 하도급법 적용: 제조를 맡긴 상대가 중소기업이면 Y (WC-438 A, 2026-12-25). 우리 회사의 매출과 기업집단 소속에 따라 달라지는 판단이라 고정값이 아니다:
     * 발주를 확정할 때마다 다시 판정해 그 발주에만 적는다. 상호출자제한기업집단에 들어가면 중견기업에도 적용되므로, 회사 전제의 정책값(이름 확인 중)이 생기면 여기서 읽는다.
     */
    static String subcontract(SupplierRow sp) {
        return "SME".equals(sp.companySizeCd) ? "Y" : "N";
    }

    private List<PurchaseOrderLineRow> fill(PurchaseOrderRow o, OrderForm f, SupplierRow sp) {
        Map<String, Object> st = f.styleNo() == null ? null : mapper.findStyle(f.styleNo(), null);
        if (st == null) throw invalid("품번이 없습니다: " + f.styleNo());
        if (f.deliveryWarehouseId() == null || !mapper.usableWarehouse(f.deliveryWarehouseId())) throw invalid("사용 중인 납품 창고를 골라 주세요.");
        if (f.dueDt() == null || f.dueDt().isBefore(now().toLocalDate())) throw invalid("납기는 오늘이나 그 뒤여야 합니다.");
        if (f.manufacturingCountryCd() == null || !f.manufacturingCountryCd().matches("[A-Z]{2}")) throw invalid("제조국은 영문 대문자 2자리입니다.");
        o.supplierVendorId = sp.externalVendorId;
        o.styleId = ((Number) st.get("STYLE_ID")).longValue();
        o.productionMethodCd = in(f.productionMethodCd(), Set.of("FOB", "ODM"), "생산 방식");
        if (o.productionMethodCd == null) throw invalid("생산 방식을 골라 주세요.");
        o.supplierStyleNo = blank(f.supplierStyleNo(), 30, "협력사 품번");
        o.manufacturingCountryCd = f.manufacturingCountryCd();
        o.currencyCd = f.currencyCd() == null ? sp.tradeCurrencyCd : f.currencyCd();
        if (o.currencyCd == null) o.currencyCd = "KRW";   // 거래 통화를 적지 않은 협력사는 국내 거래
        o.incotermsCd = in(f.incotermsCd() == null ? sp.incotermsCd : f.incotermsCd(), Set.of("DOMESTIC", "FOB", "CIF", "DDP"), "인도 조건");
        if (o.incotermsCd == null && "KRW".equals(o.currencyCd)) o.incotermsCd = "DOMESTIC";
        if (o.incotermsCd == null) throw invalid("외화 발주는 인도 조건을 골라 주세요.");
        if (!"KRW".equals(o.currencyCd) && !ExchangeRateService.CURRENCIES.contains(o.currencyCd)) throw invalid("통화는 KRW, USD, CNY, VND, EUR, JPY입니다.");
        if ("KRW".equals(o.currencyCd) && !"DOMESTIC".equals(o.incotermsCd)) throw invalid("해외에서 받는 발주는 외화로 냅니다.");
        o.productionPlanId = f.productionPlanId();
        if (!"KRW".equals(o.currencyCd) && o.productionPlanId == null) throw invalid("외화 발주는 승인된 생산 계획을 골라야 합니다.");
        rate(o, now().toLocalDate());
        o.paymentTermCd = in(f.paymentTermCd() == null ? sp.paymentTermCd : f.paymentTermCd(), Set.of("MONTH_END", "SHIPMENT_BASED", "RECEIPT_BASED"), "결제 조건");
        o.paymentDayCnt = f.paymentDayCnt() == null ? sp.paymentDayCnt : f.paymentDayCnt();
        if (o.paymentDayCnt < 0 || o.paymentDayCnt > 365) throw invalid("지급 일수는 0~365입니다.");
        o.prepaymentRt = BigDecimal.ZERO;
        o.dueDt = f.dueDt();
        o.deliveryWarehouseId = f.deliveryWarehouseId();
        o.subcontractActAppliedYn = subcontract(sp);
        if (f.lines() == null || f.lines().isEmpty() || f.lines().size() > 200) throw invalid("발주할 사이즈를 1~200개 넣어 주세요.");
        Set<Long> skus = mapper.findStyleSkus(o.styleId).stream().map(k -> ((Number) k.get("SKU_ID")).longValue()).collect(Collectors.toSet());
        Set<Long> seen = new HashSet<>();
        List<PurchaseOrderLineRow> out = new ArrayList<>();
        for (LineForm lf : f.lines()) {
            if (lf.skuId() == null || !skus.contains(lf.skuId())) throw invalid("이 상품의 사이즈가 아닙니다: " + lf.skuId());
            if (!seen.add(lf.skuId())) throw invalid("같은 사이즈가 두 줄에 있습니다: " + lf.skuId());
            PurchaseOrderLineRow l = new PurchaseOrderLineRow();
            l.purchaseOrderLineSn = out.size() + 1;
            l.skuId = lf.skuId();
            l.supplierItemNo = blank(lf.supplierItemNo(), 30, "협력사 품목 번호");
            l.orderQty = wholeQty(lf.orderQty());
            l.canceledQty = BigDecimal.ZERO;
            l.receivedQty = BigDecimal.ZERO;
            l.stockUnitCd = "EA";
            price(o, l, lf.unitPriceAmt());
            out.add(l);
        }
        totals(o, out);
        return out;
    }

    private void saveLines(PurchaseOrderRow o, List<PurchaseOrderLineRow> lines) {
        for (PurchaseOrderLineRow l : lines) {
            l.purchaseOrderId = o.purchaseOrderId;
            rows.insertPurchaseOrderLine(l);
        }
    }

    /** 예정 환율. 원화면 비운다 */
    private void rate(PurchaseOrderRow o, LocalDate dt) {
        ExchangeRateService.Applied r = "KRW".equals(o.currencyCd) ? null : rates.base(o.currencyCd, dt);
        o.planExchangeRateVal = r == null ? null : r.perUnit();
        o.planRateBaseDt = r == null ? null : r.noticeDt();
    }

    static void totals(PurchaseOrderRow o, List<PurchaseOrderLineRow> lines) {
        o.plannedTotalAmt = lines.stream().map(l -> l.lineAmt).reduce(BigDecimal.ZERO, BigDecimal::add);
        o.plannedTotalKrwAmt = o.planExchangeRateVal == null ? o.plannedTotalAmt : ExchangeRateService.krw(o.plannedTotalAmt, o.planExchangeRateVal);
    }

    /**
     * 단가와 줄 금액. 완성품은 원가를 나눌 수 없어 기타에 단가 전부, 나머지에 0을 넣는다 (핵심한줄 7장). 줄 금액 = 단가 × (발주 − 취소).
     * 단가는 원·엔·동이면 정수, 달러·위안·유로면 소수 4자리까지다(공장은 1벌에 12.345달러처럼 매기기도 한다). 줄 금액에서 통화의 소수 자리로 반올림한다
     */
    static void price(PurchaseOrderRow o, PurchaseOrderLineRow l, BigDecimal unitPrice) {
        int scale = ExchangeRateService.digits(o.currencyCd) == 0 ? 0 : 4;
        if (unitPrice == null || unitPrice.signum() <= 0 || unitPrice.stripTrailingZeros().scale() > scale || unitPrice.compareTo(new BigDecimal(1_000_000_000)) > 0
                || "KRW".equals(o.currencyCd) && unitPrice.compareTo(new BigDecimal(100_000_000)) > 0)
            throw invalid("KRW".equals(o.currencyCd) ? "단가는 1원 이상의 원 단위 금액입니다." : "단가는 0보다 크고 소수 " + scale + "자리까지입니다.");
        l.unitPriceAmt = unitPrice;
        l.planUnitKrwAmt = o.planExchangeRateVal == null ? unitPrice : unitPrice.multiply(o.planExchangeRateVal).setScale(4, java.math.RoundingMode.HALF_UP);
        l.fabricCostAmt = BigDecimal.ZERO;
        l.trimCostAmt = BigDecimal.ZERO;
        l.laborCostAmt = BigDecimal.ZERO;
        l.otherCostAmt = unitPrice;
        l.lineAmt = ExchangeRateService.amount(o.currencyCd, unitPrice, l.orderQty.subtract(l.canceledQty));
    }

    static BigDecimal wholeQty(BigDecimal q) {
        if (q == null || q.signum() <= 0 || q.stripTrailingZeros().scale() > 0 || q.compareTo(MAX_QTY) > 0) throw invalid("수량은 1 이상의 정수입니다: " + q);
        return q;
    }

    private static void requireOpened(OrderForm f) {
        if (f.purchaseOrderTypeCd() != null && !"PRODUCTION".equals(f.purchaseOrderTypeCd()) || f.prepaymentRt() != null && f.prepaymentRt().signum() != 0
                || "PREPAID_BALANCE".equals(f.paymentTermCd()) || "CMT".equals(f.productionMethodCd()))
            throw new BusinessException(ErrorCode.PURCHASE_ORDER_NOT_OPENED, "지금은 완성품 발주만 됩니다. 임가공, 선급, 자재 발주는 아직 열지 않았습니다.");
    }

    private void requirePlan(OrderForm f) {
        if (f.productionPlanId() == null) return;
        Map<String, Object> st = f.styleNo() == null ? null : mapper.findStyle(f.styleNo(), null);
        if (st == null) throw invalid("품번이 없습니다: " + f.styleNo());
        gate().requireApproved(f.productionPlanId(), ((Number) st.get("STYLE_ID")).longValue());
    }

    private ProductionPlanGate gate() {
        ProductionPlanGate g = plans.getIfAvailable();
        if (g == null) throw new BusinessException(ErrorCode.PURCHASE_ORDER_NOT_OPENED, "생산 계획을 아직 열지 않았습니다.");
        return g;
    }

    private Map<String, Object> refOf(String orderNo) {
        Long id = mapper.findOrderId(orderNo);
        Map<String, Object> o = id == null ? null : mapper.findOrder(id);
        if (o == null) throw notFound("발주가 없습니다: " + orderNo);
        return o;
    }

    private static void requireActive(SupplierRow sp) {
        if (sp == null) throw invalid("협력사를 골라 주세요.");
        if (!"ACTIVE".equals(sp.tradeStatusCd)) throw conflict("거래 중인 협력사에만 발주할 수 있습니다.");
    }

    static void requireStatus(PurchaseOrderRow o, String status) {
        if (!status.equals(o.purchaseOrderStatusCd)) throw conflict("지금 상태에서 할 수 없습니다: " + o.purchaseOrderStatusCd);
    }

    private static void requireWriter(PurchaseOrderRow o, long adminUserId) {
        if (o.writtenByAdminUserId != adminUserId) throw new BusinessException(ErrorCode.PURCHASE_ORDER_NOT_WRITER, "발주를 쓴 사람만 할 수 있습니다.");
    }

    static String next(String prefix, String max) {
        int n = max == null ? 1 : Integer.parseInt(max.substring(prefix.length())) + 1;
        if (n > 9999) throw conflict("이번 달 번호를 다 썼습니다.");
        return prefix + String.format("%04d", n);
    }

    static String text(String v, String what) {
        String s = blank(v, 334, what);
        if (s == null) throw invalid(what + "을(를) 적어 주세요.");
        return s;
    }

    static String blank(String v, int max, String what) {
        if (v == null || v.isBlank()) return null;
        if (v.strip().length() > max) throw invalid(what + "은(는) " + max + "자까지입니다.");
        return v.strip();
    }

    static String in(String v, Set<String> allowed, String what) {
        if (v != null && !allowed.contains(v)) throw invalid(what + " 값이 아닙니다: " + v);
        return v;
    }

    static BusinessException invalid(String m) { return new BusinessException(ErrorCode.PURCHASE_ORDER_INPUT_INVALID, m); }

    static BusinessException conflict(String m) { return new BusinessException(ErrorCode.PURCHASE_ORDER_STATE_CONFLICT, m); }

    static BusinessException selfApproval(String m) { return new BusinessException(ErrorCode.PURCHASE_ORDER_SELF_APPROVAL, m); }

    static BusinessException notFound(String m) { return new BusinessException(ErrorCode.PURCHASE_ORDER_NOT_FOUND, m); }

    LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
