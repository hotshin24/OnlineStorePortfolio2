package com.shop.ops;

import com.shop.batch.BatchPolicy;
import com.shop.ops.IntegrityService.Guide;
import com.shop.ops.IntegrityService.Known;
import com.shop.ops.IntegrityService.Rule;
import com.shop.ops.IntegrityService.Status;
import com.shop.ops.IntegrityService.Why;
import com.shop.ops.OpsMapper.CheckJob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 정상, 정상 예외, 결함, 미검증 가르기 (구현 IM-1055). DB 없이 돈다 */
class IntegrityServiceTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 24, 12, 0);
    static final String JOB = "ORD_DAILY_CHECK";

    IntegrityService service;

    @BeforeEach
    void setUp() {
        BatchPolicy policy = mock(BatchPolicy.class);
        when(policy.monitor()).thenReturn(new BatchPolicy.Monitor(3, Duration.ofMinutes(10), Duration.ofHours(1)));
        service = new IntegrityService(null, null, policy, Clock.fixed(NOW.atZone(KST).toInstant(), KST),
                List.of(new Guide(JOB, "A", "뜻", "ORDERS", "할 일"), new Guide(JOB, "B", "뜻", "-", "할 일")),
                List.of(new Known(JOB, "A", 2, "까닭", "근거", LocalDate.of(2026, 12, 24)), new Known(JOB, "B", 5, "까닭", "근거", LocalDate.of(2026, 12, 23))),
                List.of(new IntegrityService.Missing("PAYMENT", "SUM", "합계가 같음")));
    }

    private static CheckJob job(String status, LocalDateTime startedAt, String checks) {
        CheckJob j = new CheckJob();
        j.jobCd = JOB;
        j.useYn = "Y";
        j.expectedIntervalMinuteCnt = 1440;
        j.batchRunId = 1L;
        j.batchRunStatusCd = status;
        j.startedAt = startedAt;
        j.endedAt = startedAt.plusMinutes(1);
        j.checksJson = checks;
        return j;
    }

    private Rule rule(CheckJob j, String cd) { return service.rules(List.of(j)).stream().filter(r -> r.ruleCd().equals(cd)).findFirst().orElseThrow(); }

    @Test
    @DisplayName("0건이면 정상. 결과가 없는 규칙, 한 번도 안 돈 작업, 실패한 실행, 오래된 0건은 모두 미검증이고 정상이 아니다")
    void unverifiedIsNotNormal() {
        LocalDateTime today = NOW.minusHours(6);
        assertThat(rule(job("SUCCEEDED", today, "[{\"rule\":\"A\",\"violations\":0},{\"rule\":\"B\",\"violations\":0}]"), "A").status()).isEqualTo(Status.NORMAL);
        Rule missing = rule(job("PARTIALLY_FAILED", today, "[{\"rule\":\"A\",\"violations\":0}]"), "B");
        assertThat(missing.status()).isEqualTo(Status.UNVERIFIED);
        assertThat(missing.why()).as("일부 실패한 실행에 결과가 없으면 실패").isEqualTo(Why.RUN_FAILED);
        assertThat(rule(job("SUCCEEDED", today, "[{\"rule\":\"A\",\"violations\":0}]"), "B").why()).isEqualTo(Why.RULE_NOT_RUN);
        assertThat(missing.violations()).isNull();
        assertThat(rule(job("FAILED", today, null), "A").why()).isEqualTo(Why.RUN_FAILED);
        CheckJob never = job(null, today, null);
        never.batchRunId = null;
        never.startedAt = null;
        assertThat(rule(never, "A").why()).isEqualTo(Why.NEVER_RUN);
        assertThat(service.rules(List.of())).allMatch(r -> r.status() == Status.UNVERIFIED);
    }

    @Test
    @DisplayName("하루 간격 + 여유 10분까지는 정상, 지나면 미검증. 오래된 결과라도 위반은 결함으로 남는다")
    void outdated() {
        String zero = "[{\"rule\":\"A\",\"violations\":0},{\"rule\":\"B\",\"violations\":9}]";
        assertThat(rule(job("SUCCEEDED", NOW.minusDays(1).minusMinutes(10), zero), "A").status()).isEqualTo(Status.NORMAL);
        CheckJob old = job("SUCCEEDED", NOW.minusDays(1).minusMinutes(11), zero);
        assertThat(rule(old, "A").why()).isEqualTo(Why.OUTDATED);
        assertThat(rule(old, "B").status()).isEqualTo(Status.DEFECT);
    }

    @Test
    @DisplayName("실패한 날에는 앞선 성공 결과와 그때를 함께 보이되 통과로 세지 않고, 앞선 위반은 결함으로 남는다")
    void failedKeepsLastSuccess() {
        LocalDateTime today = NOW.minusHours(6), before = NOW.minusHours(30);
        CheckJob j = job("FAILED", today, null);
        j.successStartedAt = before;
        j.successEndedAt = before.plusMinutes(1);
        j.successChecksJson = "[{\"rule\":\"A\",\"violations\":0},{\"rule\":\"B\",\"violations\":9}]";
        Rule a = rule(j, "A"), b = rule(j, "B");
        assertThat(a.status()).isEqualTo(Status.UNVERIFIED);
        assertThat(a.why()).isEqualTo(Why.RUN_FAILED);
        assertThat(a.violations()).isZero();
        assertThat(a.checkedAt()).isEqualTo(before.plusMinutes(1));
        assertThat(b.status()).isEqualTo(Status.DEFECT);
        assertThat(b.why()).isEqualTo(Why.RUN_FAILED);
        assertThat(IntegrityService.domains(service.rules(List.of(j)), 0).getFirst()).containsEntry("failedCnt", 1L).containsEntry("defectCnt", 1L).containsEntry("normalCnt", 0L).containsEntry("unverifiedCnt", 1L);
        j.batchRunStatusCd = "PARTIALLY_FAILED";
        j.checksJson = "[{\"rule\":\"A\",\"violations\":0}]";
        assertThat(rule(j, "A").status()).as("일부 실패한 실행이라도 이 규칙의 새 결과가 있으면 그것을 쓴다").isEqualTo(Status.NORMAL);
    }

    @Test
    @DisplayName("다 보지 못한 규칙은 0건이어도 통과가 아니고, 위반이 있으면 위반으로 남는다. 대조하지 못한 수는 따로 준다")
    void extent() {
        LocalDateTime today = NOW.minusHours(6);
        String full = "\"baseAt\":\"2026-12-24T05:00:00\",\"slices\":4,\"failedSlices\":[],\"rowsSeen\":10,\"rowsTotal\":10";
        Rule ok = rule(job("SUCCEEDED", today, "[{\"rule\":\"A\",\"violations\":0,\"status\":\"PASSED\",\"notCompared\":3," + full + "}]"), "A");
        assertThat(ok.status()).isEqualTo(Status.NORMAL);
        assertThat(ok.extent().notCompared()).isEqualTo(3);
        assertThat(ok.extent().failedSlices()).isNull();
        for (String cut : List.of(full.replace("[]", "[\"1~100\",\"200~300\"]"), full.replace("\"rowsSeen\":10", "\"rowsSeen\":9"), full + ",\"status\":\"UNVERIFIED\"")) {
            Rule r = rule(job("SUCCEEDED", today, "[{\"rule\":\"A\",\"violations\":0," + cut + "}]"), "A");
            assertThat(r.status()).as(cut).isEqualTo(Status.UNVERIFIED);
            assertThat(r.why()).isEqualTo(Why.INCOMPLETE);
            Rule bad = rule(job("SUCCEEDED", today, "[{\"rule\":\"B\",\"violations\":1," + cut + "}]"), "B");
            assertThat(bad.status()).isEqualTo(Status.DEFECT);
            assertThat(bad.why()).isEqualTo(Why.INCOMPLETE);
        }
        assertThat(rule(job("SUCCEEDED", today, "[{\"rule\":\"B\",\"violations\":0}]"), "B").extent()).isNull();
    }

    @Test
    @DisplayName("확인해 둔 건수와 기한 안이면 정상 예외, 건수가 늘거나 기한이 지나면 결함")
    void known() {
        LocalDateTime today = NOW.minusHours(6);
        Rule ok = rule(job("SUCCEEDED", today, "[{\"rule\":\"A\",\"violations\":2}]"), "A");
        assertThat(ok.status()).isEqualTo(Status.KNOWN_EXCEPTION);
        assertThat(ok.knownReason()).isEqualTo("까닭");
        assertThat(rule(job("SUCCEEDED", today, "[{\"rule\":\"A\",\"violations\":3}]"), "A").status()).isEqualTo(Status.DEFECT);
        assertThat(rule(job("SUCCEEDED", today, "[{\"rule\":\"B\",\"violations\":1}]"), "B").status()).isEqualTo(Status.DEFECT);
    }

    @Test
    @DisplayName("모르는 모양의 결과는 하나도 통과가 아니다 (5번 세션 D33)")
    void unknownShapeIsNotNormal() {
        for (String x : List.of("", ",\"violations\":null", ",\"violations\":\"3\"", ",\"violations\":-1", ",\"status\":\"VIOLATED\"", ",\"status\":\"VIOLATED\",\"violations\":0", ",\"status\":\"ABORTED\",\"violations\":0", ",\"status\":null,\"violations\":0",
                ",\"violations\":0,\"rowsTotal\":100", ",\"violations\":0,\"rowsSeen\":100", ",\"status\":\"PASSED\",\"violations\":0,\"rowsSeen\":0,\"rowsTotal\":0,\"notCompared\":50", ",\"status\":\"UNVERIFIED\",\"violations\":0,\"rowsSeen\":50,\"rowsTotal\":50,\"notCompared\":50",
                ",\"violations\":0,\"rowsSeen\":50,\"rowsTotal\":50,\"notCompared\":3")) {
            Rule r = rule(job("SUCCEEDED", NOW.minusHours(6), "[{\"rule\":\"A\"" + x + "}]"), "A");
            assertThat(r.status()).as(x).isEqualTo(Status.UNVERIFIED);
            assertThat(r.why()).as(x).isEqualTo(Why.INCOMPLETE);
        }
    }

    @Test
    @DisplayName("대조하지 못한 수가 본 행 수보다 커도, 검사가 통과라고 했으면 통과다 (단위가 다를 수 있음: 반품은 SKU와 주문 상품)")
    void notComparedHasItsOwnUnit() {
        Rule r = rule(job("SUCCEEDED", NOW.minusHours(6), "[{\"rule\":\"A\",\"status\":\"PASSED\",\"violations\":0,\"rowsSeen\":50,\"rowsTotal\":50,\"notCompared\":900}]"), "A");
        assertThat(r.status()).isEqualTo(Status.NORMAL);
        assertThat(r.extent().notCompared()).isEqualTo(900);
    }

    @Test
    @DisplayName("이번에 끝까지 보지 못한 줄이 앞선 성공의 결과를 지우지 않는다. 이번에 찾은 위반이 있으면 그것을 쓴다")
    void incompleteKeepsPrevious() {
        CheckJob j = job("PARTIALLY_FAILED", NOW.minusHours(6), "[{\"rule\":\"A\",\"status\":\"UNVERIFIED\",\"violations\":0,\"failedSlices\":[\"1~9\"]},{\"rule\":\"B\",\"status\":\"UNVERIFIED\",\"violations\":4}]");
        j.successStartedAt = NOW.minusHours(30);
        j.successEndedAt = NOW.minusHours(29);
        j.successChecksJson = "[{\"rule\":\"A\",\"status\":\"PASSED\",\"violations\":0},{\"rule\":\"B\",\"status\":\"PASSED\",\"violations\":0}]";
        Rule a = rule(j, "A"), b = rule(j, "B");
        assertThat(a.status()).isEqualTo(Status.UNVERIFIED);
        assertThat(a.why()).isEqualTo(Why.INCOMPLETE);
        assertThat(a.previous()).isTrue();
        assertThat(a.checkedAt()).isEqualTo(j.successEndedAt);
        assertThat(a.extent().failedSlices()).isEqualTo("1~9");
        assertThat(b.status()).isEqualTo(Status.DEFECT);
        assertThat(b.violations()).isEqualTo(4);
        assertThat(b.previous()).isFalse();
        j.successChecksJson = "[{\"rule\":\"A\",\"violations\":2}]";
        assertThat(rule(j, "A").status()).as("앞선 위반은 이번에 다시 보지 못했으면 남는다").isIn(Status.DEFECT, Status.KNOWN_EXCEPTION);
    }

    @Test
    @DisplayName("재고 대사가 실패했거나 오래됐거나 없으면 규칙이 모두 0건이어도 재고는 정상이 아니다 (5번 세션 D32)")
    void reconNotDone() {
        CheckJob j = job("SUCCEEDED", NOW.minusHours(6), "[{\"rule\":\"X\",\"violations\":0}]");
        j.jobCd = "INV_RECON";
        List<Map<String, Object>> done = IntegrityService.RECONS.stream().map(c -> recon(c, "COMPLETED", NOW.minusHours(6), 10, 0)).toList();
        assertThat(stock(j, done)).containsEntry("status", Status.NORMAL).containsEntry("reconUnverifiedCnt", 0L);
        for (Map<String, Object> bad : List.of(recon(IntegrityService.RECONS.getFirst(), "FAILED", NOW.minusHours(6), 0, 0), recon(IntegrityService.RECONS.getFirst(), "COMPLETED", NOW.minusDays(2), 10, 0), recon(IntegrityService.RECONS.getFirst(), "COMPLETED", NOW.minusHours(6), 0, 5)))
            assertThat(stock(j, List.of(bad, done.get(1), done.get(2)))).as(bad.toString()).containsEntry("status", Status.UNVERIFIED).containsEntry("reconUnverifiedCnt", 1L).containsEntry("normalCnt", 1L);
        assertThat(stock(j, List.of())).containsEntry("status", Status.UNVERIFIED).containsEntry("reconUnverifiedCnt", 3L);
        j.batchRunStatusCd = "PARTIALLY_FAILED";
        assertThat(stock(j, done)).as("규칙과 대사는 끝났고 창고 이동 신호만 실패").containsEntry("status", Status.UNVERIFIED).containsEntry("jobFailed", true).containsEntry("reconUnverifiedCnt", 0L);
    }

    private static Map<String, Object> recon(String type, String status, LocalDateTime startedAt, long compared, long skipped) {
        return new java.util.HashMap<>(Map.of("typeCd", type, "status", status, "startedAt", startedAt, "comparedCnt", compared, "skippedCnt", skipped));
    }

    private Map<String, Object> stock(CheckJob j, List<Map<String, Object>> last) {
        return IntegrityService.domains(service.rules(List.of(j)), 0, service.recons(last, j).stream().filter(r -> r.get("why") != null).count(), !"SUCCEEDED".equals(j.batchRunStatusCd)).get(2);
    }

    @Test
    @DisplayName("위반 수가 상한에 닿았으면 정확한 수를 모르므로 정상 예외로 보지 않는다")
    void atLeast() {
        Rule r = rule(job("SUCCEEDED", NOW.minusHours(6), "[{\"rule\":\"A\",\"violations\":2,\"violationsAtLeast\":true}]"), "A");
        assertThat(r.status()).isEqualTo(Status.DEFECT);
        assertThat(r.extent().violationsAtLeast()).isTrue();
        assertThat(rule(job("SUCCEEDED", NOW.minusHours(6), "[{\"rule\":\"A\",\"violations\":2}]"), "A").status()).as("끝까지 봤으면 정상 예외").isEqualTo(Status.KNOWN_EXCEPTION);
        assertThat(rule(job("PARTIALLY_FAILED", NOW.minusHours(6), "[{\"rule\":\"A\",\"status\":\"UNVERIFIED\",\"violations\":2,\"failedSlices\":[\"1~9\"]}]"), "A").status()).as("못 본 곳에 더 있을 수 있다").isEqualTo(Status.DEFECT);
    }

    @Test
    @DisplayName("설명표에 없는 규칙도 나오고, 위반한 행의 키는 나오지 않는다. AI 규칙이 없으면 AI 도메인은 미검증")
    void newRuleAndKeys() {
        List<Rule> rules = service.rules(List.of(job("SUCCEEDED", NOW.minusHours(6), "[{\"rule\":\"NEW\",\"violations\":1,\"rows\":[\"20261209-EC9BUU\"]}]")));
        assertThat(rules).anyMatch(r -> r.ruleCd().equals("NEW") && r.status() == Status.DEFECT && r.meaning() == null);
        List<Map<String, Object>> domains = IntegrityService.domains(rules, 0);
        assertThat(domains.toString()).doesNotContain("EC9BUU");
        assertThat(domains).anySatisfy(d -> {
            assertThat(d.get("domain")).isEqualTo("AI");
            assertThat(d.get("status")).isEqualTo(Status.UNVERIFIED);
            assertThat(d.get("why")).isEqualTo(Why.NO_RULE);
        });
        assertThat(domains.getFirst().get("status")).isEqualTo(Status.DEFECT);
    }

    @Test
    @DisplayName("아직 만들지 않은 규칙이 있으면 나머지가 모두 0건이어도 그 도메인은 정상이 아니다. 배치 결과에 같은 이름이 생기면 그 결과를 쓴다")
    void notBuilt() {
        CheckJob pay = job("SUCCEEDED", NOW.minusHours(6), "[{\"rule\":\"X\",\"violations\":0}]");
        pay.jobCd = "PAY_DAILY_CHECK";
        Map<String, Object> before = IntegrityService.domains(service.rules(List.of(pay)), 0).get(1);
        assertThat(before).containsEntry("domain", "PAYMENT").containsEntry("status", Status.UNVERIFIED).containsEntry("normalCnt", 1L).containsEntry("unverifiedCnt", 0L).containsEntry("notBuiltCnt", 1L);
        pay.checksJson = "[{\"rule\":\"X\",\"violations\":0},{\"rule\":\"SUM\",\"violations\":0}]";
        assertThat(IntegrityService.domains(service.rules(List.of(pay)), 0).get(1)).containsEntry("status", Status.NORMAL).containsEntry("normalCnt", 2L).containsEntry("notBuiltCnt", 0L);
    }

    @Test
    @DisplayName("2~4차 규칙은 어느 도메인에도 세지 않고, 지금 규칙이나 만들 규칙과 이름이 겹치지 않는다")
    void planned() throws Exception {
        IntegrityService real = new IntegrityService(null, null, mock(BatchPolicy.class), Clock.system(KST));
        List<String> now = real.rules(List.of()).stream().map(Rule::ruleCd).toList();
        List<String> later = new String(getClass().getResourceAsStream("/ops/planned_rules.tsv").readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().skip(2).map(l -> l.split("\t")[1]).toList();
        assertThat(later).hasSize(25).doesNotHaveDuplicates().doesNotContainAnyElementsOf(now);
    }

    @Test
    @DisplayName("확인 중인 재고 예외가 있으면 재고 도메인은 결함이다")
    void openStockException() {
        Map<String, Object> stock = IntegrityService.domains(service.rules(List.of()), 3).get(2);
        assertThat(stock).containsEntry("domain", "STOCK").containsEntry("status", Status.DEFECT).containsEntry("openExceptionCnt", 3L);
    }

    @Test
    @DisplayName("실제 설명표와 정상 예외 파일을 읽는다. 규칙마다 뜻과 할 일이 있다")
    void files() {
        IntegrityService real = new IntegrityService(null, null, mock(BatchPolicy.class), Clock.system(KST));
        List<Rule> all = real.rules(List.of());
        assertThat(all.size()).isGreaterThanOrEqualTo(76);
        assertThat(all).allMatch(r -> !r.meaning().isBlank() && r.domain() != null && (r.why() == Why.NOT_BUILT || !r.todo().isBlank()));
        // 수를 고정하지 않는다: 규칙이 만들어지면 미구현에서 저절로 빠지고 도메인의 규칙으로 센다
        assertThat(all.stream().map(Rule::ruleCd)).contains("WAIVED_FEE_REFUND", "STOCK_LEDGER_SUM", "PAYMENT_CANCELED_SUM");
        assertThat(all).as("한 번도 돌지 않은 규칙은 하나도 통과가 아니다").allMatch(r -> r.status() == Status.UNVERIFIED && (r.why() == Why.NEVER_RUN || r.why() == Why.NOT_BUILT));
        Map<String, Object> ai = IntegrityService.domains(all, 0).getLast();
        assertThat(ai).containsEntry("domain", "AI").containsEntry("status", Status.UNVERIFIED).containsEntry("normalCnt", 0L);
        assertThat((Long) ai.get("unverifiedCnt")).isEqualTo(((List<?>) ai.get("rules")).size()).isPositive();
        assertThat(all.stream().map(Rule::domain).distinct()).allMatch(d -> List.of("ORDER", "PAYMENT", "STOCK", "DELIVERY", "PRODUCT", "MEMBER", "SYSTEM", "AI").contains(d));
    }
}
