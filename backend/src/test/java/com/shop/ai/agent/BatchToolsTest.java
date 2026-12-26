package com.shop.ai.agent;

import com.shop.batch.SumChecks;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.batch.admin.BatchAdminService;
import com.shop.batch.admin.BatchViews.JobView;
import com.shop.batch.admin.BatchViews.RunPage;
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
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 매일 검증 해설의 batch_run: 결과를 빠뜨리거나 돌지 않은 것을 통과로 보이지 않는다 (STB-58, IM-1091). DB 없음 */
class BatchToolsTest {

    /** 사은품 대사까지 포함한 현재 재고 대사 결과의 모양 */
    private static final String RECONS = """
            "recons": [{"new": 1, "type": "INTERNAL_RECONCILIATION_COMMITMENT", "runId": 10, "compared": 4964, "differences": 1},
                       {"new": 0, "type": "INTERNAL_RECONCILIATION_INBOUND_PLAN", "runId": 11, "compared": 2, "differences": 0},
                       {"new": 0, "type": "INTERNAL_RECONCILIATION_TRANSFER", "runId": 12, "compared": 2, "differences": 0},
                       {"new": 0, "type": "INTERNAL_RECONCILIATION_FREEBIE", "runId": 13, "compared": 1, "differences": 0}]""";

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

    /** 실행 이력 도구. runs의 순서대로 돌려준다 */
    private static Rows history(Map<String, Object> args, RunView... runs) {
        BatchAdminService batches = mock(BatchAdminService.class);
        when(batches.runsWithResult(any(), any(), any(), any(), any(), any(), any(), anyBoolean())).thenAnswer(i -> {
            assertThat(i.<Collection<String>>getArgument(6)).isEqualTo(BatchTools.CHECK_JOBS);
            if (i.<Collection<String>>getArgument(1) instanceof Collection<?> asked && asked.contains("SUCCEEDED") && asked.size() > 1) {   // 오늘 돈 검사 작업을 묻는 조회
                assertThat(i.<Object>getArgument(2)).isEqualTo(i.<Object>getArgument(3)).isEqualTo(java.time.LocalDate.now());
                assertThat(asked.contains("SKIPPED")).isFalse();
                assertThat(i.<Boolean>getArgument(7)).isTrue();
                List<RunView> started = java.util.Arrays.stream(runs).filter(x -> asked.contains(x.batchRunStatusCd) && BatchTools.CHECK_JOBS.contains(x.jobCd)).toList();
                return new RunPage(1, 100, started.size(), started);
            }
            Object s = args.get("status");
            assertThat(i.<Object>getArgument(1)).isEqualTo(s == null ? null : s.equals("PROBLEM") ? Set.of("PARTIALLY_FAILED", "FAILED", "ABORTED") : Set.of(s));
            assertThat(i.<Boolean>getArgument(7)).isEqualTo(args.containsKey("checksOnly"));
            return new RunPage(1, 20, runs.length, List.of(runs));
        });
        CodeCache codes = mock(CodeCache.class);
        return new BatchTools(batches, mock(StockExceptionService.class), AiCatalog.guides(), codes, Clock.systemDefaultZone()).all().get(1).query()
                .run(new Call(new AiSubject.Admin(1, 1), args, null, null));
    }

    private static RunView view(String job, String status, String json) {
        RunView r = new RunView();
        r.batchRunId = 15L;
        r.jobCd = job;
        r.batchRunStatusCd = status;
        r.resultSummaryJson = json;
        return r;
    }

    private static String note(Rows r) { return r.conditions().get("note").toString(); }

    @Test
    @DisplayName("재고 대사가 찾은 차이와 새 감시 신호가 규칙 위반과 함께 나온다. 차이가 없는 대사는 줄이 없다")
    void reconciliation() {
        Rows r = run("INV_RECON", "SUCCEEDED", "{" + checks(INVENTORY) + ", " + RECONS + ", \"signals\": [{\"new\": 2, \"type\": \"OVERDUE_INBOUND_PLAN\"}]}");
        assertThat(r.rows()).extracting(x -> x.get("ruleCd") + "=" + x.get("count")).containsExactly("INTERNAL_RECONCILIATION_COMMITMENT=1", "OVERDUE_INBOUND_PLAN=2");
        assertThat(r.rows()).allSatisfy(x -> assertThat(x).containsEntry("screen", "STOCK_EXCEPTIONS").doesNotContainEntry("meaning", BatchTools.NO_MEANING));
        assertThat(note(r)).contains("재고 대사 4종을 비교해 차이 1건, 그 가운데 새로 찾은 것 1건").doesNotContain("돌지 않았다");
        assertThat(r.summary()).containsEntry("checkedRuleCnt", INVENTORY.size());
    }

    @Test
    @DisplayName("판정은 서버가 낸다 (AI-213): 위반 확인, 미검증, 정상을 구분하고 도는 중이나 건너뜀, 검사하지 않는 작업은 판정하지 않는다. 할 일은 사람이 적어 둔 글이다")
    void verdict() {
        String clean = "{" + checks(INVENTORY) + ", \"recons\": [{\"new\": 0, \"type\": \"INTERNAL_RECONCILIATION_COMMITMENT\", \"compared\": 5, \"differences\": 0}, {\"new\": 0, \"type\": \"INTERNAL_RECONCILIATION_INBOUND_PLAN\","
                + " \"compared\": 2, \"differences\": 0}, {\"new\": 0, \"type\": \"INTERNAL_RECONCILIATION_TRANSFER\", \"compared\": 2, \"differences\": 0}, {\"new\": 0, \"type\": \"INTERNAL_RECONCILIATION_FREEBIE\", \"compared\": 1, \"differences\": 0}]}";
        assertThat(run("INV_RECON", "SUCCEEDED", clean).summary()).containsEntry("verdict", "정상");
        Rows bad = run("INV_RECON", "SUCCEEDED", "{" + checks(INVENTORY) + ", " + RECONS + "}");
        assertThat(bad.summary()).containsEntry("verdict", "위반 확인");
        assertThat(bad.rows()).allSatisfy(x -> assertThat(x.get("todo").toString()).isEqualTo(AiCatalog.guides().get(x.get("ruleCd").toString()).todo()).isNotBlank());
        assertThat(run("INV_RECON", "SUCCEEDED", "{" + checks(INVENTORY) + "}").summary()).containsEntry("verdict", "위반은 찾지 못했으나 미검증 있음");
        assertThat(run("ORD_DAILY_CHECK", "FAILED", "{\"checks\": [{\"rule\": \"REMOTE_AREA_FEE\", \"status\": \"FAILED\", \"violations\": 2}]}").summary()).containsEntry("verdict", "위반 확인, 미검증도 있음");
        assertThat(run("SOME_JOB", "SUCCEEDED", "{\"checks\": [{\"rule\": \"X\", \"status\": \"UNVERIFIED\"}]}").summary()).containsEntry("verdict", "위반은 찾지 못했으나 미검증 있음");
        for (String s : List.of("RUNNING", "SKIPPED")) assertThat(run("INV_RECON", s, clean).summary()).as(s).containsEntry("verdict", null);
        assertThat(run("ORD_AUTO_PURCHASE_CONFIRM", "SUCCEEDED", null).summary()).containsEntry("verdict", null);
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
        assertThat(note(run("INV_RECON", "SUCCEEDED", "{" + checks(INVENTORY) + "}"))).isEqualTo("rows에는 위반이 있는 규칙만 있다. 재고 대사 4종은 이 실행에서 돌지 않았다. 차이가 없는 것이 아니다.");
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
        assertThat(note(run("INV_RECON", "ABORTED", "{" + checks(INVENTORY) + one + "}"))).contains("재고 대사 1종을 비교해", "재고 대사 3종은 이 실행에서 돌지 않았다");
        InventoryReconService service = new InventoryReconService(null, null, null, mock(ReconMapper.class), null, null, null, mock(PlatformTransactionManager.class));
        List<?> specs = (List<?>) ReflectionTestUtils.getField(service, "specs");
        assertThat(specs).extracting(x -> (Object) ReflectionTestUtils.invokeMethod(x, "typeCd")).containsExactlyInAnyOrderElementsOf(BatchTools.RECON_TYPES);
    }

    @Test
    @DisplayName("실행 이력: 성공한 실행이라도 위반이 나온 검사와 확인하지 못한 검사의 수를 준다. 검사하지 않는 작업, 건너뛴 실행, 도는 실행은 비운다 (STB-61, IM-1092)")
    void historyShowsViolations() {
        int all = INVENTORY.size();
        Rows r = history(Map.of(), view("INV_RECON", "SUCCEEDED", "{" + checks(INVENTORY) + ", " + RECONS + "}"),
                view("SYS_DAILY_CHECK", "SUCCEEDED", "{" + checks(SystemDailyCheckService.RULES) + "}"),
                view("INV_RECON", "FAILED", "{" + checks(INVENTORY.subList(0, 2)) + "}"),
                view("INV_RECON", "SKIPPED", null), view("INV_RECON", "RUNNING", null), view("PRD_PRICE_APPLY", "SUCCEEDED", null));
        assertThat(r.rows()).extracting(x -> x.get("violatedCnt") + "/" + x.get("unverifiedCnt")).containsExactly("1/0", "0/0", "0/" + (all - 2 + BatchTools.RECON_TYPES.size()), "null/null", "null/null", "null/null");
        assertThat(note(r)).contains("검사를 통과했다는 뜻이 아니다");
        assertThat(history(Map.of("checksOnly", "Y")).conditions()).containsEntry("checksOnly", "매일 검증과 재고 대사만");
        assertThat(history(Map.of("status", "PROBLEM")).conditions()).containsEntry("status", "일부 실패, 실패, 중단");
        assertThat(history(Map.of("status", "FAILED")).rows()).isEmpty();
        assertThat(BatchTools.CHECK_JOBS).containsExactlyInAnyOrder("ORD_DAILY_CHECK", "PAY_DAILY_CHECK", "DLV_DAILY_CHECK", "INV_RECON", "MBR_WITHDRAWAL_BATCH", "PRD_DAILY_CHECK", "SYS_CODE_DAILY_CHECK", "SYS_DAILY_CHECK");
    }

    @Test
    @DisplayName("실행 이력: 오늘 돌지 않은 검사 작업의 이름을 알린다. 건너뛴 것은 돈 것이 아니고, 모두 돌았거나 검사하지 않는 작업을 물으면 알리지 않는다")
    void historyShowsNotStarted() {
        String one = note(history(Map.of("checksOnly", "Y"), view("INV_RECON", "SUCCEEDED", "{}"), view("SYS_DAILY_CHECK", "SKIPPED", null)));
        assertThat(one).contains("오늘 아직 돌지 않은 검사 작업: ", "SYS_DAILY_CHECK", "PAY_DAILY_CHECK", "통과한 것이 아니다").doesNotContain("INV_RECON");
        assertThat(note(history(Map.of(), BatchTools.CHECK_JOBS.stream().map(j -> view(j, "FAILED", "{}")).toArray(RunView[]::new)))).doesNotContain("돌지 않은 검사 작업");
        assertThat(note(history(Map.of("jobCd", "PAY_DAILY_CHECK")))).contains("검사 작업: PAY_DAILY_CHECK(등록된 작업이 없음). 통과한");
        assertThat(note(history(Map.of("jobCd", "PRD_PRICE_APPLY")))).doesNotContain("돌지 않은 검사 작업");
    }

    /** late면 감시 기준으로 늦은 작업 */
    private static JobView job(String cd, String schedule, boolean late, String lastStatus, LocalDateTime lastStartedAt) {
        JobView j = new JobView();
        j.jobCd = cd;
        j.jobNm = "이름 " + cd;
        j.useYn = "Y";
        j.scheduleDesc = schedule;
        j.jobDesc = late ? "늦음" : null;
        if (lastStatus != null) {
            j.lastRun = view(cd, lastStatus, null);
            j.lastRun.startedAt = lastStartedAt;
        }
        return j;
    }

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 24, 9, 0), YESTERDAY = LocalDateTime.of(2026, 12, 23, 5, 30);

    /** 오늘 09:00에 돈 작업이 하나도 없을 때, 물은 작업의 안내 */
    private static String notStarted(String jobCd, JobView... jobs) {
        BatchAdminService batches = mock(BatchAdminService.class);
        when(batches.jobs()).thenReturn(List.of(jobs));
        when(batches.overdue(any())).thenAnswer(i -> i.<JobView>getArgument(0).jobDesc != null);   // 늦었는지의 계산은 BatchOverdueTest
        when(batches.checkLine()).thenReturn(LINE);
        when(batches.runsWithResult(any(), any(), any(), any(), any(), any(), any(), anyBoolean())).thenReturn(new RunPage(1, 20, 0, List.of()));
        return note(new BatchTools(batches, mock(StockExceptionService.class), AiCatalog.guides(), mock(CodeCache.class), Clock.fixed(NOW.atZone(java.time.ZoneId.systemDefault()).toInstant(), java.time.ZoneId.systemDefault())).all().get(1).query()
                .run(new Call(new AiSubject.Admin(1, 1), Map.of("jobCd", jobCd), null, null)));
    }

    /** 검증 전용 줄에서 도는 작업. 회원 탈퇴 확정은 여기 없다 */
    private static final Set<String> LINE = Set.of("ORD_DAILY_CHECK", "PAY_DAILY_CHECK", "DLV_DAILY_CHECK", "INV_RECON", "PRD_DAILY_CHECK", "SYS_CODE_DAILY_CHECK", "SYS_DAILY_CHECK");

    @Test
    @DisplayName("오늘 돌지 않은 검사 작업의 까닭: 늦음, 정해진 때 전, 정해진 때가 지남, 사용 중지, 기록 없음, 건너뛰기만 함. 정해진 때와 마지막 시작, 지금 시각도 준다 (IM-1093)")
    void notStartedReasons() {
        String pay = "PAY_DAILY_CHECK";
        assertThat(notStarted(pay, job(pay, "매일 05:30", true, "SUCCEEDED", YESTERDAY))).contains("이름 PAY_DAILY_CHECK(늦음, 정해진 때 매일 05:30, 마지막 시작 2026-12-23T05:30", "지금은 2026-12-24T09:00");
        assertThat(notStarted(pay, job(pay, "매일 09:01", false, "SUCCEEDED", YESTERDAY))).contains("(오늘 정해진 때 전, 정해진 때 매일 09:01");
        // 어제 낮에 손으로 다시 돌린 작업: 감시 기준으로는 늦지 않아도 새벽 실행이 빠졌다
        assertThat(notStarted(pay, job(pay, "매일 05:30", false, "SUCCEEDED", LocalDateTime.of(2026, 12, 23, 14, 0)))).contains("(오늘 정해진 때가 지났는데 돌지 않음. 감시 기준으로는 아직 늦지 않음,");
        assertThat(notStarted(pay, job(pay, "1시간마다", false, "SUCCEEDED", YESTERDAY))).contains("(감시 기준으로는 아직 늦지 않음,");
        JobView stopped = job(pay, "매일 05:30", true, "SUCCEEDED", YESTERDAY);
        stopped.useYn = "N";
        assertThat(notStarted(pay, stopped)).contains("(사용 중지,");
        assertThat(notStarted(pay, job(pay, "매일 05:30", false, null, null))).contains("(실행 기록이 없음, 정해진 때 매일 05:30, 마지막 시작 없음)");
        assertThat(notStarted(pay, job(pay, "매일 05:30", false, "SKIPPED", NOW.minusHours(3)))).contains("(오늘은 건너뛰기만 함,");
        assertThat(notStarted(pay)).contains("PAY_DAILY_CHECK(등록된 작업이 없음)");
    }

    @Test
    @DisplayName("검증 전용 줄의 작업끼리만 기다린다고 본다. 회원 탈퇴 확정은 기다리지도, 기다리게 하지도 않는다 (감시와 같음)")
    void waitingOnlyInCheckLine() {
        String waiting = "다른 검사가 도는 중", withdrawal = "MBR_WITHDRAWAL_BATCH";
        JobView pay = job("PAY_DAILY_CHECK", "매일 05:30", true, "SUCCEEDED", YESTERDAY), late = job(withdrawal, "매일 03:00", true, "SUCCEEDED", YESTERDAY);
        JobView recon = job("INV_RECON", "매일 01:00", false, "RUNNING", NOW), withdrawing = job(withdrawal, "매일 03:00", false, "RUNNING", NOW);
        assertThat(notStarted("PAY_DAILY_CHECK", pay, recon)).contains(waiting).doesNotContain("(늦음");
        assertThat(notStarted("PAY_DAILY_CHECK", job("PAY_DAILY_CHECK", "매일 05:30", false, "SUCCEEDED", YESTERDAY), recon)).contains(waiting);
        assertThat(notStarted("PAY_DAILY_CHECK", job("PAY_DAILY_CHECK", "매일 09:30", false, "SUCCEEDED", YESTERDAY), recon)).contains("(오늘 정해진 때 전").doesNotContain(waiting);
        assertThat(notStarted(withdrawal, late, recon)).contains("(늦음").doesNotContain(waiting);
        assertThat(notStarted("PAY_DAILY_CHECK", pay, withdrawing)).contains("(늦음").doesNotContain(waiting);
        assertThat(BatchTools.CHECK_JOBS).containsAll(LINE);
    }

    @Test
    @DisplayName("끝까지 확인했는지는 무결성 관제와 같은 판정을 쓴다: 상태가 미검증이거나, 읽지 못한 구간이 있거나, 위반 수가 없으면 확인하지 못한 것이다")
    void sameJudgementAsIntegrity() {
        String some = "{\"checks\": [{\"rule\": \"REMOTE_AREA_FEE\", \"violations\": 0}, {\"rule\": \"A\", \"status\": \"PASSED\", \"violations\": 0}, {\"rule\": \"B\", \"status\": \"VIOLATED\", \"violations\": 2},"
                + " {\"rule\": \"C\", \"status\": \"UNVERIFIED\"}, {\"rule\": \"D\", \"violations\": 0, \"rowsSeen\": 5, \"rowsTotal\": 9}, {\"rule\": \"E\", \"violations\": 0, \"failedSlices\": \"2\"}]}";
        Rows r = run("ORD_DAILY_CHECK", "SUCCEEDED", some);
        assertThat(r.summary()).containsEntry("checkedRuleCnt", 3);
        assertThat(r.rows()).extracting(x -> x.get("ruleCd") + "=" + x.get("count")).containsExactly("B=2");
        int expected = OrderDailyCheckService.RULES.size() + OrderDailyCheckService.COMPUTED_RULES.size() + SumChecks.ORDER.size();
        assertThat(note(r)).contains("규칙 " + expected + "개 가운데 " + (expected - 1) + "개는 이 실행에서 확인하지 못했다");
    }

    @Test
    @DisplayName("작업마다 돌아야 하는 규칙이 코드의 규칙 목록과 같다. 다르면 돌지 않은 수를 잘못 말한다")
    void rulesByJob() {
        Map<String, List<String>> code = Map.of("ORD_DAILY_CHECK", all(Stream.concat(OrderDailyCheckService.RULES.stream(), OrderDailyCheckService.COMPUTED_RULES.stream()).toList(), SumChecks.ORDER), "PAY_DAILY_CHECK", all(PaymentDailyCheckService.RULES, SumChecks.PAYMENT), "DLV_DAILY_CHECK", DeliveryDailyCheckService.RULES,
                "INV_RECON", INVENTORY, "MBR_WITHDRAWAL_BATCH", MemberWithdrawalBatchService.CHECK_RULES, "PRD_DAILY_CHECK", ProductDisplayBatchService.RULES,
                "SYS_CODE_DAILY_CHECK", CodeDailyCheckService.RULES, "SYS_DAILY_CHECK", SystemDailyCheckService.RULES);
        code.forEach((job, rules) -> assertThat(BatchTools.RULES.get(job)).as(job).containsExactlyInAnyOrderElementsOf(rules));
    }

    @Test
    @DisplayName("오류 요약의 내부 번호는 짧아도 가린다. 무엇이 실패했는지와 건수, 시각은 남는다 (대기-20)")
    void errorSummaryHidesIds() {
        assertThat(BatchTools.safe("실패 2건: ORDER:17 BusinessException, CONSENT_MEMBER:3 IllegalState")).isEqualTo("실패 2건: ORDER:# BusinessException, CONSENT_MEMBER:# IllegalState");
        assertThat(BatchTools.safe("실패 1건: PAYMENT:20261213-3792MA001 응답 없음")).doesNotContain("3792MA");
        assertThat(BatchTools.safe("12건 가운데 3건, 05:30 시작")).isEqualTo("12건 가운데 3건, 05:30 시작");
    }

    @Test
    @DisplayName("규칙을 검사하지 않는 작업은 전과 같은 안내")
    void otherJob() {
        assertThat(note(run("PRD_PRICE_APPLY", "SUCCEEDED", "{\"md_alerts\": []}"))).isEqualTo("규칙을 검사하는 작업이 아니거나 검사 결과가 남지 않았다.");
    }
}
