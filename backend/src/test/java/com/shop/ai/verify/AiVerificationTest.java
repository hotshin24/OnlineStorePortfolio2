package com.shop.ai.verify;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.model.AiModelSettings;
import com.shop.ai.run.AiProperties;
import com.shop.ai.verify.AiVerificationService.Item;
import com.shop.ai.verify.AiVerificationService.State;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** AI 서비스의 검증 상태 (센터-2 A). DB 없음 */
class AiVerificationTest {

    private static final String M = "OPERATIONS_MEETING", P = "PRICE_REVIEW", F = "PRODUCT_FINDER";
    private final List<String> codes = AiVerificationService.CODES;
    private final List<String[]> rules = AiVerificationService.read("/ai/verification_sources.tsv");

    private static AiCatalog catalog() { return new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null); }

    private static AiProperties props(boolean finderServerText) { return new AiProperties(null, "t", null, null, null, "true", false, finderServerText, List.of(), null); }

    private static AiVerificationService.Record passed(boolean real) {
        return new AiVerificationService.Record(M, true, real, "abc", "src", "cfg", null, "m", "p", "2026-12-26", "12번 세션", List.of("7번 세션"), "518", "통과", List.of("남은 것"), List.of());
    }

    @Test @DisplayName("15개 서비스가 한 줄씩 있고, 소스 묶음과 설정을 모두 셀 수 있다")
    void everyService() {
        Set<String> all = new HashSet<>(catalog().definitions("FAKE").keySet());
        all.addAll(Set.of("VIRTUAL_CUSTOMER", "DESIGN_DOC"));
        assertThat(codes).hasSize(15).containsExactlyInAnyOrderElementsOf(all);
        for (String[] r : rules) if (!r[1].equals("*")) assertThat(codes).as(r[0]).contains(r[1].split(","));
        for (String[] r : rules) assertThat(AiVerificationService.read("/ai/source_files.tsv")).as("없는 자리: " + r[0]).anyMatch(f -> f[0].startsWith(r[0]));
        AiVerificationService.records(AiVerificationService.read("/ai/verification.tsv")).values().stream().filter(AiVerificationService.Record::passed)
                .forEach(r -> assertThat(AiVerificationService.configs(catalog(), props(true))).containsKey(r.agentCd()));
    }

    @Test @DisplayName("테스트 모델로 통과한 것은 실제 AI 검증 완료가 되지 않고, 실제 AI를 쓰는 서버에서는 재검증 대기다")
    void testModelIsNotReal() {
        Item test = AiVerificationService.item(passed(false), "src", "cfg", false);
        assertThat(test.state()).isEqualTo(State.VERIFIED_TEST);
        assertThat(test.fake()).isTrue();
        Item onReal = AiVerificationService.item(passed(false), "src", "cfg", true);
        assertThat(onReal.state()).isEqualTo(State.RECHECK);
        assertThat(onReal.recheckReason()).contains("실제 AI");
        assertThat(AiVerificationService.item(passed(true), "src", "cfg", true).state()).isEqualTo(State.VERIFIED_REAL);
    }

    @Test @DisplayName("코드나 설정의 지문이 다르면 재검증 대기이고, 통과했던 기록은 그대로 보인다. 지문을 못 세어도 완료로 보이지 않는다")
    void changed() {
        for (Item i : List.of(AiVerificationService.item(passed(true), "other", "cfg", false), AiVerificationService.item(passed(true), "src", "other", false),
                AiVerificationService.item(passed(true), null, "cfg", false), AiVerificationService.item(passed(true), "src", null, false))) {
            assertThat(i.state()).isEqualTo(State.RECHECK);
            assertThat(i.recheckReason()).isNotBlank();
            assertThat(i.commit()).isEqualTo("abc");
            assertThat(i.unverifiedItems()).containsExactly("남은 것");
        }
    }

    private static String[] line(String code, String by, String evidence) {
        return new String[]{code, "PASS", "TEST", "abc", "src", "cfg", "-", "m", "p", "2026-12-26", by, "7번 세션,11번 세션", evidence, "통과", "-", "-"};
    }

    private static List<Item> shown(Supplier<List<String[]>> table) {
        return new AiVerificationService(table, () -> Map.of(M, "src", P, "src"), () -> Map.of(M, "cfg", P, "cfg"), false).all();
    }

    private static Item of(List<Item> all, String code) { return all.stream().filter(i -> i.agentCd().equals(code)).findFirst().orElseThrow(); }

    @Test @DisplayName("저장소의 표는 한 줄도 규칙에 어긋나지 않는다: 만든 사람의 판정, 시험 번호 없는 통과, 두 번 적힘, 빠진 서비스가 없다")
    void repositoryTable() {
        List<String[]> lines = AiVerificationService.read("/ai/verification.tsv");
        assertThat(lines.stream().map(l -> l[0])).containsExactlyInAnyOrderElementsOf(codes);
        for (String[] l : lines) assertThatCode(() -> AiVerificationService.record(l)).as(l[0]).doesNotThrowAnyException();
    }

    @Test @DisplayName("규칙에 어긋난 줄은 그 서비스만 미검증이고 까닭이 제한에 나온다. 다른 서비스는 그대로다")
    void brokenLine() {
        for (String[] bad : List.of(line(P, "11번 세션", "518"), line(P, "12번 세션", "-"), new String[]{P, "PASS"}, new String[]{P})) {
            List<Item> all = shown(() -> List.of(line(M, "12번 세션", "518"), bad, new String[]{"NOBODY", "PASS"}));
            assertThat(all).extracting(Item::agentCd).containsExactlyElementsOf(codes);
            assertThat(of(all, P).state()).isEqualTo(State.UNVERIFIED);
            assertThat(of(all, P).limits()).hasSize(1);
            assertThat(of(all, P).commit()).isNull();
            assertThat(of(all, M).state()).isEqualTo(State.VERIFIED_TEST);
            assertThat(of(all, F).limits()).containsExactly("검증 기록이 없음");
        }
        assertThat(of(shown(() -> List.of(line(M, "12번 세션", "518"), line(M, "12번 세션", "519"))), M).state()).as("두 번 적힘").isEqualTo(State.UNVERIFIED);
    }

    @Test @DisplayName("표나 지문 파일이 없거나 읽히지 않아도 앱은 뜨고 15개 모두 미검증이다")
    void noFile() {
        List<String[]> good = List.<String[]>of(line(M, "12번 세션", "518"));
        Supplier<Map<String, String>> missing = () -> { AiVerificationService.read("/ai/없는파일.tsv"); return Map.of(); };
        for (AiVerificationService s : List.of(new AiVerificationService(() -> AiVerificationService.read("/ai/없는파일.tsv"), Map::of, Map::of, false),
                new AiVerificationService(() -> good, missing, Map::of, false), new AiVerificationService(() -> good, Map::of, missing, false), new AiVerificationService(List::of, Map::of, Map::of, false))) {
            assertThat(s.all()).hasSize(15).allMatch(i -> i.state() == State.UNVERIFIED && i.limits().size() == 1);
        }
    }

    @Test @DisplayName("파일이 비었거나 설명 줄만 있으면 재검증 대기가 아니라 모두 미검증이다")
    void emptyFile() {
        for (String text : List.of("", "\n\n", "# 설명만\n")) {
            Supplier<List<String[]>> empty = () -> AiVerificationService.lines("비었음", text);
            Supplier<List<String[]>> good = () -> List.<String[]>of(line(M, "12번 세션", "518"));
            for (AiVerificationService s : List.of(new AiVerificationService(empty, () -> Map.of(M, "src"), () -> Map.of(M, "cfg"), false),
                    new AiVerificationService(good, () -> AiVerificationService.sources(rules, empty.get(), codes), () -> Map.of(M, "cfg"), false)))
                assertThat(s.all()).hasSize(15).allMatch(i -> i.state() == State.UNVERIFIED && i.recheckReason() == null);
        }
    }

    @Test @DisplayName("이름의 빈칸이 달라도 만든 사람의 판정은 통과하지 못한다. 정한 표기가 아니면 받지 않는다")
    void sameName() {
        for (String by : List.of("11번 세션 ", " 11번 세션", "11 번 세션", "11번세션", "11번", "11번  세션", "열한번째", "011번 세션"))
            assertThat(of(shown(() -> List.<String[]>of(line(M, by, "518"))), M).state()).as("[" + by + "]").isEqualTo(State.UNVERIFIED);
        String[] spaced = line(M, "11번 세션", "518");
        spaced[11] = "7번 세션 , 11번 세션 ";
        assertThat(of(shown(() -> List.<String[]>of(spaced)), M).state()).isEqualTo(State.UNVERIFIED);
        assertThat(of(shown(() -> List.<String[]>of(line(M, "12번 세션 ", "518"))), M).state()).as("다른 사람은 빈칸이 있어도 그대로").isEqualTo(State.VERIFIED_TEST);
    }

    @Test @DisplayName("지문이 알아채지 못하는 것은 통과한 서비스의 제한에 늘 나온다")
    void blind() { assertThat(AiVerificationService.item(passed(false), "src", "cfg", false).limits()).containsAll(AiVerificationService.BLIND); }

    private Map<String, String> after(String path) {
        List<String[]> files = new ArrayList<>(List.of(new String[]{"java/com/shop/ai/run/AiEngine.java", "1"}, new String[]{"java/com/shop/ai/agent/PriceTools.java", "1"},
                new String[]{"java/com/shop/ai/agent/FindTools.java", "1"}, new String[]{"resources/ai/PRODUCT_FINDER.txt", "1"}, new String[]{"java/com/shop/admin/service/AdminAuthorization.java", "1"}));
        files.replaceAll(f -> f[0].equals(path) ? new String[]{f[0], "2"} : f);
        if (files.stream().noneMatch(f -> f[0].equals(path))) files.add(new String[]{path, "2"});
        return AiVerificationService.sources(rules, files, codes);
    }

    private Set<String> touched(String path) {
        Map<String, String> before = after("none"), now = after(path);
        Set<String> s = new HashSet<>(codes);
        s.removeIf(c -> before.get(c).equals(now.get(c)));
        return s;
    }

    @Test @DisplayName("한 서비스의 코드를 바꾸면 그것을 쓰는 서비스만, 공통 코드나 새 파일이면 15개 모두 바뀐다")
    void bundles() {
        assertThat(touched("java/com/shop/ai/agent/PriceTools.java")).containsExactlyInAnyOrder(P, M);
        assertThat(touched("java/com/shop/ai/agent/FindTools.java")).containsExactlyInAnyOrder(F, "VOICE_SHOPPING", "IMAGE_PRODUCT_FINDER", "STYLIST");
        assertThat(touched("resources/ai/PRODUCT_FINDER.txt")).containsExactly(F);
        assertThat(touched("java/com/shop/admin/service/AdminAuthorization.java")).contains(M, P).doesNotContain(F);
        assertThat(touched("java/com/shop/ai/run/AiEngine.java")).hasSize(15);
        assertThat(touched("java/com/shop/ai/answer/Brandnew.java")).hasSize(15);
        assertThat(touched("java/com/shop/order/service/Other.java")).isEmpty();
    }

    @Test @DisplayName("권한과 도구의 자료를 읽는 SQL만 바뀌어도 그것을 쓰는 서비스가 바뀐다")
    void sqlAndPermission() {
        assertThat(touched("resources/mapper/admin/AdminMapper.xml")).contains(M, P, "SALES_ANALYST", "VIRTUAL_CUSTOMER").doesNotContain(F);
        assertThat(touched("java/com/shop/common/security/Any.java")).hasSize(15);
        assertThat(touched("resources/mapper/stat/StatMapper.xml")).contains(M, "SALES_ANALYST", "OPERATIONS_ASSISTANT").doesNotContain(F);
        assertThat(touched("resources/mapper/inventory/StockAdminMapper.xml")).containsExactlyInAnyOrder("OPERATIONS_ASSISTANT", M);
        assertThat(touched("resources/mapper/product/PriceChangeMapper.xml")).contains(P, M).doesNotContain(F);
        assertThat(touched("resources/mapper/product/ProductMapper.xml")).contains(F, "STYLIST").doesNotContain(M);
    }

    @Test @DisplayName("ai 폴더의 코드가 부르는 다른 폴더의 서비스는 모두 지문에 든다")
    void toolServicesAreCounted() throws Exception {
        Set<String> counted = new HashSet<>(), missing = new java.util.TreeSet<>();
        AiVerificationService.read("/ai/source_files.tsv").forEach(f -> counted.add(f[0]));
        try (Stream<Path> all = Files.walk(Path.of("src/main/java/com/shop/ai"))) {
            for (Path p : all.filter(f -> f.toString().endsWith(".java") && !f.getFileName().toString().startsWith("._")).toList()) {
                Matcher m = Pattern.compile("com\\.shop\\.(?!ai\\.|common\\.)[a-z.]+\\.[A-Z]\\w*(?:Service|Authorization|Support|Guard)\\b").matcher(Files.readString(p));
                while (m.find()) {
                    String path = "java/" + m.group().replace('.', '/') + ".java";
                    if (!counted.contains(path)) missing.add(path + " <- " + p.getFileName());
                }
            }
        }
        assertThat(missing).isEmpty();
    }

    @Test @DisplayName("설정 지문은 몇 번을 세어도 같고, 답에 영향을 주는 서버 설정이 바뀌면 그 서비스만 달라진다")
    void configs() {
        Map<String, String> a = AiVerificationService.configs(catalog(), props(true)), b = AiVerificationService.configs(catalog(), props(true)), off = AiVerificationService.configs(catalog(), props(false));
        assertThat(a).isEqualTo(b);
        assertThat(off.get(F)).isNotEqualTo(a.get(F));
        assertThat(off.get(M)).isEqualTo(a.get(M));
        a.forEach((c, h) -> System.out.println("설정 지문\t" + c + "\t" + h));
    }

    @Test @DisplayName("지금 표: 실제 AI로 검증했다고 적힌 것이 없고, 통과한 기록이 없는 서비스는 미검증이다")
    void table() {
        AiVerificationService.records(AiVerificationService.read("/ai/verification.tsv")).values().forEach(r -> {
            assertThat(r.real()).as(r.agentCd()).isNotEqualTo(Boolean.TRUE);   // 실제 AI로 검증한 날 이 줄을 근거와 함께 고친다
            if (!r.passed()) assertThat(AiVerificationService.item(r, "x", "y", false).state()).isEqualTo(State.UNVERIFIED);
            if (r.passed()) assertThat(r.commit()).matches("[0-9a-f]{9,40}");
        });
        assertThat(new AiVerificationService(catalog(), new AiProperties(new AiModelSettings(null, false, null, null, null), "t", null, null, null, "true", false)).all()).hasSize(15);
    }
}
