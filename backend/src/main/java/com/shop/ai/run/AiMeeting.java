package com.shop.ai.run;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswer.Table;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.engine.AiRejectedException;
import com.shop.ai.engine.AiRunAllowance;
import com.shop.ai.engine.AiRunAllowance.Keep;
import com.shop.ai.engine.AiRunExecutor;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.engine.AiRunLoop.End;
import com.shop.ai.engine.AiRunLoop.Failure;
import com.shop.ai.tool.AiSubject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

/**
 * 운영 회의실(#15). 총괄이 정해진 네 도우미 가운데 필요한 것을 고르고 질문을 나눈다 → 고른 도우미가 자식 실행으로 각자의 도구를 써서 답한다 → 총괄이 모은다.
 * 호출 수, 토큰, 비용, 시간은 한 몫이다. 자식은 요청한 관리자의 권한으로 돌고, 볼 수 없는 부분은 실행하지 않고 빠진 부분에 적는다.
 * 결과를 낸 부분 = 답이 검사를 통과했고 성공한 도구 조회가 하나 이상인 자식. 조회가 0건이어도 결과다. 하나도 없으면 회의는 실패다(일부 성공이 아니다).
 * 보고서의 숫자는 자식의 답과 질문에 있는 것만 통과한다. 표와 출처는 자식의 것을 서버가 그대로 옮긴다. 하나가 실패해도 보고서는 나온다.
 */
class AiMeeting {

    /** 시작하지 못한 부분의 까닭. 모델을 부르지 않은 자식 행에 저장하고, 부른 뒤의 실패와 나눠 센다 (AI-226 B) */
    enum Skip {
        NOT_PERMITTED(" (권한 없음)"), NOT_AVAILABLE(" (지금 쓸 수 없음)");

        final String told;

        Skip(String told) { this.told = told; }

        static boolean is(String reason) { return java.util.Arrays.stream(values()).anyMatch(s -> s.name().equals(reason)); }
    }

    private static final Logger log = LoggerFactory.getLogger(AiMeeting.class);

    /** 부를 수 있는 도우미. 총괄이 다른 이름을 적으면 버린다 */
    static final List<String> MEMBERS = List.of("SALES_ANALYST", "OPERATIONS_ASSISTANT", "PRICE_REVIEW", "DAILY_CHECK_EXPLAINER");

    /** 자식 하나가 모델을 부르는 수. 보통 자료를 읽고(1) 답한다(1). 1(나누기) + 2 × 4 + 1(모으기) = 10이고 상한은 재시도를 더해 모두 12 (AI-102 A) */
    private static final int CHILD_CALLS = 3, QUESTION = 1_000;
    private static final long REPORT_INPUT = 30_000;

    /** 총괄에게 지금 어느 단계인지 알리는 말. 지시문(resources/ai)이 이 말로 두 단계를 나눈다 */
    static final String PLAN = "[단계: 나누기]\n", REPORT = "[단계: 모으기]\n";

    static final Map<String, Object> PLAN_SCHEMA = Map.of("type", "object", "additionalProperties", false, "required", List.of("parts"), "properties", Map.of("parts", Map.of("type", "array", "items",
            Map.of("type", "object", "additionalProperties", false, "required", List.of("agent", "question"), "properties", Map.of("agent", Map.of("type", "string", "enum", MEMBERS), "question", Map.of("type", "string"))))));

    private final AiRunStore store;
    private final AiRunLoop loop;
    private final AiRunExecutor executor;
    private final Map<String, AiDefinition> definitions;
    private final AiVersionService versions;
    /** 이 수량 이하면 재고가 적다고 본다. 고객 화면의 "남은 수량"과 같은 정책값 */
    private final java.util.function.IntSupplier lowStock;

    AiMeeting(AiRunStore store, AiRunLoop loop, AiRunExecutor executor, Map<String, AiDefinition> definitions, AiVersionService versions, java.util.function.IntSupplier lowStock) {
        this.lowStock = lowStock;
        this.store = store;
        this.loop = loop;
        this.executor = executor;
        this.definitions = definitions;
        this.versions = versions;
    }

    private record Task(AiDefinition def, String question) {}

    private record Part(Task task, long runId, AiAnswer answer, Failure failure, boolean read, List<MeetingConflicts.Seen> seen, List<AiAnswer.Basis> basis) {
        Part(Task task, long runId, AiAnswer answer, Failure failure, boolean read) { this(task, runId, answer, failure, read, List.of(), List.of()); }

        /** 결과를 냈는가 */
        boolean produced() { return answer != null && read; }
    }

    private record Outcome(End end, Failure failure, AiAnswer answer) {}

    void run(long runId, AiDefinition def, AiSubject.Admin me, String prompt, BooleanSupplier canceled) throws Exception {
        AiRunAllowance allowance = new AiRunAllowance(def.caps());
        List<Long> children = new ArrayList<>();
        Outcome o;
        boolean interrupted = false;
        try {
            o = meet(runId, def, me, prompt, canceled, allowance, children);
        } catch (AiRunLoop.StoppedException e) {
            o = new Outcome(End.CANCELED, null, null);
        } catch (InterruptedException e) {   // 앱을 끄는 중
            interrupted = true;
            o = new Outcome(End.FAILED, Failure.SERVER_STOPPED, null);
        } catch (Exception e) {
            StackTraceElement at = e.getStackTrace().length > 0 ? e.getStackTrace()[0] : null;
            log.error("운영 회의실 내부 오류: 실행 {} {} {}", runId, e.getClass().getName(), at);
            o = new Outcome(End.FAILED, e instanceof AiRejectedException ? Failure.TIMEOUT : Failure.INTERNAL, null);
        } finally {
            allowance.close();
        }
        interrupted |= Thread.interrupted();
        if (canceled.getAsBoolean()) o = new Outcome(End.CANCELED, null, null);
        store.finishParent(runId, children, me, o.end(), o.failure(), o.answer());
        if (interrupted) Thread.currentThread().interrupt();
    }

    private Outcome meet(long runId, AiDefinition def, AiSubject.Admin me, String prompt, BooleanSupplier canceled, AiRunAllowance allowance, List<Long> children) throws Exception {
        long end = allowance.deadline(def.timing().total()), forReport = def.timing().total().toNanos() / 4;
        int most = def.childLimit(), reply = def.caps().requestOutputTokens();

        // 1. 나누기
        AiRunLoop.Recorder own = numbered(store.recorder(runId, def));
        AiRunLoop.Result planned = loop.run(chief(def, PLAN_SCHEMA), allowance.share(2, new Keep(1 + CHILD_CALLS, REPORT_INPUT, 2L * reply)), me, PLAN + prompt, canceled, own);
        if (planned.end() != End.SUCCEEDED) return new Outcome(planned.end(), planned.failure(), null);
        List<Task> tasks = tasks(planned.answer());
        if (tasks == null) return new Outcome(End.FAILED, Failure.BAD_REPLY, null);
        if (tasks.isEmpty()) return new Outcome(End.SUCCEEDED, null, text("매출, 주문·재고 운영, 가격 결재, 매일 검증을 정리할 수 있습니다. 어느 부분을 볼지 알려 주세요.", List.of()));

        // 2. 자식: 볼 수 없거나 쓸 수 없는 부분은 까닭만 자식 행으로 남기고 모델을 부르지 않는다
        List<String> missing = new ArrayList<>();
        List<Part> parts = new ArrayList<>();
        Boolean alive = store.openChildren(() -> {
            if (!store.alive(me)) return false;
            int sn = 0;
            for (Task t : tasks) {
                Long version = versions.usable(t.def());
                Skip skip = t.def().startPermissions().stream().noneMatch(p -> store.permitted(me, p)) ? Skip.NOT_PERMITTED
                        : version == null || !t.def().model().equals(def.model()) || !t.def().vendor().equals(def.vendor()) ? Skip.NOT_AVAILABLE : null;
                // 몫은 시작할 수 있는 부분만 쓴다: 앞의 볼 수 없는 부분 때문에 볼 수 있는 부분이 빠지지 않게
                if (skip == null && parts.size() >= most) missing.add(t.def().name() + " (한 번에 " + most + "부분까지)");
                else if (skip == null) parts.add(new Part(t, store.insertChild(runId, ++sn, version, t.question(), null), null, null, false));
                else {
                    missing.add(t.def().name() + skip.told);
                    store.insertSkipped(runId, ++sn, versions.registered(t.def()), skip.name());
                }
            }
            return true;
        });
        if (!alive) return new Outcome(End.FAILED, Failure.SUBJECT_REVOKED, null);
        parts.forEach(p -> children.add(p.runId()));
        if (parts.isEmpty()) return new Outcome(End.FAILED, Failure.INTERNAL, null);   // 까닭은 부분마다 자식 행에 있다

        List<Callable<Part>> work = parts.stream().map(p -> (Callable<Part>) () -> answer(p, allowance.share(CHILD_CALLS, new Keep(1, REPORT_INPUT, reply)), me, prompt, canceled)).toList();
        List<AiRunExecutor.Branch<Part>> done = executor.fork(work, Duration.ofNanos(Math.max(1_000_000, end - forReport - System.nanoTime())));
        for (int i = 0; i < done.size(); i++) {
            Part p = parts.get(i);
            if (done.get(i).ok()) parts.set(i, done.get(i).value());
            else {
                store.endChild(p.runId(), End.FAILED, Failure.TIMEOUT, null);
                parts.set(i, new Part(p.task(), p.runId(), null, Failure.TIMEOUT, false));
            }
        }
        if (canceled.getAsBoolean()) return new Outcome(End.CANCELED, null, null);
        if (parts.stream().anyMatch(p -> p.failure() == Failure.SUBJECT_REVOKED)) return new Outcome(End.FAILED, Failure.SUBJECT_REVOKED, null);
        for (Part p : parts) if (!p.produced()) missing.add(p.task().def().name() + (p.answer() != null ? " (조회한 자료 없음)" : p.failure() == Failure.TIMEOUT ? " (시간 초과)" : " (답을 만들지 못함)"));
        List<Part> good = parts.stream().filter(Part::produced).toList();
        if (good.isEmpty()) return new Outcome(End.FAILED, most(parts), null);

        // 3. 모으기
        // 서버가 글을 쓰는 부분(가격 결재)은 총괄에게 주지 않는다: 총괄이 다시 쓰면 권하는 말이 섞일 수 있다 (AI-141 B). 그 부분의 문장은 화면에 그대로 나온다
        List<Part> fixed = good.stream().filter(AiMeeting::fixed).toList(), told = good.stream().filter(p -> !fixed(p)).toList();
        List<String> names = fixed.stream().map(p -> p.task().def().name()).toList();
        List<MeetingConflicts.Seen> seen = good.stream().flatMap(p -> p.seen().stream()).toList();
        AiAnswer.Meeting found = new AiAnswer.Meeting(MeetingConflicts.find(seen, lowStock.getAsInt()), MeetingConflicts.notCompared(seen), good.stream().flatMap(p -> p.basis().stream()).distinct().toList());
        if (told.isEmpty()) return new Outcome(missing.isEmpty() ? End.SUCCEEDED : End.PARTIALLY_SUCCEEDED, null, whole(null, good, missing, found));   // 모을 글이 없다
        String given = REPORT + prompt + "\n[부분별 답]\n" + AiRunStore.JSON.writeValueAsString(Map.of("parts", told.stream().map(AiMeeting::told).toList(), "missing", missing, "writtenByServer", names,
                "conflicts", found.conflicts().stream().filter(c -> c.sides().stream().noneMatch(s -> names.contains(s.agent()))).toList(), "notCompared", found.notCompared(),
                "basis", found.basis().stream().filter(b -> !names.contains(b.agent())).toList()));
        AiRunLoop.Result r = loop.run(chief(def, def.resultSchema()), allowance, me, given, canceled, own);
        if (r.end() == End.CANCELED || r.failure() == Failure.SUBJECT_REVOKED || r.failure() == Failure.SERVER_STOPPED) return new Outcome(r.end(), r.failure(), null);
        AiAnswer report = r.end() != End.SUCCEEDED ? null
                : AiAnswerReader.read(r.answer(), given, Map.of(), new AiAnswerReader.Rules(store.menus(me), def.labels(), Map.of(), AiCatalog.TOOL_NAMES, true));
        if (report == null) missing.add("종합 보고");
        else missing.addAll(report.missingParts());
        return new Outcome(missing.isEmpty() ? End.SUCCEEDED : End.PARTIALLY_SUCCEEDED, null, whole(report, good, missing, found));
    }

    private static boolean fixed(Part p) { return AiCatalog.phrases(p.task().def().code()) != null; }

    /** 가격 결재를 가리키는 말과 결정을 말하는 말이 한 문장에 함께 있을 때만 가격 결재에 대한 판단으로 본다. 배송 사고나 템플릿의 승인은 관리자가 할 일이라 남긴다 */
    private static final java.util.regex.Pattern PRICE = java.util.regex.Pattern.compile("(?i)PCR-|가격|할인|인하|인상|특가|세일|마크다운|한도|\\b(?:price|discount|markdown|sale)\\b"),
            THAT = java.util.regex.Pattern.compile("(?<![가-힣])(?:그|이|해당|위|저) ?(?:요청|건|안|품번|상품)(?![가-힣]{2,}\\S)|[A-Z]{2,4}[0-9]{2}[A-Z]{2,4}[0-9]{3}"),
            DECIDE = java.util.regex.Pattern.compile("(?i)승인|반려(?!견|동물|묘)|결재|허가|허락|수락|거절|동의|통과|받아들|받아 들|문제(?:가|는|될 것이|될 게)? ?없|\\bOK\\b|오케이|\\b(?:approv|reject|accept|recommend)"),
            GO = java.util.regex.Pattern.compile("(?:진행|시작|적용|반영|처리|실행)(?:하|해|시|을|를)|괜찮|무방|낫습|좋겠|좋습|적절|타당|합리");

    static boolean judgesPrice(String s) {
        boolean decide = DECIDE.matcher(s).find();
        return PRICE.matcher(s).find() && (decide || GO.matcher(s).find()) || THAT.matcher(s).find() && (decide || GO.matcher(s).find() && s.matches("(?s).*(?:해도|셔도|하세요|하십시오|시면 됩|하면 됩|편이|좋겠|괜찮|무방).*"));
    }

    static List<String> sentences(String text) { return List.of(text.split("(?<=[.!?] )|(?<=\n)")); }

    private static AiRunLoop.Agent chief(AiDefinition def, Map<String, Object> schema) {
        return new AiRunLoop.Agent(def.code(), def.model(), def.instruction(), List.of(), def.timing(), def.options(), schema, def.units());
    }

    private Part answer(Part p, AiRunAllowance share, AiSubject.Admin me, String prompt, BooleanSupplier canceled) {
        AiDefinition d = p.task().def();
        AiRunLoop.Result r = loop.run(d.agent(), share, me, prompt + "\n[맡은 부분] " + p.task().question() + "\n맡은 부분만 답한다. 자료는 한 번에 모두 조회한다.", canceled, store.recorder(p.runId(), d));
        // 총괄이 쓴 질문의 숫자는 근거가 아니다. 원래 질문과 도구 결과에 있는 숫자만 통과한다
        AiAnswer a = store.finishChild(p.runId(), d, me, prompt, r);
        List<MeetingConflicts.Seen> seen = new ArrayList<>();
        if (a != null) AiAnswerReader.usedRows(r.answer(), r.evidence()).forEach((ref, rows) -> seen.add(MeetingConflicts.seen(d.name(), r.evidence().get(ref), rows.stream().map(x -> (Integer) x.get("row")).distinct().toList())));
        return new Part(p.task(), p.runId(), a, a != null ? null : r.end() == End.SUCCEEDED ? Failure.BAD_REPLY : r.failure(), !r.evidence().isEmpty(), seen,
                r.evidence().values().stream().filter(com.shop.ai.tool.AiToolGate.Outcome::ok).map(o -> basis(d.name(), o)).toList());
    }

    /** 부분마다 무엇을 기준으로 읽었는지. 기간이나 담당 범위가 다른 숫자를 나란히 견주지 않게 보인다 */
    private static AiAnswer.Basis basis(String agent, com.shop.ai.tool.AiToolGate.Outcome o) {
        Object from = o.conditions().get("from"), to = o.conditions().get("to");
        String scope = o.warehouses() != null ? o.warehouses().all() ? "모든 창고" : "담당 창고" : o.brands() != null ? o.brands().all() ? "모든 브랜드" : "담당 브랜드" : null;
        return new AiAnswer.Basis(agent, AiCatalog.TOOL_NAMES.getOrDefault(o.tool(), o.tool()), from == null || to == null ? null : from + " ~ " + to, scope, o.asOf() == null ? null : o.asOf().toString(), !o.truncated());
    }

    /** 가장 많은 실패 사유, 같은 수면 앞 순번의 것. 자료 없이 답만 한 자식은 쓸 답을 만들지 못한 것으로 센다 */
    private static Failure most(List<Part> parts) {
        Map<Failure, Integer> n = new LinkedHashMap<>();
        for (Part p : parts) n.merge(p.failure() == null ? Failure.BAD_REPLY : p.failure(), 1, Integer::sum);
        return n.entrySet().stream().reduce((a, b) -> b.getValue() > a.getValue() ? b : a).orElseThrow().getKey();
    }

    /** 읽을 수 없으면 null. 모르는 이름, 두 번 적은 이름, 빈 질문은 버린다 */
    private List<Task> tasks(String raw) {
        JsonNode parts;
        try {
            parts = AiRunStore.JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", "")).path("parts");
        } catch (JacksonException e) {
            return null;
        }
        if (!parts.isArray()) return null;
        List<Task> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode p : parts) {
            String code = p.path("agent").asString(""), q = p.path("question").asString("").strip();
            if (!MEMBERS.contains(code) || q.isEmpty() || definitions.get(code) == null || !seen.add(code)) continue;
            out.add(new Task(definitions.get(code), q.length() > QUESTION ? q.substring(0, QUESTION) : q));
        }
        return out;
    }

    private static Map<String, Object> told(Part p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", p.task().def().name());
        m.put("text", p.answer().text());
        m.put("tables", p.answer().tables());
        m.put("checkPoints", p.answer().checkPoints());
        m.put("missing", p.answer().missingParts());
        return m;
    }

    private static AiAnswer text(String t, List<String> missing) { return new AiAnswer(t, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.copyOf(missing)); }

    /** 총괄이 모으지 못했으면 부분별 답을 이어 붙인다 */
    private static AiAnswer whole(AiAnswer report, List<Part> parts, List<String> missing, AiAnswer.Meeting found) {
        List<Part> fixed = parts.stream().filter(AiMeeting::fixed).toList();
        // 총괄은 가격 결재의 글을 받지 않았으므로, 그것을 판단한 문장은 근거가 없다. 빼고 몇 개를 뺐는지 밝힌다. 가격 결재가 없는 회의에서는 빼지 않는다
        java.util.function.Predicate<String> drop = x -> !fixed.isEmpty() && judgesPrice(x);
        List<String> all = report == null ? List.of() : sentences(report.text()), checks = report == null ? List.of() : report.checkPoints();
        long out = Stream.concat(all.stream(), checks.stream()).filter(drop).count();
        String said = String.join("", all.stream().filter(drop.negate()).toList()).strip();
        if (said.isEmpty()) said = String.join("\n\n", parts.stream().filter(p -> !fixed(p)).map(p -> "[" + p.task().def().name() + "]\n" + p.answer().text()).toList());
        // 화면은 부분마다의 글을 아래에 그대로 보이므로 여기서는 어디에 있는지만 적는다. 다른 부분이 없으면 그 글이 보고서다
        String text = said.isEmpty() ? String.join("\n\n", fixed.stream().map(p -> "[" + p.task().def().name() + "]\n" + p.answer().text()).toList())
                : fixed.isEmpty() ? said : said + "\n" + String.join(", ", fixed.stream().map(p -> p.task().def().name()).toList()) + "의 답은 부분별 정리에 그대로 있습니다.";
        if (out > 0) text += "\n총괄의 문장 " + out + "개를 뺐습니다. 부분별 정리를 보세요.";
        List<Table> tables = parts.stream().flatMap(p -> p.answer().tables().stream().map(t -> new Table(p.task().def().name() + ": " + t.title(), t.columns(), t.rows(), t.rowPaths()))).toList();
        List<String> points = Stream.concat(report != null ? checks.stream().filter(drop.negate()) : parts.stream().filter(p -> !fixed(p)).flatMap(p -> p.answer().checkPoints().stream()),
                fixed.stream().flatMap(p -> p.answer().checkPoints().stream().map(c -> p.task().def().name() + ": " + c))).toList();
        return new AiAnswer(text, tables, Stream.concat(report == null ? Stream.of() : report.links().stream(), parts.stream().flatMap(p -> p.answer().links().stream())).distinct().toList(), points, List.of(), List.of(),
                parts.stream().flatMap(p -> p.answer().sources().stream()).filter(Objects::nonNull).distinct().toList(), missing.stream().distinct().toList(), null, null, found);
    }

    /** 총괄은 한 실행 행에 두 번(나누기, 모으기) 적는다. 순번이 이어지게 뒤의 것을 민다 */
    private static AiRunLoop.Recorder numbered(AiRunLoop.Recorder to) {
        return new AiRunLoop.Recorder() {
            private int last, base, turns, turnBase;

            private int seq(int s) { return base + s; }

            @Override public void modelStarted(AiRunLoop.ModelStart m) {
                if (m.seq() == 1 && last > 0) {
                    base = last;
                    turnBase = turns;
                }
                last = seq(m.seq());
                turns = turnBase + m.turn();
                to.modelStarted(new AiRunLoop.ModelStart(last, turns, m.attempt(), m.retryOfSeq() == null ? null : seq(m.retryOfSeq()), m.upper()));
            }

            @Override public boolean stillRunning() { return to.stillRunning(); }
            @Override public void modelNotCalled(int s) { to.modelNotCalled(seq(s)); }
            @Override public void modelEnded(AiRunLoop.ModelEnd m) {
                to.modelEnded(new AiRunLoop.ModelEnd(seq(m.seq()), m.charge(), m.stop(), m.error(), m.vendorCode(), m.requestId(), m.model(), m.permitWait()));
            }
        };
    }
}
