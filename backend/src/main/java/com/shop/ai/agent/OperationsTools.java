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
import com.shop.common.code.CodeCache;
import com.shop.order.service.SupplyDeadlineService;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static com.shop.ai.tool.AiTool.row;

/** 관리자 운영 도우미(#4)의 도구 (구현 명세 3-1). 개인정보 열람 사유가 필요 없는 조회만 있다. 매출은 매출 분석(#10)의 도구를 함께 쓴다 */
public class OperationsTools {

    static final int MAX_ROWS = 20;
    /** 예외 처리함이 종류마다 읽는 최대 건수 */
    private static final int READ_LIMIT = AdminPaymentQueryService.EXCEPTION_LIMIT;

    private final AdminHomeService home;
    private final SupplyDeadlineService supply;
    private final AdminQueryService queries;
    private final AdminPaymentQueryService payments;
    private final AdminStockQueryService stocks;
    private final CodeCache codes;

    /** 오늘 할 일 칸의 이름. 관리자 홈(frontend/admin/src/lib/home.ts)과 같다 */
    static final Map<String, String> TODO = Map.ofEntries(Map.entry("PAYMENT_PENDING", "결제 대기"), Map.entry("SUPPLY_OVERDUE", "공급 기한 지남"), Map.entry("ORDER_SHIPPED", "배송 중"),
            Map.entry("RETURN_WAITING", "반품 도착 대기"), Map.entry("TRANSFER_SHORTAGE", "부족 도착 확정"), Map.entry("SHIPMENT_READY", "출고 대기"), Map.entry("SHIPMENT_WAITING_STOCK", "재고 입고 대기"),
            Map.entry("SHIPMENT_WAREHOUSE_WORKING", "창고 작업 중"), Map.entry("SHIPMENT_HOLD", "출고 보류"), Map.entry("REFUND_DUE", "환불 기한 오늘까지"),
            Map.entry("PAYMENT_EXCEPTION", "결제 예외 미처리"), Map.entry("STOCK_EXCEPTION", "재고 예외 확인 중"), Map.entry("STYLE_INSPECTION", "상품 심사 대기"),
            Map.entry("STYLE_REVISION", "수정 심사 대기"), Map.entry("PRICE_APPROVAL", "가격 결재 대기"));
    public static final Set<String> TODO_CODES = TODO.keySet();

    /** 급한 순서와 까닭 (AI-119). 급한 정도는 회사의 규칙이라 모델이 정하지 않는다. 여기에 없는 새 칸은 맨 뒤다 */
    private record Urgency(String label, List<String> codes) {}
    private static final List<Urgency> URGENCY = List.of(new Urgency("법정 기한이 지남", List.of("SUPPLY_OVERDUE")), new Urgency("오늘까지", List.of("REFUND_DUE")), new Urgency("돈이 묶여 있음", List.of("PAYMENT_EXCEPTION")),
            new Urgency("출고가 막혀 있음", List.of("SHIPMENT_HOLD", "SHIPMENT_WAITING_STOCK", "STOCK_EXCEPTION")), new Urgency("심사나 결재를 기다림", List.of("PRICE_APPROVAL", "STYLE_INSPECTION", "STYLE_REVISION")),
            new Urgency("진행 중", List.of("SHIPMENT_READY", "SHIPMENT_WAREHOUSE_WORKING", "RETURN_WAITING", "PAYMENT_PENDING", "ORDER_SHIPPED")));

    /** 0건은 뒤로 보내고 순번을 비운다 */
    static List<Map<String, Object>> urgent(Map<String, Long> counts) {
        List<String> order = new ArrayList<>(URGENCY.stream().flatMap(u -> u.codes().stream()).toList());
        counts.keySet().stream().filter(k -> !order.contains(k)).forEach(order::add);
        List<String> shown = order.stream().filter(counts::containsKey).sorted(java.util.Comparator.comparing(k -> counts.get(k) == 0)).toList();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String k : shown) rows.add(row("order", counts.get(k) == 0 ? null : rows.size() + 1, "code", TODO.getOrDefault(k, k), "count", counts.get(k),
                "urgency", URGENCY.stream().filter(u -> u.codes().contains(k)).map(Urgency::label).findFirst().orElse(null)));
        return rows;
    }

    private static final Map<String, String> TIMING = Map.of("OVERDUE", "기한 지남", "DUE_TODAY", "오늘까지", "UPCOMING", "다음 영업일까지");

    public OperationsTools(AdminHomeService home, SupplyDeadlineService supply, AdminQueryService queries, AdminPaymentQueryService payments, AdminStockQueryService stocks, CodeCache codes) {
        this.home = home;
        this.supply = supply;
        this.queries = queries;
        this.payments = payments;
        this.stocks = stocks;
        this.codes = codes;
    }

    static Param limit() { return Param.number("limit", "줄 수", false, 1, MAX_ROWS); }

    public List<AiTool> all() {
        return List.of(todo(), supplyDeadlines(), stalls(), holds(), paymentExceptions(), stockSearch());
    }

    private AiTool todo() {
        // 칸마다의 권한과 담당 범위는 서비스가 관리자 ID로 직접 본다
        return new AiTool("today_todo", "오늘 할 일의 칸별 건수. 급한 순서(order)와 까닭(urgency)은 서버가 정했다. 권한이 있는 칸만 나온다", List.of(), null, Scope.NONE, true, Set.of("order", "code", "count", "urgency"), 50, c -> {
            Map<String, Long> counts = new LinkedHashMap<>();
            home.todo(((AiSubject.Admin) c.subject()).adminUserId()).counts().forEach((k, v) -> counts.put(k, ((Number) v).longValue()));
            return Rows.of(urgent(counts));
        }).withOwnMenus(Set.of("ORD_ORDER", "DLV_SHIPMENT", "PAY_PAYMENT", "INV_STOCK", "PRD_STYLE", "PRD_PRICE_CHANGE"));   // AdminHomeService.todo가 보는 메뉴
    }

    private AiTool supplyDeadlines() {
        return new AiTool("supply_deadlines", "공급 기한이 지났거나 다가온 주문 상품. timing은 기한 상태, reason은 출고가 막힌 까닭",
                List.of(Param.code("reason", "막힌 까닭: " + SupplyDeadlineService.REASONS.entrySet().stream().map(e -> e.getKey() + " " + e.getValue()).collect(Collectors.joining(", ")), false, SupplyDeadlineService.REASONS.keySet()), limit()),
                "ORD_ORDER", Scope.NONE, true, Set.of("orderNo", "styleNm", "colorNm", "sizeNm", "dueDt", "timing", "remainingQty", "reason", "overdueCnt", "dueTodayCnt"), MAX_ROWS, c -> {
            SupplyDeadlineService.Result r = supply.list(c.code("reason"), 1, c.number("limit", MAX_ROWS));
            return new Rows(r.items().stream().map(i -> row("orderNo", i.orderNo(), "styleNm", i.styleNm(), "colorNm", i.colorNm(), "sizeNm", i.sizeNm(),
                    "dueDt", i.supplyActionDueDt(), "timing", TIMING.getOrDefault(i.timing(), i.timing()), "remainingQty", i.remainingQty(), "reason", reason(i.blockReasonCd()))).toList(),
                    r.totalCnt(), row("overdueCnt", r.overdueCnt(), "dueTodayCnt", r.dueTodayCnt()),
                    row("reason", c.code("reason") == null ? "전체" : reason(c.code("reason")), "note", "overdueCnt와 dueTodayCnt는 까닭과 상관없이 전체 건수다."));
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
            List<Map<String, Object>> rows = queries.holdReasonCounts().stream().map(m -> row("reason", ToolKit.name(codes, "ORDER_HOLD_REASON", m.get("HOLD_REASON_CD")), "count", m.get("HOLD_CNT"))).toList();
            return new Rows(rows, rows.size(), row("total", rows.stream().mapToLong(m -> ((Number) m.get("count")).longValue()).sum()));
        });
    }

    private AiTool paymentExceptions() {
        return new AiTool("payment_exceptions", "사람이 확인해야 하는 결제와 환불. summary는 조건에 맞는 전체의 건수와 금액 합계",
                List.of(Param.code("kind", "PAYMENT는 결제, REFUND는 환불. 없으면 둘 다", false, Set.of("PAYMENT", "REFUND")), limit()),
                "PAY_PAYMENT", Scope.NONE, true, Set.of("kind", "paymentNo", "orderNo", "reason", "status", "amount", "raisedAt", "paymentCnt", "refundCnt", "paymentAmt", "refundAmt"), MAX_ROWS, c -> {
            Map<String, Object> e = payments.exceptions(false);
            List<Map<String, Object>> rows = new ArrayList<>(), paid = "REFUND".equals(c.code("kind")) ? List.of() : list(e, "payments"), refunds = "PAYMENT".equals(c.code("kind")) ? List.of() : list(e, "cancels");
            for (Map<String, Object> p : paid)
                rows.add(row("kind", "결제", "paymentNo", p.get("PAYMENT_NO"), "orderNo", p.get("ORDER_NO"), "reason", ToolKit.name(codes, "PAYMENT_MANUAL_CHECK_REASON", p.get("MANUAL_CHECK_REASON_CD")),
                        "status", ToolKit.name(codes, "PAYMENT_STATUS", p.get("PAYMENT_STATUS_CD")), "amount", p.get("REQUEST_AMT"), "raisedAt", ToolKit.at(p.get("UPDATED_AT"))));
            for (Map<String, Object> p : refunds)
                rows.add(row("kind", "환불", "paymentNo", p.get("PAYMENT_NO"), "orderNo", p.get("ORDER_NO"), "reason", ToolKit.name(codes, "REFUND_MANUAL_CHECK_REASON", p.get("REFUND_MANUAL_CHECK_REASON_CD")),
                        "status", ToolKit.name(codes, "PAYMENT_REFUND_PROCESS_STATUS", p.get("PAYMENT_REFUND_PROCESS_STATUS_CD")), "amount", p.get("REFUND_AMT"), "raisedAt", ToolKit.at(p.get("UPDATED_AT"))));
            Map<String, Object> cond = row("kind", c.code("kind") == null ? "전체" : "PAYMENT".equals(c.code("kind")) ? "결제" : "환불");
            if (paid.size() >= READ_LIMIT || refunds.size() >= READ_LIMIT) cond.put("note", "종류마다 " + READ_LIMIT + "건까지만 읽었다. 더 있을 수 있다.");
            Map<String, Object> sum = new LinkedHashMap<>();
            if (!"REFUND".equals(c.code("kind"))) sum.putAll(row("paymentCnt", paid.size(), "paymentAmt", sum(paid, "REQUEST_AMT")));
            if (!"PAYMENT".equals(c.code("kind"))) sum.putAll(row("refundCnt", refunds.size(), "refundAmt", sum(refunds, "REFUND_AMT")));
            return new Rows(rows.subList(0, Math.min(rows.size(), c.number("limit", MAX_ROWS))), rows.size(), sum, cond);
        });
    }

    private AiTool stockSearch() {
        return new AiTool("stock_search", "담당 창고의 재고. 일반 주문 가능 수량이 적은 순. summary는 조건에 맞는 전체의 합계",
                List.of(ToolKit.styleNo(false), Param.code("soldOut", "품절만 보려면 Y", false, Set.of("Y")), limit()),
                "INV_STOCK", Scope.WAREHOUSE, true, Set.of("warehouse", "styleNo", "skuNo", "styleNm", "color", "size", "orderableQty", "reservedQty", "allocatedQty"), MAX_ROWS, c -> stock(c, c.number("limit", MAX_ROWS)));
    }

    private Rows stock(AiTool.Call c, int limit) {
            AdminStockQueryService.Page p = stocks.list(new AdminStockQueryService.Search(null, null, null, null, c.code("styleNo"), null, null, null, null, null,
                    "Y".equals(c.code("soldOut")), false, false, false, false, false, false, null), 1, limit, c.warehouses().withAllMark());
            return new Rows(p.items().stream().map(m -> row("warehouse", m.get("WAREHOUSE_NM"), "styleNo", m.get("STYLE_NO"), "skuNo", m.get("SKU_NO"), "styleNm", m.get("STYLE_NM"),
                    "color", m.get("COLOR_DISPLAY_NM"), "size", m.get("SIZE_CD"), "orderableQty", m.get("GENERAL_ORDERABLE_QTY"), "reservedQty", m.get("RESERVED_QTY"),
                    "allocatedQty", m.get("ALLOCATED_QTY"))).toList(), p.totalCnt(),
                    row("orderableQty", p.totals().get("GENERAL_ORDERABLE_QTY"), "reservedQty", p.totals().get("RESERVED_QTY"), "allocatedQty", p.totals().get("ALLOCATED_QTY")),
                    row("styleNo", c.code("styleNo") == null ? "전체" : c.code("styleNo"), "soldOut", "Y".equals(c.code("soldOut")) ? "품절만" : "전체"));
    }

    /** 회의실의 규칙이 상품 하나의 재고를 모두 읽을 때 (STB-158 HX-17). 모델에는 주지 않는다. 이름과 권한과 담당 창고는 위의 도구와 같고 줄 수의 한도만 다르다 */
    AiTool wholeStock() {
        AiTool t = stockSearch();
        return new AiTool(t.name(), t.description(), List.of(ToolKit.styleNo(true)), t.menu(), t.scope(), t.readOnly(), t.fields(), WHOLE, c -> stock(c, WHOLE));
    }

    private static final int WHOLE = 500;

    private static String reason(String code) { return SupplyDeadlineService.REASONS.getOrDefault(code, code); }

    private static BigDecimal sum(List<Map<String, Object>> rows, String key) { return rows.stream().map(m -> ToolKit.dec(m.get(key))).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add); }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> m, String key) { return (List<Map<String, Object>>) m.get(key); }
}
