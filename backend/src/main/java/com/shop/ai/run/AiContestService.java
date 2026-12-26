package com.shop.ai.run;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * AI 쇼핑 대회의 미리 돌린 결과 (켜기-대회 A). 4번의 tools/ai_vc/contest.py가 남긴 파일을 읽기만 하고 AI를 부르지 않는다. 순위를 내지 않는다.
 * 폴더는 서버 설정(시험 기록 폴더의 contests)이고 정해진 이름의 파일만 본다: 요청 값은 찾은 이름과 맞춰 볼 뿐 경로를 만들지 않는다.
 */
@Service
public class AiContestService {

    private static final Logger log = LoggerFactory.getLogger(AiContestService.class);
    private static final Pattern NAME = Pattern.compile("(r[0-9]{2}_[0-9]{8}-[0-9]{6})\\.json");
    private static final long MAX_FILE = 5_000_000;
    private static final int MAX_FILES = 100;
    private static final List<String> HEAD = List.of("contestNo", "openedAt", "closedAt", "modelNm", "commit", "environmentNm");

    private final AiProperties props;

    public AiContestService(AiProperties props) { this.props = props; }

    /** 새것부터. unreadableCnt는 깨져서 보이지 못한 파일의 수 */
    public Map<String, Object> list() {
        List<Map<String, Object>> items = new ArrayList<>();
        int[] bad = {0};
        for (Path f : files()) {
            JsonNode d = read(f);
            if (d == null) {
                bad[0]++;
                continue;
            }
            Map<String, Object> m = head(f, d);
            m.put("customerCnt", d.path("customers").size());
            m.put("successCnt", d.path("customers").valueStream().filter(c -> c.path("success").asBoolean(false)).count());
            m.put("costUsd", d.path("total").path("costUsd").isNumber() ? d.path("total").path("costUsd").decimalValue() : null);
            items.add(m);
        }
        return Map.of("items", items, "unreadableCnt", bad[0]);
    }

    public Map<String, Object> get(String id) {
        Path f = files().stream().filter(p -> id(p).equals(id)).findFirst().orElseThrow(AiContestService::none);
        JsonNode d = read(f);
        if (d == null) throw new BusinessException(ErrorCode.AI_UNAVAILABLE, "대회 기록을 읽지 못했습니다.");
        Map<String, Object> m = head(f, d);
        List<String> differ = differ(d);
        m.put("comparable", differ.isEmpty());
        m.put("differ", differ);
        m.put("notes", d.path("notes").valueStream().filter(JsonNode::isString).map(JsonNode::asString).toList());
        m.put("customers", d.path("customers").valueStream().sorted(Comparator.comparing(c -> c.path("personaCd").asString(""))).toList());
        return m;
    }

    /** 같은 조건이 아니면 나란히 견주지 않는다 (사용자 조건 12-25 12:13). 과제는 원래 서로 다르므로 세지 않는다 */
    static List<String> differ(JsonNode d) {
        Map<String, Set<String>> seen = new LinkedHashMap<>();
        for (JsonNode c : d.path("customers")) if (c.path("started").asBoolean(false)) for (String k : List.of("fake", "modelNm", "commit")) seen.computeIfAbsent(k, x -> new LinkedHashSet<>()).add(c.path(k).toString());
        Map<String, String> names = Map.of("fake", "테스트 모델과 실제 모델이 섞임", "modelNm", "모델이 서로 다름", "commit", "코드 버전이 서로 다름");
        return seen.entrySet().stream().filter(e -> e.getValue().size() > 1).map(e -> names.get(e.getKey())).toList();
    }

    private static Map<String, Object> head(Path f, JsonNode d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(f));
        for (String k : HEAD) m.put(k, d.path(k).isString() ? d.path(k).asString() : null);
        // 한 명이라도 가짜면 가짜로 적는다: 실제 AI의 성적으로 읽히지 않게
        m.put("fake", !d.path("fake").isBoolean() || d.path("fake").asBoolean() || d.path("customers").valueStream().anyMatch(c -> c.path("fake").asBoolean(false)));
        return m;
    }

    private static String id(Path f) { return f.getFileName().toString().replace(".json", ""); }

    private List<Path> files() {
        String dir = props.testRecordsDir();
        if (dir == null || dir.isBlank()) return List.of();
        Path root = Path.of(dir).resolve("contests");
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return List.of();
        List<Path> out = new ArrayList<>();
        try (DirectoryStream<Path> s = Files.newDirectoryStream(root, "r*.json")) {
            for (Path p : s) if (NAME.matcher(p.getFileName().toString()).matches() && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) out.add(p);
        } catch (IOException e) {
            log.warn("대회 기록 폴더를 읽지 못함: {}", e.getClass().getSimpleName());
        }
        // 회차 번호가 아니라 돌린 때로 줄을 세운다
        out.sort(Comparator.comparing((Path p) -> id(p).substring(4)).reversed());
        return out.size() > MAX_FILES ? out.subList(0, MAX_FILES) : out;
    }

    /** 모양이 맞지 않으면 null: 반쯤 읽은 결과를 보이지 않는다 */
    private static JsonNode read(Path f) {
        try {
            if (Files.size(f) > MAX_FILE) return null;
            JsonNode d = AiRunStore.JSON.readTree(Files.readAllBytes(f));
            boolean ok = d instanceof ObjectNode && d.path("contestNo").isString() && d.path("customers").isArray() && !d.path("customers").isEmpty()
                    && d.path("customers").valueStream().allMatch(c -> c.path("personaCd").isString() && c.path("personaNm").isString() && c.path("goalNm").isString() && c.path("steps").isArray() && c.path("route").isArray() && c.path("problems").isArray());
            return ok ? d : null;
        } catch (IOException | JacksonException e) {
            log.warn("대회 기록을 읽지 못함: {} ({})", f.getFileName(), e.getClass().getSimpleName());
            return null;
        }
    }

    private static BusinessException none() { return new BusinessException(ErrorCode.AI_NOT_FOUND, "없는 대회입니다."); }
}
