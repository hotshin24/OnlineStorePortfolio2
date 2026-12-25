package com.shop.ai.run;

import com.shop.ai.agent.AiDefinition;
import com.shop.ai.answer.AiAnswer;
import com.shop.ai.engine.AiRejectedException;
import com.shop.ai.engine.AiRunAllowance;
import com.shop.ai.engine.AiRunAllowance.Caps;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.engine.AiRunLoop.End;
import com.shop.ai.engine.AiRunLoop.Failure;
import com.shop.ai.run.AiRows.Run;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 가상 고객 시험(#11-A)의 고객별 실행 (구현 명세 4장). 시험 도구가 한 단계씩 묻고 엔진은 다음 행동만 답한다. 화면을 조작하지 않는다.
 * 화면 글과 지난 결과는 모델에만 보내고 저장도 기록도 하지 않는다. 진행 중인 것은 이 서버의 메모리에 있어, 서버가 꺼지면 다시 시작하지 않고 서버 중단으로 닫힌다.
 */
@Service
public class AiVirtualCustomers {

    private static final Logger log = LoggerFactory.getLogger(AiVirtualCustomers.class);
    private static final int AT_ONCE = 4, STEPS = 40, KEYBOARD_STEPS = 50, MAX_SCREEN = 20_000;
    /** 부모가 새 고객을 받는 시간, 끝난 고객을 메모리에 두는 시간 */
    private static final Duration OPEN = Duration.ofMinutes(1), KEEP = Duration.ofMinutes(10);

    public record Customer(String personaCd, String scenarioCd, boolean keyboardOnly) {}

    public record Action(String id, String label) {}

    public record LastResult(String action, String error) {}

    public record Step(int stepNo, String screen, List<Action> actions, LastResult lastResult) {}

    public record Asked(Map<String, Object> run, boolean created) {}

    /** 고객 한 명. 칸은 this를 잠그고 바꾼다 */
    private static final class Session {
        final long runId;
        final long parentId;
        final String runNo;
        final AiSubject.Admin me;
        final AiDefinition def;
        final int maxSteps;
        final AiRunAllowance allowance;
        final AtomicBoolean canceled = new AtomicBoolean();
        final long deadline;
        int step, seq, turn, modelCalls, retries;
        long input, output;
        BigDecimal cost = BigDecimal.ZERO, estimated = BigDecimal.ZERO;
        boolean busy;
        AiRunLoop.Recorder recorder;
        Map<String, Object> next;
        End end;
        Failure failure;
        long endedNano;

        Session(long runId, long parentId, String runNo, AiSubject.Admin me, AiDefinition def, int maxSteps) {
            this.runId = runId;
            this.parentId = parentId;
            this.runNo = runNo;
            this.me = me;
            this.def = def;
            this.maxSteps = maxSteps;
            Caps c = def.caps();
            this.allowance = new AiRunAllowance(new Caps(maxSteps, 0, c.inputTokens(), c.outputTokens(), c.requestInputTokens(), c.requestOutputTokens(), c.cost(), c.prices()));
            this.deadline = allowance.deadline(def.timing().total());
        }
    }

    private final AiEngine engine;
    private final AiRunService runs;
    private final AiMapper mapper;
    private final NamedLock names;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    /** 부모 → 시작하지 못한 고객 "P1 S01 까닭". 부모를 닫을 때 missingParts에 그대로 적는다 */
    private final Map<Long, List<String>> refused = new ConcurrentHashMap<>();

    public AiVirtualCustomers(AiEngine engine, AiRunService runs, AiMapper mapper, NamedLock names, PlatformTransactionManager tx, Clock clock) {
        this.engine = engine;
        this.runs = runs;
        this.mapper = mapper;
        this.names = names;
        this.tx = new TransactionTemplate(tx);
        this.clock = clock;
        engine.everyMinute(this::tidy);
    }

    /** 고객 한 명 시작. 사람 수나 예산이 모자라면 행을 만들지 않고 거절하며, 도는 고객은 계속한다 */
    public Map<String, Object> start(AiSubject.Admin me, String parentNo, Customer c) {
        Run parent = parent(me, parentNo);
        AiDefinition def = engine.definitions().get(parent.aiAgentCd);
        if (c.personaCd() == null || !c.personaCd().matches("P[0-9]{1,2}") || c.scenarioCd() == null || !c.scenarioCd().matches("S[0-9]{2}")) throw AiRunService.invalid("고객과 과제 코드가 맞지 않습니다.");
        String[] why = {"RUN_CLOSED"};   // 화면에 보일 까닭
        try {
            Session s = tx.execute(t -> {
                names.lock(List.of("AI_ACCEPT"));   // 다른 AI 접수와 같은 잠금: 예산을 함께 센다
                LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
                List<Run> mine = mapper.findChildren(parent.aiRunId);
                if (parent.startedAt == null || now.isAfter(parent.startedAt.plus(OPEN))) throw AiRunService.limited("이 시험에는 고객을 더 시작할 수 없습니다.");
                why[0] = "CUSTOMER_LIMIT";   // 열려 있는 시험이다: 여기부터는 사람 수에 걸린 것이다 (HX-7)
                if (mine.size() >= def.childLimit()) throw AiRunService.limited("이 시험에는 고객을 더 시작할 수 없습니다.");
                if (mapper.countActiveCustomers() >= AT_ONCE) throw AiRunService.limited("가상 고객 " + AT_ONCE + "명이 이미 돌고 있습니다.");
                why[0] = "BUDGET";
                runs.reserve("TEST", def.caps().cost(), now.toLocalDate().atStartOfDay());
                why[0] = "RUN_CLOSED";
                Run r = new Run();
                r.runNo = UUID.randomUUID().toString();
                r.parentAiRunId = parent.aiRunId;
                r.childSn = mine.size() + 1;
                r.startedAt = now;
                r.expiresAt = now.plus(AiRunStore.ALIVE);
                r.expectedCostAmt = def.caps().cost();
                if (mapper.insertCustomer(r) == 0) throw AiRunService.limited("끝난 시험입니다.");
                return new Session(r.aiRunId, parent.aiRunId, r.runNo, me, def, c.keyboardOnly() ? KEYBOARD_STEPS : STEPS);
            });
            sessions.put(s.runNo, s);
            engine.hold(s.runId, s.canceled);
            return Map.of("runNo", s.runNo, "fake", "FAKE".equals(def.vendor()), "maxSteps", s.maxSteps);
        } catch (BusinessException e) {
            if (e.code() == ErrorCode.AI_LIMITED) refused.computeIfAbsent(parent.aiRunId, k -> java.util.Collections.synchronizedList(new ArrayList<>())).add(c.personaCd() + " " + c.scenarioCd() + " " + why[0]);
            throw e;
        }
    }

    /** 다음 행동을 묻는다. 새 단계면 모델을 부르기 시작하고 바로 돌아온다. 같은 단계를 다시 보내면 부르지 않는다 */
    public Asked step(AiSubject.Admin me, String runNo, Step q) {
        Session s = own(me, runNo);
        if (q.screen() == null || q.screen().isBlank() || q.screen().length() > MAX_SCREEN || q.actions() == null || q.actions().size() > 200) throw AiRunService.invalid("화면이나 행동 목록이 맞지 않습니다.");
        synchronized (s) {
            if (q.stepNo() == s.step && s.step > 0) return new Asked(view(s), false);
            if (s.end != null) throw conflict("끝난 고객입니다.");
            if (s.busy || q.stepNo() != s.step + 1) throw conflict("차례가 아닌 단계입니다.");
            if (q.stepNo() > s.maxSteps) {
                finish(s, End.FAILED, Failure.CALL_LIMIT);
                return new Asked(view(s), true);
            }
            s.step = q.stepNo();
            s.busy = true;
            try {
                engine.executor().start(() -> ask(s, input(s, q)));
            } catch (AiRejectedException e) {
                s.busy = false;
                finish(s, End.FAILED, Failure.SERVER_STOPPED);
            }
            return new Asked(view(s), true);
        }
    }

    private static String input(Session s, Step q) {
        StringBuilder b = new StringBuilder("Step ").append(q.stepNo()).append(" of ").append(s.maxSteps).append("\n").append(q.screen()).append("\n\nActions you can choose:\n");
        q.actions().forEach(a -> b.append("- ").append(a.id()).append(": ").append(a.label()).append('\n'));
        if (q.lastResult() != null && q.lastResult().error() != null) b.append("Your last action failed: ").append(q.lastResult().error()).append('\n');
        return b.toString();
    }

    private void ask(Session s, String input) {
        AiRunLoop.Result r;
        try {
            r = engine.loop().run(s.def.agent(), s.allowance, s.me, input, s.canceled::get, recorder(s));
        } catch (RuntimeException e) {
            log.error("가상 고객 단계 오류: 실행 {} {}", s.runId, e.getClass().getSimpleName());
            r = new AiRunLoop.Result(End.FAILED, Failure.INTERNAL, null);
        }
        synchronized (s) {
            s.busy = false;
            if (r.end() != End.SUCCEEDED) {
                finish(s, s.canceled.get() ? End.CANCELED : r.end(), s.canceled.get() ? null : r.failure());
                return;
            }
            Map<String, Object> next = read(s.step, r.answer());
            if (next == null) {
                finish(s, End.FAILED, Failure.BAD_REPLY);
                return;
            }
            s.next = next;
            if (List.of("done", "give_up").contains(next.get("action"))) finish(s, End.SUCCEEDED, null);
            else if (s.canceled.get()) finish(s, End.CANCELED, null);
        }
    }

    /** 목록에 없는 행동도 그대로 준다: 시험 도구가 아무것도 하지 않고 그 단계를 쓴 것으로 센다 */
    private static Map<String, Object> read(int step, String raw) {
        try {
            JsonNode a = AiRunStore.JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
            if (!a.path("action").isString() || a.path("action").asString().isBlank()) return null;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("stepNo", step);
            m.put("action", a.path("action").asString());
            m.put("value", a.path("value").isString() ? a.path("value").asString() : null);
            m.put("reason", a.path("reason").asString(""));
            return m;
        } catch (JacksonException e) {
            return null;
        }
    }

    /** 호출 순번을 단계마다 이어서 매기고, 쓴 양을 센다 */
    private AiRunLoop.Recorder recorder(Session s) {
        int seq = s.seq, turn = s.turn;
        AiRunLoop.Recorder db = s.recorder == null ? s.recorder = engine.store().recorder(s.runId, s.def) : s.recorder;
        return new AiRunLoop.Recorder() {
            @Override public void modelStarted(AiRunLoop.ModelStart m) {
                db.modelStarted(new AiRunLoop.ModelStart(seq + m.seq(), turn + m.turn(), m.attempt(), m.retryOfSeq() == null ? null : seq + m.retryOfSeq(), m.upper()));
                synchronized (s) {
                    s.seq = seq + m.seq();
                    s.turn = turn + m.turn();
                    s.modelCalls++;
                    if (m.attempt() > 1) s.retries++;
                }
            }

            @Override public void modelNotCalled(int n) {
                db.modelNotCalled(seq + n);
                synchronized (s) { s.modelCalls--; }
            }

            @Override public void modelEnded(AiRunLoop.ModelEnd m) {
                synchronized (s) {
                    s.input += m.charge().usage().input() + m.charge().usage().cacheRead() + m.charge().usage().cacheWrite();
                    s.output += m.charge().usage().output();
                    if (m.charge().confirmed()) s.cost = s.cost.add(m.charge().cost());
                    else s.estimated = s.estimated.add(m.charge().cost());
                }
                db.modelEnded(new AiRunLoop.ModelEnd(seq + m.seq(), m.charge(), m.stop(), m.error(), m.vendorCode(), m.requestId(), m.model(), m.permitWait()));
            }
        };
    }

    /** s를 잠근 채 부른다. 끝나면 쓰지 않은 예약이 같은 UPDATE에서 풀린다 */
    private void finish(Session s, End end, Failure failure) {
        if (s.end != null) return;
        s.end = end;
        s.failure = failure;
        s.endedNano = System.nanoTime();
        s.allowance.close();
        save(s.runId, s.me, end, failure, null);
        engine.release(s.runId);
    }

    private void save(long runId, AiSubject.Admin me, End end, Failure failure, AiAnswer answer) {
        try {
            engine.store().finishParent(runId, List.of(), me, end, failure, answer);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.error("가상 고객 저장 실패. 만료되면 서버 중단으로 닫힘: 실행 {} {}", runId, e.getClass().getSimpleName());
        }
    }

    public Map<String, Object> get(AiSubject.Admin me, String runNo) {
        Session s = sessions.get(runNo);
        if (s != null && s.me.adminUserId() == me.adminUserId()) synchronized (s) { return view(s); }
        Run r = mapper.findCustomer(runNo, me.adminUserId());
        if (r == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("runNo", runNo);
        m.put("status", r.aiRunStatusCd);
        m.put("next", null);
        if (r.failureReasonCd != null) m.put("failure", Map.of("code", r.failureReasonCd));
        return m;
    }

    /** 그 고객만 끝낸다. 모델을 기다리는 중이면 답이 온 뒤 정산하고 끝난다. 가상 고객이 아니면 null */
    public Asked cancel(AiSubject.Admin me, String runNo) {
        Session s = sessions.get(runNo);
        if (s == null || s.me.adminUserId() != me.adminUserId()) {
            Map<String, Object> old = get(me, runNo);
            return old == null ? null : new Asked(old, false);
        }
        synchronized (s) {
            if (s.end != null) return new Asked(view(s), false);
            s.canceled.set(true);
            if (!s.busy) finish(s, End.CANCELED, null);
            return new Asked(view(s), true);
        }
    }

    /** 부모를 취소하면 고객도 모두 끝낸다 */
    public void cancelAll(AiSubject.Admin me, String parentNo) {
        Run p = mapper.findOwn(parentNo, null, me.adminUserId());
        if (p == null) return;   // 보통 실행의 취소도 여기를 지난다. 가상 고객 시험이 아니면 함께 멈출 고객이 없다
        long parentId = p.aiRunId;
        sessions.values().stream().filter(s -> s.parentId == parentId).forEach(s -> cancel(me, s.runNo));
    }

    private static Map<String, Object> view(Session s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("runNo", s.runNo);
        m.put("status", s.end == null ? "RUNNING" : s.end.name());
        m.put("next", s.next);
        BigDecimal spent = s.allowance.spent(), cap = s.def.caps().cost();
        m.put("used", Map.of("steps", s.step, "modelCalls", s.modelCalls, "retries", s.retries, "inputTokens", s.input, "outputTokens", s.output, "costUsd", s.cost, "estimatedUsd", s.estimated,
                "reservedUsd", s.end != null ? BigDecimal.ZERO : cap.subtract(s.cost).subtract(s.estimated).max(BigDecimal.ZERO)));
        m.put("left", Map.of("steps", s.maxSteps - s.step, "modelCalls", Math.max(0, s.maxSteps - s.modelCalls), "inputTokens", Math.max(0, s.def.caps().inputTokens() - s.input), "outputTokens", Math.max(0, s.def.caps().outputTokens() - s.output),
                "costUsd", cap.subtract(spent).max(BigDecimal.ZERO)));
        if (s.failure != null) m.put("failure", Map.of("code", s.failure.name()));
        return m;
    }

    /** 1분마다: 10분이 지난 고객을 끝내고, 고객이 모두 끝난 부모를 닫고, 오래된 것을 메모리에서 지운다 */
    void tidy() {
        for (Session s : sessions.values()) synchronized (s) {
            try (ActorContext.Scope ignored = ActorContext.open(s.me.actor())) {
                if (s.end == null && !s.busy && s.canceled.get()) finish(s, End.CANCELED, null);
                if (s.end == null && !s.busy && System.nanoTime() - s.deadline >= 0) finish(s, End.FAILED, Failure.TIMEOUT);
            }
            if (s.end != null && System.nanoTime() - s.endedNano > KEEP.toNanos()) sessions.remove(s.runNo);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        for (Run p : mapper.findOpenTestRuns()) {
            if (p.startedAt == null || !now.isAfter(p.startedAt.plus(OPEN)) && p.cancelRequestedAt == null) {
                engine.store().extend(p.aiRunId);
                continue;
            }
            List<Run> children = mapper.findChildren(p.aiRunId);
            if (children.stream().anyMatch(c -> c.endedAt == null)) {
                engine.store().extend(p.aiRunId);
                continue;
            }
            List<String> no = List.copyOf(refused.getOrDefault(p.aiRunId, List.of()));
            AiSubject.Admin me = new AiSubject.Admin(p.adminUserId, 0);
            try (ActorContext.Scope ignored = ActorContext.open(me.actor())) {
                closeParent(p, children, no);
            }
        }
    }

    /**
     * 부모의 상태는 고객들의 끝을 따른다 (구현 명세): 모두 성공 = 성공, 하나 이상 성공 = 일부 성공, 성공이 없음 = 실패. 고객의 성공은 실행이 끝났다는 뜻이고 살 수 있었는지는 판정(verdictCd)에 있다.
     * 실패 사유는 고객에게 가장 많은 것, 같은 수면 앞 순번의 것. 아무도 시작하지 못했으면 시작하지 못한 까닭. 사람이 고객을 모두 멈춘 시험은 취소
     */
    private void closeParent(Run p, List<Run> children, List<String> missing) {
        long good = children.stream().filter(c -> "SUCCEEDED".equals(c.aiRunStatusCd)).count();
        List<String> why = children.stream().map(c -> c.failureReasonCd).filter(java.util.Objects::nonNull).toList();
        Run r = new Run();
        r.aiRunId = p.aiRunId;
        r.endedAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (p.cancelRequestedAt != null) r.aiRunStatusCd = "CANCELED";
        else if (good > 0) r.aiRunStatusCd = good == children.size() && missing.isEmpty() ? "SUCCEEDED" : "PARTIALLY_SUCCEEDED";
        else if (why.isEmpty() && !children.isEmpty()) r.aiRunStatusCd = "CANCELED";
        else {
            r.aiRunStatusCd = "FAILED";
            r.failureReasonCd = !why.isEmpty() ? why.stream().max(java.util.Comparator.comparingInt((String w) -> java.util.Collections.frequency(why, w)).thenComparing(w -> -why.indexOf(w))).orElseThrow()
                    : !missing.isEmpty() && missing.stream().allMatch(x -> x.endsWith(" BUDGET")) ? "COST_LIMIT" : "INTERNAL";
        }
        engine.store().closeTestRun(r, new AiAnswer("고객 " + children.size() + "명: 실행 끝남 " + good + ", 실행 실패 " + why.size() + ", 취소 " + (children.size() - good - why.size()) + ". 과업을 해냈는지는 고객마다의 판정을 보세요.", List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), missing));
        if (good > 0) refused.remove(p.aiRunId);   // 답에 적었다. 성공이 없으면 답이 없으므로 시작하지 못한 고객은 메모리에 남긴다
    }

    List<String> refused(long parentId) { return List.copyOf(refused.getOrDefault(parentId, List.of())); }

    private Run parent(AiSubject.Admin me, String runNo) {
        Run p = mapper.findOwn(runNo, null, me.adminUserId());
        AiDefinition d = p == null ? null : engine.definitions().get(p.aiAgentCd);
        if (d == null || !d.customers()) throw new BusinessException(ErrorCode.AI_NOT_FOUND, "없는 시험입니다.");
        return p;
    }

    private Session own(AiSubject.Admin me, String runNo) {
        Session s = sessions.get(runNo);
        if (s != null && s.me.adminUserId() == me.adminUserId()) return s;
        if (mapper.findCustomer(runNo, me.adminUserId()) != null) throw conflict("끝난 고객입니다.");
        throw new BusinessException(ErrorCode.AI_NOT_FOUND, "없는 고객입니다.");
    }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.AI_REQUEST_KEY_REUSED, m); }
}
