package com.shop.designreview;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.designreview.DesignReviewProperties.Screen;
import com.shop.designreview.DesignReviewProperties.State;
import com.shop.designreview.ReviewFiles.Finding;
import com.shop.designreview.ReviewFiles.Loaded;
import com.shop.designreview.ReviewFiles.Result;
import com.shop.designreview.ReviewFiles.Run;
import com.shop.designreview.ReviewFiles.TableRow;
import com.shop.system.schema.SchemaCheckService;
import com.shop.system.schema.SchemaComparison;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * 설계 검토 화면 일곱의 조회 (검토-5 수정 B). 모두 읽기다. AI를 부르지 않아 AI가 꺼져도 보인다.
 * 재지 못한 수는 0이 아니라 null이다. "맞음"과 "다름"은 규칙이 센 것이고 AI의 의견은 어디서도 더하지 않는다.
 */
@Service
@ConditionalOnProperty(name = "shop.design-review.enabled", havingValue = "true")
public class DesignReviewService {

    private static final List<String> DOMAINS = List.of("MBR", "PRD", "ORD", "PAY", "INV", "DLV", "CLM", "PRM", "SCM", "SYS");
    private static final int RECENT = 10, RUNS = 50, MAX_PAGE = 100;

    private final DesignReviewProperties props;
    private final ReviewFiles files;
    private final SchemaCheckService schema;
    /** 표 → 칸 → 마이그레이션이 만든 모양 */
    private final Map<String, Map<String, String>> columns = new TreeMap<>();

    public DesignReviewService(DesignReviewProperties props, ReviewFiles files, SchemaCheckService schema) {
        this.props = props;
        this.files = files;
        this.schema = schema;
        Map<String, String> base = new LinkedHashMap<>();
        SchemaCheckService.baseline(base);
        base.forEach((k, v) -> {
            if (!k.startsWith("COLUMN ")) return;
            String[] n = k.substring(7).split("\\.");
            columns.computeIfAbsent(n[0], t -> new LinkedHashMap<>()).put(n[1], v.replaceAll(" \\| [0-9]+번째 \\| 글 [0-9a-f]+$", ""));
        });
    }

    Map<String, Object> screens() { return Map.of("screens", props.all()); }

    Map<String, Object> summary() {
        Loaded l = open(Screen.SUMMARY);
        Map<String, Object> m = head(l);
        List<Finding> all = all(l);
        m.put("counts", counts(l, all));
        m.put("aiOpinionCnt", opinions(l, all));
        m.put("domains", l.latest() == null ? List.of() : DOMAINS.stream().map(d -> {
            List<Finding> own = all.stream().filter(f -> d.equals(f.domain())).toList();
            List<TableRow> tables = l.latest().tables().stream().filter(t -> d.equals(t.domain())).toList();
            return row("domain", d, "tableCnt", tables.size(), "counts", counts(l, own), "aiOpinionCnt", opinions(l, own), "confirmedCnt", status(tables, "CONFIRMED"), "draftCnt", status(tables, "DRAFT"));
        }).toList());
        List<Map<String, Object>> checks = new ArrayList<>();
        if (l.latest() != null) for (JsonNode c : l.latest().raw().path("checks")) {
            long n = 0;
            for (Result r : Result.values()) n += c.path("counts").path(r.name()).asLong(0);
            checks.add(row("check", c.path("check").asString(""), "label", c.path("label").asString(""), "status", c.path("status").asString("ERROR"), "examinedCnt", n, "cannotSay", c.path("cannotSay").asString("")));
        }
        m.put("checks", checks);
        // 정확도는 답을 아는 시험 문제로 잰 뒤에만 채운다. 재지 않은 영역도 줄을 두어 "미검증"으로 보이게 한다
        m.put("accuracy", ReviewFiles.AREAS.stream().sorted().map(a -> row("area", a, "foundBy", "AI", "publicCaseCnt", null, "hiddenCaseCnt", null, "recallPct", null, "falsePct", null,
                "targetRecallPct", 70, "targetFalsePct", 10, "fakeModel", null, "modelNm", null, "measuredAt", null)).toList());
        return m;
    }

    Map<String, Object> domain(String domain) {
        Loaded l = open(Screen.DOMAIN);
        if (!DOMAINS.contains(domain)) throw notFound();
        List<Finding> own = all(l).stream().filter(f -> domain.equals(f.domain())).toList();
        Map<String, Object> m = head(l);
        m.put("domain", domain);
        m.put("counts", counts(l, own));
        m.put("aiOpinionCnt", opinions(l, own));
        m.put("tables", tables(l).filter(t -> domain.equals(t.domain())).map(t -> row("table", t.table(), "label", t.label(), "phase", t.phase(), "columnCnt", columns.containsKey(t.table()) ? columns.get(t.table()).size() : null,
                "designStatus", t.designStatus(), "counts", counts(l, own.stream().filter(f -> t.table().equals(f.table())).toList()))).toList());
        m.put("findings", own.stream().filter(Finding::problem).limit(RECENT).map(this::view).toList());
        return m;
    }

    Map<String, Object> table(String name) {
        Loaded l = open(Screen.TABLE);
        TableRow t = tables(l).filter(x -> x.table().equals(name)).findFirst().orElseThrow(DesignReviewService::notFound);
        List<Finding> own = all(l).stream().filter(f -> name.equals(f.table())).toList();
        Map<String, Object> m = head(l);
        m.put("table", t.table());
        m.put("label", t.label());
        m.put("domain", t.domain());
        m.put("designStatus", t.designStatus());
        // 문서 검사가 이 표를 보았고 그 칸에 다름이 없을 때만 문서의 값을 "파일과 같음"으로 채운다. 보지 않았으면 비운다
        boolean seen = own.stream().anyMatch(f -> f.check().equals("documents") && f.result() == Result.MATCH);
        m.put("columns", columns.getOrDefault(name, Map.of()).entrySet().stream().map(c -> {
            List<Finding> at = own.stream().filter(f -> c.getKey().equals(f.column()) && !f.foundBy().equals("AI")).toList();
            Result worst = worst(at);
            return row("column", c.getKey(), "doc", at.isEmpty() ? seen ? c.getValue() : null : value(at, "DOC"), "file", c.getValue(), "db", null, "usageCnt", used(l, name, c.getKey()),
                    "result", worst != null ? worst : seen ? Result.MATCH : Result.NOT_CHECKED, "evidence", at.stream().flatMap(f -> f.evidence().stream()).toList());
        }).toList());
        List<Map<String, Object>> areas = new ArrayList<>();
        for (String a : new TreeSet<>(own.stream().map(Finding::area).toList())) for (String by : List.of("RULE", "HUMAN", "AI")) {
            List<Finding> x = own.stream().filter(f -> f.area().equals(a) && f.foundBy().equals(by)).toList();
            if (!x.isEmpty()) areas.add(row("area", a, "result", worst(x), "foundBy", by, "designStatus", x.getFirst().designStatus(), "evidence", x.stream().filter(Finding::problem).flatMap(f -> f.evidence().stream()).limit(5).toList(),
                    "note", x.stream().filter(Finding::problem).map(Finding::note).filter(Objects::nonNull).findFirst().orElse(null)));
        }
        if (t.lockTransactions() != null && t.lockCandidates() != null) areas.add(row("area", "LOCK_ORDER", "result", Result.NOT_CHECKED, "foundBy", "RULE", "designStatus", "UNKNOWN", "evidence", List.of(),
                "note", "이 표를 만지는 트랜잭션 " + t.lockTransactions() + "개 가운데 " + (t.lockCandidates() == 0 ? "잠금 차례가 엇갈린 후보를 찾지 못했습니다. 안전하다는 뜻이 아니며" : "차례가 엇갈린 후보가 " + t.lockCandidates() + "쌍 있습니다. 교착이 있다는 뜻이 아니며")
                        + ", 동시에 돌려 보는 시험으로만 알 수 있습니다."));
        m.put("areas", areas);
        m.put("decisions", List.of());   // 결정 색인과 이으면 채운다
        m.put("findings", own.stream().filter(f -> f.result() != Result.MATCH).map(this::view).toList());
        return m;
    }

    /** @param result PROBLEM이면 다름과 돌지 못함. 맞음은 표마다 모은 줄이라 목록에 넣지 않는다 @param severity NONE이면 정하지 않은 것 */
    Map<String, Object> findings(String domain, String area, String foundBy, String result, String severity, String handling, String id, int page, int size) {
        Loaded l = open(Screen.FINDINGS);
        if (result != null && !result.equals("PROBLEM") && java.util.Arrays.stream(Result.values()).noneMatch(r -> r.name().equals(result))) throw new BusinessException(ErrorCode.INVALID_REQUEST, "결과 조건이 맞지 않습니다.");
        Predicate<Finding> p = f -> f.result() != Result.MATCH && (domain == null || domain.equals(f.domain())) && (area == null || area.equals(f.area())) && (foundBy == null || foundBy.equals(f.foundBy()))
                && (result == null || (result.equals("PROBLEM") ? f.problem() : result.equals(f.result().name()))) && (severity == null || severity.equals(f.severity() == null ? "NONE" : f.severity()))
                && (handling == null || handling.equals("OPEN"));   // 처리 기록은 표 2개가 확정된 뒤에 잇는다. 지금은 모두 "아직"
        List<Finding> hit = all(l).stream().filter(p).toList();
        Map<String, Object> m = paged(head(l), hit, page, size, this::view);
        m.put("selected", id == null ? null : all(l).stream().filter(f -> f.id().equals(id)).findFirst().map(this::view).orElse(null));
        return m;
    }

    Map<String, Object> compare(String left, String right, String domain, String result, int page, int size) {
        Loaded l = open(Screen.COMPARE);
        List<Finding> both = all(l).stream().filter(f -> f.sides().contains(left) && f.sides().contains(right) && !f.foundBy().equals("AI")).toList();
        List<Finding> own = both.stream().filter(f -> domain == null || domain.equals(f.domain())).toList();
        Map<String, Object> m = paged(head(l), own.stream().filter(f -> f.result() != Result.MATCH && (result == null || result.equals(f.result().name()))).toList(), page, size,
                f -> row("table", f.table(), "column", f.column(), "item", f.item(), "left", value(List.of(f), left), "right", value(List.of(f), right), "result", f.result(), "evidence", f.evidence()));
        // 이 두 쪽을 견준 검사가 없으면 0이 아니라 모름. 맞음을 센 줄이 이 두 쪽으로 나뉘어 있지 않으면 같은 것의 수도 모름이다 (셋을 함께 센 맞음을 여기 넣지 않는다)
        boolean counted = both.stream().anyMatch(f -> f.result() == Result.MATCH);
        m.put("comparedCnt", counted ? own.stream().mapToLong(Finding::count).sum() : null);
        Map<String, Object> c = both.isEmpty() ? unknown() : counts(l, own);
        if (!counted) c.put(Result.MATCH.name(), null);
        m.put("counts", c);
        return m;
    }

    Map<String, Object> history() {
        Loaded l = open(Screen.HISTORY);
        List<JsonNode> runs = l.runs().subList(Math.max(0, l.runs().size() - RUNS), l.runs().size());
        List<Map<String, Object>> out = new ArrayList<>();
        Run before = null;
        for (JsonNode r : runs) {
            Run now = files.tryOpen(r);
            Integer born = null, gone = null;
            // 검사 규칙이 같을 때만 견준다. 이번에 보지 않은 것을 고쳐졌다고 세지 않으려고 검사하지 않은 표의 것은 뺀다
            if (now != null && before != null && now.raw().path("checkVersion").equals(before.raw().path("checkVersion"))) {
                Set<String> a = problems(before), b = problems(now), unseen = new HashSet<>();
                now.findings().stream().filter(f -> f.result() == Result.NOT_CHECKED || f.result() == Result.ERROR).forEach(f -> unseen.add(f.check() + "|" + f.table()));
                born = (int) b.stream().filter(x -> !a.contains(x)).count();
                gone = (int) before.findings().stream().filter(Finding::problem).filter(f -> !b.contains(f.id()) && !unseen.contains(f.check() + "|" + f.table())).count();
            }
            Map<String, Object> c = unknown();
            if (now != null) for (Result x : Result.values()) c.put(x.name(), r.path("counts").path(x.name()).asLong());
            out.add(row("runId", r.path("runId").asString(""), "endedAt", r.path("endedAt").asString(""), "commit", r.path("commit").asString(""), "checkVersion", r.path("checkVersion").asString(""), "counts", c, "newCnt", born, "goneCnt", gone));
            if (now != null) before = now;
        }
        Map<String, Object> m = head(l);
        m.put("runs", out.reversed());
        m.put("rechecks", List.of());   // 고친 커밋의 기록은 표 2개가 확정된 뒤에
        return m;
    }

    /** 칸의 이름이 나오는 자리. 찾지 못한 것은 쓰지 않는다는 뜻이 아니다 */
    Map<String, Object> impact(String table, String column) {
        Loaded l = open(Screen.IMPACT);
        Map<String, Object> m = head(l);
        List<Map<String, Object>> at = new ArrayList<>();
        List<String> limits = new ArrayList<>();
        if (table != null && !columns.containsKey(table) || column != null && !columns.getOrDefault(table, Map.of()).containsKey(column)) throw notFound();
        if (l.latest() == null || l.latest().usages() == null) limits.add("이 실행에는 쓰는 곳을 찾은 자료가 없습니다.");
        else {
            for (JsonNode b : l.latest().raw().path("blind").path("usages")) limits.add(b.asString());
            for (ReviewFiles.Usage u : l.latest().usages()) if (u.table().equals(table) && Objects.equals(u.column(), column))
                for (Integer line : u.lines()) at.add(row("kind", u.kind(), "path", u.path(), "line", line, "how", "UNKNOWN", "match", u.exact() ? "EXACT" : "SIMILAR"));
        }
        m.put("table", table);
        m.put("column", column);
        m.put("columns", List.copyOf(columns.getOrDefault(table == null ? "" : table, Map.of()).keySet()));
        m.put("usages", at);
        m.put("limits", limits);
        return m;
    }

    /** 찾은 자리의 수. 못 찾았으면 0이 아니라 모름 */
    private static Integer used(Loaded l, String table, String column) {
        if (l.latest().usages() == null) return null;
        int n = l.latest().usages().stream().filter(u -> u.table().equals(table) && column.equals(u.column())).mapToInt(u -> u.lines().size()).sum();
        return n == 0 ? null : n;
    }

    /** 지금 이 서버가 쓰는 DB의 구조. 부를 때마다 DB를 읽으므로 사람이 단추를 눌렀을 때만 */
    Map<String, Object> schemaCheck() {
        Loaded l = open(Screen.COMPARE);
        SchemaCheckService.Report r = schema.check();
        SchemaComparison c = r.comparison();
        Map<String, Object> m = head(l);
        m.put("baselineCommit", r.baselineCommit());
        m.put("notice", r.notice());
        m.put("comparedCnt", c.examined());
        long off = c.findings().stream().filter(f -> f.kind().equals("MISMATCH")).count();
        m.put("counts", row("MATCH", c.matched(), "MISMATCH", off, "KNOWN", 0, "NOT_CHECKED", c.findings().size() - off, "ERROR", 0));
        m.put("page", 1);
        m.put("size", c.findings().size());
        m.put("totalCnt", c.findings().size());
        m.put("items", c.findings().stream().map(f -> row("table", f.table(), "column", f.column().isEmpty() ? null : f.column(), "item", f.item() + (f.note() == null || f.note().isEmpty() ? "" : " · " + f.note()),
                "left", f.expected(), "right", f.actual(), "result", f.kind(), "evidence", List.of())).toList());
        return m;
    }

    private Loaded open(Screen s) {
        if (props.state(s) == State.OFF) throw notFound();
        return files.load();
    }

    private Map<String, Object> head(Loaded l) {
        Map<String, Object> m = new LinkedHashMap<>(), run = null;
        if (l.latest() != null) {
            JsonNode r = l.latest().raw(), s = r.path("scope");
            List<Integer> phases = new ArrayList<>();
            for (JsonNode p : s.path("phases")) phases.add(p.asInt());
            run = row("runId", l.latest().id(), "commit", r.path("commit").asString(""), "endedAt", r.path("endedAt").asString(""), "checkVersion", r.path("checkVersion").asString(""), "environment", r.path("environment").asString(null),
                    "status", r.path("status").asString("").equals("ERROR") ? "PARTIAL" : r.path("status").asString(""), "scope", row("tableCnt", s.hasNonNull("tables") ? s.path("tables").asInt() : null, "phases", phases, "areas", l.latest().findings().stream().map(Finding::area).distinct().sorted().toList(),
                            "notComparedWhy", s.path("note").asString(null)));
        }
        m.put("run", run);
        m.put("serverCommit", props.commit() == null || props.commit().isBlank() ? null : props.commit());
        m.put("rejectedWhy", l.rejectedWhy());
        return m;
    }

    private Map<String, Object> view(Finding f) {
        return row("id", f.id(), "area", f.area(), "item", f.item(), "domain", f.domain(), "table", f.table(), "column", f.column(), "sides", f.sides(), "evidence", f.evidence(), "designStatus", f.designStatus(), "result", f.result(),
                "foundBy", f.foundBy(), "severity", f.severity(), "impact", f.impact(), "options", f.options(), "note", f.note(), "handling", null, "firstFoundAt", null, "history", List.of());
    }

    private static List<Finding> all(Loaded l) { return l.latest() == null ? List.of() : l.latest().findings(); }

    private static java.util.stream.Stream<TableRow> tables(Loaded l) { return l.latest() == null ? java.util.stream.Stream.empty() : l.latest().tables().stream().sorted(Comparator.comparing(TableRow::table)); }

    /** 규칙과 사람이 찾은 것만. 견준 것이 하나도 없으면 0이 아니라 모름 */
    private static Map<String, Object> counts(Loaded l, List<Finding> in) {
        List<Finding> own = in.stream().filter(f -> !f.foundBy().equals("AI")).toList();
        if (l.latest() == null || own.isEmpty()) return unknown();
        Map<String, Object> m = new LinkedHashMap<>();
        for (Result r : Result.values()) m.put(r.name(), own.stream().filter(f -> f.result() == r).mapToLong(Finding::count).sum());
        return m;
    }

    private static Map<String, Object> unknown() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Result r : Result.values()) m.put(r.name(), null);
        return m;
    }

    /** AI가 검토하지 않은 실행이면 모름 */
    private static Long opinions(Loaded l, List<Finding> in) {
        if (all(l).stream().noneMatch(f -> f.foundBy().equals("AI"))) return null;
        return in.stream().filter(f -> f.foundBy().equals("AI")).count();
    }

    private static Long status(List<TableRow> t, String s) { return t.isEmpty() ? null : t.stream().filter(x -> x.designStatus().equals(s)).count(); }

    private static Set<String> problems(Run r) { return new HashSet<>(r.findings().stream().filter(Finding::problem).map(Finding::id).toList()); }

    private static final List<Result> WORST = List.of(Result.MISMATCH, Result.ERROR, Result.NOT_CHECKED, Result.KNOWN, Result.MATCH);

    private static Result worst(List<Finding> in) { return in.stream().map(Finding::result).min(Comparator.comparingInt(WORST::indexOf)).orElse(null); }

    private static String value(List<Finding> in, String side) {
        return in.stream().flatMap(f -> f.evidence().stream()).filter(e -> side.equals(e.get("side"))).map(e -> (String) e.get("value")).filter(Objects::nonNull).findFirst().orElse(null);
    }

    private static <T> Map<String, Object> paged(Map<String, Object> m, List<T> all, int page, int size, java.util.function.Function<T, Map<String, Object>> view) {
        int s = Math.clamp(size, 1, MAX_PAGE), p = Math.clamp(page, 1, 100_000);
        m.put("page", p);
        m.put("size", s);
        m.put("totalCnt", all.size());
        m.put("items", all.stream().skip((long) (p - 1) * s).limit(s).map(view).toList());
        return m;
    }

    private static BusinessException notFound() { return new BusinessException(ErrorCode.NOT_FOUND, "없는 자료입니다."); }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}
