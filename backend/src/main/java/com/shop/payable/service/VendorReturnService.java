package com.shop.payable.service;

import com.shop.common.history.DataChangeLog;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.importing.service.ExchangeRateService;
import com.shop.inventory.service.ProductionInboundService;
import com.shop.inventory.service.ProductionInboundService.NewPlan;
import com.shop.payable.domain.DisposalWorkLineRow;
import com.shop.payable.domain.DisposalWorkRow;
import com.shop.payable.domain.VendorReturnRow;
import com.shop.payable.mapper.PayableRowMapper;
import com.shop.payable.mapper.VendorReturnMapper;
import com.shop.payable.mapper.VendorReturnMapper.Filter;
import com.shop.sourcing.mapper.SourcingMapper;
import com.shop.sourcing.mapper.SourcingRowMapper;
import com.shop.sourcing.service.SourcingFiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 협력사에 불량을 돌려보내고 값을 깎는 일 (4차, WC-411 A). 승인하기 전에는 재고도 갚을 돈도 줄지 않는다. 물건이 나가는 트랜잭션에서 재고 원장과 매입 원장을 함께 쓴다.
 * 만드는 것은 반품 후 차감, 반품 후 대체 납품, 반품 없이 차감이다. 미입고 반송은 아직 없다.
 */
@Service
@Transactional
public class VendorReturnService {

    /** @param deliveryReceiptId 검사 결과를 알렸고 불합격이 있는 납품. 알린 뒤에는 입고와 검수를 고칠 수 없어 수량이 어긋나지 않는다. returnQty는 반품 없이 차감이면 0 */
    public record ReturnForm(Long deliveryReceiptId, String vendorReturnTypeCd, String faultCd, String returnReasonCn, Integer returnQty, BigDecimal deductionAmt, LocalDate replacementDueDt) {}

    /** 하도급 발주의 감액 서면 (하도급법 11조). 하도급이 아니면 null */
    public record Notice(LocalDateTime issuedAt, String conditionKey, byte[] pdf) {}

    public record LotOut(long stockLotId, long fromWarehouseLocationId, int qty) {}

    private static final String TABLE = "SCM_VENDOR_RETURN", STATUS = "VENDOR_RETURN_STATUS_CD";
    private static final Set<String> CARRY = Set.of("vendorReturnNo", "vendorReturnStatusCd", "vendorReturnTypeCd", "supplierNm", "purchaseOrderNo", "receiptNo", "skuNo", "sizeCd", "colorNm", "styleNm", "returnQty", "returnReasonCn", "rowVer");
    private static final Set<String> TYPES = Set.of("RETURN_DEDUCT", "DEDUCT_ONLY", "RETURN_REPLACE"), FAULTS = Set.of("SUPPLIER", "COMPANY_MATERIAL_DEFECT", "COMPANY_MATERIAL_DELAY", "OTHER");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final VendorReturnMapper mapper;
    private final PayableRowMapper rows;
    private final PurchaseLedgerService ledger;
    private final SourcingMapper suppliers;
    private final SourcingRowMapper orders;
    private final ProductionInboundService stock;
    private final SourcingFiles files;
    private final StatusHistory statusHistory;
    private final DataChangeLog changeLog;
    private final NamedLock names;
    private final Clock clock;

    public VendorReturnService(VendorReturnMapper mapper, PayableRowMapper rows, PurchaseLedgerService ledger, SourcingMapper suppliers, SourcingRowMapper orders, ProductionInboundService stock,
                               SourcingFiles files, StatusHistory statusHistory, DataChangeLog changeLog, NamedLock names, Clock clock) {
        this.mapper = mapper;
        this.rows = rows;
        this.ledger = ledger;
        this.suppliers = suppliers;
        this.orders = orders;
        this.stock = stock;
        this.files = files;
        this.statusHistory = statusHistory;
        this.changeLog = changeLog;
        this.names = names;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 작성, 합의, 승인

    public String create(long adminUserId, ReturnForm f) {
        if (f == null || f.deliveryReceiptId() == null || !TYPES.contains(Objects.toString(f.vendorReturnTypeCd(), ""))) throw invalid("반품 후 차감, 반품 후 대체 납품, 반품 없이 차감 가운데 고르세요.");
        if (!FAULTS.contains(Objects.toString(f.faultCd(), ""))) throw invalid("누구 탓인지 고르세요.");
        LocalDateTime now = now();
        String prefix = "VR" + now.format(DateTimeFormatter.ofPattern("yyMM")) + "-";
        names.lock(List.of("vendor-return-no:" + prefix));
        Map<String, Object> b = lockBasis(f.deliveryReceiptId());
        VendorReturnRow v = new VendorReturnRow();
        v.subcontractActAppliedYn = (String) b.get("SUBCONTRACT_ACT_APPLIED_YN");
        if ("Y".equals(v.subcontractActAppliedYn) && f.faultCd().startsWith("COMPANY_")) throw invalid("우리가 준 원재료 탓이면 하도급 발주에서는 돌려보내거나 깎을 수 없습니다 (하도급법 10조 2항).");
        String currency = (String) b.get("CURRENCY_CD");
        boolean goods = !"DEDUCT_ONLY".equals(f.vendorReturnTypeCd()), replace = "RETURN_REPLACE".equals(f.vendorReturnTypeCd());
        int qty = f.returnQty() == null ? 0 : f.returnQty();
        long left = num(b, "FAILED_QTY") - num(b, "RETURNED_QTY");
        if (goods ? qty < 1 : qty != 0) throw invalid(goods ? "돌려보낼 수량은 1 이상입니다." : "반품 없이 차감이면 수량은 0입니다.");
        if (num(b, "FAILED_QTY") < 1) throw conflict("불합격으로 알린 물건이 없는 납품입니다. 입고 화면에서 검사 결과를 협력사에 먼저 알려 주세요.", null);
        if (qty > left) throw new BusinessException(ErrorCode.VENDOR_RETURN_STATE_CONFLICT, "돌려보낼 수 있는 수량은 " + left + "장입니다.", Map.of("returnableQty", left));
        BigDecimal amt = money(f.deductionAmt(), currency), max = dec(b, "PURCHASED_AMT").subtract(dec(b, "DEDUCTED_AMT"));
        if (replace ? amt.signum() != 0 : amt.signum() <= 0) throw invalid(replace ? "다시 받는 건은 대금을 깎지 않습니다." : "깎을 금액은 0보다 커야 합니다.");
        if (replace != (f.replacementDueDt() != null)) throw invalid(replace ? "다시 받을 날을 적으세요." : "다시 받을 날은 대체 납품에만 적습니다.");
        if (replace && f.replacementDueDt().isBefore(now.toLocalDate())) throw invalid("다시 받을 날은 오늘 이후여야 합니다.");
        if (amt.compareTo(max) > 0) throw new BusinessException(ErrorCode.VENDOR_RETURN_STATE_CONFLICT, "이 납품의 남은 대금보다 많이 깎을 수 없습니다.", Map.of("deductibleAmt", max));
        v.vendorReturnNo = prefix + next(mapper.maxReturnNo(prefix), prefix);
        v.vendorReturnStatusCd = "DRAFT";
        v.supplierVendorId = num(b, "SUPPLIER_VENDOR_ID");
        v.purchaseOrderLineId = num(b, "PURCHASE_ORDER_LINE_ID");
        v.vendorReturnTypeCd = f.vendorReturnTypeCd();
        v.deliveryReceiptId = f.deliveryReceiptId();
        v.faultCd = f.faultCd();
        v.returnReasonCn = text(f.returnReasonCn(), "사유", 334);
        v.returnQty = qty;
        v.currencyCd = currency;
        v.deductionAmt = amt;
        v.processedByAdminUserId = adminUserId;
        v.rowVer = 0L;
        // 다시 받을 예정을 먼저 만들어 이 건과 원래 발주 줄에 잇는다. 창고는 이 건이 승인된 뒤에만 받고, 받아도 매입 원장은 생기지 않는다 (2026-12-25 사용자 답)
        if (replace) v.replacementInboundPlanId = stock.createPlans(List.of(new NewPlan(v.purchaseOrderLineId, num(b, "SKU_ID"), qty)), num(b, "WAREHOUSE_ID"), f.replacementDueDt(), adminUserId, now).getFirst();
        rows.insertVendorReturn(v);
        statusHistory.record(TABLE, v.vendorReturnId, STATUS, null, "DRAFT", null, now);
        return v.vendorReturnNo;
    }

    /** 협력사가 금액에 합의한 때 */
    public void agree(String no, long rowVer, LocalDateTime agreedAt) {
        VendorReturnRow v = lock(no, rowVer, "DRAFT");
        LocalDateTime now = now();
        if (agreedAt == null || agreedAt.isAfter(now)) throw invalid("합의한 일시는 지금까지여야 합니다.");
        v.supplierAgreedAt = agreedAt;
        rows.updateVendorReturn(v);
    }

    /** 하도급 발주면 협력사에 이미 준 감액 서면이 있어야 승인된다. 반품 없이 차감은 승인하면 바로 깎이고 끝난다 */
    public void approve(long adminUserId, String no, long rowVer, Notice notice) {
        VendorReturnRow v = lockForLedger(no, rowVer, "DRAFT");
        if (v.processedByAdminUserId == adminUserId) throw new BusinessException(ErrorCode.VENDOR_RETURN_SELF_APPROVAL, "작성한 사람은 승인할 수 없습니다.");
        if (v.supplierAgreedAt == null) throw conflict("협력사와 합의한 일시를 먼저 적으세요.", v.vendorReturnStatusCd);
        boolean subcontract = "Y".equals(v.subcontractActAppliedYn), goods = !"DEDUCT_ONLY".equals(v.vendorReturnTypeCd), cut = v.deductionAmt.signum() > 0;
        LocalDateTime now = now();
        String proof = null;
        if (subcontract && cut) proof = attach(v, notice, now);
        else if (notice != null) throw invalid("하도급 발주에서 대금을 깎을 때만 감액 서면을 받습니다.");
        v.approvedByAdminUserId = adminUserId;
        v.approvedAt = now;
        move(v, "APPROVED", proof, now);
        if (goods) return;
        Map<String, Object> b = mapper.findBasis(v.deliveryReceiptId);
        ledger.deduct(v, num(b, "INBOUND_PLAN_ID"), 1, v.deductionAmt, (BigDecimal) b.get("PURCHASE_RATE_VAL"), now);
        move(v, "COMPLETED", null, now);
    }

    public void cancel(String no, long rowVer, String reason) {
        VendorReturnRow v = lock(no, rowVer, "DRAFT", "APPROVED");
        v.cancelReasonCn = text(reason, "취소 사유", 167);
        if (v.replacementInboundPlanId != null) stock.changeQty(stock.lockPlans(List.of(v.replacementInboundPlanId)).getFirst(), 0, false, now());   // 이미 받았으면 취소할 수 없다
        move(v, "CANCELED", v.cancelReasonCn, now());
    }

    // ---------------------------------------------------------------- 내보내기와 협력사 수령

    /**
     * 창고가 물건을 내보낸다: 처분 작업, 불량 재고 감소, 대금 차감, 반품 상태를 한 번에. 한 번만 된다.
     * 물류가 한다 (AdminVendorReturnCarryOutController). 돌려주는 값은 처분 번호뿐이고 금액은 없다.
     */
    public String carryOut(long adminUserId, String no, long rowVer, List<LotOut> lots, byte[] evidencePdf) {
        LocalDateTime now = now();
        String prefix = "DP" + now.format(DateTimeFormatter.ofPattern("yyMMdd")) + "-";
        names.lock(List.of("disposal-no:" + prefix));
        VendorReturnRow v = lockForLedger(no, rowVer, "APPROVED");
        if ("DEDUCT_ONLY".equals(v.vendorReturnTypeCd)) throw conflict("내보낼 물건이 없는 건입니다.", v.vendorReturnStatusCd);
        Map<String, Object> b = mapper.findBasis(v.deliveryReceiptId);
        long warehouse = num(b, "WAREHOUSE_ID");
        Map<Long, Long> left = new HashMap<>();
        for (Map<String, Object> m : mapper.findDefectiveLots(v.deliveryReceiptId)) left.put(num(m, "STOCK_LOT_ID"), num(m, "DEFECTIVE_QTY"));
        if (lots == null || lots.isEmpty() || lots.size() > 50 || lots.stream().anyMatch(l -> l == null || l.qty() < 1)) throw invalid("내보낼 로트와 수량을 적으세요.");
        if (lots.stream().mapToLong(LotOut::qty).sum() != v.returnQty) throw invalid("승인한 " + v.returnQty + "장과 내보내는 수량이 같아야 합니다.");
        for (LotOut l : lots) {
            if (left.merge(l.stockLotId(), (long) -l.qty(), Long::sum) < 0) throw invalid("이 납품의 검사에서 나온 불량보다 많이 적은 로트가 있습니다.");
            if (mapper.countDefectiveLocation(warehouse, l.fromWarehouseLocationId()) != 1) throw invalid("입고한 창고의 불량 로케이션을 고르세요.");
        }
        SourcingFiles.Stored f = files.putPdf("disposal-evidence", evidencePdf);
        DisposalWorkRow w = new DisposalWorkRow();
        w.disposalNo = prefix + next(mapper.maxDisposalNo(prefix), prefix);
        w.warehouseId = warehouse;
        w.disposalTypeCd = "VENDOR_RETURN";
        w.disposalStatusCd = "COMPLETED";
        w.disposalReasonCn = v.returnReasonCn;
        w.requestedByAdminUserId = adminUserId;
        w.vendorReturnId = v.vendorReturnId;
        w.evidenceJson = JSON.writeValueAsString(List.of(Map.of("kind", "HANDOVER", "path", f.path())));
        w.carriedOutAt = w.startedAt = w.completedAt = now;
        w.workPriorityCd = "NORMAL";
        w.rowVer = 0L;
        rows.insertDisposalWork(w);
        statusHistory.record("SCM_DISPOSAL_WORK", w.disposalWorkId, "DISPOSAL_STATUS_CD", null, "COMPLETED", null, now);
        v.stockLedgerKeyVal = stock.carryOutToSupplier(w.disposalWorkId, num(b, "SKU_ID"), warehouse, v.returnQty, now);
        int sn = 0;
        for (LotOut l : lots) {
            DisposalWorkLineRow r = new DisposalWorkLineRow();
            r.disposalWorkId = w.disposalWorkId;
            r.disposalWorkLineSn = ++sn;
            r.stockLotId = l.stockLotId();
            r.fromWarehouseLocationId = l.fromWarehouseLocationId();
            r.disposedQty = l.qty();
            r.disposedStockStatusCd = "DEFECTIVE";
            r.carriedOutAt = now;
            r.carriedOutByAdminUserId = adminUserId;
            r.stockLedgerKeyVal = v.stockLedgerKeyVal;
            rows.insertDisposalWorkLine(r);
        }
        if (v.deductionAmt.signum() > 0) ledger.deduct(v, num(b, "INBOUND_PLAN_ID"), 1, v.deductionAmt, (BigDecimal) b.get("PURCHASE_RATE_VAL"), now);
        move(v, "CARRIED_OUT", null, now);
        return w.disposalNo;
    }

    /** 협력사가 알려 온 받은 수량. 보낸 수량과 같으면 끝나고, 다르면 정리한 내용을 적어 승인을 기다린다. 재고는 건드리지 않는다 */
    public void received(String no, long rowVer, Integer qty, LocalDateTime receivedAt, String resolution) {
        VendorReturnRow v = lock(no, rowVer, "CARRIED_OUT");
        LocalDateTime now = now();
        if (qty == null || qty < 0 || qty > v.returnQty) throw invalid("받은 수량은 0~" + v.returnQty + "장입니다.");
        if (receivedAt == null || receivedAt.isAfter(now) || receivedAt.isBefore(mapper.findCarriedOutAt(v.vendorReturnId))) throw invalid("받은 일시는 내보낸 때와 지금 사이여야 합니다.");
        boolean same = qty.equals(v.returnQty);
        v.supplierReceivedQty = qty;
        v.supplierReceivedAt = receivedAt;
        v.qtyDifferenceResolutionCn = same ? null : text(resolution, "수량이 다른 까닭과 정리한 내용", 334);
        if (same) move(v, "COMPLETED", null, now);
        else rows.updateVendorReturn(v);
    }

    /**
     * 수량이 다른 건을 다른 사람이 승인한다. 깎을 금액이 바뀌면 처음 차감을 뒤집고 새로 넣는다. finalAmt가 null이면 금액은 그대로.
     * 하도급 발주의 금액이 늘면 새 감액 서면이 필요하다. 처음 서면은 처음 차감 행에 남는다. 줄면 처음 서면을 그대로 쓴다
     */
    public void settle(long adminUserId, String no, long rowVer, BigDecimal finalAmt, Notice notice) {
        Map<String, Object> b = lockBasis(mapper.findDeliveryReceiptId(id(no)));
        VendorReturnRow v = lockForLedger(no, rowVer, "CARRIED_OUT");
        if (v.supplierReceivedQty == null) throw conflict("협력사가 받은 수량을 먼저 적으세요.", v.vendorReturnStatusCd);
        if (v.processedByAdminUserId == adminUserId) throw new BusinessException(ErrorCode.VENDOR_RETURN_SELF_APPROVAL, "작성한 사람은 수량 차이를 승인할 수 없습니다.");
        LocalDateTime now = now();
        BigDecimal amt = finalAmt == null ? v.deductionAmt : money(finalAmt, v.currencyCd), max = dec(b, "PURCHASED_AMT").subtract(dec(b, "DEDUCTED_AMT")).add(v.deductionAmt);
        if (amt.signum() < 0) throw invalid("최종 금액은 0 이상입니다.");
        if ("RETURN_REPLACE".equals(v.vendorReturnTypeCd) && amt.signum() != 0) throw invalid("다시 받는 건은 대금을 깎지 않습니다.");
        if (amt.compareTo(max) > 0) throw new BusinessException(ErrorCode.VENDOR_RETURN_STATE_CONFLICT, "이 납품의 남은 대금보다 많이 깎을 수 없습니다.", Map.of("deductibleAmt", max));
        boolean more = amt.compareTo(v.deductionAmt) > 0;
        String why = v.qtyDifferenceResolutionCn;
        if (more && "Y".equals(v.subcontractActAppliedYn)) why = attach(v, notice, now);
        else if (notice != null) throw invalid("하도급 발주의 깎을 금액이 늘 때만 새 서면을 받습니다.");
        v.differenceApprovedByAdminUserId = adminUserId;
        if (amt.compareTo(v.deductionAmt) != 0) {
            v.agreedDeductionAmt = amt;
            ledger.reverse(rows.lockPurchaseLedgers(List.of(mapper.findLedgerIdOfKey(PurchaseLedgerService.deductKey(v.vendorReturnId, 1)))).getFirst(), now);
            if (amt.signum() > 0) ledger.deduct(v, num(b, "INBOUND_PLAN_ID"), 2, amt, (BigDecimal) b.get("PURCHASE_RATE_VAL"), now);
        }
        move(v, "COMPLETED", why, now);
    }

    /** 지금 붙어 있는 감액 서면. 지우는 길은 없다. 보관은 거래 종료 뒤 60개월(해외 84개월, WC-257 A·WC-264 A)이고, 매입 원장에 복사된 경로의 파일은 원장과 같은 날까지 둔다 */
    @Transactional(readOnly = true)
    public byte[] noticeFile(String no) {
        String path = mapper.findNoticePath(id(no));
        if (path == null) throw new BusinessException(ErrorCode.VENDOR_RETURN_NOT_FOUND, "감액 서면이 없습니다.");
        return files.read(path);
    }

    // ---------------------------------------------------------------- 조회

    @Transactional(readOnly = true)
    public List<Map<String, Object>> returnable(String purchaseOrderNo) {
        return mapper.findReturnable(purchaseOrderNo).stream().map(b -> {
            Map<String, Object> m = new LinkedHashMap<>(CamelRows.one(b));
            m.put("returnableQty", num(b, "FAILED_QTY") - num(b, "RETURNED_QTY"));
            m.put("deductibleAmt", dec(b, "PURCHASED_AMT").subtract(dec(b, "DEDUCTED_AMT")));
            return m;
        }).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(Filter f, int page, int size) {
        return Map.of("page", page, "size", size, "totalCnt", mapper.count(f), "items", CamelRows.all(mapper.find(f, size, (long) (page - 1) * size)));
    }

    /** actions: 할 수 있는 일마다 까닭. null이면 할 수 있다. notice가 거짓이면 감액 서면의 칸을 아예 넣지 않는다 */
    @Transactional(readOnly = true)
    public Map<String, Object> detail(String no, long adminUserId, boolean write, boolean approve, boolean notice) {
        long id = id(no);
        Map<String, Object> r = mapper.findOne(id), m = new LinkedHashMap<>(CamelRows.one(r));
        if (!"KRW".equals(r.get("CURRENCY_CD"))) {   // 산 날, 합의한 날의 환율. 보낸 날은 지급 화면에 있다 (WC-451 조건부 A)
            m.put("purchaseRateVal", mapper.findBasis(num(r, "DELIVERY_RECEIPT_ID")).get("PURCHASE_RATE_VAL"));
            m.put("agreedRateVal", r.get("SUPPLIER_AGREED_AT") instanceof LocalDateTime at ? mapper.findBaseRate((String) r.get("CURRENCY_CD"), at.toLocalDate().minusDays(10), at.toLocalDate()) : null);
        }
        m.put("disposal", CamelRows.all(mapper.findDisposal(id)));
        List<Map<String, Object>> ledgers = mapper.findLedgers(id).stream().map(l -> (Map<String, Object>) new LinkedHashMap<>(CamelRows.one(l))).toList();
        if (!notice) {
            List<String> hidden = List.of("deductionConditionKeyVal", "deductionNoticeIssuedAt", "deductionNoticeFileYn");
            m.keySet().removeAll(hidden);
            ledgers.forEach(l -> l.keySet().removeAll(hidden));
        }
        m.put("ledgers", ledgers);
        m.put("statusHistory", CamelRows.all(mapper.findHist(id)));
        String s = (String) r.get("VENDOR_RETURN_STATUS_CD"), self = num(r, "PROCESSED_BY_ADMIN_USER_ID") == adminUserId ? "작성한 사람은 할 수 없습니다." : null;
        Map<String, String> a = new LinkedHashMap<>();
        if (write && s.equals("DRAFT")) a.put("agree", null);
        if (write && (s.equals("DRAFT") || s.equals("APPROVED"))) a.put("cancel", null);
        if (write && s.equals("CARRIED_OUT")) a.put("received", null);
        if (approve && s.equals("DRAFT")) a.put("approve", self != null ? self : r.get("SUPPLIER_AGREED_AT") == null ? "협력사와 합의한 일시를 먼저 적으세요." : null);
        if (approve && s.equals("CARRIED_OUT") && r.get("SUPPLIER_RECEIVED_QTY") != null) a.put("settle", self);
        m.put("actions", a);
        return m;
    }

    @Transactional(readOnly = true)
    public Long brandOfReturn(String no) { id(no); return mapper.findBrandOfReturn(no); }

    @Transactional(readOnly = true)
    public Long brandOfDelivery(long deliveryReceiptId) { return mapper.findBrandOfDelivery(deliveryReceiptId); }

    @Transactional(readOnly = true)
    public long returnId(String no) { return id(no); }

    // ---------------------------------------------------------------- 안에서만

    /** 협력사 → 발주 순으로 잠근 뒤에 남은 수량과 금액을 센다. 같은 발주의 반품 둘이 겹치지 않는다 */
    private Map<String, Object> lockBasis(long deliveryReceiptId) {
        Map<String, Object> b = mapper.findBasis(deliveryReceiptId);
        if (b == null) throw invalid("납품 기록을 찾을 수 없습니다.");
        suppliers.shareSupplier(num(b, "SUPPLIER_VENDOR_ID"));
        orders.lockPurchaseOrders(List.of(num(b, "PURCHASE_ORDER_ID")));
        return mapper.findBasis(deliveryReceiptId);
    }

    /** 재고나 매입 원장을 바꾸는 처리. 협력사 → 발주 → 반품 → 입고 예정을 먼저 잡고 그 뒤에 재고와 원장으로 간다. 입고 검수와 정정도 입고 예정 다음에 재고와 원장이다 */
    private VendorReturnRow lockForLedger(String no, long rowVer, String... allowed) {
        lockBasis(mapper.findDeliveryReceiptId(id(no)));
        VendorReturnRow v = lock(no, rowVer, allowed);
        mapper.sharePlanOfDelivery(v.deliveryReceiptId);
        return v;
    }

    private VendorReturnRow lock(String no, long rowVer, String... allowed) {
        VendorReturnRow v = rows.lockVendorReturns(List.of(id(no))).getFirst();
        if (!List.of(allowed).contains(v.vendorReturnStatusCd)) throw conflict("지금 상태에서는 할 수 없습니다. 다시 열어 확인해 주세요.", v.vendorReturnStatusCd);
        if (v.rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 열어 주세요.");
        return v;
    }

    private long id(String no) {
        Long id = mapper.findId(no);
        if (id == null) throw new BusinessException(ErrorCode.VENDOR_RETURN_NOT_FOUND, "업체 반품을 찾을 수 없습니다.");
        return id;
    }

    /** 내보내는 창고. 담당 창고를 확인할 때 쓴다 */
    @Transactional(readOnly = true)
    public long warehouseOf(String no) { return num(mapper.findBasis(((Number) mapper.findOne(id(no)).get("DELIVERY_RECEIPT_ID")).longValue()), "WAREHOUSE_ID"); }

    /** 창고가 내보낼 것: 승인된 반품과, 검사에서 불량이 나온 로트, 불량 로케이션. 금액은 보이지 않는다 */
    @Transactional(readOnly = true)
    public Map<String, Object> carryOutView(String no) {
        Map<String, Object> r = mapper.findOne(id(no)), m = new LinkedHashMap<>();
        CamelRows.one(r).forEach((k, v) -> { if (CARRY.contains(k)) m.put(k, v); });
        m.put("lots", CamelRows.all(mapper.findDefectiveLots(num(r, "DELIVERY_RECEIPT_ID"))));
        m.put("defectiveLocations", CamelRows.all(mapper.findDefectiveLocations(warehouseOf(no))));
        return m;
    }

    /** @param warehouseIds 담당 창고. 전체면 null */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> carryOutWaiting(Collection<Long> warehouseIds) { return CamelRows.all(mapper.findCarryOutWaiting(warehouseIds)); }


    /** 감액 서면을 붙인다. 파일은 늘 새 경로라 앞 서면을 덮지 않고, 앞뒤 값과 파일 지문을 변경 로그에 남긴다. 돌려주는 지문은 상태 이력에도 적는다 */
    private String attach(VendorReturnRow v, Notice n, LocalDateTime now) {
        if (n == null || n.issuedAt() == null || !n.issuedAt().isBefore(now)) throw invalid("감액 서면을 협력사에 준 일시를 적으세요. 지금보다 앞이어야 합니다.");
        String key = condition(v.purchaseOrderLineId, n.conditionKey());
        SourcingFiles.Stored f = files.putPdf("deduction-notices", n.pdf());
        String proof = "감액 서면 SHA-256 " + HexFormat.of().formatHex(f.sha256());
        Map<String, Object[]> diff = new LinkedHashMap<>();
        if (!key.equals(v.deductionConditionKeyVal)) diff.put("DEDUCTION_CONDITION_KEY_VAL", new Object[]{v.deductionConditionKeyVal, key});
        diff.put("DEDUCTION_NOTICE_ISSUED_AT", new Object[]{Objects.toString(v.deductionNoticeIssuedAt, null), n.issuedAt().toString()});
        diff.put("DEDUCTION_NOTICE_FILE_URL", new Object[]{v.deductionNoticeFileUrl, f.path()});
        changeLog.record(TABLE, v.vendorReturnId, diff, "SCREEN", null, proof, now);
        v.deductionConditionKeyVal = key;
        v.deductionNoticeIssuedAt = n.issuedAt();
        v.deductionNoticeFileUrl = f.path();
        return proof;
    }

    /** 발주서에 미리 적은 조건만 근거가 된다 */
    private String condition(long orderLineId, String key) {
        String json = mapper.findDeductionConditions(orderLineId);
        if (json != null && key != null) for (JsonNode n : JSON.readTree(json)) if (key.equals(n.path("key").asString())) return key;
        throw invalid("발주서에 적은 감액 조건을 고르세요.");
    }

    /** 한 트랜잭션에서 두 번 바뀔 수 있어(승인 → 완료) 행 버전도 함께 올린다 */
    private void move(VendorReturnRow v, String next, String reason, LocalDateTime now) {
        String before = v.vendorReturnStatusCd;
        v.vendorReturnStatusCd = next;
        rows.updateVendorReturn(v);
        statusHistory.record(TABLE, v.vendorReturnId, STATUS, before, next, reason, now);
    }

    private static String next(String max, String prefix) {
        int n = max == null ? 1 : Integer.parseInt(max.substring(prefix.length())) + 1;
        if (n > 9999) throw conflict("쓸 수 있는 번호가 없습니다.", null);
        return String.format("%04d", n);
    }

    /** 거래 통화의 소수 자리까지만 */
    private static BigDecimal money(BigDecimal v, String currency) {
        int digits = ExchangeRateService.digits(currency);
        if (v == null || v.stripTrailingZeros().scale() > digits || v.precision() - v.scale() > 14) throw invalid("금액은 " + (digits == 0 ? "소수 없는" : "소수 " + digits + "자리까지의") + " 숫자입니다.");
        return v.setScale(digits);
    }

    private static String text(String v, String what, int max) {
        String s = v == null ? "" : v.strip();
        if (s.isEmpty() || s.length() > max) throw invalid(what + "은(는) 1~" + max + "자입니다.");
        return s;
    }

    private static long num(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    private static BigDecimal dec(Map<String, Object> m, String k) { return new BigDecimal(m.get(k).toString()); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.VENDOR_RETURN_INPUT_INVALID, m); }

    private static BusinessException conflict(String m, String status) {
        return status == null ? new BusinessException(ErrorCode.VENDOR_RETURN_STATE_CONFLICT, m) : new BusinessException(ErrorCode.VENDOR_RETURN_STATE_CONFLICT, m, Map.of("vendorReturnStatusCd", status));
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
