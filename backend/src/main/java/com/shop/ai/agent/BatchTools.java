package com.shop.ai.agent;

import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.batch.admin.BatchAdminService;
import com.shop.batch.admin.BatchViews.RunView;
import com.shop.common.code.CodeCache;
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
    private final CodeCache codes;
    private final Clock clock;

    public BatchTools(BatchAdminService batches, StockExceptionService exceptions, Map<String, Guide> guides, CodeCache codes, Clock clock) {
        this.batches = batches;
        this.exceptions = exceptions;
        this.guides = guides;
        this.codes = codes;
        this.clock = clock;
    }

    public List<AiTool> all() { return List.of(run(), runs(), stockExceptions(), reconRuns()); }

    /** 작업 이름은 부를 때마다 읽는다. 목록은 작업 행이라 앱이 뜬 뒤 바뀌지 않지만 만들 때 DB를 읽지 않으려는 것이다 */
    private Map<String, String> jobNames() {
        Map<String, String> m = new LinkedHashMap<>();
        batches.jobs().forEach(j -> m.put(j.jobCd, j.jobNm));
        return m;
    }

    private Map<String, Object> view(RunView r, String jobNm) {
        return row("runId", r.batchRunId, "jobCd", r.jobCd, "jobNm", jobNm, "status", ToolKit.name(codes, "BATCH_RUN_STATUS", r.batchRunStatusCd), "startedAt", ToolKit.at(r.startedAt), "endedAt", ToolKit.at(r.endedAt),
                "targetCnt", r.targetCnt, "failedCnt", r.failureCnt, "errorSummary", safe(r.errorSummaryCn));
    }

    /** 오류 요약에 섞인 주문번호·전화번호·이메일 같은 값을 가린다 */
    static String safe(String s) {
        if (s == null) return null;
        String m = s.replaceAll("[^\\s]*@[^\\s]*", "#").replaceAll("[0-9A-Za-z-]*[0-9][0-9-]{3,}[0-9A-Za-z-]*", "#");
        return m.length() <= 300 ? m : m.substring(0, 300);
    }

    private AiTool run() {
        return new AiTool("batch_run", "배치 실행 하나. summary가 실행 결과이고, rows는 매일 검증에서 위반이 나온 규칙과 건수, 규칙의 뜻(meaning), 확인할 화면(screen)", List.of(Param.number("runId", "실행 번호", true, 1, Integer.MAX_VALUE)),
                "SYS_BATCH", Scope.NONE, true, Set.of("runId", "jobCd", "jobNm", "status", "startedAt", "endedAt", "targetCnt", "failedCnt", "errorSummary", "checkedRuleCnt", "ruleCd", "count", "meaning", "screen"), 100, c -> {
            RunView r;
            try {
                r = batches.run(c.number("runId", 0));
            } catch (BusinessException e) {   // 없는 번호
                return new Rows(List.of(), 0, Map.of(), row("runId", c.number("runId", 0), "note", "그 번호의 실행 기록이 없다."));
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
            return new Rows(rules, rules.size(), m, row("runId", r.batchRunId, "note", checked == 0 ? "규칙을 검사하는 작업이 아니거나 검사 결과가 남지 않았다." : "rows에는 위반이 있는 규칙만 있다."));
        });
    }

    private AiTool runs() {
        return new AiTool("batch_runs", "배치 실행 이력. 최근 것부터. 기본 7일", List.of(Param.no("jobCd", "작업 코드", false, "[A-Z_]{3,50}"), Param.code("status", "실행 상태: RUNNING 실행 중, SUCCEEDED 성공, PARTIALLY_FAILED 일부 실패, FAILED 실패, ABORTED 중단, SKIPPED 건너뜀", false, RUN_STATUS),
                Param.number("days", "오늘까지 며칠", false, 1, 31), limit()),
                "SYS_BATCH", Scope.NONE, true, Set.of("runId", "jobCd", "jobNm", "status", "startedAt", "endedAt", "targetCnt", "failedCnt", "errorSummary"), MAX_ROWS, c -> {
            LocalDate today = LocalDate.now(clock);
            var p = batches.runs(c.code("jobCd"), c.code("status"), today.minusDays(c.number("days", 7) - 1), today, 1, c.number("limit", MAX_ROWS));
            Map<String, String> names = jobNames();
            return new Rows(p.items().stream().map(r -> view(r, names.get(r.jobCd))).toList(), p.totalCnt(), Map.of(),
                    row("from", today.minusDays(c.number("days", 7) - 1), "to", today, "jobCd", c.code("jobCd") == null ? "전체" : c.code("jobCd"),
                            "status", c.code("status") == null ? "전체" : ToolKit.name(codes, "BATCH_RUN_STATUS", c.code("status"))));
        });
    }

    private AiTool stockExceptions() {
        return new AiTool("stock_exceptions", "담당 창고의 재고 예외. bookQty는 장부, comparedQty는 비교한 수량", List.of(Param.code("status", "처리 상태: CHECKING 확인 중, ADJUSTED 조정 완료, NO_ADJUSTMENT 조정 없음, RESOLVED 처리 완료", false, EXCEPTION_STATUS),
                Param.code("type", "예외 유형: INTERNAL_RECONCILIATION_COMMITMENT 내부 대사 확보, INTERNAL_RECONCILIATION_INBOUND_PLAN 내부 대사 입고 예정, INTERNAL_RECONCILIATION_TRANSFER 내부 대사 창고 이동, FIELD_DISCOVERY 현장 발견, OVERDUE_INBOUND_PLAN 예정일 지난 미입고", false, EXCEPTION_TYPE), limit()),
                "INV_STOCK", Scope.WAREHOUSE, true, Set.of("exceptionId", "type", "meaning", "warehouse", "sku", "styleNm", "bookQty", "comparedQty", "differenceQty", "status", "detectedAt"), MAX_ROWS, c -> {
            List<StockExceptionView> l = exceptions.list(c.code("type"), c.code("status"), c.warehouses().forService(), null, null);
            return new Rows(l.stream().limit(c.number("limit", MAX_ROWS)).map(e -> {
                Guide g = guides.get(e.stockExceptionTypeCd);
                return row("exceptionId", e.stockExceptionId, "type", ToolKit.name(codes, "STOCK_EXCEPTION_TYPE", e.stockExceptionTypeCd), "meaning", g == null ? NO_MEANING : g.meaning(), "warehouse", e.warehouseNm,
                        "sku", e.skuNo, "styleNm", e.styleNm, "bookQty", e.lastBookQty, "comparedQty", e.lastComparedQty, "differenceQty", e.lastDifferenceQty,
                        "status", ToolKit.name(codes, "STOCK_EXCEPTION_STATUS", e.stockExceptionStatusCd), "detectedAt", ToolKit.at(e.detectedAt));
            }).toList(), l.size(), Map.of(), row("status", c.code("status") == null ? "전체" : ToolKit.name(codes, "STOCK_EXCEPTION_STATUS", c.code("status")),
                    "type", c.code("type") == null ? "전체" : ToolKit.name(codes, "STOCK_EXCEPTION_TYPE", c.code("type"))));
        });
    }

    private AiTool reconRuns() {
        return new AiTool("recon_runs", "재고 대사 실행 결과. 최근 것부터. 기본 7일", List.of(Param.number("days", "오늘까지 며칠", false, 1, 31), limit()),
                "INV_STOCK", Scope.NONE, true, Set.of("runId", "type", "target", "baseDt", "status", "comparedCnt", "differenceCnt", "newExceptionCnt"), MAX_ROWS, c -> {
            LocalDate today = LocalDate.now(clock);
            var l = exceptions.runs(null, today.minusDays(c.number("days", 7) - 1), today);
            return new Rows(l.stream().limit(c.number("limit", MAX_ROWS)).map(r -> row("runId", r.reconciliationRunId, "type", ToolKit.name(codes, "STOCK_EXCEPTION_TYPE", r.reconciliationTypeCd), "target", ToolKit.name(codes, "STOCK_RECONCILIATION_TARGET", r.reconciliationTargetCd),
                    "baseDt", r.reconciliationDt, "status", ToolKit.name(codes, "STOCK_RECONCILIATION_RUN_STATUS", r.reconciliationRunStatusCd), "comparedCnt", r.actualComparisonCnt, "differenceCnt", r.differenceCnt,
                    "newExceptionCnt", r.newExceptionCnt)).toList(), l.size(), Map.of(), row("from", today.minusDays(c.number("days", 7) - 1), "to", today));
        });
    }
}
