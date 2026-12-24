package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 가상 고객 시험 결과 (화면 계약 frontend/admin/src/lib/aiAdmin.ts). 상태, 시각, 쓴 양은 DB의 실행 기록이고 판정과 행동 이력은 4번 시험 도구가 남긴 view.json이다.
 * 폴더는 서버 설정으로만 정하고 정해진 이름의 파일만 읽는다. 요청 값으로 경로를 만들지 않는다.
 */
@Service
public class AiTestRunService {

    private static final Logger log = LoggerFactory.getLogger(AiTestRunService.class);
    private static final Pattern TEST_NO = Pattern.compile("r[0-9]{2}-P[1-8]-S[0-9]{2}-[0-9]+");
    private static final long MAX_FILE = 2_000_000;
    private static final Set<String> DEFECTS = Set.of("INTEGRITY", "FUNCTION");
    private static final List<String> TOLD = List.of("personaCd", "personaNm", "scenarioCd", "scenarioNm", "keyboardOnly", "verdictCd", "verdictNote", "limitCauseCd");

    private final AiUsageMapper mapper;
    private final AiVirtualCustomers customers;
    private final FieldCipher cipher;
    private final AiProperties props;

    public AiTestRunService(AiUsageMapper mapper, AiVirtualCustomers customers, FieldCipher cipher, AiProperties props) {
        this.mapper = mapper;
        this.customers = customers;
        this.cipher = cipher;
        this.props = props;
    }

    public Map<String, Object> list(int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw AiRunService.invalid("조회 조건이 맞지 않습니다.");
        List<Map<String, Object>> rows = mapper.findTestRuns(null, size, (long) (page - 1) * size);
        List<Map<String, Object>> items = fill(rows);
        items.forEach(r -> { r.remove("customers"); r.remove("notStarted"); });
        return Map.of("page", page, "size", size, "totalCnt", mapper.countTestRuns(), "items", items);
    }

    public Map<String, Object> get(String runNo) { return fill(mapper.findTestRuns(runNo, 1, 0)).stream().findFirst().orElseThrow(AiTestRunService::none); }

    public List<JsonNode> steps(String runNo, String customerNo) {
        List<?> all = (List<?>) get(runNo).get("customers");
        if (all.stream().noneMatch(c -> ((Map<?, ?>) c).get("runNo").equals(customerNo))) throw none();
        JsonNode v = views().get(customerNo);
        return v == null ? List.of() : v.path("steps").valueStream().toList();
    }

    private List<Map<String, Object>> fill(List<Map<String, Object>> rows) {
        if (rows.isEmpty()) return rows;
        Map<Long, List<Map<String, Object>>> byParent = new HashMap<>();
        Map<String, JsonNode> views = views();
        for (Map<String, Object> c : mapper.findTestCustomers(rows.stream().map(r -> ((Number) r.get("id")).longValue()).toList()))
            byParent.computeIfAbsent(((Number) c.remove("parentId")).longValue(), k -> new ArrayList<>()).add(customer(c, views.get((String) c.get("runNo"))));
        for (Map<String, Object> r : rows) {
            long id = ((Number) r.remove("id")).longValue();
            List<Map<String, Object>> cs = byParent.getOrDefault(id, List.of());
            byte[] answer = (byte[]) r.remove("answer");
            List<String> refused = answer == null ? customers.refused(id) : AiRunStore.JSON.readValue(cipher.decryptToString(answer), AiAnswer.class).missingParts();
            r.put("fake", "FAKE".equals(r.remove("vendorCd")));
            r.putIfAbsent("closedAt", null);
            r.put("environmentNm", props.environmentNm());
            r.put("customerCnt", cs.size());
            r.put("activeCnt", cs.stream().filter(c -> c.get("finishedAt") == null).count());
            r.put("passedCnt", cs.stream().filter(c -> "PASSED".equals(c.get("verdictCd"))).count());
            r.put("limitedCnt", cs.stream().filter(c -> "LIMITED".equals(c.get("verdictCd"))).count());
            r.put("defectCnt", cs.stream().filter(c -> c.get("verdictCd") != null && DEFECTS.contains(c.get("verdictCd"))).count());
            r.put("notStartedCnt", refused.size());
            r.put("costUsd", cs.stream().map(c -> (BigDecimal) ((Map<?, ?>) c.get("used")).get("costUsd")).reduce(BigDecimal.ZERO, BigDecimal::add));
            r.put("customers", cs);
            r.put("notStarted", refused.stream().map(x -> x.split(" ")).filter(x -> x.length == 3).map(x -> Map.of("personaCd", x[0], "personaNm", x[0], "scenarioCd", x[1], "reasonCd", x[2])).toList());
        }
        return rows;
    }

    /** 상태와 쓴 양은 DB의 것만 쓴다. 기록 파일이 아직 없으면 판정이 빈다 */
    private static Map<String, Object> customer(Map<String, Object> c, JsonNode view) {
        JsonNode v = view == null ? AiRunStore.JSON.createObjectNode() : view.path("customer");
        BigDecimal actual = (BigDecimal) c.get("actualUsd"), estimated = (BigDecimal) c.get("estimatedUsd"), expected = (BigDecimal) c.get("expected");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("runNo", c.get("runNo"));
        for (String k : TOLD) m.put(k, v.path(k).isString() ? v.path(k).asString() : v.path(k).isBoolean() ? (Object) v.path(k).asBoolean() : null);
        for (String k : List.of("personaCd", "personaNm", "scenarioCd", "scenarioNm")) m.putIfAbsent(k, "-");
        m.putIfAbsent("keyboardOnly", false);
        m.put("status", c.get("status"));
        String code = (String) c.get("failureCd");
        m.put("failure", code == null ? null : AiRunService.failure(code, true, true));
        boolean kb = (boolean) m.get("keyboardOnly");
        int max = kb ? 50 : 40;
        Map<String, Object> used = new LinkedHashMap<>();
        used.put("steps", c.get("steps"));
        for (String k : List.of("modelCallCnt", "retryCnt", "inputTokens", "outputTokens")) used.put(k.equals("modelCallCnt") ? "modelCalls" : k.equals("retryCnt") ? "retries" : k, c.get(k));
        used.put("costUsd", actual.add(estimated));   // 화면은 이 아래에 "그중 추정"을 적는다
        m.put("used", used);
        m.put("limit", Map.of("steps", max, "modelCalls", max, "inputTokens", c.get("maxInput"), "outputTokens", c.get("maxOutput"), "costUsd", expected));
        m.put("reservedUsd", c.get("finishedAt") != null ? BigDecimal.ZERO : expected.subtract(actual).subtract(estimated).max(BigDecimal.ZERO));
        m.put("estimatedUsd", estimated);
        m.put("startedAt", c.get("startedAt"));
        m.put("finishedAt", c.get("finishedAt"));
        return m;
    }

    /** 고객 실행 번호 → 기록 */
    private Map<String, JsonNode> views() { return views(props.testRecordsDir()); }

    static Map<String, JsonNode> views(String dir) {
        Map<String, JsonNode> m = new HashMap<>();
        if (dir == null || dir.isBlank() || !Files.isDirectory(Path.of(dir))) return m;
        try (DirectoryStream<Path> all = Files.newDirectoryStream(Path.of(dir), p -> TEST_NO.matcher(p.getFileName().toString()).matches() && Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS))) {
            for (Path p : all) {
                Path f = p.resolve("view.json");
                if (!Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS) || Files.size(f) > MAX_FILE) continue;
                try {
                    JsonNode v = AiRunStore.JSON.readTree(Files.readAllBytes(f));
                    m.put(v.at("/customer/runNo").asString(""), v);
                } catch (JacksonException e) {
                    log.warn("가상 고객 기록을 읽을 수 없음: {}", p.getFileName());
                }
            }
        } catch (IOException e) {
            log.warn("가상 고객 기록 폴더를 읽을 수 없음: {}", e.getClass().getSimpleName());
        }
        return m;
    }

    private static BusinessException none() { return new BusinessException(ErrorCode.AI_NOT_FOUND, "없는 시험입니다."); }
}
