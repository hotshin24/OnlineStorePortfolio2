package com.shop.ops;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 미리 잰 부하·장애 시험 결과 (구현 IM-1056). 13번·14번이 적는 시험결과_13번.jsonl, 시험결과_14번.jsonl을 읽기만 한다. 모양은 docs/AI발표시연_시스템고도화.md 3장.
 * 기본은 꺼짐이고 SHOP_OPS_RESULTS_DIR로 폴더를 정할 때만 켜진다. 지금 재는 값과 섞이지 않게 날짜, 환경, 커밋이 없는 줄은 쓰지 않고 몇 줄을 못 썼는지 알린다.
 */
@Service
public class TestResultService {

    private static final Logger log = LoggerFactory.getLogger(TestResultService.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<String> FILES = List.of("시험결과_13번.jsonl", "시험결과_14번.jsonl");
    private static final long MAX_BYTES = 1_000_000;
    private static final int MAX_TEXT = 200, MAX_VALUES = 30;

    /**
     * @param result PASS, FAIL, UNDECIDED(재었지만 가릴 수 없음). 셋째를 버리면 앞의 통과가 지금 것으로 보인다
     * @param accelerated 시간을 앞당기는 등 실제와 다르게 빨리 돌린 시험인가. 줄에 이 칸이 없으면 그 줄을 쓰지 않는다 (실제 시험의 통과로 읽히지 않게)
     * @param failedCnt 같은 시험의 실패한 줄 수. 마지막이 통과여도 앞의 실패를 숨기지 않는다
     */
    public record Result(String block, String result, boolean passed, boolean accelerated, String commit, String at, String env, String model, int runs, Map<String, Object> values, int recordedCnt, int failedCnt) {}

    public record Results(boolean enabled, List<Result> items, int unreadableLineCnt) {}

    private final Path dir;

    public TestResultService(@Value("${SHOP_OPS_RESULTS_DIR:}") String dir) { this.dir = dir.isBlank() ? null : Path.of(dir); }

    /** 시험마다 마지막 줄. 시간을 앞당긴 시험은 실제 시간의 시험과 따로 센다: 나중에 돌린 가속 줄이 실제 시간의 결과를 가리지 않게 */
    public Results read() {
        if (dir == null) return new Results(false, List.of(), 0);
        Map<String, List<Result>> byBlock = new LinkedHashMap<>();
        int bad = 0;
        for (Path f : files()) {
            List<String> lines;
            try {
                if (Files.size(f) > MAX_BYTES) throw new IOException("너무 큼");
                lines = Files.readAllLines(f, StandardCharsets.UTF_8);
            } catch (IOException e) {
                log.warn("시험 결과 파일을 읽지 못함: {}", e.getClass().getSimpleName());
                bad++;
                continue;
            }
            for (String l : lines) {
                if (l.isBlank()) continue;
                Result r = parse(l);
                if (r == null) bad++;
                else byBlock.computeIfAbsent(r.block() + (r.accelerated() ? "/accelerated" : ""), k -> new ArrayList<>()).add(r);
            }
        }
        return new Results(true, byBlock.values().stream().map(l -> {
            Result r = l.getLast();
            return new Result(r.block(), r.result(), r.passed(), r.accelerated(), r.commit(), r.at(), r.env(), r.model(), r.runs(), r.values(), l.size(), (int) l.stream().filter(x -> "FAIL".equals(x.result())).count());
        }).toList(), bad);
    }

    /** 이름이 정해진 두 파일만. 맥은 한글 이름을 풀어 저장하기도 해서 모아쓴 이름으로 견준다 */
    private List<Path> files() {
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> FILES.contains(Normalizer.normalize(p.getFileName().toString(), Normalizer.Form.NFC)) && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .sorted((a, b) -> Normalizer.normalize(a.getFileName().toString(), Normalizer.Form.NFC).compareTo(Normalizer.normalize(b.getFileName().toString(), Normalizer.Form.NFC))).toList();
        } catch (IOException e) {
            log.warn("시험 결과 폴더를 읽지 못함: {}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    static Result parse(String line) {
        try {
            JsonNode n = JSON.readTree(line);
            String result = text(n, "result"), block = text(n, "block"), commit = text(n, "commit"), at = text(n, "at"), env = text(n, "env"), model = text(n, "model");
            if (block == null || !block.matches("[A-Z][A-Z0-9_]{1,49}") || !List.of("PASS", "FAIL", "UNDECIDED").contains(String.valueOf(result)) || commit == null || !commit.matches("[0-9a-f]{8,40}")
                    || at == null || env == null || model == null || !n.path("runs").isInt() || n.path("runs").asInt() < 1 || !n.path("values").isObject() || !n.path("accelerated").isBoolean()) return null;
            Map<String, Object> values = new LinkedHashMap<>();
            for (Map.Entry<String, JsonNode> e : n.path("values").properties()) {   // 글은 받지 않는다. 주문번호나 오류 글이 섞여 들어올 길을 막는다
                if (!e.getKey().matches("[A-Za-z][A-Za-z0-9]{0,49}") || values.size() >= MAX_VALUES) return null;
                if (e.getValue().isNumber()) values.put(e.getKey(), e.getValue().numberValue());
                else if (e.getValue().isBoolean()) values.put(e.getKey(), e.getValue().asBoolean());
                else return null;
            }
            return new Result(block, result, "PASS".equals(result), n.path("accelerated").asBoolean(), commit, at, env, model, n.path("runs").asInt(), values, 1, 0);
        } catch (JacksonException e) {
            return null;
        }
    }

    private static String text(JsonNode n, String key) {
        String s = n.path(key).isString() ? n.path(key).asString().strip() : "";
        return s.isEmpty() || s.length() > MAX_TEXT ? null : s;
    }
}
