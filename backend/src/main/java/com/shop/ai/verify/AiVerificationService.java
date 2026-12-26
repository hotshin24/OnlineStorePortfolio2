package com.shop.ai.verify;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.model.AiModelSettings.Mode;
import com.shop.ai.run.AiProperties;
import com.shop.common.crypto.Hasher;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * AI 서비스의 검증 상태 (센터-2 A). 검증한 기록은 코드와 함께 두는 표(ai/verification.tsv)이고, 여기서는 지금 서버가 그 기록과 같은지만 본다.
 * 운영 상태(켜짐, 멈춤)와는 다른 것이다. 검증하지 않았다고 멈추지 않고, 켜져 있다고 검증한 것이 아니다.
 */
@Service
public class AiVerificationService {

    /** 테스트 모델로 검증 완료, 실제 AI로 검증 완료, 재검증 대기, 미검증 */
    public enum State { VERIFIED_TEST, VERIFIED_REAL, RECHECK, UNVERIFIED }

    /**
     * 서비스 하나. 통과한 기록이 있으면 재검증 대기여도 그때의 값을 그대로 보인다
     *
     * @param fake 테스트 모델로 검증했으면 true, 실제 AI면 false. 기록이 없으면 null
     */
    public record Item(String agentCd, State state, String agentVer, String commit, String modelNm, String promptVer, Boolean fake, String result, String verifiedDt, String verifiedBy,
                       List<String> unverifiedItems, List<String> limits, String recheckReason) {}

    /** 검증한 기록 한 줄. 모르는 칸은 null */
    record Record(String agentCd, boolean passed, Boolean real, String commit, String sourceHash, String configHash, String agentVer, String modelNm, String promptVer, String verifiedDt, String verifiedBy,
                  String result, List<String> unverified, List<String> limits) {}

    private final List<Item> items;

    public AiVerificationService(AiCatalog catalog, AiProperties props) {
        Mode mode = props.model().mode();
        Map<String, String> configs = configs(catalog, props);
        Map<String, String> sources = sources(read("/ai/verification_sources.tsv"), read("/ai/source_files.tsv"), records().keySet().stream().toList());
        items = records().values().stream().map(r -> item(r, sources.get(r.agentCd), configs.get(r.agentCd), mode == Mode.ANTHROPIC)).toList();
    }

    /** 15개 모두, 표의 차례대로. 코드와 설정은 서버가 떠 있는 동안 바뀌지 않으므로 한 번만 견준다 */
    public List<Item> all() { return items; }

    static Item item(Record r, String source, String config, boolean realServer) {
        State s = State.UNVERIFIED;
        String why = null;
        if (r.passed) {
            if (!r.sourceHash.equals(source)) why = "검증 이후 관련 코드가 변경됨";
            else if (!r.configHash.equals(config)) why = "검증 이후 설정이 변경됨";
            else if (realServer && !r.real) why = "테스트 모델로만 검증됨. 실제 AI 검증 필요";
            s = why != null ? State.RECHECK : r.real ? State.VERIFIED_REAL : State.VERIFIED_TEST;
        }
        return new Item(r.agentCd, s, r.agentVer, r.commit, r.modelNm, r.promptVer, r.real == null ? null : !r.real, r.result, r.verifiedDt, r.verifiedBy, r.unverified, r.limits, why);
    }

    /** 서비스마다 지금 설정의 지문: 지시문, 모델, 도구, 한도, 시작 권한과 답에 영향을 주는 서버 설정. 업체는 따로 보므로 넣지 않는다 */
    static Map<String, String> configs(AiCatalog catalog, AiProperties props) {
        Map<String, AiDefinition> all = new LinkedHashMap<>(catalog.definitions("FAKE"));
        all.put("VIRTUAL_CUSTOMER", catalog.virtualCustomer("FAKE"));
        Map<String, String> out = new LinkedHashMap<>();
        all.forEach((code, d) -> out.put(code, hash(HexFormat.of().formatHex(d.contentHash()) + switch (code) {
            case "PRODUCT_FINDER" -> "\nfinderServerText=" + props.finderServerText();
            case "IMAGE_PRODUCT_FINDER" -> "\nphotoExternalEnabled=" + props.photoExternalEnabled();
            default -> "";
        })));
        return out;
    }

    /** 서비스마다 관련 소스 묶음의 지문. tools/ai_verification.py가 옛 커밋에서 같은 방법으로 센다 */
    static Map<String, String> sources(List<String[]> rules, List<String[]> files, List<String> codes) {
        Map<String, StringBuilder> all = new LinkedHashMap<>();
        codes.forEach(c -> all.put(c, new StringBuilder()));
        Map<String, String> sorted = new TreeMap<>();
        files.forEach(f -> sorted.put(f[0], f[1]));
        sorted.forEach((path, sha) -> {
            String[] rule = null;
            for (String[] r : rules) if (path.startsWith(r[0]) && (rule == null || r[0].length() > rule[0].length())) rule = r;
            if (rule == null) return;
            List<String> of = rule[1].equals("*") ? codes : List.of(rule[1].split(","));
            of.forEach(c -> all.get(c).append(path).append('\t').append(sha).append('\n'));
        });
        Map<String, String> out = new LinkedHashMap<>();
        all.forEach((c, s) -> out.put(c, hash(s.toString())));
        return out;
    }

    static Map<String, Record> records() {
        Map<String, Record> m = new LinkedHashMap<>();
        for (String[] c : read("/ai/verification.tsv")) {
            if (c.length != 14) throw new IllegalStateException("검증 표의 칸이 14개가 아님: " + c[0]);
            for (int i = 0; i < c.length; i++) if (c[i].equals("-")) c[i] = null;
            boolean passed = "PASS".equals(c[1]);
            Boolean real = c[2] == null ? null : switch (c[2]) { case "REAL" -> true; case "TEST" -> false; default -> throw new IllegalStateException("TEST나 REAL: " + c[2]); };
            if (passed && (real == null || c[3] == null || c[4] == null || c[5] == null || c[9] == null || c[10] == null || c[11] == null)) throw new IllegalStateException("통과한 기록에 빈 칸이 있음: " + c[0]);
            if (m.put(c[0], new Record(c[0], passed, real, c[3], c[4], c[5], c[6], c[7], c[8], c[9], c[10], c[11], list(c[12]), list(c[13]))) != null) throw new IllegalStateException("두 번 적힘: " + c[0]);
        }
        return m;
    }

    private static List<String> list(String s) { return s == null ? List.of() : List.of(s.split("\\|")); }

    private static String hash(String s) { return HexFormat.of().formatHex(Hasher.sha256(s)).substring(0, 16); }

    static List<String[]> read(String name) {
        try (InputStream in = AiVerificationService.class.getResourceAsStream(name)) {
            if (in == null) throw new IllegalStateException("없는 파일: " + name);
            return Arrays.stream(new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")).filter(l -> !l.isBlank() && !l.startsWith("#")).map(l -> l.split("\t", -1)).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
