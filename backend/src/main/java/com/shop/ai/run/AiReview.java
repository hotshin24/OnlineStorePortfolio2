package com.shop.ai.run;

import com.shop.ai.agent.AdReviewChecks;
import com.shop.ai.agent.AdReviewChecks.Check;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswer.Table;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.engine.AiRejectedException;
import com.shop.ai.engine.AiRunAllowance;
import com.shop.ai.engine.AiRunExecutor;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.engine.AiRunLoop.End;
import com.shop.ai.engine.AiRunLoop.Failure;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * 표시·광고 점검(#16): 부모 하나와 자식 셋 (구현 명세 #16). 찾는 것은 코드이고 모델은 자식마다 앞의 것을 설명만 한다.
 * 찾은 목록은 모델을 부르기 전에 자식 행에 모두 저장하므로, 설명이 실패하거나 서버가 꺼져도 남는다. 부모는 모델을 부르지 않고 코드로 합친다.
 * 시간, 호출 수, 토큰, 비용은 부모와 자식이 한 몫을 함께 쓰고 비용은 부모 행이 맡는다.
 */
class AiReview {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AiReview.class);

    private static final int EXPLAIN = 8;
    private static final Map<String, String> LABELS = Map.of("field", "칸", "sentence", "문장", "word", "낱말", "group", "종류", "item", "빠진 항목", "color", "컬러",
            "shownPrice", "보이는 가격 (원)", "basePrice", "비교 기준가 (원)", "lowestIn20Days", "앞 20일 최저가 (원)", "ok", "기준과 비교");
    /** 모델은 찾은 줄마다 무엇을 확인할지의 종류만 고르고 문장은 서버가 쓴다: 법을 어겼다거나 괜찮다고 말할 자리를 두지 않는다 (켜기-점검 A) */
    enum Look {
        EVIDENCE("시험 성적서나 인증서 같은 근거 자료가 있는지"), MATERIAL("소재나 이름으로 쓴 말인지, 고시의 소재와 같은지"), NOTICE("상품 고시에 적은 내용과 같은지"), BASIS("무엇과 비교한 말인지, 비교한 자료가 있는지"),
        PERIOD("적용되는 기간이나 조건이 함께 적혀 있는지"), PRICE("비교 기준가와 그 기간의 판매 기록"), FILL("비어 있는 내용");
        final String what;
        Look(String what) { this.what = what; }
    }

    private static final java.util.regex.Pattern CHOICE = java.util.regex.Pattern.compile("([A-H]):([A-Z]+)");

    /** @param rows 모델에 준 줄. 답의 A는 첫 줄 */
    static List<String> toLook(List<String> chosen, List<Map<String, Object>> rows) {
        List<String> out = new ArrayList<>();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (String c : chosen) {
            var m = CHOICE.matcher(c.strip());
            if (!m.matches() || m.group(1).charAt(0) - 'A' >= rows.size() || !seen.add(m.group(1).charAt(0) - 'A')) continue;
            Look look = java.util.Arrays.stream(Look.values()).filter(l -> l.name().equals(m.group(2))).findFirst().orElse(null);
            if (look == null) continue;
            Map<String, Object> r = rows.get(m.group(1).charAt(0) - 'A');
            String at = r.containsKey("word") ? r.get("field") + "의 \"" + r.get("word") + "\"" : r.containsKey("item") ? "\"" + r.get("item") + "\"" : r.get("color") + " 컬러의 할인 표시";
            out.add("AI가 고른 확인할 점: " + at + " - " + look.what + (look == Look.PRICE || look == Look.FILL ? "을 확인해 주세요." : " 확인해 주세요."));
        }
        return out;
    }

    private static final AiAnswerReader.Rules RULES = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), true);

    private final AiRunStore store;
    private final AiRunLoop loop;
    private final AiRunExecutor executor;
    private final AdReviewChecks checks;

    AiReview(AiRunStore store, AiRunLoop loop, AiRunExecutor executor, AdReviewChecks checks) {
        this.store = store;
        this.loop = loop;
        this.executor = executor;
        this.checks = checks;
    }

    /** @param explained 설명까지 끝났거나 설명할 것이 없음. 아니면 목록만 있다 */
    private record Part(Check check, long runId, AiAnswer answer, boolean explained, Failure failure) {}

    void run(long runId, AiDefinition def, AiSubject.Admin me, String styleNo, BooleanSupplier canceled) throws Exception {
        AiRunAllowance allowance = new AiRunAllowance(def.caps());
        List<Part> parts = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        End end = null;
        Failure failure = null;
        boolean interrupted = false;
        try {
            Boolean found = store.openChildren(() -> {
                if (!store.alive(me) || !store.permitted(me, "PRD_STYLE:READ")) return null;
                List<Check> all = checks.run(me.adminUserId(), styleNo);
                if (all == null) return false;
                for (Check c : all) {
                    if (c.code().equals("check_price_display") && !store.permitted(me, "PRD_PRICE_CHANGE:READ")) {
                        missing.add(c.name() + " 점검 (권한 없음)");
                        continue;
                    }
                    AiAnswer list = answer(c, List.of());
                    parts.add(new Part(c, store.insertChild(runId, parts.size() + 1, list), list, false, null));
                }
                return true;
            });
            if (found == null) {
                end = End.FAILED;
                failure = Failure.SUBJECT_REVOKED;
            } else if (!found) {
                store.finishParent(runId, List.of(), me, End.SUCCEEDED, null, text("그 상품을 찾을 수 없거나 볼 수 없습니다."));
                return;
            } else {
                List<Callable<Part>> work = parts.stream().map(p -> (Callable<Part>) () -> explain(p, def, allowance, me, styleNo, canceled)).toList();
                List<AiRunExecutor.Branch<Part>> done = executor.fork(work, def.timing().total());
                for (int i = 0; i < done.size(); i++) {
                    Part p = parts.get(i);
                    parts.set(i, done.get(i).ok() ? done.get(i).value() : new Part(p.check(), p.runId(), p.answer(), false, Failure.TIMEOUT));
                }
            }
        } catch (AiRunLoop.StoppedException e) {
            end = End.CANCELED;
        } catch (InterruptedException e) {   // 앱을 끄는 중
            interrupted = true;
            end = End.FAILED;
            failure = Failure.SERVER_STOPPED;
        } catch (Exception e) {   // 어떤 오류에도 아래에서 부모와 자식을 닫는다 (D21). 화면이 만료까지 기다리지 않게
            StackTraceElement at = e.getStackTrace().length > 0 ? e.getStackTrace()[0] : null;
            log.error("표시·광고 점검 내부 오류: 실행 {} {} {}", runId, e.getClass().getName(), at);
            end = End.FAILED;
            failure = e instanceof AiRejectedException ? Failure.TIMEOUT : Failure.INTERNAL;
        } finally {
            allowance.close();
        }
        interrupted |= Thread.interrupted();
        if (canceled.getAsBoolean()) {
            end = End.CANCELED;
            failure = null;
        } else if (end == null && parts.stream().anyMatch(p -> p.failure() == Failure.SUBJECT_REVOKED)) {
            end = End.FAILED;
            failure = Failure.SUBJECT_REVOKED;
        }
        AiAnswer answer = null;
        if (end == null) {
            parts.stream().filter(p -> !p.explained()).forEach(p -> missing.add(p.check().name() + " 설명"));
            answer = merge(parts.stream().map(Part::answer).toList(), missing);
            end = missing.isEmpty() ? End.SUCCEEDED : End.PARTIALLY_SUCCEEDED;
        }
        store.finishParent(runId, parts.stream().map(Part::runId).toList(), me, end, failure, answer);
        if (interrupted) Thread.currentThread().interrupt();
    }

    private Part explain(Part p, AiDefinition def, AiRunAllowance allowance, AiSubject me, String styleNo, BooleanSupplier canceled) {
        List<Map<String, Object>> toExplain = p.check().findings().stream().filter(f -> !"맞음".equals(f.get("ok"))).limit(EXPLAIN).toList();
        if (toExplain.isEmpty()) {
            store.endChild(p.runId(), End.SUCCEEDED, null, null);
            return new Part(p.check(), p.runId(), p.answer(), true, null);
        }
        Map<String, Object> given = new LinkedHashMap<>();
        given.put("check", p.check().name());
        given.put("styleNo", styleNo);
        given.put("totalCnt", p.check().findings().size());
        List<Map<String, Object>> lettered = new ArrayList<>();
        for (Map<String, Object> f : toExplain) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("line", String.valueOf((char) ('A' + lettered.size())));
            m.putAll(f);
            lettered.add(m);
        }
        given.put("rows", lettered);
        String prompt = AiRunStore.JSON.writeValueAsString(given);
        AiRunLoop.Agent agent = new AiRunLoop.Agent(def.code(), def.model(), def.instruction(), List.of(), def.timing(), def.options(), def.resultSchema(), def.units());
        AiRunLoop.Result r = loop.run(agent, allowance, me, prompt, canceled, store.recorder(p.runId(), def));
        AiAnswer said = r.end() != End.SUCCEEDED ? null : AiAnswerReader.read(r.answer(), prompt, Map.<String, Outcome>of(), RULES);
        List<String> points = said == null ? List.of() : toLook(said.checkPoints(), toExplain);
        boolean good = !points.isEmpty();
        Failure failure = r.end() != End.SUCCEEDED ? r.failure() : good ? null : Failure.BAD_REPLY;
        AiAnswer a = good ? answer(p.check(), points) : p.answer();
        store.endChild(p.runId(), good ? End.SUCCEEDED : r.end() == End.CANCELED ? End.CANCELED : End.FAILED, failure, good ? a : null);
        return new Part(p.check(), p.runId(), a, good, failure);
    }

    private static AiAnswer text(String t) { return new AiAnswer(t, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()); }

    /** 검사 하나의 답. 찾은 줄을 줄이지 않는다 */
    private static AiAnswer answer(Check c, List<String> points) {
        List<Map<String, Object>> f = c.findings();
        long bad = f.stream().filter(m -> "다름".equals(m.get("ok"))).count();
        String count = f.isEmpty() ? "확인할 곳이 없습니다." : f.getFirst().containsKey("ok") ? "컬러 " + f.size() + "개 가운데 " + bad + "개가 다릅니다." : f.size() + "건을 찾았습니다.";
        List<Table> tables = new ArrayList<>();
        if (!f.isEmpty()) {
            List<String> cols = List.copyOf(f.getFirst().keySet());
            tables.add(new Table(c.name() + " (전체 " + f.size() + "건, 코드 규칙이 찾음" + (points.isEmpty() ? "" : ", 설명 " + points.size() + "건") + ")", cols.stream().map(k -> LABELS.getOrDefault(k, k)).toList(),
                    f.stream().map(m -> cols.stream().map(k -> Objects.toString(m.get(k), "-")).toList()).toList()));
        }
        return new AiAnswer(c.name() + ": " + count + " " + c.note(), tables, List.of(), points, List.of(), List.of(), List.of(), List.of());
    }

    /** 문구 → 고시 → 가격 순으로 이어 붙인다 */
    static AiAnswer merge(List<AiAnswer> parts, List<String> missing) {
        return new AiAnswer(parts.stream().map(AiAnswer::text).collect(Collectors.joining("\n")), parts.stream().flatMap(a -> a.tables().stream()).toList(), List.of(),
                parts.stream().flatMap(a -> a.checkPoints().stream()).toList(), List.of(), List.of(), List.of(), List.copyOf(missing));
    }
}
