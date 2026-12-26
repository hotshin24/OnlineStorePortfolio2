package com.shop.ai;

import com.shop.admin.service.AdminAuthorization;
import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.engine.AiRunAllowance;
import com.shop.ai.engine.AiRunAllowance.Caps;
import com.shop.ai.engine.AiRunAllowance.Prices;
import com.shop.ai.engine.AiRunExecutor;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.engine.AiRunLoop.Agent;
import com.shop.ai.engine.AiRunLoop.Timing;
import com.shop.ai.engine.AiRunLoop.End;
import com.shop.ai.engine.AiRunLoop.Failure;
import com.shop.ai.engine.AiRunLoop.Result;
import com.shop.ai.model.AiModelClient.Message;
import com.shop.ai.model.AiModelClient.Reply;
import com.shop.ai.model.AiModelClient.Stop;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.AiModelException;
import com.shop.ai.model.AiModelException.Kind;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.ai.tool.AiToolGate;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 실행 반복과 도구 관문 (AI-76 A, AI-77 B). 가짜 모델, DB 없음 */
class AiRunLoopTest {

    private static final AiSubject ME = new AiSubject.Admin(21, 900);
    private static final String A = "OPS";

    private static class NoTx extends AbstractPlatformTransactionManager {
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object t, TransactionDefinition d) {}
        @Override protected void doCommit(DefaultTransactionStatus s) {}
        @Override protected void doRollback(DefaultTransactionStatus s) {}
    }

    private final AiEngineLimits limits = new AiEngineLimits(new AiEngineLimits.Lane(4, 4), new AiEngineLimits.Lane(1, 1), 4, 2, Duration.ofMillis(300), Duration.ofSeconds(5), Duration.ofSeconds(5), false);
    private final AiCallPermits permits = new AiCallPermits(limits, new NoTx());
    private final AiRunExecutor executor = new AiRunExecutor(limits);
    private final AdminAuthorization authz = Mockito.mock(AdminAuthorization.class);
    private final AtomicBoolean alive = new AtomicBoolean(true);
    private final FakeAiModelClient model = new FakeAiModelClient();
    private final AiRunLoop loop = new AiRunLoop(model, permits, new AiToolGate(permits, authz, s -> alive.get(), java.time.Clock.systemDefaultZone()), executor);

    private final List<AiTool.Call> asked = Collections.synchronizedList(new ArrayList<>());
    private final List<Actor> actors = Collections.synchronizedList(new ArrayList<>());
    private final List<String> toolLog = new ArrayList<>(), modelLog = new ArrayList<>(), order = Collections.synchronizedList(new ArrayList<>());
    private final Map<Integer, Integer> toolOf = new java.util.HashMap<>();
    private final AiRunLoop.Recorder recorder = new AiRunLoop.Recorder() {
        @Override public void modelStarted(AiRunLoop.ModelStart m) {
            order.add("M" + m.seq() + "+");
            starts.add(m);
        }
        @Override public void modelEnded(AiRunLoop.ModelEnd m) {
            order.add("M" + m.seq() + "-");
            modelLog.add(m.seq() + "/" + starts.getLast().attempt() + (m.error() == null ? "" : " " + m.error()));
            charges.add(m.charge());
        }
        @Override public void toolStarted(int seq, int modelSeq, String callId, String tool) {
            order.add("T" + seq + "+" + tool);
            toolOf.put(seq, modelSeq);
        }
        @Override public void toolEnded(int seq, AiToolGate.Outcome o, int sentChars) {
            order.add("T" + seq + "-");
            toolLog.add(seq + "<" + toolOf.get(seq) + " " + o.tool() + " " + (o.ok() ? "OK" : o.denial()));
        }
    };

    /** 전화번호 칸을 일부러 돌려주는 재고 조회 */
    private final AiTool stock = new AiTool("stock", "재고", List.of(Param.number("days", "일수", false, 1, 30), Param.code("grade", "등급", false, Set.of("A", "B"))),
            "INV_STOCK", Scope.WAREHOUSE, true, Set.of("SKU_NO", "QTY"), 2, c -> {
        asked.add(c);
        actors.add(ActorContext.current());
        return new Rows(List.of(Map.of("SKU_NO", "S1", "QTY", 3, "PHONE", "010-1111-2222"), Map.of("SKU_NO", "S2", "QTY", 0), Map.of("SKU_NO", "S3", "QTY", 1)), 7);
    });
    private final AiTool broken = new AiTool("broken", "고장", List.of(), null, Scope.NONE, true, Set.of(), 1, c -> { throw new IllegalStateException("김주문 010-3333-4444"); });

    @AfterEach
    void close() { executor.close(); }

    /** 시험 한 번의 상한과 시간. 토큰·비용은 넉넉하게 */
    private record Budget(Caps caps, Timing timing) {}

    private static final Prices PRICES = new Prices(new BigDecimal("3"), new BigDecimal("15"), new BigDecimal("0.3"), new BigDecimal("3.75"));

    private static Caps caps(int models, int tools) { return new Caps(models, tools, 90_000, 8_000, 90_000, 500, new BigDecimal("1"), PRICES); }

    private static Timing timing(int retries, long totalMs) { return new Timing(retries, Duration.ofMillis(5), Duration.ofMillis(6), Duration.ofSeconds(9), Duration.ofMillis(totalMs)); }

    private static Budget budget(int models, int tools, int retries) { return new Budget(caps(models, tools), timing(retries, 5000)); }

    private final List<AiRunAllowance.Charge> charges = new ArrayList<>();
    private final List<AiRunLoop.ModelStart> starts = new ArrayList<>();
    private AiRunAllowance used;

    private Result ask(Budget b) { return ask(b, () -> false); }

    private Result ask(Budget b, java.util.function.BooleanSupplier canceled) { return ask(loop, b, canceled, recorder); }

    private Result ask(AiRunLoop on, Budget b, java.util.function.BooleanSupplier canceled, AiRunLoop.Recorder to) {
        used = new AiRunAllowance(b.caps());
        return ActorContext.callAs(ME.actor(), () -> on.run(new Agent(A, "fake", "도우미", List.of(stock, broken), b.timing(), com.shop.ai.model.AiModelClient.Options.DEFAULT, null, Map.of("QTY", "개")), used, ME, "재고 보여줘", canceled, to));
    }

    private void allow(List<Long> warehouses) {
        Mockito.when(authz.permissions(21)).thenReturn(List.of("INV_STOCK:READ"));
        Mockito.when(authz.warehouseScopes(21)).thenReturn(warehouses);
    }

    private static ToolCall call(String id, String name, Map<String, Object> args) { return new ToolCall(id, name, args); }

    private String sentToModel() {
        return model.requests().getLast().messages().stream().map(Message::results).flatMap(List::stream).map(r -> r.json()).reduce("", String::concat);
    }

    @Test
    @DisplayName("도구를 함께 부르고 답한다: 허용한 칸과 건수 상한까지만 모델에 가고, 도구 스레드의 행위자는 접수한 사람")
    void answers() {
        allow(List.of(1L));
        model.thenTools(A, call("c1", "stock", Map.of("days", 7)), call("c2", "stock", Map.of("grade", "A"))).thenText(A, "S1이 3개입니다.");
        Result r = ask(budget(5, 5, 0));
        assertThat(r.answer()).isEqualTo("S1이 3개입니다.");
        assertThat(r.evidence().keySet()).containsExactly("r2", "r3");
        assertThat(sentToModel()).contains("\"SKU_NO\":\"S1\"", "\"totalCnt\":7", "\"truncated\":true").doesNotContain("010-1111", "PHONE", "S3");
        assertThat(actors).containsExactly(ME.actor(), ME.actor());
        assertThat(asked).allSatisfy(c -> assertThat(c.warehouses().forService()).containsExactly(1L));
        assertThat(toolLog).containsExactly("2<1 stock OK", "3<1 stock OK");
        assertThat(modelLog).containsExactly("1/1", "4/1");
    }

    @Test
    @DisplayName("담당 창고: 전체 담당만 조건 없이 조회하고, 담당이 하나도 없으면 전체로 새지 않고 거절된다")
    void scopeNeverWidens() {
        allow(List.of());
        model.thenTools(A, call("c1", "stock", Map.of())).thenText(A, "볼 수 없습니다.");
        ask(budget(5, 5, 0));
        assertThat(asked).isEmpty();
        assertThat(toolLog).containsExactly("2<1 stock SCOPE");
        assertThat(sentToModel()).isEqualTo("{\"error\":\"권한 없음\"}");
        allow(List.of(-1L));
        model.thenTools(A, call("c1", "stock", Map.of())).thenText(A, "봤습니다.");
        ask(budget(5, 5, 0));
        assertThat(asked.getFirst().warehouses().all()).isTrue();
        assertThat(asked.getFirst().warehouses().forService()).isNull();
    }

    @Test
    @DisplayName("권한이 없거나, 이 에이전트에 없는 도구거나, 인자가 약속과 다르면 조회하지 않는다. 실행은 계속된다")
    void rejects() {
        Mockito.when(authz.permissions(21)).thenReturn(List.of("ORD_ORDER:READ"));
        model.thenTools(A, call("c1", "stock", Map.of()), call("c2", "refund", Map.of()), call("c3", "stock", Map.of("days", 31)), call("c4", "stock", Map.of("grade", "Z")),
                call("c5", "stock", Map.of("warehouseId", 2)), call("c6", "stock", Map.of("days", "7"))).thenText(A, "안 됩니다.");
        assertThat(ask(budget(5, 9, 0)).end()).isEqualTo(End.SUCCEEDED);
        assertThat(asked).isEmpty();
        assertThat(toolLog).containsExactly("2<1 stock PERMISSION", "3<1 UNKNOWN TOOL", "4<1 stock ARGUMENT", "5<1 stock ARGUMENT", "6<1 stock ARGUMENT", "7<1 stock ARGUMENT");
    }

    @Test
    @DisplayName("도는 중에 계정이 막히면 다음 도구 호출에서 실행 전체가 끝나고 모델을 더 부르지 않는다. 다른 사람의 행위자로 부르면 거절")
    void revokedWhileRunning() throws Exception {
        allow(List.of(1L));
        model.thenTools(A, call("c1", "stock", Map.of())).then(A, r -> { alive.set(false); return new Reply(null, List.of(call("c2", "stock", Map.of())), Stop.TOOL_USE, FakeAiModelClient.USAGE, "x", "x"); });
        assertThat(ask(budget(9, 9, 0))).isEqualTo(new Result(End.FAILED, Failure.SUBJECT_REVOKED, null));
        assertThat(asked).hasSize(1);
        assertThat(model.requests()).hasSize(2);
        alive.set(true);
        var gate = new AiToolGate(permits, authz, s -> true, java.time.Clock.systemDefaultZone());
        try (ActorContext.Scope ignored = ActorContext.open(Actor.admin(22))) {
            assertThat(gate.call(ME, AiToolGate.index(List.of(stock)), "stock", Map.of()).denial()).isEqualTo(AiToolGate.Denial.SUBJECT);
        }
        assertThat(gate.call(ME, AiToolGate.index(List.of(stock)), "stock", Map.of()).denial()).as("행위자 없음").isEqualTo(AiToolGate.Denial.SUBJECT);
    }

    @Test
    @DisplayName("도구 하나가 오류여도 나머지로 답하고, 오류 글(개인정보가 섞일 수 있음)은 모델에 가지 않는다")
    void toolFailureIsContained() {
        allow(List.of(1L));
        model.thenTools(A, call("c1", "broken", Map.of()), call("c2", "stock", Map.of())).thenText(A, "일부만 봤습니다.");
        assertThat(ask(budget(5, 5, 0)).end()).isEqualTo(End.SUCCEEDED);
        assertThat(toolLog).containsExactly("2<1 broken FAILED", "3<1 stock OK");
        assertThat(sentToModel()).contains("조회 실패").doesNotContain("김주문", "010-3333");
    }

    @Test
    @DisplayName("재시도: 과부하는 정한 횟수까지, 지출 한도와 거절은 한 번도 다시 부르지 않는다")
    void retries() {
        model.thenError(A, Kind.OVERLOADED).thenError(A, Kind.RATE_LIMIT).thenText(A, "됐습니다.");
        assertThat(ask(budget(5, 5, 2)).end()).isEqualTo(End.SUCCEEDED);
        assertThat(modelLog).containsExactly("1/1 OVERLOADED", "2/2 RATE_LIMIT", "3/3");
        modelLog.clear();
        model.thenError(A, Kind.SPEND_LIMIT);
        assertThat(ask(budget(5, 5, 2)).failure()).isEqualTo(Failure.SPEND_LIMIT);
        assertThat(modelLog).containsExactly("1/1 SPEND_LIMIT");
        model.thenError(A, Kind.OVERLOADED).thenError(A, Kind.OVERLOADED);
        assertThat(ask(budget(5, 5, 1)).failure()).isEqualTo(Failure.MODEL_ERROR);
    }

    @Test
    @DisplayName("끝없이 도구를 부르는 모델은 호출 수 상한에서 멈춘다 (모델 호출, 도구 호출 각각)")
    void callLimits() {
        allow(List.of(1L));
        for (int i = 0; i < 9; i++) model.thenTools(A, call("c", "stock", Map.of()));
        assertThat(ask(budget(3, 99, 0)).failure()).isEqualTo(Failure.CALL_LIMIT);
        assertThat(model.requests()).hasSize(3);
        assertThat(ask(budget(99, 2, 0)).failure()).isEqualTo(Failure.CALL_LIMIT);
        assertThat(asked).hasSize(3 + 2);
    }

    @Test
    @DisplayName("P0 D16: 모델 허가를 기다리는 동안 취소되거나 실행이 닫히면, 허가를 얻은 뒤에도 모델을 부르지 않고 예약한 비용을 푼다")
    void endedWhileWaitingForPermit() throws Exception {
        for (boolean closed : new boolean[]{false, true}) {
            var hold = new java.util.concurrent.CountDownLatch(1);
            var held = new java.util.concurrent.CountDownLatch(limits.maxModelCalls());
            for (int i = 0; i < limits.maxModelCalls(); i++) Thread.ofVirtual().start(() -> {
                try { permits.model(Duration.ofSeconds(5), () -> true, left -> { held.countDown(); hold.await(); return 1; }); } catch (Exception e) { throw new IllegalStateException(e); }
            });
            held.await();
            AtomicBoolean canceled = new AtomicBoolean(), running = new AtomicBoolean(true);
            var started = new java.util.concurrent.CountDownLatch(1);
            List<Integer> uncalled = Collections.synchronizedList(new ArrayList<>());
            var result = new java.util.concurrent.atomic.AtomicReference<Result>();
            Thread run = Thread.ofVirtual().start(() -> result.set(ask(loop, budget(5, 5, 2), canceled::get, new AiRunLoop.Recorder() {
                @Override public void modelStarted(AiRunLoop.ModelStart m) { started.countDown(); }
                @Override public boolean stillRunning() { return running.get(); }
                @Override public void modelNotCalled(int seq) { uncalled.add(seq); }
            })));
            started.await();
            if (closed) running.set(false);   // 서버 중단 정리, 탈퇴, 다른 서버의 취소, 부모가 닫힘
            else canceled.set(true);
            hold.countDown();
            run.join(3000);
            assertThat(result.get()).isEqualTo(new Result(End.CANCELED, null, null));
            assertThat(model.requests()).isEmpty();
            assertThat(uncalled).containsExactly(1);
        }
        for (int i = 0; i < 100 && permits.modelInUse() > 0; i++) Thread.sleep(10);
        assertThat(permits.modelInUse() + permits.toolDbInUse()).isZero();
    }

    @Test
    @DisplayName("취소하면 다음 모델 호출도 도구 호출도 하지 않는다. 전체 시간이 지나면 시간 초과, 빈 답은 형식 오류")
    void cancelAndTimeout() {
        allow(List.of(1L));
        AtomicInteger checks = new AtomicInteger();
        model.thenTools(A, call("c1", "stock", Map.of()));
        assertThat(ask(budget(5, 5, 0), () -> checks.incrementAndGet() > 2).end()).isEqualTo(End.CANCELED);
        assertThat(asked).isEmpty();
        assertThat(model.requests()).hasSize(1);
        model.then(A, r -> { Thread.sleep(80); return new Reply(null, List.of(call("c", "stock", Map.of())), Stop.TOOL_USE, FakeAiModelClient.USAGE, "x", "x"); });
        assertThat(ask(new Budget(caps(5, 5), timing(0, 60))).failure()).isEqualTo(Failure.TIMEOUT);
        model.thenText(A, " ");
        assertThat(ask(budget(5, 5, 0)).failure()).isEqualTo(Failure.BAD_REPLY);
        assertThat(permits.modelInUse() + permits.toolDbInUse()).isZero();
    }

    @Test
    @DisplayName("출력 상한에 걸려 끊긴 답은 글이 있어도 성공이 아니고, 끊긴 도구 요청은 부르지 않는다. 거절도 답으로 쓰지 않는다")
    void cutAnswerIsNotSuccess() {
        allow(List.of(1L));
        model.then(A, r -> new Reply("S1이 3개이고 S2는", List.of(), Stop.LENGTH, FakeAiModelClient.USAGE, "x", "x"));
        assertThat(ask(budget(5, 5, 0))).isEqualTo(new Result(End.FAILED, Failure.ANSWER_CUT, null));
        model.then(A, r -> new Reply(null, List.of(call("c1", "stock", Map.of())), Stop.LENGTH, FakeAiModelClient.USAGE, "x", "x"));
        assertThat(ask(budget(5, 5, 0)).failure()).isEqualTo(Failure.ANSWER_CUT);
        assertThat(asked).isEmpty();
        model.then(A, r -> new Reply("답할 수 없습니다", List.of(), Stop.REFUSED, FakeAiModelClient.USAGE, "x", "x"));
        assertThat(ask(budget(5, 5, 0)).failure()).isEqualTo(Failure.MODEL_REFUSED);
    }

    @Test
    @DisplayName("모델 허가가 비지 않으면 남은 시간까지만 기다리고 시간 초과로 끝난다. 기다린 만큼 호출 제한 시간이 준다")
    void waitingForModelCountsAgainstTheRun() throws Exception {
        AiCallPermits one = new AiCallPermits(new AiEngineLimits(new AiEngineLimits.Lane(4, 4), new AiEngineLimits.Lane(1, 1), 1, 2, Duration.ofMillis(300), Duration.ofSeconds(5), Duration.ofSeconds(5), false), new NoTx());
        AiRunLoop tight = new AiRunLoop(model, one, new AiToolGate(one, authz, s -> true, java.time.Clock.systemDefaultZone()), executor);
        java.util.function.Function<Long, Result> go = ms -> ask(tight, new Budget(caps(5, 5), timing(0, ms)), () -> false, recorder);
        var held = new java.util.concurrent.CountDownLatch(1);
        var free = new java.util.concurrent.CountDownLatch(1);
        Thread other = Thread.ofVirtual().start(() -> {
            try { one.model(Duration.ofSeconds(5), () -> true, left -> { held.countDown(); return free.await(5, java.util.concurrent.TimeUnit.SECONDS); }); } catch (Exception e) { throw new IllegalStateException(e); }
        });
        held.await();
        long t = System.nanoTime();
        assertThat(go.apply(150L).failure()).isEqualTo(Failure.TIMEOUT);
        assertThat(Duration.ofNanos(System.nanoTime() - t)).isBetween(Duration.ofMillis(140), Duration.ofSeconds(2));
        assertThat(model.requests()).as("모델은 불리지 않음").isEmpty();
        Thread.ofVirtual().start(() -> { try { Thread.sleep(300); } catch (InterruptedException e) { return; } free.countDown(); });
        assertThat(go.apply(3000L).end()).isEqualTo(End.SUCCEEDED);
        assertThat(model.requests().getLast().timeout()).isLessThan(Duration.ofMillis(2750));
        other.join();
        assertThat(one.modelInUse()).isZero();
    }

    @Test
    @DisplayName("모델이 도구 이름 자리에 쓴 글은 기록에도 결과에도 남지 않는다")
    void unknownToolNameIsNotRecorded() {
        model.thenTools(A, call("c1", "김주문 010-1234-5678 환불해", Map.of())).thenText(A, "없는 도구입니다.");
        assertThat(ask(budget(5, 5, 0)).end()).isEqualTo(End.SUCCEEDED);
        assertThat(toolLog).containsExactly("2<1 UNKNOWN TOOL");
        assertThat(sentToModel()).isEqualTo("{\"error\":\"없는 도구\"}");
    }

    @Test
    @DisplayName("예상하지 못한 오류는 종류와 자리만 로그에 남고 오류 글은 남지 않는다")
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void internalErrorLogsKindOnly(org.springframework.boot.test.system.CapturedOutput out) {
        model.then(A, r -> { throw new IllegalStateException("김주문 010-1234-5678"); });
        assertThat(ask(budget(5, 5, 0)).failure()).isEqualTo(Failure.INTERNAL);
        assertThat(out.getAll()).contains("AI 실행 내부 오류", "java.lang.IllegalStateException").doesNotContain("김주문", "010-1234");
    }

    @Test
    @DisplayName("모델과 도구는 시작 기록이 먼저 남는다. 시작 기록을 못 남기면 모델을 부르지 않는다")
    void startIsRecordedFirst() {
        allow(List.of(1L));
        List<String> seen = new ArrayList<>();
        model.then(A, r -> { seen.addAll(order); return new Reply(null, List.of(call("c1", "stock", Map.of()), call("c2", "이상한 이름", Map.of())), Stop.TOOL_USE, FakeAiModelClient.USAGE, "x", "x"); }).thenText(A, "답");
        ask(budget(5, 5, 0));
        assertThat(seen).containsExactly("M1+");
        assertThat(order).containsExactly("M1+", "M1-", "T2+stock", "T3+UNKNOWN", "T2-", "T3-", "M4+", "M4-");
        int before = model.requests().size();
        var broken = new AiRunLoop.Recorder() {
            @Override public void modelStarted(AiRunLoop.ModelStart m) { throw new IllegalStateException("저장 실패"); }
        };
        Result r = ask(loop, budget(5, 5, 0), () -> false, broken);
        assertThat(r.failure()).isEqualTo(Failure.INTERNAL);
        assertThat(model.requests()).hasSize(before);
    }

    @Test
    @DisplayName("모델을 기다리는 중에 앱이 꺼지면 서버 중단으로 끝나고, 그 호출은 우리가 끊은 것으로, 상한 비용의 추정이 남는다 (D13)")
    void serverStopped() throws Exception {
        var waiting = new java.util.concurrent.CountDownLatch(1);
        model.then(A, r -> { waiting.countDown(); Thread.sleep(5000); return null; });
        var result = new java.util.concurrent.atomic.AtomicReference<Result>();
        Thread run = Thread.ofVirtual().start(() -> result.set(ask(budget(5, 5, 2))));
        waiting.await();
        run.interrupt();
        run.join(2000);
        assertThat(result.get()).isEqualTo(new Result(End.FAILED, Failure.SERVER_STOPPED, null));
        assertThat(order).containsExactly("M1+", "M1-");
        assertThat(charges.getFirst().confirmed()).isFalse();
        assertThat(permits.modelInUse()).isZero();
    }

    @Test
    @DisplayName("도구를 시작하는 순간 앱이 꺼져도 내부 오류가 아니라 서버 중단으로 끝난다")
    void serverStoppedBeforeTools() throws Exception {
        allow(List.of(1L));
        model.then(A, r -> { executor.close(); Thread.currentThread().interrupt(); return new Reply(null, List.of(call("c1", "stock", Map.of())), Stop.TOOL_USE, FakeAiModelClient.USAGE, "x", "x"); });
        var result = new java.util.concurrent.atomic.AtomicReference<Result>();
        Thread.ofVirtual().start(() -> result.set(ask(budget(5, 5, 0)))).join(2000);
        assertThat(result.get().failure()).isEqualTo(Failure.SERVER_STOPPED);
        assertThat(asked).isEmpty();
    }

    @Test
    @DisplayName("다시 부르는 것은 속도 제한·과부하·연결 끊김뿐이다. 시간 초과와 서버 오류는 요금이 두 번 나갈 수 있어 한 번에 끝난다")
    void onlySafeErrorsAreRetried() {
        for (Kind k : Kind.values()) {
            modelLog.clear();
            model.thenError(A, k).thenText(A, "답");
            boolean again = k == Kind.RATE_LIMIT || k == Kind.OVERLOADED || k == Kind.CONNECTION;
            assertThat(ask(budget(5, 5, 1)).end()).as(k.name()).isEqualTo(again ? End.SUCCEEDED : End.FAILED);
            assertThat(modelLog).as(k.name()).hasSize(again ? 2 : 1);
            if (!again) ask(budget(5, 5, 0));   // 남은 답을 비운다
        }
    }

    @Test
    @DisplayName("STB-96 끊긴 호출이 입력 한도를 다 썼어도 한 번은 다시 부른다. 두 번째도 끊기면 더 부르지 않고, 더 주는 입력도 한 번뿐이다")
    void retryDespiteInputLimit() {
        model.thenError(A, Kind.CONNECTION);
        ask(budget(5, 5, 0));
        long one = used.inputTokens();
        Budget tight = new Budget(new Caps(5, 5, one, 8_000, 90_000, 500, BigDecimal.ONE, PRICES), timing(1, 5000));
        modelLog.clear();
        model.thenError(A, Kind.CONNECTION).thenText(A, "답");
        assertThat(ask(tight).end()).isEqualTo(End.SUCCEEDED);
        assertThat(modelLog).hasSize(2);
        modelLog.clear();
        model.thenError(A, Kind.CONNECTION).thenError(A, Kind.CONNECTION);
        assertThat(ask(tight).failure()).isEqualTo(Failure.MODEL_ERROR);
        assertThat(modelLog).hasSize(2);
        assertThat(used.inputTokens()).isEqualTo(2 * one);
    }

    @Test
    @DisplayName("연결이 끊긴 뒤 다시 부를 몫이 모자라면 한 번만 부르고, 질문이 길다는 안내가 아니라 모델 오류로 끝난다. 과부하처럼 요금이 없는 오류는 같은 한도에서도 다시 부른다")
    void retryWithoutAllowance() {
        model.thenError(A, Kind.CONNECTION);
        ask(budget(5, 5, 0));
        BigDecimal one = used.spent();
        Budget tight = new Budget(new Caps(5, 5, 90_000, 8_000, 90_000, 500, one.multiply(new BigDecimal("1.2")), PRICES), timing(1, 5000));
        modelLog.clear();
        model.thenError(A, Kind.CONNECTION);
        assertThat(ask(tight).failure()).isEqualTo(Failure.MODEL_ERROR);
        assertThat(modelLog).hasSize(1);
        modelLog.clear();
        model.thenError(A, Kind.OVERLOADED).thenText(A, "답");
        assertThat(ask(tight).end()).isEqualTo(End.SUCCEEDED);
        assertThat(modelLog).hasSize(2);
    }

    @Test
    @DisplayName("업체가 기다리라고 한 시간이 남은 시간보다 길면 기다리지 않고 끝난다. 짧으면 그만큼 기다린다")
    void retryAfter() {
        model.then(A, r -> { throw new AiModelException(Kind.RATE_LIMIT, Duration.ofSeconds(60), "429"); });
        long t = System.nanoTime();
        assertThat(ask(budget(5, 5, 1)).failure()).isEqualTo(Failure.MODEL_ERROR);
        assertThat(Duration.ofNanos(System.nanoTime() - t)).isLessThan(Duration.ofSeconds(1));
        model.then(A, r -> { throw new AiModelException(Kind.RATE_LIMIT, Duration.ofMillis(200), "429"); }).thenText(A, "답");
        t = System.nanoTime();
        assertThat(ask(budget(5, 5, 1)).end()).isEqualTo(End.SUCCEEDED);
        assertThat(Duration.ofNanos(System.nanoTime() - t)).isGreaterThan(Duration.ofMillis(190));
    }

    @Test
    @DisplayName("정산: 답을 받으면 실제 비용, 속도 제한은 0, 시간 초과는 그 호출의 최대 비용을 추정으로 남긴다")
    void charges() {
        model.thenError(A, Kind.RATE_LIMIT).thenText(A, "답");
        ask(budget(5, 5, 1));
        assertThat(charges).extracting(c -> c.confirmed()).containsExactly(true, true);
        assertThat(charges.get(0).cost()).isEqualByComparingTo("0");
        assertThat(charges.get(1).cost()).isEqualByComparingTo("0.0006");   // 입력 100 × $3 + 출력 20 × $15, 100만당
        assertThat(used.spent()).isEqualByComparingTo("0.0006");
        assertThat(used.modelCalls()).as("재시도도 센다").isEqualTo(2);
        charges.clear();
        model.thenError(A, Kind.TIMEOUT);
        ask(budget(5, 5, 1));
        assertThat(charges.getFirst().confirmed()).isFalse();
        assertThat(charges.getFirst().usage().output()).isEqualTo(500);
        assertThat(used.spent()).isGreaterThan(new BigDecimal("0.0075"));   // 출력 500만으로 $0.0075
    }

    @Test
    @DisplayName("요청이 크거나 남은 토큰·비용이 모자라면 모델을 부르지 않고 끝난다. 남은 출력이 요청 상한이 된다")
    void tokenAndCostLimits() {
        assertThat(ask(new Budget(new Caps(5, 5, 90_000, 8_000, 100, 500, BigDecimal.ONE, PRICES), timing(0, 5000))).failure()).isEqualTo(Failure.TOKEN_LIMIT);
        assertThat(ask(new Budget(new Caps(5, 5, 90_000, 8_000, 90_000, 500, new BigDecimal("0.0074"), PRICES), timing(0, 5000))).failure()).isEqualTo(Failure.COST_LIMIT);
        assertThat(model.requests()).isEmpty();
        assertThat(used.spent()).isEqualByComparingTo("0");
        allow(List.of(1L));
        model.thenTools(A, call("c1", "stock", Map.of())).thenText(A, "답");
        ask(new Budget(new Caps(5, 5, 90_000, 520, 90_000, 510, BigDecimal.ONE, PRICES), timing(0, 5000)));
        assertThat(model.requests()).extracting(r -> r.maxOutputTokens()).containsExactly(510, 500);   // 520 가운데 20을 씀
    }

    @Test
    @DisplayName("자식 4개가 한 몫을 나눠 써도 모델 호출 수·토큰·비용 합계가 상한을 넘지 않는다")
    void sharedAllowance() throws Exception {
        AiRunAllowance one = new AiRunAllowance(new Caps(8, 12, 10_000, 1_000, 5_000, 300, new BigDecimal("0.05"), PRICES));
        AtomicInteger got = new AtomicInteger();
        List<Thread> ts = new ArrayList<>();
        for (int i = 0; i < 40; i++) ts.add(Thread.ofVirtual().start(() -> {
            try { one.reserveModel(100); got.incrementAndGet(); } catch (AiRunAllowance.ExhaustedException e) { /* 몫이 다 참 */ }
        }));
        for (Thread t : ts) t.join();
        assertThat(got.get()).as("출력 1,000 = 300 + 300 + 300 + 100").isEqualTo(4);
        assertThat(one.outputTokens()).isEqualTo(1_000);
        assertThat(one.spent()).isLessThanOrEqualTo(new BigDecimal("0.05"));
        assertThat(caps(1, 1).fullCost()).isEqualByComparingTo("0.4575");   // 9만 × $3.75(캐시 쓰기) + 8천 × $15
    }

    @Test
    @DisplayName("도구를 부르지 않고 끝난 답도 그 사이 계정이 막혔으면 내주지 않는다")
    void revokedBeforeAnswer() {
        model.then(A, r -> { alive.set(false); return new Reply("답", List.of(), Stop.END, FakeAiModelClient.USAGE, "x", "x"); });
        assertThat(ask(budget(5, 5, 0))).isEqualTo(new Result(End.FAILED, Failure.SUBJECT_REVOKED, null));
    }

    @Test
    @DisplayName("시작 기록에 차례·다시 부른 호출·상한 비용이 있고, 모든 호출 비용의 합이 실행 비용과 같다. 같은 호출 번호를 두 번 쓴 답은 형식 오류")
    void startCarriesUpperBounds() {
        allow(List.of(1L));
        model.thenTools(A, call("c1", "stock", Map.of())).thenError(A, Kind.OVERLOADED).thenText(A, "답");
        ask(budget(5, 5, 1));
        assertThat(starts).extracting(m -> m.seq() + " turn" + m.turn() + " try" + m.attempt() + " of" + m.retryOfSeq())
                .containsExactly("1 turn1 try1 ofnull", "3 turn2 try1 ofnull", "4 turn2 try2 of3");
        assertThat(starts).allSatisfy(m -> {
            assertThat(m.upper().confirmed()).isFalse();
            assertThat(m.upper().cost()).isGreaterThan(new BigDecimal("0.0075"));
            assertThat(m.upper().usage().output()).isEqualTo(500);
        });
        assertThat(charges.stream().map(AiRunAllowance.Charge::cost).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(used.spent());
        model.thenTools(A, call("c1", "stock", Map.of()), call("c1", "stock", Map.of()));
        assertThat(ask(budget(5, 5, 0)).failure()).isEqualTo(Failure.BAD_REPLY);
    }

    @Test
    @DisplayName("비용은 호출마다 6자리로 올린다: 토큰 1개짜리 1,000번이 0이 되지 않는다")
    void tinyCallsAreNotFree() {
        AiRunAllowance a = new AiRunAllowance(new Caps(1000, 0, 90_000, 8_000, 10, 1, BigDecimal.ONE, new Prices(new BigDecimal("0.1"), new BigDecimal("0.4"), BigDecimal.ZERO, BigDecimal.ZERO)));
        for (int i = 0; i < 1000; i++) a.reserveModel(1).settle(new com.shop.ai.model.AiModelClient.Usage(1, 0, 0, 0));
        assertThat(a.spent()).isEqualByComparingTo("0.001");
    }

    private AiModelClient.Reply late(AiModelClient.Reply r, long ms) {
        long end = System.nanoTime() + ms * 1_000_000;
        while (System.nanoTime() < end) Thread.onSpinWait();   // 끊어도 멈추지 않는 모델
        return r;
    }

    @Test
    @DisplayName("P0 D6: 전체 시간이 지난 뒤 온 답은 성공이 아니고, 도구 요청이면 도구를 부르지 않는다. 사용량은 남는다")
    void lateReplyIsTimeout() {
        model.then(A, r -> late(new AiModelClient.Reply("답", List.of(), AiModelClient.Stop.END, FakeAiModelClient.USAGE, "f", "f"), 250));
        assertThat(ask(new Budget(caps(8, 12), timing(0, 150))).failure()).isEqualTo(Failure.TIMEOUT);
        assertThat(charges.getFirst().confirmed()).isTrue();
        allow(List.of(1L));
        model.then(A, r -> late(new AiModelClient.Reply(null, List.of(new ToolCall("a", "stock", Map.of())), AiModelClient.Stop.TOOL_USE, FakeAiModelClient.USAGE, "f", "f"), 250));
        assertThat(ask(new Budget(caps(8, 12), timing(0, 150))).failure()).isEqualTo(Failure.TIMEOUT);
        assertThat(asked).isEmpty();
    }

    @Test
    @DisplayName("P0 D11·D12: 부모가 끝나면 끊기를 무시하는 자식도 모델과 도구를 새로 부르지 못하고, 늦은 답은 금액을 바꾸지 못한다")
    void childStopsWithParent() throws Exception {
        allow(List.of(1L));
        for (int i = 0; i < 8; i++) model.then(A, r -> late(new AiModelClient.Reply(null, List.of(new ToolCall("a", "stock", Map.of())), AiModelClient.Stop.TOOL_USE, FakeAiModelClient.USAGE, "f", "f"), 100));
        AiRunAllowance shared = new AiRunAllowance(caps(8, 12));
        Budget b = new Budget(caps(8, 12), timing(0, 5000));
        var child = new java.util.concurrent.atomic.AtomicReference<Result>();
        ActorContext.runAs(ME.actor(), () -> {
            try {
                executor.fork(List.of(() -> {
                    child.set(loop.run(new Agent(A, "fake", "도우미", List.of(stock), b.timing(), com.shop.ai.model.AiModelClient.Options.DEFAULT, null, Map.of()), shared, ME, "질문", () -> false, new AiRunLoop.Recorder() {}));
                    return 1;
                }), Duration.ofMillis(150));
            } catch (InterruptedException e) { throw new IllegalStateException(e); }
        });
        shared.close();
        BigDecimal total = shared.spent();
        int calls = model.requests().size();
        Thread.sleep(600);
        assertThat(calls).isPositive();
        assertThat(model.requests()).as("부모가 끝난 뒤 새 호출 0").hasSize(calls);
        assertThat(shared.spent()).isEqualByComparingTo(total);
        assertThat(child.get().end()).isNotEqualTo(End.SUCCEEDED);
    }

    @Test
    @DisplayName("P0 D11: 닫지 않아도 자식은 부모의 마감을 넘겨 부르지 못한다")
    void childSharesDeadline() {
        AiRunAllowance shared = new AiRunAllowance(caps(8, 12));
        Agent quick = new Agent(A, "fake", "도우미", List.of(), timing(0, 60), com.shop.ai.model.AiModelClient.Options.DEFAULT, null, Map.of());
        Agent slow = new Agent(A, "fake", "도우미", List.of(), timing(0, 9000), com.shop.ai.model.AiModelClient.Options.DEFAULT, null, Map.of());
        model.then(A, r -> late(new AiModelClient.Reply("답", List.of(), AiModelClient.Stop.END, FakeAiModelClient.USAGE, "f", "f"), 100));
        ActorContext.runAs(ME.actor(), () -> {
            loop.run(quick, shared, ME, "질문", () -> false, recorder);
            int before = model.requests().size();
            assertThat(loop.run(slow, shared, ME, "질문", () -> false, recorder).failure()).isEqualTo(Failure.TIMEOUT);
            assertThat(model.requests()).hasSize(before);
        });
    }

    @Test
    @DisplayName("S1 재현: 답을 받은 뒤 끝 기록이 DB 허가를 못 얻어도, 부른 호출의 기록을 지우지 않는다")
    void s1EndedBusy() {
        List<String> log = new ArrayList<>();
        model.thenText(A, "답");
        Result r = ask(loop, budget(5, 5, 0), () -> false, new AiRunLoop.Recorder() {
            @Override public void modelStarted(AiRunLoop.ModelStart m) { log.add("started"); }
            @Override public void modelNotCalled(int seq) { log.add("DELETED"); }
            @Override public void modelEnded(AiRunLoop.ModelEnd m) { throw new com.shop.ai.engine.AiRejectedException(com.shop.ai.engine.AiRejectedException.Reason.TOOL_BUSY); }
        });
        assertThat(model.requests()).hasSize(1);
        assertThat(log).as("결과 " + r.end() + " " + r.failure()).containsExactly("started");
    }

    @Test
    @DisplayName("D25: 부르기 앞 확인에서 DB가 끊기면 모델을 부르지 않고 그 호출의 기록을 지운다. 부른 뒤의 예상 밖 오류는 상한 비용을 남긴다")
    void checkFailsBeforeCall() {
        for (boolean called : new boolean[]{false, true}) {
            List<Integer> uncalled = new ArrayList<>();
            int before = model.requests().size();
            if (called) model.then(A, r -> { throw new IllegalStateException("예상 밖"); });
            Result r = ask(loop, budget(5, 5, 2), () -> false, new AiRunLoop.Recorder() {
                @Override public boolean stillRunning() {
                    if (!called) throw new org.springframework.dao.DataAccessResourceFailureException("끊김");
                    return true;
                }
                @Override public void modelNotCalled(int seq) { uncalled.add(seq); }
            });
            assertThat(r.failure()).isEqualTo(Failure.INTERNAL);
            assertThat(model.requests().size() - before).isEqualTo(called ? 1 : 0);
            assertThat(uncalled).isEqualTo(called ? List.of() : List.of(1));
            assertThat(used.spent().signum()).isEqualTo(called ? 1 : 0);
            assertThat(permits.modelInUse() + permits.toolDbInUse()).isZero();
        }
    }

    @Test
    @DisplayName("모델에 보내는 질문과 도구 결과에 남은 전화번호는 보내기 바로 앞에서 가리고, 주문번호는 임시 이름으로 바꾼다. 근거로 남는 값은 그대로다 (IM-1030, 대기-20)")
    void phoneHidden() {
        allow(List.of(-1L));
        AiTool titled = new AiTool("titled", "요청", List.of(), null, Scope.NONE, true, Set.of("TITLE", "ORDER_NO"), 5, c -> new Rows(List.of(Map.of("TITLE", "담당 010-1111-2222 겨울 특가", "ORDER_NO", "20261213-010123")), 1));
        model.thenTools(A, call("c1", "titled", Map.of())).thenText(A, "네");
        Result r = ActorContext.callAs(ME.actor(), () -> loop.run(new Agent(A, "fake", "도우미", List.of(titled), timing(0, 5000), com.shop.ai.model.AiModelClient.Options.DEFAULT, null, Map.of()), new AiRunAllowance(caps(5, 5)), ME,
                "[앞선 질문] 고객 010 3333 4444 건\n[지금 2026-12-24(목) 23:00 KST, 화면 STYLE_DETAIL 010-5555-6666]\n주문 20261213-010123은?", () -> false, recorder));
        assertThat(model.requests().getLast().messages().toString()).contains("[전화번호]", "REF-", "겨울 특가").doesNotContain("20261213", "1111", "2222", "3333", "4444", "5555", "6666");
        assertThat(r.evidence().get("r2").rows().getFirst()).containsEntry("TITLE", "담당 010-1111-2222 겨울 특가");
    }

    private final AiTool deadlines = new AiTool("deadlines", "공급 기한", List.of(), null, Scope.NONE, true, Set.of("orderNo", "dueDt"), 5, c -> {
        asked.add(c);
        return new Rows(List.of(Map.of("orderNo", "20261213-3792MA", "dueDt", "2026-12-24"), Map.of("orderNo", "20261214-3792MB", "dueDt", "2026-12-26")), 2);
    });

    private com.shop.ai.answer.AiAnswer orders(String question, java.util.function.UnaryOperator<String> reply) {
        model.thenTools(A, call("c1", "deadlines", Map.of())).then(A, r -> new Reply(reply.apply(r.messages().toString()), List.of(), Stop.END, FakeAiModelClient.USAGE, "x", "x"));
        used = new AiRunAllowance(budget(5, 5, 0).caps());
        Result r = ActorContext.callAs(ME.actor(), () -> loop.run(new Agent(A, "fake", "도우미", List.of(deadlines), timing(0, 5000), com.shop.ai.model.AiModelClient.Options.DEFAULT, null, Map.of()), used, ME, question, () -> false, recorder));
        assertThat(r.evidence().values().iterator().next().rows().getFirst()).containsEntry("orderNo", "20261213-3792MA");
        return com.shop.ai.answer.AiAnswerReader.read(r.answer(), question, r.evidence(), new com.shop.ai.answer.AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), true));
    }

    /** 모델이 본 도구 결과에서 n번째 주문의 임시 이름 */
    private static String name(String seen, int n) {
        var m = java.util.regex.Pattern.compile("REF-[A-Z0-9]{4}").matcher(seen.substring(seen.indexOf("\"rows\"")));
        for (int i = 0; i <= n; i++) assertThat(m.find()).isTrue();
        return m.group();
    }

    @Test
    @DisplayName("주문번호는 질문에서도 도구 결과에서도 모델에 가지 않고, 답의 글과 표에는 그 주문의 원래 번호가 나온다 (대기-20)")
    void ordersAreAliased() {
        var a = orders("20261214-3792MB는 언제까지야?", seen -> "{\"text\":\"" + name(seen, 1) + "의 기한은 2026-12-26입니다.\",\"tables\":[{\"ref\":\"r2\",\"columns\":[\"orderNo\",\"dueDt\"],\"rows\":[1]}]}");
        assertThat(a.text()).isEqualTo("20261214-3792MB의 기한은 2026-12-26입니다.");
        assertThat(a.tables().getFirst().rows()).containsExactly(List.of("20261214-3792MB", "2026-12-26"));
        assertThat(model.requests()).allSatisfy(r -> assertThat(r.toString()).doesNotContain("3792MA", "3792MB"));
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "잘못 옮긴 임시 이름: {0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"REF-BVXA", "REF-B0XA", "REF-BVX0", "REF-0VXA", "REF-BVX", "REF-BVXA0", "ref-bvxa", "REF BVXA", "REF\u2013BVXA", "REF_BVXA", "REF - BVXA", "REF0VXA", "REFBVX0", "REF-", "주문 REF"})
    @DisplayName("모델이 임시 이름을 잘못 옮기면 다른 주문을 보이지 않고 그 글을 뺀다. 숫자가 없어졌거나 줄표가 바뀌어도 같다")
    void wrongAliasIsDropped(String wrong) {   // 0은 이름에 쓰지 않아 진짜 이름과 겹치지 않는다. 숫자 없는 이름도 없다
        var a = orders("기한이 지난 주문은?", seen -> "{\"text\":\"" + wrong + "의 기한이 지났습니다.\",\"tables\":[{\"ref\":\"r2\",\"columns\":[\"orderNo\"],\"rows\":[0]}]}");
        assertThat(a.text()).isEqualTo("아래 자료를 확인해 주세요.");
        assertThat(a.missingParts()).containsExactly("설명");
        assertThat(a.tables().getFirst().rows()).containsExactly(List.of("20261213-3792MA"));
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "보통 말: {0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"환불(refund)은 확인이 필요합니다.", "REFUND_REQUESTED의 뜻은 확인이 필요합니다.", "Preferred size를 보세요."})
    @DisplayName("ref로 시작하거나 ref가 든 보통 말은 그대로 둔다")
    void ordinaryWordsStay(String text) {
        assertThat(orders("기한이 지난 주문은?", seen -> "{\"text\":\"" + text + "\"}").text()).isEqualTo(text);
    }

    @Test
    @DisplayName("STB-96 회의의 호출 수를 끊긴 호출을 다시 부르느라 다 썼으면 연결 때문이라고 하고, 끊긴 것이 없으면 호출 수가 모자란 것이다. 어느 쪽이든 더 부르지 않는다")
    void callsUsedByLostOnes() {
        for (boolean lost : new boolean[]{true, false}) {
            AiRunAllowance whole = new AiRunAllowance(caps(12, 12));
            whole.reserveModel(100).settle(new AiModelClient.Usage(100, 10, 0, 0));   // 나누기
            List<AiRunAllowance> kids = new ArrayList<>();
            for (int i = 0; i < 4; i++) kids.add(whole.share(3, new AiRunAllowance.Keep(1, 100, 100)));
            for (AiRunAllowance k : kids) k.reserveModel(100).settle(new AiModelClient.Usage(100, 10, 0, 0));
            for (AiRunAllowance k : kids.subList(0, 3)) {   // 셋이 먼저 둘째를 부르고, 끊겨서 다시 부른다
                AiRunAllowance.Hold h = k.reserveModel(100);
                if (lost) h.settleUnknown(); else h.settle(new AiModelClient.Usage(100, 10, 0, 0));
                k.reserveModel(100).settle(new AiModelClient.Usage(100, 10, 0, 0));
            }
            AiRunAllowance.ExhaustedException e = org.assertj.core.api.Assertions.catchThrowableOfType(AiRunAllowance.ExhaustedException.class, () -> kids.get(3).reserveModel(100));
            assertThat(e.failure()).as("끊김 " + lost).isEqualTo(lost ? Failure.MODEL_ERROR : Failure.CALL_LIMIT);
            assertThat(whole.modelCalls()).isEqualTo(11);
        }
    }
}
