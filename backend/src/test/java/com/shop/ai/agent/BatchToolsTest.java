package com.shop.ai.agent;

import com.shop.batch.SumChecks;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.batch.admin.BatchAdminService;
import com.shop.batch.admin.BatchViews.RunView;
import com.shop.common.code.CodeCache;
import com.shop.inventory.mapper.ReconMapper;
import com.shop.inventory.service.InventoryReconService;
import com.shop.delivery.service.DeliveryDailyCheckService;
import com.shop.member.service.MemberWithdrawalBatchService;
import com.shop.order.service.OrderDailyCheckService;
import com.shop.payment.service.PaymentDailyCheckService;
import com.shop.product.service.ProductDisplayBatchService;
import com.shop.system.service.CodeDailyCheckService;
import com.shop.system.service.SystemDailyCheckService;
import com.shop.inventory.service.StockExceptionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 매일 검증 해설의 batch_run: 결과를 빠뜨리거나 돌지 않은 것을 통과로 보이지 않는다 (STB-58, IM-1091). DB 없음 */
class BatchToolsTest {

    /** 2026-12-24 01:00 데모 DB의 재고 대사 결과와 같은 모양 */
    private static final String RECONS = """
            "recons": [{"new": 1, "type": "INTERNAL_RECONCILIATION_COMMITMENT", "runId": 10, "compared": 4964, "differences": 1},
                       {"new": 0, "type": "INTERNAL_RECONCILIATION_INBOUND_PLAN", "runId": 11, "compared": 2, "differences": 0},
                       {"new": 0, "type": "INTERNAL_RECONCILIATION_TRANSFER", "runId": 12, "compared": 2, "differences": 0}]""";

    /** 합계 규칙(STB-52)까지 든 재고 대사의 규칙 */
    private static final List<String> INVENTORY = all(InventoryReconService.RULES, SumChecks.INVENTORY);

    private static List<String> all(List<String> rules, List<SumChecks.Rule> sums) {
        return java.util.stream.Stream.concat(rules.stream(), sums.stream().map(SumChecks.Rule::code)).toList();
    }

    private static String checks(List<String> rules) {
        return "\"checks\": [" + rules.stream().map(r -> "{\"rule\": \"" + r + "\", \"violations\": 0}").collect(Collectors.joining(", ")) + "]";
    }

    private static Rows run(String job, String status, String json) {
        BatchAdminService batches = mock(BatchAdminService.class);
        RunView r = new RunView();
        r.batchRunId = 15L;
        r.jobCd = job;
        r.batchRunStatusCd = status;
        r.resultSummaryJson = json;
        when(batches.run(15L)).thenReturn(r);
        return new BatchTools(batches, mock(StockExceptionService.class), AiCatalog.guides(), mock(CodeCache.class), Clock.systemDefaultZone()).all().getFirst().query()
                .run(new Call(new AiSubject.Admin(1, 1), Map.of("runId", 15), null, null));
    }

    private static String note(Rows r) { return r.conditions().get("note").toString(); }

    @Test
    @DisplayName("재고 대사가 찾은 차이와 새 감시 신호가 규칙 위반과 함께 나온다. 차이가 없는 대사는 줄이 없다")
    void reconciliation() {
        Rows r = run("INV_RECON", "SUCCEEDED", "{" + checks(INVENTORY) + ", " + RECONS + ", \"signals\": [{\"new\": 2, \"type\": \"OVERDUE_INBOUND_PLAN\"}]}");
        assertThat(r.rows()).extracting(x -> x.get("ruleCd") + "=" + x.get("count")).containsExactly("INTERNAL_RECONCILIATION_COMMITMENT=1", "OVERDUE_INBOUND_PLAN=2");
        assertThat(r.rows()).allSatisfy(x -> assertThat(x).containsEntry("screen", "STOCK_EXCEPTIONS").doesNotContainEntry("meaning", BatchTools.NO_MEANING));
        assertThat(note(r)).contains("재고 대사 3종을 비교해 차이 1건, 그 가운데 새로 찾은 것 1건").doesNotContain("돌지 않았다");
        assertThat(r.summary()).containsEntry("checkedRuleCnt", INVENTORY.size());
    }

    @Test
    @DisplayName("실패하거나 건너뛴 대사는 차이 0건이 아니라 비교하지 못한 것으로 알린다")
    void reconciliationNotCompared() {
        Rows r = run("INV_RECON", "PARTIALLY_FAILED", "{" + checks(INVENTORY) + ", \"recons\": [{\"type\": \"INTERNAL_RECONCILIATION_COMMITMENT\", \"runId\": 10, \"failed\": \"OTHER\"},"
                + " {\"type\": \"INTERNAL_RECONCILIATION_TRANSFER\", \"skipped\": \"같은 기준일 실행 있음\"}]}");
        assertThat(r.rows()).isEmpty();
        assertThat(note(r)).contains("재고 대사 1종은 실패해 비교하지 못했다", "재고 대사 1종은 같은 기준일에 이미 돌아").doesNotContain("차이 0건");
    }

    @Test
    @DisplayName("실패하거나 도는 중이라 일부 규칙만 돌았으면 돌지 않은 수를 알리고 통과라고 하지 않는다. 결과가 아예 없어도 같다")
    void notRun() {
        int all = INVENTORY.size();
        assertThat(note(run("INV_RECON", "FAILED", "{" + checks(INVENTORY.subList(0, 2)) + "}"))).contains("규칙 " + all + "개 가운데 " + (all - 2) + "개는 이 실행에서 확인하지 못했다. 통과한 것이 아니다.");
        assertThat(note(run("INV_RECON", "RUNNING", null))).contains("아직 도는 중", all + "개는 이 실행에서 확인하지 못했다");
        assertThat(note(run("INV_RECON", "SUCCEEDED", "{" + checks(INVENTORY) + "}"))).isEqualTo("rows에는 위반이 있는 규칙만 있다. 재고 대사 3종은 이 실행에서 돌지 않았다. 차이가 없는 것이 아니다.");
        // 규칙마다 상태가 있는 결과(STB-56): 목록에 있어도 미검증은 확인하지 못한 것이다
        Rows part = run("ORD_DAILY_CHECK", "FAILED", "{\"checks\": [{\"rule\": \"REMOTE_AREA_FEE\", \"status\": \"PASSED\", \"violations\": 0}, {\"rule\": \"GRADE_DISCOUNT_SUM\", \"status\": \"UNVERIFIED\"}]}");
        assertThat(part.rows()).isEmpty();
        assertThat(part.summary()).containsEntry("checkedRuleCnt", 1);
        assertThat(note(part)).contains("개는 이 실행에서 확인하지 못했다. 통과한 것이 아니다.");
        assertThat(note(run("SYS_DAILY_CHECK", "SUCCEEDED", "{" + checks(SystemDailyCheckService.RULES) + "}"))).isEqualTo("rows에는 위반이 있는 규칙만 있다.");
    }

    @Test
    @DisplayName("규칙은 다 돌고 재고 대사 앞이나 도중에 멈췄으면 돌지 않은 대사 수를 알린다. 대사의 종류는 대사 서비스의 목록과 같다")
    void reconciliationNotRun() {
        String one = ", \"recons\": [{\"new\": 0, \"type\": \"INTERNAL_RECONCILIATION_COMMITMENT\", \"runId\": 10, \"compared\": 5, \"differences\": 0}]";
        assertThat(note(run("INV_RECON", "ABORTED", "{" + checks(INVENTORY) + one + "}"))).contains("재고 대사 1종을 비교해", "재고 대사 2종은 이 실행에서 돌지 않았다");
        InventoryReconService service = new InventoryReconService(null, null, null, mock(ReconMapper.class), null, null, null, mock(PlatformTransactionManager.class));
        List<?> specs = (List<?>) ReflectionTestUtils.getField(service, "specs");
        assertThat(specs).extracting(x -> (Object) ReflectionTestUtils.invokeMethod(x, "typeCd")).containsExactlyInAnyOrderElementsOf(BatchTools.RECON_TYPES);
    }

    @Test
    @DisplayName("작업마다 돌아야 하는 규칙이 코드의 규칙 목록과 같다. 다르면 돌지 않은 수를 잘못 말한다")
    void rulesByJob() {
        Map<String, List<String>> code = Map.of("ORD_DAILY_CHECK", all(OrderDailyCheckService.RULES, SumChecks.ORDER), "PAY_DAILY_CHECK", all(PaymentDailyCheckService.RULES, SumChecks.PAYMENT), "DLV_DAILY_CHECK", DeliveryDailyCheckService.RULES,
                "INV_RECON", INVENTORY, "MBR_WITHDRAWAL_BATCH", MemberWithdrawalBatchService.CHECK_RULES, "PRD_DAILY_CHECK", ProductDisplayBatchService.RULES,
                "SYS_CODE_DAILY_CHECK", CodeDailyCheckService.RULES, "SYS_DAILY_CHECK", SystemDailyCheckService.RULES);
        code.forEach((job, rules) -> assertThat(BatchTools.RULES.get(job)).as(job).containsExactlyInAnyOrderElementsOf(rules));
    }

    @Test
    @DisplayName("규칙을 검사하지 않는 작업은 전과 같은 안내")
    void otherJob() {
        assertThat(note(run("PRD_PRICE_APPLY", "SUCCEEDED", "{\"md_alerts\": []}"))).isEqualTo("규칙을 검사하는 작업이 아니거나 검사 결과가 남지 않았다.");
    }
}
