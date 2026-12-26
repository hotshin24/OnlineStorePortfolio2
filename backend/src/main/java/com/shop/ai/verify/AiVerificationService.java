package com.shop.ai.verify;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.model.AiModelSettings.Mode;
import com.shop.ai.run.AiProperties;
import com.shop.common.crypto.Hasher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.function.Supplier;
import java.util.regex.Pattern;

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
                  List<String> madeBy, String evidence, String result, List<String> unverified, List<String> limits) {}

    /** 지문에 들지 않는 것. 통과한 기록이 있는 서비스의 제한에 늘 붙인다 */
    static final List<String> BLIND = List.of("화면 코드의 변경은 재검증 대기에 반영되지 않음", "DB에 저장된 정책값, 권한 설정, 통계 계산의 변경은 재검증 대기에 반영되지 않음");

    /** 표가 없거나 깨져도 한 줄씩은 보인다 */
    static final List<String> CODES = List.of("PRODUCT_FINDER", "IMAGE_PRODUCT_FINDER", "SIZE_HELPER", "STYLIST", "VOICE_SHOPPING", "OPERATIONS_MEETING", "PRICE_REVIEW", "AD_LABEL_REVIEW", "SALES_ANALYST",
            "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "BUSINESS_SIMULATOR", "PRODUCT_DRAFT", "DESIGN_DOC", "VIRTUAL_CUSTOMER");

    private static final Pattern SESSION = Pattern.compile("[1-9][0-9]?번 세션");
    private static final Logger log = LoggerFactory.getLogger(AiVerificationService.class);

    private final List<Item> items;

    @Autowired
    public AiVerificationService(AiCatalog catalog, AiProperties props) {
        this(() -> read("/ai/verification.tsv"), () -> sources(read("/ai/verification_sources.tsv"), read("/ai/source_files.tsv"), CODES), () -> configs(catalog, props), props.model().mode() == Mode.ANTHROPIC);
    }

    /** 보여 주는 자료라 무엇이 잘못되어도 앱은 뜬다. 잘못된 것은 미검증으로 보이고 로그에 남는다. 잘못된 표를 막는 일은 단위 시험이 한다 */
    AiVerificationService(Supplier<List<String[]>> table, Supplier<Map<String, String>> sources, Supplier<Map<String, String>> configs, boolean realServer) {
        List<Item> all;
        try {
            Map<String, String> source = sources.get(), config = configs.get();
            all = records(table.get()).values().stream().map(r -> item(r, source.get(r.agentCd), config.get(r.agentCd), realServer)).toList();
        } catch (RuntimeException e) {
            log.error("AI 검증 기록을 읽지 못해 모두 미검증으로 보입니다", e);
            all = CODES.stream().map(c -> item(none(c, "검증 기록을 읽을 수 없음"), null, null, realServer)).toList();
        }
        items = all;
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
        return new Item(r.agentCd, s, r.agentVer, r.commit, r.modelNm, r.promptVer, r.real == null ? null : !r.real, r.result, r.verifiedDt, r.verifiedBy, r.unverified,
                r.passed ? java.util.stream.Stream.concat(r.limits.stream(), BLIND.stream()).toList() : r.limits, why);
    }

    /** 서비스마다 지금 설정의 지문: 지시문, 모델, 도구, 한도, 시작 권한과 답에 영향을 주는 서버 설정. 업체는 따로 보므로 넣지 않는다 */
    static Map<String, String> configs(AiCatalog catalog, AiProperties props) {
        Map<String, AiDefinition> all = new LinkedHashMap<>(catalog.definitions("FAKE"));
        all.put("VIRTUAL_CUSTOMER", catalog.virtualCustomer("FAKE"));
        Map<String, String> out = new LinkedHashMap<>();
        all.forEach((code, d) -> out.put(code, hash(HexFormat.of().formatHex(d.contentHash()) + switch (code) {
            case "PRODUCT_FINDER" -> "\nfinderServerText=" + props.finderServerText();
            case "VOICE_SHOPPING" -> "\nvoiceServerText=" + props.voiceServerText();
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

    /** 15개를 정해진 차례로. 규칙에 어긋난 줄, 없는 줄은 미검증이고 까닭이 제한에 남는다 */
    static Map<String, Record> records(List<String[]> lines) {
        Map<String, Record> read = new LinkedHashMap<>();
        for (String[] c : lines) {
            if (!CODES.contains(c[0])) {
                log.error("AI 검증 기록에 없는 서비스: {}", c[0]);
                continue;
            }
            String wrong = null;
            Record r = null;
            try {
                r = record(c);
                if (read.containsKey(c[0])) wrong = "검증 기록이 두 번 적혀 있음";
            } catch (RuntimeException e) {
                wrong = e.getMessage();
            }
            if (wrong != null) log.error("AI 검증 기록이 규칙에 어긋남: {} {}", c[0], wrong);
            read.put(c[0], wrong == null ? r : none(c[0], wrong));
        }
        Map<String, Record> m = new LinkedHashMap<>();
        CODES.forEach(c -> m.put(c, read.containsKey(c) ? read.get(c) : none(c, "검증 기록이 없음")));
        return m;
    }

    private static Record none(String code, String why) { return new Record(code, false, null, null, null, null, null, null, null, null, null, List.of(), null, null, List.of(), List.of(why)); }

    /** 줄 하나. 규칙에 어긋나면 까닭과 함께 던진다: 통과로 적으려면 판정한 커밋과 시험 번호가 있어야 하고, 만든 사람이 자기 서비스를 판정할 수 없다 */
    static Record record(String[] line) {
        if (line.length != 16) throw new IllegalArgumentException("검증 기록의 칸 수가 맞지 않음");
        String[] c = Arrays.stream(line).map(v -> v.strip().equals("-") || v.isBlank() ? null : v.strip()).toArray(String[]::new);
        if (!"PASS".equals(c[1]) && !"NONE".equals(c[1])) throw new IllegalArgumentException("검증 기록의 결과 구분이 잘못됨");
        if (c[2] != null && !c[2].equals("REAL") && !c[2].equals("TEST")) throw new IllegalArgumentException("검증 기록의 모델 구분이 잘못됨");
        List<String> madeBy = c[11] == null ? List.of() : Arrays.stream(c[11].split(",")).map(String::strip).toList();
        if (c[1].equals("PASS")) {
            for (int i : new int[]{2, 3, 4, 5, 9, 10, 11, 12, 13}) if (c[i] == null) throw new IllegalArgumentException("검증 근거가 빠져 있음");
            // 이름을 글자로 견주므로 쓰는 법이 하나여야 한다: "12번 세션"
            if (!SESSION.matcher(c[10]).matches() || !madeBy.stream().allMatch(b -> SESSION.matcher(b).matches())) throw new IllegalArgumentException("담당자 표기가 형식에 맞지 않음");
            if (madeBy.contains(c[10])) throw new IllegalArgumentException("개발에 참여한 담당자의 판정이라 독립 검증이 필요함");
        }
        return new Record(c[0], c[1].equals("PASS"), c[2] == null ? null : c[2].equals("REAL"), c[3], c[4], c[5], c[6], c[7], c[8], c[9], c[10], madeBy, c[12], c[13], list(c[14]), list(c[15]));
    }

    private static List<String> list(String s) { return s == null ? List.of() : List.of(s.split("\\|")); }

    private static String hash(String s) { return HexFormat.of().formatHex(Hasher.sha256(s)).substring(0, 16); }

    static List<String[]> read(String name) {
        try (InputStream in = AiVerificationService.class.getResourceAsStream(name)) {
            if (in == null) throw new IllegalStateException("없는 파일: " + name);
            return lines(name, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 빈 파일은 읽지 못한 것과 같다: 견줄 것이 없는데 "변경됨"이라고 하지 않는다 */
    static List<String[]> lines(String name, String text) {
        List<String[]> all = Arrays.stream(text.split("\n")).filter(l -> !l.isBlank() && !l.startsWith("#")).map(l -> l.split("\t", -1)).toList();
        if (all.isEmpty()) throw new IllegalStateException("빈 파일: " + name);
        return all;
    }
}
