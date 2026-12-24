package com.shop.ai.agent;

import com.shop.admin.home.AdminHomeService;
import com.shop.admin.query.AdminPaymentQueryService;
import com.shop.admin.query.AdminQueryService;
import com.shop.admin.query.AdminStockQueryService;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.order.service.SupplyDeadlineService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.shop.ai.tool.AiTool.row;

/** 관리자 운영 도우미(#4)의 도구 (구현 명세 3-1). 개인정보 열람 사유가 필요 없는 조회만 있다. 매출 도구는 매출 분석(#10)과 함께 더한다 */
public class OperationsTools {

    static final int MAX_ROWS = 20;
    static final String STYLE_NO = "[A-Z0-9]{8,12}";

    private final AdminHomeService home;
    private final SupplyDeadlineService supply;
    private final AdminQueryService queries;
    private final AdminPaymentQueryService payments;
    private final AdminStockQueryService stocks;

    public OperationsTools(AdminHomeService home, SupplyDeadlineService supply, AdminQueryService queries, AdminPaymentQueryService payments, AdminStockQueryService stocks) {
        this.home = home;
        this.supply = supply;
        this.queries = queries;
        this.payments = payments;
        this.stocks = stocks;
    }

    static Param limit() { return Param.number("limit", "줄 수", false, 1, MAX_ROWS); }

    public List<AiTool> all() {
        return List.of(todo(), supplyDeadlines(), stalls(), holds(), paymentExceptions(), stockSearch());
    }

    private AiTool todo() {
        // 칸마다의 권한과 담당 범위는 서비스가 관리자 ID로 직접 본다
        return new AiTool("today_todo", "오늘 할 일의 칸별 건수. 권한이 있는 칸만 나온다", List.of(), null, Scope.NONE, true, Set.of("code", "count"), 50, c -> {
            List<Map<String, Object>> rows = new ArrayList<>();
            home.todo(((AiSubject.Admin) c.subject()).adminUserId()).counts().forEach((k, v) -> rows.add(row("code", k, "count", v)));
            return Rows.of(rows);
        });
    }

    private AiTool supplyDeadlines() {
        return new AiTool("supply_deadlines", "공급 기한이 지났거나 다가온 주문 상품. timing은 OVERDUE·DUE_TODAY·UPCOMING, reason은 출고가 막힌 까닭",
                List.of(Param.code("reason", "막힌 까닭", false, SupplyDeadlineService.REASONS.keySet()), limit()),
                "ORD_ORDER", Scope.NONE, true, Set.of("orderNo", "styleNm", "colorNm", "sizeNm", "dueDt", "timing", "remainingQty", "reason", "overdueCnt", "dueTodayCnt"), MAX_ROWS, c -> {
            SupplyDeadlineService.Result r = supply.list(c.code("reason"), 1, c.number("limit", MAX_ROWS));
            return new Rows(r.items().stream().map(i -> row("orderNo", i.orderNo(), "styleNm", i.styleNm(), "colorNm", i.colorNm(), "sizeNm", i.sizeNm(),
                    "dueDt", i.supplyActionDueDt(), "timing", i.timing(), "remainingQty", i.remainingQty(), "reason", i.blockReasonCd())).toList(),
                    r.totalCnt(), row("overdueCnt", r.overdueCnt(), "dueTodayCnt", r.dueTodayCnt()));
        });
    }

    private AiTool stalls() {
        return new AiTool("shipment_stalls", "출고가 멈춘 건수: 취소 확인 지연, 출발 대기 정체, 당일 출고 마감을 넘긴 미지시", List.of(),
                "DLV_SHIPMENT", Scope.WAREHOUSE, true, Set.of("cancelStalled", "dispatchStalled", "cutoffMissed", "cutoffTime", "cutoffPassed"), 1, c -> {
            AdminQueryService.StallCounts s = queries.shipmentStallCounts(c.warehouses().forService());
            return Rows.of(List.of(row("cancelStalled", s.cancelStalledCnt(), "dispatchStalled", s.dispatchStalledCnt(), "cutoffMissed", s.cutoffMissedCnt(),
                    "cutoffTime", s.cutoff().time().toString(), "cutoffPassed", s.cutoff().passed())));
        });
    }

    private AiTool holds() {
        return new AiTool("hold_reasons", "지금 보류 중인 주문을 보류 사유로 묶은 건수", List.of(), "ORD_ORDER", Scope.NONE, true, Set.of("reason", "count", "total"), 10, c -> {
            List<Map<String, Object>> rows = queries.holdReasonCounts().stream().map(m -> row("reason", m.get("HOLD_REASON_CD"), "count", m.get("HOLD_CNT"))).toList();
            return new Rows(rows, rows.size(), row("total", rows.stream().mapToLong(m -> ((Number) m.get("count")).longValue()).sum()));
        });
    }

    private AiTool paymentExceptions() {
        return new AiTool("payment_exceptions", "사람이 확인해야 하는 결제와 환불. kind PAYMENT는 결제, REFUND는 환불",
                List.of(Param.code("kind", "결제 또는 환불. 없으면 둘 다", false, Set.of("PAYMENT", "REFUND")), limit()),
                "PAY_PAYMENT", Scope.NONE, true, Set.of("kind", "paymentNo", "orderNo", "reason", "status", "amount", "raisedAt"), MAX_ROWS, c -> {
            Map<String, Object> e = payments.exceptions(false);
            List<Map<String, Object>> rows = new ArrayList<>();
            if (!"REFUND".equals(c.code("kind"))) for (Map<String, Object> p : list(e, "payments"))
                rows.add(row("kind", "PAYMENT", "paymentNo", p.get("PAYMENT_NO"), "orderNo", p.get("ORDER_NO"), "reason", p.get("MANUAL_CHECK_REASON_CD"),
                        "status", p.get("PAYMENT_STATUS_CD"), "amount", p.get("REQUEST_AMT"), "raisedAt", text(p.get("UPDATED_AT"))));
            if (!"PAYMENT".equals(c.code("kind"))) for (Map<String, Object> p : list(e, "cancels"))
                rows.add(row("kind", "REFUND", "paymentNo", p.get("PAYMENT_NO"), "orderNo", p.get("ORDER_NO"), "reason", p.get("REFUND_MANUAL_CHECK_REASON_CD"),
                        "status", p.get("PAYMENT_REFUND_PROCESS_STATUS_CD"), "amount", p.get("REFUND_AMT"), "raisedAt", text(p.get("UPDATED_AT"))));
            return new Rows(rows.subList(0, Math.min(rows.size(), c.number("limit", MAX_ROWS))), rows.size());
        });
    }

    private AiTool stockSearch() {
        return new AiTool("stock_search", "담당 창고의 재고. 일반 주문 가능 수량이 적은 순. summary는 조건에 맞는 전체의 합계",
                List.of(Param.no("styleNo", "품번", false, STYLE_NO), Param.code("soldOut", "품절만 보려면 Y", false, Set.of("Y")), limit()),
                "INV_STOCK", Scope.WAREHOUSE, true, Set.of("warehouse", "styleNo", "skuNo", "styleNm", "color", "size", "orderableQty", "reservedQty", "allocatedQty"), MAX_ROWS, c -> {
            AdminStockQueryService.Page p = stocks.list(new AdminStockQueryService.Search(null, null, null, null, c.code("styleNo"), null, null, null, null, null,
                    "Y".equals(c.code("soldOut")), false, false, false, false, false, false, null), 1, c.number("limit", MAX_ROWS), c.warehouses().withAllMark());
            return new Rows(p.items().stream().map(m -> row("warehouse", m.get("WAREHOUSE_NM"), "styleNo", m.get("STYLE_NO"), "skuNo", m.get("SKU_NO"), "styleNm", m.get("STYLE_NM"),
                    "color", m.get("COLOR_DISPLAY_NM"), "size", m.get("SIZE_CD"), "orderableQty", m.get("GENERAL_ORDERABLE_QTY"), "reservedQty", m.get("RESERVED_QTY"),
                    "allocatedQty", m.get("ALLOCATED_QTY"))).toList(), p.totalCnt(),
                    row("orderableQty", p.totals().get("GENERAL_ORDERABLE_QTY"), "reservedQty", p.totals().get("RESERVED_QTY"), "allocatedQty", p.totals().get("ALLOCATED_QTY")));
        });
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> m, String key) { return (List<Map<String, Object>>) m.get(key); }

    private static String text(Object at) { return at == null ? null : at.toString(); }
}
