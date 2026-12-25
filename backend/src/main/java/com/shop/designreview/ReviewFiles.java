package com.shop.designreview;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 규칙 검사(14번)가 만든 결과 파일을 읽는다. 읽기만 한다. 약속은 docs/AI서비스검토/14_검토에이전트_설계.md 4장.
 * 하나라도 약속과 다르면 그 실행을 통째로 쓰지 않고 까닭을 함께 돌려주며, 그 앞의 맞는 실행을 보인다: 반쯤 맞는 결과가 "맞음"으로 보이지 않게.
 */
@Component
@ConditionalOnProperty(name = "shop.design-review.enabled", havingValue = "true")
public class ReviewFiles {

    public enum Result { MATCH, MISMATCH, KNOWN, NOT_CHECKED, ERROR }

    enum Status { CONFIRMED, DRAFT, HISTORY, UNKNOWN }

    enum FoundBy { RULE, AI, HUMAN }

    /** sides는 화면이 아는 다섯(DOC, ERD, FILE, DB, CODE)으로 바꾼 것. count는 맞음을 표마다 모아 적은 수 */
    public record Finding(String id, String area, String check, String item, List<String> sides, String domain, String table, String column, List<Map<String, Object>> evidence,
                          String designStatus, Result result, long count, String foundBy, String severity, String impact, List<Map<String, Object>> options, String note) {
        boolean problem() { return result == Result.MISMATCH || result == Result.ERROR; }
    }

    public record TableRow(String table, String label, String domain, Integer phase, String designStatus) {}

    /** 칸의 이름이 나오는 자리. exact가 아니면 이름만 보고 이은 것이라 다른 칸일 수 있다 */
    public record Usage(String table, String column, String kind, String path, List<Integer> lines, boolean exact) {}

    /** 실행 한 번. raw는 파일의 줄 그대로. usages가 null이면 이 실행에 쓰는 곳 자료가 없다. crossed는 표마다 잠금 차례가 엇갈린 후보의 수, 자료가 없으면 null */
    public record Run(JsonNode raw, List<Finding> findings, List<TableRow> tables, List<Usage> usages, Map<String, Integer> crossed) {
        String id() { return raw.path("runId").asString(); }
    }

    /** latest는 약속에 맞는 마지막 실행, 없으면 null. rejectedWhy는 그보다 뒤의 실행을 버린 까닭 */
    public record Loaded(Run latest, List<JsonNode> runs, String rejectedWhy) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern NAME = Pattern.compile("(?:findings|tables|usages|locks)-[0-9a-f]{8}\\.jsonl"), COMMIT = Pattern.compile("[0-9a-f]{40}");
    private static final long MAX_BYTES = 30_000_000;
    /** 근거로 보일 수 있는 자리. 막을 것이 아니라 보일 것을 적는다 */
    private static final List<String> ALLOWED = List.of("db/migration/", "backend/src/", "frontend/", "tools/pdfgen/", "docs/");
    private static final List<String> NEVER = List.of("docs/pdf/질문", "docs/pdf/법률", "docs/pdf/학습", "tools/pdfgen/interview", "backend/src/main/resources/application");
    static final Set<String> AREAS = Set.of("SCHEMA_MATCH", "INTEGRITY", "POLICY_MATCH", "DECISION_TRACE", "NORMALIZATION", "TABLE_SPLIT", "COLUMN_DESIGN", "LOCK_ORDER", "POLICY_CONFLICT", "IMPACT");

    private final Path dir;
    private String stamp;
    private Loaded loaded;

    public ReviewFiles(DesignReviewProperties props) { this.dir = props.dir() == null ? null : props.dir().toAbsolutePath().normalize(); }

    /** 파일이 바뀌었을 때만 다시 읽는다 */
    public synchronized Loaded load() {
        if (dir == null) return new Loaded(null, List.of(), "결과 파일의 폴더를 정하지 않았습니다.");
        Path runs = dir.resolve("runs.jsonl");
        try {
            if (!Files.isRegularFile(runs)) return new Loaded(null, List.of(), null);
            String now = Files.getLastModifiedTime(runs) + "/" + Files.size(runs);
            if (now.equals(stamp)) return loaded;
            loaded = read(lines(runs));
            stamp = now;
            return loaded;
        } catch (IOException | Broken e) {
            return new Loaded(null, List.of(), "runs.jsonl을 읽지 못했습니다" + (e instanceof Broken ? ": " + e.getMessage() : "."));
        }
    }

    private Loaded read(List<JsonNode> runs) {
        String why = null;
        for (int i = runs.size() - 1; i >= 0; i--) {
            try {
                return new Loaded(open(runs.get(i)), List.copyOf(runs), why);
            } catch (Broken | IOException e) {
                if (why == null) why = runs.get(i).path("runId").asString("(번호 없음)") + ": " + (e instanceof Broken ? e.getMessage() : "파일을 읽지 못함");
            }
        }
        return new Loaded(null, List.copyOf(runs), why);
    }

    /** 이력에서 앞뒤 실행을 견줄 때 쓴다. 약속에 맞지 않으면 null */
    synchronized Run tryOpen(JsonNode run) {
        try {
            return open(run);
        } catch (Broken | IOException e) {
            return null;
        }
    }

    private Run open(JsonNode run) throws IOException {
        if (!COMMIT.matcher(run.path("commit").asString("")).matches()) throw new Broken("커밋 번호가 아님");
        if (!Set.of("DONE", "PARTIAL", "ERROR").contains(run.path("status").asString(""))) throw new Broken("끝나지 않은 실행");
        List<Finding> findings = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        Map<Result, Long> sum = new EnumMap<>(Result.class);
        for (JsonNode n : lines(file(run, "findingsFile", "findingsHash"))) {
            Finding f = finding(n);
            if (!ids.add(f.id())) throw new Broken("같은 번호의 발견이 둘: " + f.id());
            sum.merge(f.result(), f.count(), Long::sum);
            findings.add(f);
        }
        for (Result r : Result.values())
            if (run.path("counts").path(r.name()).asLong(-1) != sum.getOrDefault(r, 0L)) throw new Broken("합계가 맞지 않음: " + r);
        List<TableRow> tables = new ArrayList<>();
        if (run.hasNonNull("tablesFile")) for (JsonNode n : lines(file(run, "tablesFile", "tablesHash")))
            tables.add(new TableRow(text(n, "table"), blank(n, "label"), blank(n, "domain"), n.hasNonNull("phase") ? n.path("phase").asInt() : null, one(Status.class, n, "designStatus").name()));
        return new Run(run, List.copyOf(findings), List.copyOf(tables), usages(run), crossed(run));
    }

    /** 저장소에 올리지 않는 큰 파일이라 없을 수 있다. 있는데 해시가 다르면 그 실행을 버린다 */
    private List<Usage> usages(JsonNode run) throws IOException {
        if (absent(run, "usagesFile")) return null;
        List<Usage> out = new ArrayList<>();
        for (JsonNode n : lines(file(run, "usagesFile", "usagesHash"))) {
            String path = shown(text(n, "path")), kind = switch (text(n, "kind")) {
                case "PROCEDURE" -> "DB";
                case "MAPPER", "JAVA" -> "SERVER";
                case "ADMIN_SCREEN", "CUSTOMER_SCREEN" -> "SCREEN";
                case "POLICY" -> "DOC";
                default -> throw new Broken("모르는 쓰는 곳: " + n.path("kind").asString(""));
            };
            List<Integer> at = new ArrayList<>();
            for (JsonNode l : n.path("lines")) at.add(l.asInt());
            out.add(new Usage(text(n, "table"), blank(n, "column"), kind, path, List.copyOf(at), n.path("how").asString("").equals("EXACT")));
        }
        return List.copyOf(out);
    }

    private Map<String, Integer> crossed(JsonNode run) throws IOException {
        if (absent(run, "locksFile")) return null;
        Map<String, Integer> out = new LinkedHashMap<>();
        for (JsonNode n : lines(file(run, "locksFile", "locksHash")))
            if (n.path("kind").asString("").equals("OPPOSITE_ORDER")) for (JsonNode t : n.path("tables")) out.merge(t.asString(), 1, Integer::sum);
        return out;
    }

    private boolean absent(JsonNode run, String name) {
        String s = run.path(name).asString("");
        return s.isEmpty() || NAME.matcher(s).matches() && !Files.exists(dir.resolve(s));
    }

    private static String shown(String path) {
        if (path.contains("..") || ALLOWED.stream().noneMatch(path::startsWith) || NEVER.stream().anyMatch(path::startsWith)) throw new Broken("보일 수 없는 자리의 근거");
        return path;
    }

    private Path file(JsonNode run, String name, String hash) throws IOException {
        String s = run.path(name).asString("");
        if (!NAME.matcher(s).matches()) throw new Broken("파일 이름이 약속과 다름");
        Path p = dir.resolve(s);
        if (Files.size(p) > MAX_BYTES) throw new Broken("파일이 너무 큼");
        try {
            String is = "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p)));
            if (!is.equals(run.path(hash).asString(""))) throw new Broken(s + "의 해시가 다름");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        return p;
    }

    private static Finding finding(JsonNode n) {
        String area = text(n, "area");
        if (!AREAS.contains(area)) throw new Broken("모르는 영역: " + area);
        long count = n.path("count").asLong(1);
        Result result = one(Result.class, n, "result");
        if (count < 1 || count > 1 && result != Result.MATCH) throw new Broken("맞음이 아닌 줄의 수가 1이 아님");
        List<Map<String, Object>> evidence = new ArrayList<>();
        for (JsonNode e : n.path("evidence")) {
            String path = shown(text(e, "path"));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("side", side(e.path("side").asString("")));
            m.put("path", path);
            m.put("line", e.hasNonNull("line") ? e.path("line").asInt() : null);
            m.put("commit", blank(e, "commit"));
            m.put("value", blank(e, "value"));
            evidence.add(m);
        }
        if (result == Result.MISMATCH && evidence.isEmpty()) throw new Broken("근거가 없는 다름: " + text(n, "id"));
        List<Map<String, Object>> options = new ArrayList<>();
        for (JsonNode o : n.path("options")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("title", text(o, "title"));
            m.put("pros", blank(o, "pros"));
            m.put("cons", blank(o, "cons"));
            m.put("recommended", o.path("recommended").asBoolean(false));
            options.add(m);
        }
        List<String> sides = new ArrayList<>();
        for (JsonNode s : n.path("sides")) if (side(s.asString()) != null && !sides.contains(side(s.asString()))) sides.add(side(s.asString()));
        String severity = blank(n, "severity");
        if (severity != null && !Set.of("HIGH", "MEDIUM", "LOW").contains(severity)) throw new Broken("모르는 심한 정도");
        JsonNode t = n.path("target");
        return new Finding(text(n, "id"), area, text(n, "check"), text(n, "item"), List.copyOf(sides), blank(t, "domain"), blank(t, "table"), blank(t, "column"), evidence, one(Status.class, n, "designStatus").name(),
                result, count, one(FoundBy.class, n, "foundBy").name(), severity, blank(n, "impact"), options, blank(n, "note"));
    }

    /** 설계 원본(DESIGN)과 정의서(DOC:파일)는 설계 문서로, MYSQL은 실제 DB로 보인다 */
    private static String side(String s) {
        return switch (s.split(":")[0]) {
            case "DOC", "DESIGN" -> "DOC";
            case "ERD" -> "ERD";
            case "FILE" -> "FILE";
            case "DB", "MYSQL" -> "DB";
            case "CODE" -> "CODE";
            default -> null;
        };
    }

    private static List<JsonNode> lines(Path p) throws IOException {
        List<JsonNode> out = new ArrayList<>();
        for (String l : Files.readString(p, StandardCharsets.UTF_8).split("\n")) if (!l.isBlank()) {
            try {
                out.add(JSON.readTree(l));
            } catch (JacksonException e) {
                throw new Broken(p.getFileName() + " " + (out.size() + 1) + "째 줄을 읽을 수 없음");
            }
        }
        return out;
    }

    private static String text(JsonNode n, String f) {
        String s = n.path(f).asString("");
        if (s.isBlank()) throw new Broken(f + " 칸이 빔");
        return s;
    }

    private static String blank(JsonNode n, String f) {
        String s = n.path(f).asString("");
        return s.isBlank() ? null : s;
    }

    private static <E extends Enum<E>> E one(Class<E> type, JsonNode n, String f) {
        try {
            return Enum.valueOf(type, n.path(f).asString(""));
        } catch (IllegalArgumentException e) {
            throw new Broken("모르는 값: " + f);
        }
    }

    private static class Broken extends RuntimeException {
        Broken(String why) { super(why, null, false, false); }
    }
}
