package com.shop.sourcing.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.sourcing.mapper.SourcingMapper;
import com.shop.sourcing.mapper.SourcingMapper.ChangeFilter;
import com.shop.sourcing.mapper.SourcingMapper.OrderFilter;
import com.shop.sourcing.mapper.SourcingMapper.SupplierFilter;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 협력사와 발주 조회. 화면이 규칙을 따로 갖지 않도록 할 수 있는 일을 actions로 준다: 값이 null이면 할 수 있고, 글이면 막힌 까닭이다.
 * 권한이 없어 보이지 않아야 하는 일은 키 자체가 없다.
 */
@Service
public class SourcingQueryService {

    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items) {}

    private final SourcingMapper mapper;
    private final Clock clock;

    public SourcingQueryService(SourcingMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public Page suppliers(SupplierFilter f, int page, int size) {
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        return new Page(p, s, mapper.countSuppliers(f), CamelRows.all(mapper.findSuppliers(f, s, (long) (p - 1) * s)));
    }

    public List<Map<String, Object>> vendorCandidates() {
        return CamelRows.all(mapper.findVendorCandidates());
    }

    public Page orders(OrderFilter f, int page, int size) {
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        if (f.brands() != null && f.brands().isEmpty()) return new Page(p, s, 0, List.of());
        return new Page(p, s, mapper.countOrders(f), CamelRows.all(mapper.findOrders(f, s, (long) (p - 1) * s)));
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    public List<Map<String, Object>> changes(ChangeFilter f, boolean canWrite, boolean canApprove) {
        if (f.brands() != null && f.brands().isEmpty()) return List.of();
        return CamelRows.all(mapper.findChanges(f)).stream().map(c -> withChangeActions(c, f.approver(), canWrite, canApprove)).toList();
    }

    /** 발주를 만들 상품: 브랜드, 고시 제조국, 사이즈 */
    public Map<String, Object> style(String styleNo) {
        Map<String, Object> st = mapper.findStyle(styleNo, null);
        if (st == null) throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "품번이 없습니다: " + styleNo);
        Map<String, Object> d = CamelRows.one(st);
        d.put("skus", CamelRows.all(mapper.findStyleSkus(((Number) st.get("STYLE_ID")).longValue())));
        return d;
    }

    public Long brandOfStyle(String styleNo) {
        Map<String, Object> st = styleNo == null ? null : mapper.findStyle(styleNo, null);
        return st == null ? null : ((Number) st.get("BRAND_ID")).longValue();
    }

    /** 발주의 브랜드. 컨트롤러가 담당 범위를 볼 때 쓴다. 발주가 없으면 404 */
    public Long brandOfOrder(String orderNo) {
        Object b = mapper.findOrder(orderId(orderNo)).get("BRAND_ID");
        return b == null ? null : ((Number) b).longValue();
    }

    public String orderNoOfChange(long changeId) {
        Map<String, Object> ref = mapper.findChangeRef(changeId);
        if (ref == null) throw PurchaseOrderService.notFound("발주 변경이 없습니다: " + changeId);
        return (String) ref.get("PURCHASE_ORDER_NO");
    }

    public Map<String, Object> order(String orderNo, long me, boolean canWrite, boolean canApprove) {
        long id = orderId(orderNo);
        Map<String, Object> row = mapper.findOrder(id);
        Map<String, Object> d = CamelRows.one(row);
        List<Map<String, Object>> lines = CamelRows.all(mapper.findLines(id)), docs = CamelRows.all(mapper.findDocuments(id));
        for (Map<String, Object> x : docs)
            x.put("missing", "DRAFT".equals(x.get("documentStatusCd")) ? PurchaseOrderService.missingTerms(truthy(x.get("hasFile")) ? "-" : null, (String) x.get("issueMethodCd"),
                    (String) x.get("signMethodCd"), "Y".equals(x.get("subcontractActAppliedYn")), (String) x.get("inspectionMethodCn"), (String) x.get("paymentMethodCn"), (String) x.get("priceLinkageCd")) : List.of());
        List<Map<String, Object>> changes = CamelRows.all(mapper.findChanges(new ChangeFilter(id, null, null, null))).stream().map(c -> withChangeActions(c, me, canWrite, canApprove)).toList();
        List<Map<String, Object>> hist = CamelRows.all(mapper.findStatusHist("SCM_PURCHASE_ORDER", id));
        String status = (String) row.get("PURCHASE_ORDER_STATUS_CD");
        d.put("lines", lines);
        d.put("documents", docs);
        d.put("changes", changes);
        d.put("receipts", CamelRows.all(mapper.findReceipts(id)));
        d.put("statusHistory", hist);
        d.put("overdue", "CONFIRMED".equals(status) && LocalDate.parse(row.get("DUE_DT").toString()).isBefore(today()));
        if ("DRAFT".equals(status) && !hist.isEmpty() && "APPROVAL_PENDING".equals(hist.getFirst().get("beforeStatusCd"))
                && !PurchaseOrderService.WITHDRAWN.equals(hist.getFirst().get("reasonCn"))) d.put("returnedReasonCn", hist.getFirst().get("reasonCn"));

        boolean writer = ((Number) row.get("WRITTEN_BY_ADMIN_USER_ID")).longValue() == me, received = lines.stream().anyMatch(l -> new java.math.BigDecimal(l.get("receivedQty").toString()).signum() > 0);
        String notWriter = writer ? null : "발주를 쓴 사람만 할 수 있습니다.";
        Map<String, String> a = new LinkedHashMap<>();
        if (canWrite && "DRAFT".equals(status)) {
            a.put("edit", notWriter);
            List<?> missing = (List<?>) docs.getLast().get("missing");
            a.put("submit", notWriter != null ? notWriter : missing.isEmpty() ? null : "발주서에 빠진 조건이 있습니다.");
        }
        if (canWrite && "APPROVAL_PENDING".equals(status)) a.put("withdraw", notWriter);
        if (canWrite && Set.of("DRAFT", "APPROVAL_PENDING").contains(status)) a.put("cancel", notWriter);
        if (canApprove && "APPROVAL_PENDING".equals(status)) {
            a.put("confirm", writer ? "내가 작성한 발주입니다." : "ACTIVE".equals(row.get("SUPPLIER_TRADE_STATUS_CD")) ? null : "거래 중인 협력사가 아닙니다.");
            a.put("sendBack", writer ? "내가 작성한 발주입니다." : null);
        }
        if (canWrite && "CONFIRMED".equals(status)) {
            a.put("requestChange", null);
            a.put("requestCancel", received ? "이미 받은 물건이 있습니다. 남은 수량만 취소할 수 있습니다." : null);
        }
        if (canWrite && docs.stream().anyMatch(x -> "ISSUED".equals(x.get("documentStatusCd")))) a.put("sign", null);
        d.put("actions", a);
        return d;
    }

    /** 발주서 파일의 저장 경로. 파일이 없으면 404 */
    public String documentPath(String orderNo, int ver) {
        String path = mapper.findDocumentPath(orderId(orderNo), ver);
        if (path == null) throw PurchaseOrderService.notFound("발주서 " + ver + "판의 파일이 없습니다.");
        return path;
    }

    private static Map<String, Object> withChangeActions(Map<String, Object> c, Long me, boolean canWrite, boolean canApprove) {
        String st = (String) c.get("changeStatusCd");
        boolean mine = me != null && ((Number) c.get("requestedByAdminUserId")).longValue() == me, open = Set.of("REQUESTED", "AGREED").contains(st);
        Map<String, String> a = new LinkedHashMap<>();
        if (canWrite && "REQUESTED".equals(st)) {
            a.put("edit", mine ? null : "변경을 올린 사람만 고칠 수 있습니다.");
            a.put("agree", null);
        }
        if (canWrite && open) a.put("uploadFile", mine ? null : "변경을 올린 사람만 올릴 수 있습니다.");
        if (canApprove && open) {
            a.put("approve", mine ? "내가 올린 변경입니다." : "REQUESTED".equals(st) ? "협력사 합의 전입니다." : null);
            a.put("reject", null);
        }
        c.put("actions", a);
        return c;
    }

    private static boolean truthy(Object o) {
        return o instanceof Number n ? n.intValue() != 0 : Boolean.TRUE.equals(o);
    }

    public long orderId(String orderNo) {
        Long id = mapper.findOrderId(orderNo);
        if (id == null) throw PurchaseOrderService.notFound("발주가 없습니다: " + orderNo);
        return id;
    }
}
