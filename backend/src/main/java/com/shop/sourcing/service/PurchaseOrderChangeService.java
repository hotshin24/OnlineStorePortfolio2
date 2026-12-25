package com.shop.sourcing.service;

import com.shop.importing.service.ExchangeRateService;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.ProductionPlanRow;
import com.shop.inventory.service.ProductionInboundService;
import com.shop.sourcing.domain.PurchaseOrderChangeRow;
import com.shop.sourcing.domain.PurchaseOrderDocumentRow;
import com.shop.sourcing.domain.PurchaseOrderLineRow;
import com.shop.sourcing.domain.PurchaseOrderRow;
import com.shop.sourcing.mapper.SourcingMapper;
import com.shop.sourcing.mapper.SourcingRowMapper;
import com.shop.sourcing.service.PurchaseOrderService.TermsForm;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static com.shop.sourcing.service.PurchaseOrderService.conflict;
import static com.shop.sourcing.service.PurchaseOrderService.invalid;

/**
 * 발주 변경 (WC-218 A, WC-226 A, WC-406 A, WC-415 A). 확정한 발주의 수량, 납기, 단가를 바꾸는 길은 이것뿐이다.
 * <ul>
 *   <li>요청 → 협력사 합의 → 결재하고 반영(단추 하나). 반영 전에는 어디서든 반려. 내용은 요청 상태에서 올린 사람만 고친다.</li>
 *   <li>변경을 올리면 앞 판의 조건을 옮긴 새 판(작성 중)이 함께 생긴다. 반영할 때 이 판을 발급하고 앞 판은 "대체됨"으로 바꾼다. 앞 판의 조건과 파일은 그대로 남는다.</li>
 *   <li>반영 때 올릴 때의 앞 값과 지금 값이 다르면 409 PURCHASE_ORDER_CHANGE_STALE. 두 변경이 함께 와도 같은 칸을 두 번 바꾸지 않는다.</li>
 * </ul>
 */
@Service
public class PurchaseOrderChangeService {

    /** orderQty: 새 발주 수량, cancelQty: 더 취소할 수량 */
    public record LineChange(int lineSn, BigDecimal orderQty, BigDecimal cancelQty, BigDecimal unitPriceAmt) {}

    public record ChangeForm(String reasonCd, String reasonCn, String requestedBySideCd, LocalDateTime requestReceivedAt, LocalDate dueDt, String delayReasonCd, List<LineChange> lines) {}

    private static final Set<String> QTY = Set.of("QTY_CHANGE", "OVER_DELIVERY_ACCEPTED", "OTHER"), DUE = Set.of("DUE_CHANGE", "OTHER"),
            PRICE = Set.of("PRICE_CHANGE", "COST_ADJUSTMENT_REQUEST", "OTHER"), CANCEL = Set.of("REMAINDER_CANCELED"),
            REASONS = Set.of("QTY_CHANGE", "DUE_CHANGE", "PRICE_CHANGE", "OVER_DELIVERY_ACCEPTED", "REMAINDER_CANCELED", "COST_ADJUSTMENT_REQUEST", "ORDER_CANCEL", "OTHER"),
            DELAY = Set.of("PRODUCTION_DELAY", "CARGO_SHIPMENT_DELAY", "QUALITY_ISSUE", "OTHER");

    private final SourcingMapper mapper;
    private final SourcingRowMapper rows;
    private final PurchaseOrderService orders;
    private final ProductionInboundService inbound;

    public PurchaseOrderChangeService(SourcingMapper mapper, SourcingRowMapper rows, PurchaseOrderService orders, ProductionInboundService inbound) {
        this.mapper = mapper;
        this.rows = rows;
        this.orders = orders;
        this.inbound = inbound;
    }

    @Transactional
    public long register(long adminUserId, String orderNo, ChangeForm f) {
        PurchaseOrderRow o = orders.lock(orderNo, null);
        PurchaseOrderService.requireStatus(o, "CONFIRMED");
        PurchaseOrderChangeRow c = new PurchaseOrderChangeRow();
        c.purchaseOrderId = o.purchaseOrderId;
        c.changeSn = mapper.maxChangeSn(o.purchaseOrderId) + 1;
        c.changeStatusCd = "REQUESTED";
        c.requestedByAdminUserId = adminUserId;
        fill(c, o, f);
        rows.insertPurchaseOrderChange(c);

        PurchaseOrderDocumentRow d = rows.lockPurchaseOrderDocuments(List.of(mapper.findIssuedDocumentId(o.purchaseOrderId))).getFirst();
        d.purchaseOrderDocumentId = null;
        d.documentVer = mapper.maxDocumentVer(o.purchaseOrderId) + 1;
        d.documentKindCd = "CHANGE";
        d.documentStatusCd = "DRAFT";
        d.purchaseOrderChangeId = c.purchaseOrderChangeId;
        d.fileUrl = null;
        d.fileHash = null;
        d.issuedAt = null;
        d.issuedByAdminUserId = null;
        d.companySignedAt = null;
        d.supplierSignedAt = null;
        d.supplierReceivedAt = null;
        rows.insertPurchaseOrderDocument(d);
        return c.purchaseOrderChangeId;
    }

    /** 요청 상태에서 올린 사람만 (WC-415 조건 15). terms가 null이면 조건은 그대로 */
    @Transactional
    public void edit(long adminUserId, long changeId, ChangeForm f, TermsForm terms) {
        PurchaseOrderRow o = lockOrder(changeId);
        PurchaseOrderChangeRow c = lockChange(changeId);
        requireRequester(c, adminUserId);
        if (!"REQUESTED".equals(c.changeStatusCd)) throw conflict("협력사가 합의한 뒤에는 고칠 수 없습니다. 새 변경을 올려 주세요.");
        PurchaseOrderService.requireStatus(o, "CONFIRMED");
        if (f != null) {
            fill(c, o, f);
            rows.updatePurchaseOrderChange(c);
        }
        if (terms != null) {
            PurchaseOrderDocumentRow d = document(changeId);
            PurchaseOrderService.terms(d, terms);
            orders.saveDraft(d);
        }
    }

    /** 변경 발주서 파일. 합의한 뒤 양쪽이 서명한 파일을 올릴 수 있어 반영 전까지 받는다 */
    @Transactional
    public void putFile(long adminUserId, long changeId, byte[] pdf) {
        PurchaseOrderRow o = lockOrder(changeId);
        PurchaseOrderChangeRow c = lockChange(changeId);
        requireRequester(c, adminUserId);
        requireOpen(c);
        orders.storeFile(document(changeId), o.purchaseOrderNo, pdf);
    }

    @Transactional
    public void agree(long changeId, LocalDateTime agreedAt) {
        lockOrder(changeId);
        PurchaseOrderChangeRow c = lockChange(changeId);
        if (!"REQUESTED".equals(c.changeStatusCd)) throw conflict("요청 상태의 변경에만 합의를 적습니다: " + c.changeStatusCd);
        if (agreedAt == null || agreedAt.isAfter(orders.now()) || agreedAt.isBefore(c.requestReceivedAt)) throw invalid("합의 일시는 요청을 받은 뒤부터 지금까지여야 합니다.");
        c.supplierAgreedAt = agreedAt;
        c.changeStatusCd = "AGREED";
        rows.updatePurchaseOrderChange(c);
    }

    @Transactional
    public void reject(long adminUserId, long changeId, String reason) {
        lockOrder(changeId);
        PurchaseOrderChangeRow c = lockChange(changeId);
        requireOpen(c);
        c.changeStatusCd = "REJECTED";
        c.rejectionReasonCn = PurchaseOrderService.text(reason, "반려 까닭");
        rows.updatePurchaseOrderChange(c);
    }

    /** 결재와 반영을 한 번에. 잠금은 발주 → 변경 → 입고 예정 */
    @Transactional
    public void approve(long adminUserId, long changeId) {
        PurchaseOrderRow o = lockOrder(changeId);
        PurchaseOrderChangeRow c = lockChange(changeId);
        if (c.requestedByAdminUserId == adminUserId) throw PurchaseOrderService.selfApproval("내가 올린 변경입니다. 다른 결재자가 결재해야 합니다.");
        if ("REQUESTED".equals(c.changeStatusCd)) throw conflict("협력사 합의를 먼저 적어 주세요.");
        if (!"AGREED".equals(c.changeStatusCd)) throw conflict("이미 끝난 변경입니다: " + c.changeStatusCd);
        PurchaseOrderService.requireStatus(o, "CONFIRMED");
        List<PurchaseOrderLineRow> lines = rows.lockPurchaseOrderLines(mapper.findLineIds(o.purchaseOrderId));
        JsonNode before = PurchaseOrderService.JSON.readTree(c.beforeJson), after = PurchaseOrderService.JSON.readTree(c.afterJson);
        if (!current(o, lines, after).equals(before))
            throw new BusinessException(ErrorCode.PURCHASE_ORDER_CHANGE_STALE, "이 변경을 올린 뒤 발주가 바뀌었습니다. 반려하고 새 변경을 올려 주세요.");
        PurchaseOrderDocumentRow d = document(changeId);
        d.subcontractActAppliedYn = o.subcontractActAppliedYn;
        orders.requireTerms(d);
        LocalDateTime now = orders.now();

        BigDecimal total = o.plannedTotalAmt;
        apply(o, lines, c, after, now);
        // 결재자가 본 금액과 반영되는 금액이 같아야 한다. 올린 뒤 일부를 받으면 새 단가가 매겨지는 수량이 달라진다 (D23-39)
        if (o.plannedTotalAmt.subtract(total).compareTo(c.amountChangeAmt) != 0)
            throw new BusinessException(ErrorCode.PURCHASE_ORDER_CHANGE_STALE, "이 변경을 올린 뒤 물건이 들어와 금액 증감이 달라졌습니다. 반려하고 새 변경을 올려 주세요.");

        // 새 판 발급, 앞 판은 대체됨. 먼저 올린 변경이 나중에 반영되면 판 번호를 맨 뒤로 옮긴다
        int max = mapper.maxDocumentVer(o.purchaseOrderId);
        PurchaseOrderDocumentRow issued = rows.lockPurchaseOrderDocuments(List.of(mapper.findIssuedDocumentId(o.purchaseOrderId))).getFirst();
        if (d.documentVer < issued.documentVer) d.documentVer = max + 1;
        orders.supersede(o.purchaseOrderId);
        orders.issue(d, adminUserId, now);

        c.approvedByAdminUserId = adminUserId;
        c.approvedAt = now;
        c.appliedAt = now;
        c.changeStatusCd = "APPLIED";
        rows.updatePurchaseOrderChange(c);
        if ("CONFIRMED".equals(o.purchaseOrderStatusCd)) orders.refreshReceived(o, now);
    }

    // ---------------------------------------------------------------- 도우미

    private void apply(PurchaseOrderRow o, List<PurchaseOrderLineRow> lines, PurchaseOrderChangeRow c, JsonNode after, LocalDateTime now) {
        boolean cancelAll = "ORDER_CANCEL".equals(c.purchaseOrderChangeReasonCd);
        if (mapper.countOpenReceipts(o.purchaseOrderId) > 0 && (cancelAll || "REMAINDER_CANCELED".equals(c.purchaseOrderChangeReasonCd)))
            throw conflict("끝나지 않은 입고 작업이나 정하지 않은 처리 대기 물건이 있습니다. 먼저 끝내 주세요.");
        Map<Integer, PurchaseOrderLineRow> bySn = new TreeMap<>();
        for (PurchaseOrderLineRow l : lines) bySn.put(l.purchaseOrderLineSn, l);
        Map<Long, ProductionPlanRow> plans = new TreeMap<>();
        for (ProductionPlanRow p : inbound.lockPlansOfLines(lines.stream().map(l -> l.purchaseOrderLineId).toList())) plans.put(p.purchaseOrderLineId, p);
        List<PurchaseOrderLineRow> added = new ArrayList<>();
        for (JsonNode n : after.path("lines")) {
            PurchaseOrderLineRow l = bySn.get(n.get("lineSn").asInt());
            BigDecimal effective = l.orderQty.subtract(l.canceledQty);
            if (n.has("orderQty")) l.orderQty = n.get("orderQty").decimalValue();
            if (n.has("canceledQty")) l.canceledQty = n.get("canceledQty").decimalValue();
            BigDecimal price = n.has("unitPriceAmt") ? n.get("unitPriceAmt").decimalValue() : l.unitPriceAmt;
            if (n.has("unitPriceAmt") && l.receivedQty.signum() > 0) {
                split(o, lines, added, l, price);   // 받은 물건은 옛 단가를 지킨다
                price = l.unitPriceAmt;
            }
            PurchaseOrderService.price(o, l, price);
            rows.updatePurchaseOrderLine(l);
            BigDecimal next = l.orderQty.subtract(l.canceledQty);
            requireShipped(l, next, n.has("unitPriceAmt"));
            if (next.compareTo(effective) != 0) inbound.changeQty(plans.get(l.purchaseOrderLineId), next.intValueExact(), l.canceledQty.signum() > 0, now);
        }
        if (after.has("dueDt")) {
            o.dueDt = LocalDate.parse(after.get("dueDt").asString());
            String delay = after.has("delayReasonCd") ? after.get("delayReasonCd").asString() : null;
            for (ProductionPlanRow p : plans.values()) inbound.changeDate(p, o.dueDt, delay, now);
        }
        if (!added.isEmpty()) {
            for (PurchaseOrderLineRow x : added)   // 같은 사이즈가 두 줄일 수 있어 하나씩 만든다
                inbound.createPlans(List.of(new ProductionInboundService.NewPlan(x.purchaseOrderLineId, x.skuId, x.orderQty.intValueExact())), o.deliveryWarehouseId, o.dueDt, o.writtenByAdminUserId, now);
            lines.addAll(added);
        }
        PurchaseOrderService.totals(o, lines);
        if (cancelAll) {
            o.canceledAt = now;
            o.cancelReasonCn = c.changeReasonCn;
            orders.transition(o, "CANCELED", c.changeReasonCn, now);
        } else {
            rows.updatePurchaseOrder(o);
            o.rowVer++;
        }
    }

    /** 일부를 받은 줄의 단가를 바꾸면 아직 받지 않은 수량만 새 단가의 새 줄로 옮기고, 원래 줄은 그만큼 취소 수량을 늘린다 (확정_원단과운영자재.md, 받은 물건에 새 단가가 매겨지지 않게) */
    private void split(PurchaseOrderRow o, List<PurchaseOrderLineRow> lines, List<PurchaseOrderLineRow> added, PurchaseOrderLineRow l, BigDecimal price) {
        if (mapper.countOpenReceipts(o.purchaseOrderId) > 0) throw conflict("끝나지 않은 입고 작업이나 정하지 않은 처리 대기 물건이 있습니다. 먼저 끝내 주세요.");
        BigDecimal rest = l.orderQty.subtract(l.canceledQty).subtract(l.receivedQty);
        if (rest.signum() <= 0) throw conflict(l.purchaseOrderLineSn + "번 줄은 이미 다 받아 단가를 바꿀 수 없습니다.");
        PurchaseOrderLineRow x = new PurchaseOrderLineRow();
        x.purchaseOrderId = o.purchaseOrderId;
        x.purchaseOrderLineSn = lines.stream().mapToInt(y -> y.purchaseOrderLineSn).max().orElse(0) + added.size() + 1;
        x.skuId = l.skuId;
        x.supplierItemNo = l.supplierItemNo;
        x.stockUnitCd = l.stockUnitCd;
        x.orderQty = rest;
        x.canceledQty = BigDecimal.ZERO;
        x.receivedQty = BigDecimal.ZERO;
        PurchaseOrderService.price(o, x, price);
        rows.insertPurchaseOrderLine(x);
        added.add(x);
        l.canceledQty = l.canceledQty.add(rest);
    }

    private void fill(PurchaseOrderChangeRow c, PurchaseOrderRow o, ChangeForm f) {
        if (f.reasonCd() == null || !REASONS.contains(f.reasonCd())) throw invalid("변경 까닭을 골라 주세요.");
        if (f.requestedBySideCd() == null || !Set.of("COMPANY", "SUPPLIER").contains(f.requestedBySideCd())) throw invalid("요청한 쪽을 골라 주세요.");
        if (f.requestReceivedAt() == null || f.requestReceivedAt().isAfter(orders.now())) throw invalid("요청을 받은 일시는 지금까지여야 합니다.");
        List<PurchaseOrderLineRow> lines = rows.lockPurchaseOrderLines(mapper.findLineIds(o.purchaseOrderId));
        ObjectNode after = PurchaseOrderService.JSON.createObjectNode();
        BigDecimal delta = BigDecimal.ZERO;
        if (f.dueDt() != null) {
            if (!DUE.contains(f.reasonCd())) throw invalid("이 까닭으로는 납기를 바꿀 수 없습니다.");
            if (f.dueDt().equals(o.dueDt)) throw invalid("지금 납기와 같습니다.");
            if (f.dueDt().isBefore(orders.now().toLocalDate())) throw invalid("새 납기는 오늘이나 그 뒤여야 합니다.");
            if (f.delayReasonCd() != null && !DELAY.contains(f.delayReasonCd())) throw invalid("지연 까닭 값이 아닙니다: " + f.delayReasonCd());
            if (f.dueDt().isAfter(o.dueDt) && f.delayReasonCd() == null) throw invalid("납기를 늦추면 지연 까닭이 필요합니다.");
            after.put("dueDt", f.dueDt().toString());
            if (f.delayReasonCd() != null) after.put("delayReasonCd", f.delayReasonCd());
        }
        List<ObjectNode> out = new ArrayList<>();
        Map<Integer, LineChange> asked = new TreeMap<>();
        if (f.lines() != null) for (LineChange x : f.lines()) if (asked.put(x.lineSn(), x) != null) throw invalid("같은 줄이 두 번 있습니다: " + x.lineSn());
        if ("ORDER_CANCEL".equals(f.reasonCd()) && !asked.isEmpty()) throw invalid("발주 취소는 줄을 고르지 않습니다.");
        for (PurchaseOrderLineRow l : lines) {
            LineChange x = asked.remove(l.purchaseOrderLineSn);
            BigDecimal order = l.orderQty, canceled = l.canceledQty, price = l.unitPriceAmt;
            if ("ORDER_CANCEL".equals(f.reasonCd())) {
                if (l.receivedQty.signum() > 0) throw conflict("이미 받은 물건이 있어 발주를 취소할 수 없습니다. 남은 수량만 취소해 주세요.");
                canceled = order;
            } else if (x == null) continue;
            else {
                if (x.orderQty() != null) {
                    if (!QTY.contains(f.reasonCd())) throw invalid("이 까닭으로는 수량을 바꿀 수 없습니다.");
                    order = PurchaseOrderService.wholeQty(x.orderQty());
                    if ("OVER_DELIVERY_ACCEPTED".equals(f.reasonCd()) && order.compareTo(l.orderQty) <= 0) throw invalid("초과분 수락은 수량을 늘릴 때만 씁니다.");
                }
                if (x.cancelQty() != null) {
                    if (!CANCEL.contains(f.reasonCd())) throw invalid("남은 수량은 잔량 취소로만 줄입니다.");
                    canceled = canceled.add(PurchaseOrderService.wholeQty(x.cancelQty()));
                }
                if (x.unitPriceAmt() != null) {
                    if (!PRICE.contains(f.reasonCd())) throw invalid("이 까닭으로는 단가를 바꿀 수 없습니다.");
                    price = x.unitPriceAmt();
                    // 단가를 내리는 것은 합의한 뒤에 맡기는 물량에만 된다. 이 발주는 이미 맡긴 물량이다 (하도급법 11조 2항 2호, WC-262 A)
                    if ("Y".equals(o.subcontractActAppliedYn) && price.compareTo(l.unitPriceAmt) < 0) throw conflict("하도급법이 적용되는 발주는 이미 맡긴 물량의 단가를 내릴 수 없습니다. 다음 발주부터 새 단가로 내 주세요.");
                }
            }
            if (canceled.compareTo(order) > 0) throw invalid(l.purchaseOrderLineSn + "번 줄의 취소 수량이 발주 수량보다 많습니다.");
            if (order.subtract(canceled).compareTo(l.receivedQty) < 0) throw conflict(l.purchaseOrderLineSn + "번 줄은 이미 " + l.receivedQty.stripTrailingZeros().toPlainString() + "개를 받아 그보다 적게 할 수 없습니다.");
            ObjectNode n = PurchaseOrderService.JSON.createObjectNode();
            n.put("lineSn", l.purchaseOrderLineSn);
            if (order.compareTo(l.orderQty) != 0) n.put("orderQty", order.longValueExact());
            if (canceled.compareTo(l.canceledQty) != 0) n.put("canceledQty", canceled.longValueExact());
            if (price.compareTo(l.unitPriceAmt) != 0) number(n, price, o.currencyCd);
            if (n.size() == 1) continue;
            BigDecimal net = order.subtract(canceled), keep = price.compareTo(l.unitPriceAmt) == 0 ? BigDecimal.ZERO : l.receivedQty;   // 받은 몫은 옛 단가
            if (keep.signum() > 0 && net.compareTo(keep) == 0) throw conflict(l.purchaseOrderLineSn + "번 줄은 이미 다 받아 단가를 바꿀 수 없습니다.");
            out.add(n);
            requireShipped(l, net, price.compareTo(l.unitPriceAmt) != 0);
            delta = delta.add(ExchangeRateService.amount(o.currencyCd, price, net.subtract(keep))).add(ExchangeRateService.amount(o.currencyCd, l.unitPriceAmt, keep)).subtract(l.lineAmt);
        }
        if (!asked.isEmpty()) throw invalid("발주에 없는 줄입니다: " + asked.keySet());
        if (!out.isEmpty()) after.putArray("lines").addAll(out);
        if (after.isEmpty()) throw invalid("바꾼 값이 없습니다.");
        c.purchaseOrderChangeReasonCd = f.reasonCd();
        c.changeReasonCn = PurchaseOrderService.text(f.reasonCn(), "상세 까닭");
        c.requestedBySideCd = f.requestedBySideCd();
        c.requestReceivedAt = f.requestReceivedAt();
        c.beforeJson = current(o, lines, after).toString();
        c.afterJson = after.toString();
        c.amountChangeAmt = delta;
    }

    /** 정수는 정수로, 소수는 소수로 적는다. 앞 값과 견줄 때 12.5와 12.50이 다르게 보이지 않게 끝의 0을 없앤다 */
    private static void number(ObjectNode n, BigDecimal price, String currencyCd) {
        BigDecimal p = price.stripTrailingZeros();
        if (p.scale() > (ExchangeRateService.digits(currencyCd) == 0 ? 0 : 4)) throw invalid("단가의 소수 자리가 너무 깁니다.");
        if (p.scale() <= 0) n.put("unitPriceAmt", p.longValueExact());
        else n.put("unitPriceAmt", p);
    }

    /** 이미 배에 실은 것은 매입이 확정된 물건이다. 그보다 적게 줄이지 못하고, 실었지만 아직 받지 않은 것이 있으면 단가도 바꾸지 못한다 */
    private void requireShipped(PurchaseOrderLineRow l, BigDecimal net, boolean priceChanged) {
        int shipped = mapper.sumShipped(l.purchaseOrderLineId);
        if (net.compareTo(BigDecimal.valueOf(shipped)) < 0) throw conflict(l.purchaseOrderLineSn + "번 줄은 이미 " + shipped + "개를 실어 그보다 적게 할 수 없습니다.");
        if (priceChanged && l.receivedQty.compareTo(BigDecimal.valueOf(shipped)) < 0) throw conflict(l.purchaseOrderLineSn + "번 줄은 실은 물건이 들어온 뒤에 단가를 바꿀 수 있습니다.");
    }

    /** after가 바꾸는 칸의 지금 값. 올릴 때 저장한 앞 값과 반영할 때 견준다 */
    private static ObjectNode current(PurchaseOrderRow o, List<PurchaseOrderLineRow> lines, JsonNode after) {
        ObjectNode b = PurchaseOrderService.JSON.createObjectNode();
        if (after.has("dueDt")) b.put("dueDt", o.dueDt.toString());
        if (after.has("lines")) {
            List<ObjectNode> out = new ArrayList<>();
            for (JsonNode n : after.get("lines")) {
                PurchaseOrderLineRow l = lines.stream().filter(x -> x.purchaseOrderLineSn == n.get("lineSn").asInt()).findFirst().orElseThrow();
                ObjectNode m = PurchaseOrderService.JSON.createObjectNode();
                m.put("lineSn", l.purchaseOrderLineSn);
                if (n.has("orderQty")) m.put("orderQty", l.orderQty.longValueExact());
                if (n.has("canceledQty")) m.put("canceledQty", l.canceledQty.longValueExact());
                if (n.has("unitPriceAmt")) number(m, l.unitPriceAmt, o.currencyCd);
                out.add(m);
            }
            b.putArray("lines").addAll(out);
        }
        return (ObjectNode) PurchaseOrderService.JSON.readTree(b.toString());   // DB에서 읽은 앞 값과 숫자 종류를 맞춘다
    }

    private PurchaseOrderRow lockOrder(long changeId) {
        Map<String, Object> ref = mapper.findChangeRef(changeId);
        if (ref == null) throw PurchaseOrderService.notFound("발주 변경이 없습니다: " + changeId);
        return orders.lock((String) ref.get("PURCHASE_ORDER_NO"), null);
    }

    private PurchaseOrderChangeRow lockChange(long changeId) {
        return rows.lockPurchaseOrderChanges(List.of(changeId)).getFirst();
    }

    private PurchaseOrderDocumentRow document(long changeId) {
        return rows.lockPurchaseOrderDocuments(List.of(mapper.findChangeDocumentId(changeId))).getFirst();
    }

    private static void requireRequester(PurchaseOrderChangeRow c, long adminUserId) {
        if (c.requestedByAdminUserId != adminUserId) throw new BusinessException(ErrorCode.PURCHASE_ORDER_NOT_WRITER, "변경을 올린 사람만 고칠 수 있습니다.");
    }

    private static void requireOpen(PurchaseOrderChangeRow c) {
        if (!Set.of("REQUESTED", "AGREED").contains(c.changeStatusCd)) throw conflict("이미 끝난 변경입니다: " + c.changeStatusCd);
    }
}
