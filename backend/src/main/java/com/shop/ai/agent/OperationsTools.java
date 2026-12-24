package com.shop.ai.agent;

import com.shop.admin.home.AdminHomeService;
import com.shop.admin.query.AdminQueryService;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.order.service.SupplyDeadlineService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 관리자 운영 도우미(#4)의 도구. 개인정보 열람 사유가 필요 없는 조회만 있다 */
public class OperationsTools {

    private static final int MAX_ROWS = 20;   // 임시값

    private final AdminHomeService home;
    private final SupplyDeadlineService supply;
    private final AdminQueryService queries;

    public OperationsTools(AdminHomeService home, SupplyDeadlineService supply, AdminQueryService queries) {
        this.home = home;
        this.supply = supply;
        this.queries = queries;
    }

    public List<AiTool> all() {
        return List.of(
                // 칸마다의 권한과 담당 범위는 서비스가 관리자 ID로 직접 본다
                new AiTool("today_todo", "오늘 할 일의 칸별 건수. 권한이 있는 칸만 나온다", List.of(), null, Scope.NONE, true, Set.of("code", "count"), 50, c -> {
                    List<Map<String, Object>> rows = new ArrayList<>();
                    home.todo(((AiSubject.Admin) c.subject()).adminUserId()).counts().forEach((k, v) -> rows.add(Map.of("code", k, "count", v)));
                    return Rows.of(rows);
                }),
                new AiTool("supply_deadlines", "공급 기한이 지났거나 다가온 주문 상품. timing은 OVERDUE·DUE_TODAY·UPCOMING, reason은 출고가 막힌 까닭",
                        List.of(Param.code("reason", "막힌 까닭", false, SupplyDeadlineService.REASONS.keySet()), Param.number("limit", "줄 수", false, 1, MAX_ROWS)),
                        "ORD_ORDER", Scope.NONE, true, Set.of("orderNo", "styleNm", "colorNm", "sizeNm", "dueDt", "timing", "remainingQty", "reason"), MAX_ROWS, c -> {
                    SupplyDeadlineService.Result r = supply.list(c.code("reason"), 1, c.number("limit", MAX_ROWS));
                    List<Map<String, Object>> rows = new ArrayList<>();
                    for (SupplyDeadlineService.Item i : r.items()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("orderNo", i.orderNo());
                        m.put("styleNm", i.styleNm());
                        m.put("colorNm", i.colorNm());
                        m.put("sizeNm", i.sizeNm());
                        m.put("dueDt", i.supplyActionDueDt().toString());
                        m.put("timing", i.timing());
                        m.put("remainingQty", i.remainingQty());
                        m.put("reason", i.blockReasonCd());
                        rows.add(m);
                    }
                    return new Rows(rows, r.totalCnt());
                }),
                new AiTool("shipment_stalls", "출고가 멈춘 건수: 취소 확인 지연, 출발 대기 정체, 당일 출고 마감을 넘긴 미지시", List.of(),
                        "DLV_SHIPMENT", Scope.WAREHOUSE, true, Set.of("cancelStalled", "dispatchStalled", "cutoffMissed", "cutoffTime", "cutoffPassed"), 1, c -> {
                    AdminQueryService.StallCounts s = queries.shipmentStallCounts(c.warehouses().forService());
                    return Rows.of(List.of(Map.of("cancelStalled", s.cancelStalledCnt(), "dispatchStalled", s.dispatchStalledCnt(), "cutoffMissed", s.cutoffMissedCnt(),
                            "cutoffTime", s.cutoff().time().toString(), "cutoffPassed", s.cutoff().passed())));
                }));
    }
}
