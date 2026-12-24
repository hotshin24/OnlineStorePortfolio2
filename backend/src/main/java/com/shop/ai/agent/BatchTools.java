package com.shop.ai.agent;

import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.batch.admin.BatchAdminService;
import com.shop.batch.admin.BatchViews.RunView;
import com.shop.common.web.BusinessException;
import com.shop.inventory.domain.StockExceptionView;
import com.shop.inventory.service.StockExceptionService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.shop.ai.agent.OperationsTools.MAX_ROWS;
import static com.shop.ai.agent.OperationsTools.limit;
import static com.shop.ai.tool.AiTool.row;

/** 매일 검증 해설(#19)의 도구 (구현 명세 3-1). 위반한 행의 번호는 주지 않고 규칙 이름과 건수만 준다 */
public class BatchTools {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    static final String NO_MEANING = "설명이 준비되지 않았습니다";
    private static final Set<String> RUN_STATUS = Set.of("RUNNING", "SUCCEEDED", "PARTIALLY_FAILED", "FAILED", "ABORTED", "SKIPPED");
    private static final Set<String> EXCEPTION_STATUS = Set.of("CHECKING", "ADJUSTED", "NO_ADJUSTMENT", "RESOLVED");
    /** 1차에 생기는 유형 */
    private static final Set<String> EXCEPTION_TYPE = Set.of("INTERNAL_RECONCILIATION_COMMITMENT", "INTERNAL_RECONCILIATION_INBOUND_PLAN", "INTERNAL_RECONCILIATION_TRANSFER",
            "FIELD_DISCOVERY", "OVERDUE_INBOUND_PLAN");

    /** 규칙이나 유형의 뜻과 확인할 화면. 문구는 7번 세션이 채운다. 없으면 이름만 보인다 */
    public record Guide(String meaning, String screen) {}

    private final BatchAdminService batches;
    private final StockExceptionService exceptions;
    private final Map<String, Guide> guides;
    private final Clock clock;

    public BatchTools(BatchAdminService batches, StockExceptionService exceptions, Map<String, Guide> guides, Clock clock) {
        this.batches = batches;
        this.exceptions = exceptions;
        this.guides = guides;
        this.clock = clock;
    }

    public List<AiTool> all() { return List.of(run(), runs(), stockExceptions(), reconRuns()); }

    /** 작업 이름은 부를 때마다 읽는다. 목록은 작업 행이라 앱이 뜬 뒤 바뀌지 않지만 만들 때 DB를 읽지 않으려는 것이다 */
    private Map<String, String> jobNames() {
        Map<String, String> m = new LinkedHashMap<>();
        batches.jobs().forEach(j -> m.put(j.jobCd, j.jobNm));
        return m;
    }

    private static Map<String, Object> view(RunView r, String jobNm) {
        return row("runId", r.batchRunId, "jobCd", r.jobCd, "jobNm", jobNm, "status", r.batchRunStatusCd, "startedAt", r.startedAt, "endedAt", r.endedAt,
                "targetCnt", r.targetCnt, "failedCnt", r.failureCnt, "errorSummary", safe(r.errorSummaryCn));
    }

    /** 오류 요약에 섞인 주문번호·전화번호·이메일 같은 값을 가린다 */
    static String safe(String s) {
        if (s == null) return null;
        String m = s.replaceAll("[^\\s]*@[^\\s]*", "#").replaceAll("[0-9A-Za-z-]*[0-9][0-9-]{3,}[0-9A-Za-z-]*", "#");
        return m.length() <= 300 ? m : m.substring(0, 300);
    }

    private AiTool run() {
        return new AiTool("batch_run", "배치 실행 하나와 매일 검증에서 위반이 나온 규칙. meaning이 규칙의 뜻", List.of(Param.number("runId", "실행 번호", true, 1, Integer.MAX_VALUE)),
                "SYS_BATCH", Scope.NONE, true, Set.of("runId", "jobCd", "jobNm", "status", "startedAt", "endedAt", "targetCnt", "failedCnt", "errorSummary", "rules", "checkedRuleCnt"), 1, c -> {
            RunView r;
            try {
                r = batches.run(c.number("runId", 0));
            } catch (BusinessException e) {   // 없는 번호
                return Rows.of(List.of());
            }
            Map<String, Object> m = view(r, jobNames().get(r.jobCd));
            List<Map<String, Object>> rules = new ArrayList<>();
            int checked = 0;
            for (JsonNode n : r.resultSummaryJson == null ? JSON.createArrayNode() : JSON.readTree(r.resultSummaryJson).path("checks")) {
                checked++;
                long cnt = n.path("violations").asLong();
                if (cnt == 0) continue;
                Guide g = guides.get(n.path("rule").asString());
                rules.add(row("ruleCd", n.path("rule").asString(), "count", cnt, "meaning", g == null ? NO_MEANING : g.meaning(), "screen", g == null ? null : g.screen()));
            }
            m.put("checkedRuleCnt", checked);
            m.put("rules", rules);
            return Rows.of(List.of(m));
        });
    }

    private AiTool runs() {
        return new AiTool("batch_runs", "배치 실행 이력. 최근 것부터. 기본 7일", List.of(Param.no("jobCd", "작업 코드", false, "[A-Z_]{3,50}"), Param.code("status", "실행 상태", false, RUN_STATUS),
                Param.number("days", "오늘까지 며칠", false, 1, 31), limit()),
                "SYS_BATCH", Scope.NONE, true, Set.of("runId", "jobCd", "jobNm", "status", "startedAt", "endedAt", "targetCnt", "failedCnt", "errorSummary"), MAX_ROWS, c -> {
            LocalDate today = LocalDate.now(clock);
            var p = batches.runs(c.code("jobCd"), c.code("status"), today.minusDays(c.number("days", 7) - 1), today, 1, c.number("limit", MAX_ROWS));
            Map<String, String> names = jobNames();
            return new Rows(p.items().stream().map(r -> view(r, names.get(r.jobCd))).toList(), p.totalCnt());
        });
    }

    private AiTool stockExceptions() {
        return new AiTool("stock_exceptions", "담당 창고의 재고 예외. bookQty는 장부, comparedQty는 비교한 수량", List.of(Param.code("status", "처리 상태. CHECKING이 확인 중", false, EXCEPTION_STATUS),
                Param.code("type", "예외 유형", false, EXCEPTION_TYPE), limit()),
                "INV_STOCK", Scope.WAREHOUSE, true, Set.of("exceptionId", "type", "meaning", "warehouse", "sku", "styleNm", "bookQty", "comparedQty", "differenceQty", "status", "detectedAt"), MAX_ROWS, c -> {
            List<StockExceptionView> l = exceptions.list(c.code("type"), c.code("status"), c.warehouses().forService(), null, null);
            return new Rows(l.stream().limit(c.number("limit", MAX_ROWS)).map(e -> {
                Guide g = guides.get(e.stockExceptionTypeCd);
                return row("exceptionId", e.stockExceptionId, "type", e.stockExceptionTypeCd, "meaning", g == null ? NO_MEANING : g.meaning(), "warehouse", e.warehouseNm,
                        "sku", e.skuNo, "styleNm", e.styleNm, "bookQty", e.lastBookQty, "comparedQty", e.lastComparedQty, "differenceQty", e.lastDifferenceQty,
                        "status", e.stockExceptionStatusCd, "detectedAt", e.detectedAt);
            }).toList(), l.size());
        });
    }

    private AiTool reconRuns() {
        return new AiTool("recon_runs", "재고 대사 실행 결과. 최근 것부터. 기본 7일", List.of(Param.number("days", "오늘까지 며칠", false, 1, 31), limit()),
                "INV_STOCK", Scope.NONE, true, Set.of("runId", "type", "target", "baseDt", "status", "comparedCnt", "differenceCnt", "newExceptionCnt"), MAX_ROWS, c -> {
            LocalDate today = LocalDate.now(clock);
            var l = exceptions.runs(null, today.minusDays(c.number("days", 7) - 1), today);
            return new Rows(l.stream().limit(c.number("limit", MAX_ROWS)).map(r -> row("runId", r.reconciliationRunId, "type", r.reconciliationTypeCd, "target", r.reconciliationTargetCd,
                    "baseDt", r.reconciliationDt, "status", r.reconciliationRunStatusCd, "comparedCnt", r.actualComparisonCnt, "differenceCnt", r.differenceCnt,
                    "newExceptionCnt", r.newExceptionCnt)).toList(), l.size());
        });
    }
}
