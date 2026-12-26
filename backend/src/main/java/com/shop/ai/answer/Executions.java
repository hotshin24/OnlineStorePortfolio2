package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswer.Done;
import com.shop.ai.answer.AiAnswer.Execution;
import com.shop.ai.answer.AiAnswer.Table;
import com.shop.ai.engine.AiRunLoop.Missed;
import com.shop.ai.tool.AiToolGate.Outcome;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** 답에 서버의 실행 상태를 붙이고, 조회하지 못한 것이 있으면 서버의 말로 밝힌다 (STB-156). 모델의 글에서 읽는 것은 표가 고른 줄 번호뿐이다 */
public final class Executions {

    static final String NOT_EXECUTED = "NOT_EXECUTED", FAILED = "FAILED", PARTIAL = "PARTIAL", AWAITING = "AWAITING_APPROVAL", COMPLETED = "COMPLETED";
    static final String ONLY_READ = "조회만 했습니다. 바뀐 자료가 없습니다.";
    private static final String NOT_FINE = "없거나 문제가 없다는 뜻이 아닙니다.";
    private static final int RECORDS = 10;
    /** 어떤 일의 기록인지 가리키는 번호. 앞의 것이 먼저다 */
    private static final List<String> IDS = List.of("requestNo", "paymentNo", "orderNo", "exceptionId", "runId", "styleNo");
    private static final List<String> STATUS = List.of("approvalStatus", "status", "stage");
    private static final Pattern WAITING = Pattern.compile("(?:결재|승인|검수) ?(?:대기|요청)");

    private Executions() {}

    /**
     * @param a 읽은 답. 읽을 수 없었으면 null이고, 조회하지 못한 것이 있을 때만 무엇을 못 했는지 적은 답으로 바꾼다
     * @return a가 null이고 조회하지 못한 것도 없으면 null
     */
    public static AiAnswer settle(AiAnswer a, String raw, Map<String, Outcome> evidence, List<Missed> missed, AiAnswerReader.Rules rules, boolean picks) {
        boolean korean = rules.forAdmin() || rules.voice(), any = evidence.values().stream().anyMatch(com.shop.ai.tool.AiSeen::read);
        if (a == null) {
            if (missed.isEmpty() || AiAnswerReader.broken(raw)) return null;   // 반만 온 답은 조회 실패로 덮지 않고 형식 오류로 끝난다
            a = new AiAnswer("", List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        }
        List<String> names = names(missed, rules, korean);
        if (!missed.isEmpty()) a = honest(a, names, any, korean, rules, picks);
        if (!rules.forAdmin()) {   // 고객의 답에는 늘 붙는다 (완료말-1 A)
            List<Done> changed = changed(evidence, rules);
            String nothing = !changed.isEmpty() ? "" : !korean ? "Search only. Nothing was added to your bag or ordered."
                    : a.actions() != null && !a.actions().isEmpty() ? "아직 담거나 주문한 것은 없어요. 담기는 화면에서 확인할 때 돼요." : "찾아보기만 했어요. 담거나 주문한 것은 없어요.";
            String part = missed.isEmpty() ? "" : korean ? "일부 자료를 조회하지 못했어요. " : "We couldn't check everything. ";
            return a.withExecution(new Execution(!missed.isEmpty() ? any ? PARTIAL : FAILED : changed.isEmpty() ? NOT_EXECUTED : COMPLETED, (part + nothing).strip(), names, changed));
        }
        List<Done> records = records(raw, evidence, rules);
        long waiting = records.stream().filter(r -> r.state().equals(AWAITING)).count();
        String state = !missed.isEmpty() ? any ? PARTIAL : FAILED : waiting > 0 ? AWAITING : !records.isEmpty() ? COMPLETED : NOT_EXECUTED;
        String text = !a.drafts().isEmpty() ? "초안만 썼습니다. 저장하거나 바꾼 자료가 없습니다." : !any && missed.isEmpty() ? "조회한 자료가 없습니다. 바뀐 자료도 없습니다." : any ? ONLY_READ : "자료를 조회하지 못했습니다. 바뀐 자료가 없습니다.";
        if (any && !missed.isEmpty()) text += " 조회하지 못한 자료가 있습니다.";
        if (waiting > 0) text += " 결정을 기다리는 것이 " + waiting + "건 보입니다. 권한이 있는 사람이 그 화면에서 결정합니다.";
        else if (!records.isEmpty()) text += " 아래의 끝난 일은 조회하기 전에 이미 끝나 있던 기록입니다.";
        return a.withExecution(new Execution(state, text, names, records));
    }

    /** 회의실의 부분: 조회한 자료가 하나도 없으면 그 글은 근거가 없다. 다른 부분의 답과 나란히 실리지 않게 확인하지 못한 것으로 바꾼다 (HX-32) */
    public static AiAnswer part(AiAnswer a, Map<String, Outcome> evidence) {
        if (a == null) return null;
        List<Outcome> ok = evidence.values().stream().filter(com.shop.ai.tool.AiSeen::read).toList();
        if (ok.stream().anyMatch(o -> com.shop.ai.tool.AiSeen.count(o) > 0)) return a;
        if (!ok.isEmpty()) {   // 조회는 끝났고 0건: 정상이지만 말할 수 있는 것은 없다는 것뿐이다
            boolean partly = a.execution() != null && !a.execution().missed().isEmpty();
            return new AiAnswer(none(ok) + (partly ? " 확인하지 못한 자료: " + String.join(", ", a.execution().missed()) + ". " + NOT_FINE : ""), List.of(), a.links(), List.of(), List.of(), List.of(), a.sources(), a.missingParts()).withExecution(a.execution());
        }
        List<String> missed = a.execution() == null ? List.of() : a.execution().missed();
        String why = missed.isEmpty() ? "자료를 조회하지 않고 답했습니다" : String.join(", ", missed);
        return new AiAnswer("이 부분은 확인하지 못했습니다: " + why + ". " + NOT_FINE, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), missed.isEmpty() ? List.of("조회한 자료 없음") : missed)
                .withExecution(new Execution(FAILED, "자료를 조회하지 못했습니다. 바뀐 자료가 없습니다.", missed, List.of()));
    }

    private static String none(List<Outcome> read) {
        boolean waiting = read.stream().allMatch(o -> o.tool().equals("price_requests") && o.args() != null && "PENDING".equals(o.args().get("approval")) && o.args().get("styleNo") == null);
        if (!waiting) return "조회한 조건에 해당하는 자료가 없습니다 (0건).";
        return (read.stream().allMatch(o -> o.brands() == null || o.brands().all()) ? "" : "담당 브랜드에 ") + "결재를 기다리는 할인 요청이 없습니다.";
    }

    /** 부분의 실행 상태를 모은 회의실의 상태 */
    public static Execution merge(List<Execution> parts, List<String> missing) {
        List<Execution> all = parts.stream().filter(java.util.Objects::nonNull).toList();
        List<Done> records = all.stream().flatMap(e -> e.records().stream()).distinct().limit(RECORDS).toList();
        boolean partial = !missing.isEmpty() || all.stream().anyMatch(e -> !e.missed().isEmpty()), waiting = records.stream().anyMatch(r -> r.state().equals(AWAITING));
        String text = ONLY_READ + (partial ? " 확인하지 못한 부분이 있습니다." : "") + (waiting ? " 결정은 권한이 있는 사람이 그 화면에서 합니다." : "");
        return new Execution(partial ? PARTIAL : waiting ? AWAITING : !records.isEmpty() ? COMPLETED : NOT_EXECUTED, text, all.stream().flatMap(e -> e.missed().stream()).distinct().toList(), records);
    }

    private static List<String> names(List<Missed> missed, AiAnswerReader.Rules rules, boolean korean) {
        if (!korean) return missed.stream().map(m -> rules.toolNames().getOrDefault(m.tool(), m.tool())).distinct().toList();
        return missed.stream().map(m -> (rules.voice() ? "상품 자료" : rules.toolNames().getOrDefault(m.tool(), m.tool())) + (m.why() != null ? " (" + m.why() + ")" : switch (m.denial()) {
            case PERMISSION -> " (볼 권한 없음)";
            case SCOPE -> " (담당 범위 밖)";
            case ARGUMENT -> m.partly() ? " (일부는 조회 조건이 맞지 않음)" : " (조회 조건이 맞지 않음)";
            default -> m.partly() ? " (일부 조회 실패)" : " (조회 실패)";
        })).distinct().toList();
    }

    /** 조회하지 못한 것이 있는 답: 모델의 글은 조회한 수나 번호가 든 문장만 남기고, 없다거나 괜찮다는 말은 모두 뺀다. 고르기만 하는 도우미의 글은 이미 서버의 문장이다 */
    private static AiAnswer honest(AiAnswer a, List<String> names, boolean any, boolean korean, AiAnswerReader.Rules rules, boolean picks) {
        String said = korean ? (any ? "확인하지 못한 자료: " : "자료를 조회하지 못해 답하지 못했습니다: ") + String.join(", ", names) + ". " + NOT_FINE : "We couldn't check everything just now, so this answer may be incomplete. Please try again.";
        // 서버가 이미 쓴 글(고른 항목, 사진, 담기를 확인한 음성)은 그대로 두고 덧붙인다
        boolean ours = picks || rules.photo() || rules.finder() || rules.voice() && a.actions() != null && !a.actions().isEmpty();
        String kept = !any && !picks ? "" : ours ? a.text() : Completion.anchored(a.text());
        List<Table> tables = picks ? a.tables() : a.tables().stream().map(t -> Completion.negative(t.title()) ? new Table("", t.columns(), t.rows(), t.rowPaths()) : t).toList();
        List<String> points = picks ? a.checkPoints() : a.checkPoints().stream().filter(p -> !Completion.negative(p)).toList();
        List<String> missing = Stream.concat(a.missingParts().stream(), names.stream()).distinct().toList();
        return new AiAnswer(kept.isBlank() ? said : kept + "\n" + said, tables, a.links(), points, a.drafts(), a.products(), a.sources(), missing, a.search(), a.choices(), a.actions(), a.pending(), a.imageFeatures(), a.outfit(), a.meeting(), a.picks(), null);
    }

    /** 자료를 바꾸는 도구: 도구 이름 → 화면에 적을 일의 이름. 지금은 하나도 없다. 생기면 여기에 더하고, 실제로 성공한 호출만 끝난 일로 적힌다 */
    private static final Map<String, String> WRITES = Map.of();

    private static List<Done> changed(Map<String, Outcome> evidence, AiAnswerReader.Rules rules) {
        return evidence.values().stream().filter(o -> o.ok() && WRITES.containsKey(o.tool())).map(o -> new Done(COMPLETED, WRITES.get(o.tool()), rules.say("완료", "Done"), null)).toList();
    }

    /** 답의 표가 고른 줄 가운데 사람의 결정을 기다리는 것과 이미 끝난 것. 상태는 자료의 값 그대로다 */
    private static List<Done> records(String raw, Map<String, Outcome> evidence, AiAnswerReader.Rules rules) {
        List<Done> out = new ArrayList<>();
        JsonNode a;
        try {
            a = AiAnswerReader.JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (tools.jackson.core.JacksonException e) {
            return List.of();
        }
        for (JsonNode t : a.path("tables")) {
            Outcome o = evidence.get(t.path("ref").asString(""));
            if (o != null && o.ok()) for (JsonNode n : t.path("rows")) if (n.isInt() && n.asInt() >= 0 && n.asInt() < o.rows().size()) add(out, o, o.rows().get(n.asInt()), rules);
        }
        for (JsonNode p : a.path("picks")) {
            Outcome o = evidence.get(p.path("ref").asString(""));
            if (o != null && o.ok()) add(out, o, o.summary(), rules);
        }
        return List.copyOf(out);
    }

    private static void add(List<Done> out, Outcome o, Map<String, Object> row, AiAnswerReader.Rules rules) {
        String id = IDS.stream().filter(k -> row.get(k) != null).findFirst().orElse(null), at = STATUS.stream().filter(k -> row.get(k) instanceof String).findFirst().orElse(null);
        if (id == null || at == null || out.size() == RECORDS) return;
        String status = row.get(at).toString(), state = WAITING.matcher(status).find() ? AWAITING : Completion.finished(status) ? COMPLETED : null;
        if (state == null) return;
        Object when = row.get("decidedAt") != null ? row.get("decidedAt") : row.get("endedAt");
        Done d = new Done(state, rules.labels().getOrDefault(id, id) + " " + row.get(id), status + (state.equals(COMPLETED) && when != null ? " (" + when.toString().replace('T', ' ').replaceAll("(:[0-9]{2}):[0-9]{2}.*$", "$1") + ")" : ""), AiScreen.rowPath(o.tool(), row, rules.menus()));
        if (!out.contains(d)) out.add(d);
    }
}
