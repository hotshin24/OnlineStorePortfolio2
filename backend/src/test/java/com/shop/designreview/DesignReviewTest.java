package com.shop.designreview;

import com.shop.common.web.BusinessException;
import com.shop.designreview.DesignReviewProperties.Screen;
import com.shop.designreview.DesignReviewProperties.State;
import com.shop.system.schema.SchemaCheckService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 결과 파일을 읽어 화면에 내는 일. DB 없이 돈다 */
class DesignReviewTest {

    private static final String BAD = """
            {"id":"documents|PAY_PAYMENT|REQUEST_AMT|타입|DOC,FILE","area":"SCHEMA_MATCH","check":"documents","item":"타입","sides":["DOC:결제_컬럼정의서","FILE"],"target":{"domain":"PAY","table":"PAY_PAYMENT","column":"REQUEST_AMT"},\
            "evidence":[{"side":"DOC","path":"tools/pdfgen/pay/data.py","line":3,"value":"BIGINT"},{"side":"FILE","path":"db/migration/V10__pay.sql","line":9,"value":"DECIMAL(15,0)"}],"designStatus":"CONFIRMED","result":"MISMATCH","count":1,"foundBy":"RULE","severity":null,"options":[],"note":""}""";
    private static final String GOOD = """
            {"id":"documents|PAY_PAYMENT||맞음|ALL","area":"SCHEMA_MATCH","check":"documents","item":"맞음","sides":["DOC","FILE"],"target":{"domain":"PAY","table":"PAY_PAYMENT","column":""},"evidence":[],"designStatus":"CONFIRMED","result":"MATCH","count":40,"foundBy":"RULE"}""";
    private static final String UNSEEN = """
            {"id":"constraints|ORD_ORDER|ab|앱이 막는 규칙|DESIGN,CODE","area":"INTEGRITY","check":"constraints","item":"앱이 막는 규칙","sides":["DESIGN","CODE"],"target":{"domain":"ORD","table":"ORD_ORDER","column":"ab"},"evidence":[],"designStatus":"DRAFT","result":"NOT_CHECKED","count":1,"foundBy":"RULE"}""";
    private static final String OPINION = """
            {"id":"ai|TABLE_SPLIT|ORD_ORDER||나누기","area":"TABLE_SPLIT","check":"ai","item":"나누기","sides":[],"target":{"domain":"ORD","table":"ORD_ORDER"},"evidence":[],"designStatus":"UNKNOWN","result":"NOT_CHECKED","count":1,"foundBy":"AI","impact":"함께 읽는 칸이 많음","options":[{"title":"그대로 둠","pros":"쉬움","recommended":true}]}""";
    private static final String TABLES = """
            {"table":"PAY_PAYMENT","label":"결제","domain":"PAY","phase":1,"designStatus":"CONFIRMED","lockTransactions":9,"lockCandidates":1}
            {"table":"ORD_ORDER","label":"주문","domain":"ORD","phase":1,"designStatus":"CONFIRMED","lockTransactions":4,"lockCandidates":0}
            {"table":"CLM_FAQ","label":"FAQ","domain":"CLM","phase":3,"designStatus":"DRAFT"}
            """;

    @TempDir Path dir;
    private final List<String> runs = new ArrayList<>();
    private DesignReviewService review;

    @BeforeEach
    void setUp() { review = service(Map.of(Screen.IMPACT, State.OFF)); }

    private DesignReviewService service(Map<Screen, State> screens) {
        DesignReviewProperties p = new DesignReviewProperties(true, dir, "", screens);
        return new DesignReviewService(p, new ReviewFiles(p), new SchemaCheckService(null));
    }

    private static String sha(String s) throws Exception { return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"))); }

    private String run(String commit8, String counts, String... findings) throws Exception {
        String f = String.join("\n", findings) + "\n";
        Files.writeString(dir.resolve("findings-" + commit8 + ".jsonl"), f);
        Files.writeString(dir.resolve("tables-" + commit8 + ".jsonl"), TABLES);
        return "{\"runId\":\"" + commit8 + "-1\",\"commit\":\"" + commit8.repeat(5) + "\",\"endedAt\":\"2026-12-25T12:25:24+09:00\",\"checkVersion\":\"v1\",\"environment\":\"DB 없이 저장소 파일만\",\"status\":\"DONE\",\"scope\":{\"tables\":2,\"phases\":[1],\"note\":\"2~4차는 견주지 못함\"},"
                + "\"checks\":[{\"check\":\"documents\",\"label\":\"문서와 DDL\",\"status\":\"DONE\",\"cannotSay\":\"설계가 알맞은지는 모름\",\"counts\":{\"MATCH\":40,\"MISMATCH\":1}}],\"counts\":" + counts
                + ",\"findingsFile\":\"findings-" + commit8 + ".jsonl\",\"findingsHash\":\"" + sha(f) + "\",\"tablesFile\":\"tables-" + commit8 + ".jsonl\",\"tablesHash\":\"" + sha(TABLES) + "\"}";
    }

    private void add(String run) throws Exception {
        runs.add(run);
        Path p = Files.writeString(dir.resolve("runs.jsonl"), String.join("\n", runs) + "\n");
        Files.setLastModifiedTime(p, FileTime.fromMillis(1_800_000_000_000L + runs.size() * 1000L));
    }

    private static String c(int match, int mismatch, int unseen) { return "{\"MATCH\":" + match + ",\"MISMATCH\":" + mismatch + ",\"KNOWN\":0,\"NOT_CHECKED\":" + unseen + ",\"ERROR\":0}"; }

    private static Object at(Object o, Object... path) {
        for (Object k : path) o = k instanceof Integer i ? ((List<?>) o).get(i) : ((Map<?, ?>) o).get(k);
        return o;
    }

    @Test
    @DisplayName("요약: 규칙이 센 수만 결함으로 세고 AI의 의견은 따로, 견주지 못한 도메인의 수는 0이 아니라 null, 정확도는 재지 않았으면 null")
    void summary() throws Exception {
        add(run("aaaaaaaa", c(40, 1, 2), GOOD, BAD, UNSEEN, OPINION));
        Map<String, Object> s = review.summary();
        assertThat(s.get("rejectedWhy")).isNull();
        assertThat(s.get("serverCommit")).isNull();
        assertThat(at(s, "run", "scope", "areas")).isEqualTo(List.of("INTEGRITY", "SCHEMA_MATCH", "TABLE_SPLIT"));
        assertThat(at(s, "counts")).isEqualTo(Map.of("MATCH", 40L, "MISMATCH", 1L, "KNOWN", 0L, "NOT_CHECKED", 1L, "ERROR", 0L));
        assertThat(s.get("aiOpinionCnt")).isEqualTo(1L);
        Map<?, ?> clm = ((List<?>) s.get("domains")).stream().map(d -> (Map<?, ?>) d).filter(d -> d.get("domain").equals("CLM")).findFirst().orElseThrow();
        assertThat(at(clm, "counts", "MISMATCH")).as("보지 않은 도메인").isNull();
        assertThat(clm.get("draftCnt")).isEqualTo(1L);
        assertThat((List<?>) s.get("accuracy")).hasSize(10).allSatisfy(a -> assertThat(((Map<?, ?>) a).get("recallPct")).isNull());
        assertThat(at(s, "checks", 0, "cannotSay")).isEqualTo("설계가 알맞은지는 모름");
    }

    @Test
    @DisplayName("결과가 아직 없으면 오류가 아니라 빈 결과이고 모든 수가 null이다")
    void nothingYet() {
        Map<String, Object> s = review.summary();
        assertThat(s.get("run")).isNull();
        assertThat(s.get("rejectedWhy")).isNull();
        assertThat(at(s, "counts", "MATCH")).isNull();
        assertThat(s.get("aiOpinionCnt")).isNull();
        assertThat(review.findings(null, null, null, null, null, null, null, 1, 50).get("totalCnt")).isEqualTo(0);
    }

    @Test
    @DisplayName("약속과 다른 파일은 통째로 쓰지 않고 까닭을 알리며 앞의 맞는 실행을 보인다: 해시, 합계, 모르는 값, 폴더 밖 근거, 같은 번호 둘, 근거 없는 다름, 폴더 밖 파일 이름")
    void rejectsBroken() throws Exception {
        String ok = run("aaaaaaaa", c(40, 1, 0), GOOD, BAD);
        Map<String, String> broken = new java.util.LinkedHashMap<>();
        broken.put("해시", run("bbbbbbbb", c(40, 1, 0), GOOD, BAD).replaceFirst("sha256:[0-9a-f]{4}", "sha256:0000"));
        broken.put("합계", run("cccccccc", c(41, 0, 0), GOOD, BAD));
        broken.put("모르는 값", run("dddddddd", c(40, 1, 0), GOOD, BAD.replace("CONFIRMED", "SURE")));
        broken.put("보일 수 없는 자리", run("eeeeeeee", c(40, 1, 0), GOOD, BAD.replace("tools/pdfgen/pay/data.py", "docs/pdf/질문/보안.pdf")));
        broken.put("보일 수 없는 자리 ", run("ffffffff", c(40, 1, 0), GOOD, BAD.replace("tools/pdfgen/pay/data.py", "docs/../.env")));
        broken.put("같은 번호", run("abababab", c(40, 2, 0), GOOD, BAD, BAD));
        broken.put("근거가 없는", run("cdcdcdcd", c(40, 1, 0), GOOD, BAD.replaceAll("\"evidence\":\\[.*?\\],\"design", "\"evidence\":[],\"design")));
        broken.put("파일 이름", run("efefefef", c(40, 1, 0), GOOD, BAD).replace("\"findings-efefefef.jsonl\"", "\"../secret.jsonl\""));
        for (var b : broken.entrySet()) {
            runs.clear();
            add(ok);
            add(b.getValue());
            Map<String, Object> s = service(Map.of()).summary();
            assertThat(s.get("rejectedWhy").toString()).as(b.getKey()).contains(b.getKey().strip());
            assertThat(at(s, "run", "runId")).isEqualTo("aaaaaaaa-1");
        }
    }

    @Test
    @DisplayName("목록: 조건으로 거르고, 맞음은 목록에 없고, AI의 의견은 찾은 쪽으로 가려진다. 번호를 주면 그 하나를 함께 준다")
    void findings() throws Exception {
        add(run("aaaaaaaa", c(40, 1, 2), GOOD, BAD, UNSEEN, OPINION));
        assertThat(review.findings(null, null, null, null, null, null, null, 1, 50).get("totalCnt")).isEqualTo(3);
        Map<String, Object> f = review.findings(null, null, "RULE", "PROBLEM", "NONE", "OPEN", "ai|TABLE_SPLIT|ORD_ORDER||나누기", 1, 50);
        assertThat(f.get("totalCnt")).isEqualTo(1);
        assertThat(at(f, "items", 0, "sides")).isEqualTo(List.of("DOC", "FILE"));
        assertThat(at(f, "selected", "foundBy")).isEqualTo("AI");
        assertThat(at(f, "selected", "options", 0, "recommended")).isEqualTo(true);
        assertThat(review.findings("PAY", null, null, "MATCH", null, null, null, 1, 50).get("totalCnt")).isEqualTo(0);
        assertThatThrownBy(() -> review.findings(null, null, null, "OK", null, null, null, 1, 50)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("표 하나: 다른 칸은 두 쪽의 값, 검사한 표의 나머지 칸은 맞음, 보지 않은 표의 칸은 검사하지 않음")
    void table() throws Exception {
        add(run("aaaaaaaa", c(40, 1, 1), GOOD, BAD, UNSEEN));
        Map<?, ?> amt = ((List<?>) review.table("PAY_PAYMENT").get("columns")).stream().map(x -> (Map<?, ?>) x).filter(x -> x.get("column").equals("REQUEST_AMT")).findFirst().orElseThrow();
        assertThat(amt.get("doc")).isEqualTo("BIGINT");
        assertThat(amt.get("result")).isEqualTo(ReviewFiles.Result.MISMATCH);
        assertThat(((List<?>) review.table("PAY_PAYMENT").get("columns")).stream().map(x -> ((Map<?, ?>) x).get("result")).filter(ReviewFiles.Result.MATCH::equals).count()).isGreaterThan(10);
        assertThat(((List<?>) review.table("ORD_ORDER").get("columns")).stream().map(x -> ((Map<?, ?>) x).get("result")).distinct().toList()).isEqualTo(List.of(ReviewFiles.Result.NOT_CHECKED));
        assertThatThrownBy(() -> review.table("NO_SUCH")).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("비교: 견준 두 쪽의 것만. 견준 검사가 없는 짝은 0이 아니라 모름")
    void compare() throws Exception {
        add(run("aaaaaaaa", c(40, 1, 0), GOOD, BAD));
        Map<String, Object> m = review.compare("DOC", "FILE", null, null, 1, 50);
        assertThat(m.get("comparedCnt")).isEqualTo(41L);
        assertThat(at(m, "items", 0, "left")).isEqualTo("BIGINT");
        assertThat(at(m, "items", 0, "right")).isEqualTo("DECIMAL(15,0)");
        assertThat(review.compare("FILE", "DB", null, null, 1, 50).get("comparedCnt")).isNull();
        // 세 쪽을 함께 센 맞음만 있으면 이 두 쪽의 같음은 0이 아니라 모름이고, 다름은 그대로 보인다
        add(run("bbbbbbbb", c(40, 1, 0), GOOD.replace("[\"DOC\",\"FILE\"]", "[\"ALL\"]"), BAD));
        Map<String, Object> all = review.compare("DOC", "FILE", null, null, 1, 50);
        assertThat(all.get("comparedCnt")).isNull();
        assertThat(at(all, "counts", "MATCH")).isNull();
        assertThat(at(all, "counts", "MISMATCH")).isEqualTo(1L);
    }

    @Test
    @DisplayName("이력: 새로 생긴 것과 없어진 것을 센다. 이번에 보지 못한 표의 결함은 없어졌다고 세지 않는다")
    void history() throws Exception {
        add(run("aaaaaaaa", c(40, 1, 0), GOOD, BAD));
        add(run("bbbbbbbb", c(40, 0, 0), GOOD));
        add(run("cccccccc", c(40, 1, 0), GOOD, BAD));
        add(run("dddddddd", c(0, 0, 1), BAD.replace("MISMATCH", "NOT_CHECKED").replace("documents|PAY_PAYMENT|REQUEST_AMT", "documents|PAY_PAYMENT|ALL")));
        List<?> r = (List<?>) review.history().get("runs");
        assertThat(r.stream().map(x -> ((Map<?, ?>) x).get("newCnt") + "/" + ((Map<?, ?>) x).get("goneCnt")).toList()).containsExactly("0/0", "1/0", "0/1", "null/null");
    }

    @Test
    @DisplayName("끈 화면은 404. 적지 않은 화면은 시험용이지 켜짐이 아니다")
    void screens() {
        assertThat(((Map<?, ?>) review.screens().get("screens"))).allSatisfy((k, v) -> assertThat(v).isNotEqualTo(State.ON));
        assertThatThrownBy(() -> service(Map.of(Screen.SUMMARY, State.OFF)).summary()).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("영향도: 이름이 나오는 자리와 찾지 못하는 범위를 함께 준다. 큰 파일이 없으면 없다고 말하고, 찾지 못한 칸의 수는 0이 아니라 모름이다")
    void impact() throws Exception {
        String usages = "{\"table\":\"PAY_PAYMENT\",\"column\":\"REQUEST_AMT\",\"kind\":\"MAPPER\",\"path\":\"backend/src/main/resources/mapper/payment/PaymentMapper.xml\",\"lines\":[7,9],\"how\":\"EXACT\"}\n"
                + "{\"table\":\"PAY_PAYMENT\",\"column\":\"REQUEST_AMT\",\"kind\":\"ADMIN_SCREEN\",\"path\":\"frontend/admin/src/x.tsx\",\"lines\":[1],\"how\":\"NAME\"}\n";
        String r = run("aaaaaaaa", c(40, 1, 1), GOOD, BAD, UNSEEN);
        add(r.substring(0, r.length() - 1) + ",\"usagesFile\":\"usages-aaaaaaaa.jsonl\",\"usagesHash\":\"" + sha(usages) + "\",\"blind\":{\"usages\":[\"SELECT * 로 읽는 곳\"]}}");
        DesignReviewService s = service(Map.of());
        assertThat((List<?>) s.impact("PAY_PAYMENT", "REQUEST_AMT").get("usages")).isEmpty();
        assertThat(s.impact("PAY_PAYMENT", "REQUEST_AMT").get("limits").toString()).contains("자료가 없습니다");

        Files.writeString(dir.resolve("usages-aaaaaaaa.jsonl"), usages);
        s = service(Map.of());
        assertThat(((List<?>) s.impact("PAY_PAYMENT", "REQUEST_AMT").get("usages")).stream().map(x -> at(x, "kind") + ":" + at(x, "match")).toList()).isEqualTo(List.of("SERVER:EXACT", "SERVER:EXACT", "SCREEN:SIMILAR"));
        assertThat(s.impact("PAY_PAYMENT", null).get("limits")).isEqualTo(List.of("SELECT * 로 읽는 곳"));
        assertThat(((List<?>) s.table("PAY_PAYMENT").get("columns")).stream().filter(x -> at(x, "usageCnt") != null).map(x -> at(x, "column") + "=" + at(x, "usageCnt")).toList()).isEqualTo(List.of("REQUEST_AMT=3"));
        assertThat(s.table("PAY_PAYMENT").get("areas").toString()).contains("엇갈린 후보가 1쌍", "교착이 있다는 뜻이 아니며");
        assertThat(s.table("ORD_ORDER").get("areas").toString()).contains("찾지 못했습니다", "안전하다는 뜻이 아니며");
        DesignReviewService now = s;
        assertThatThrownBy(() -> now.impact("PAY_PAYMENT", "NO_SUCH")).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("14번이 만든 실제 결과 파일을 그대로 읽는다")
    void realFile() {
        DesignReviewProperties p = new DesignReviewProperties(true, Path.of("../docs/검토기록"), "", Map.of());
        Map<String, Object> s = new DesignReviewService(p, new ReviewFiles(p), new SchemaCheckService(null)).summary();
        assertThat(s.get("rejectedWhy")).isNull();
        assertThat((Long) at(s, "counts", "MATCH")).isGreaterThan(5_000L);
    }
}
