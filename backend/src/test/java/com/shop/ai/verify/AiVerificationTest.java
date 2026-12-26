package com.shop.ai.verify;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.model.AiModelSettings;
import com.shop.ai.run.AiProperties;
import com.shop.ai.verify.AiVerificationService.Item;
import com.shop.ai.verify.AiVerificationService.State;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AI 서비스의 검증 상태 (센터-2 A). DB 없음 */
class AiVerificationTest {

    private static final String M = "OPERATIONS_MEETING", P = "PRICE_REVIEW", F = "PRODUCT_FINDER";
    private final List<String> codes = List.copyOf(AiVerificationService.records().keySet());
    private final List<String[]> rules = AiVerificationService.read("/ai/verification_sources.tsv");

    private static AiCatalog catalog() { return new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null); }

    private static AiProperties props(boolean finderServerText) { return new AiProperties(null, "t", null, null, null, "true", false, finderServerText, List.of(), null); }

    private static AiVerificationService.Record passed(boolean real) { return passed(real, "12번 세션", "518"); }

    private static AiVerificationService.Record passed(boolean real, String by, String evidence) {
        return new AiVerificationService.Record(M, true, real, "abc", "src", "cfg", null, "m", "p", "2026-12-26", by, List.of("7번 세션", "11번 세션"), evidence, "통과", List.of("남은 것"), List.of());
    }

    @Test @DisplayName("15개 서비스가 한 줄씩 있고, 소스 묶음과 설정을 모두 셀 수 있다")
    void everyService() {
        Set<String> all = new HashSet<>(catalog().definitions("FAKE").keySet());
        all.addAll(Set.of("VIRTUAL_CUSTOMER", "DESIGN_DOC"));
        assertThat(codes).hasSize(15).containsExactlyInAnyOrderElementsOf(all);
        for (String[] r : rules) if (!r[1].equals("*")) assertThat(codes).as(r[0]).contains(r[1].split(","));
        for (String[] r : rules) assertThat(AiVerificationService.read("/ai/source_files.tsv")).as("없는 자리: " + r[0]).anyMatch(f -> f[0].startsWith(r[0]));
        AiVerificationService.records().values().stream().filter(AiVerificationService.Record::passed)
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

    @Test @DisplayName("만든 사람이 판정했거나 시험 번호가 없는 통과는 받지 않는다. 지문이 알아채지 못하는 것은 제한에 늘 나온다")
    void whoMayPass() {
        AiVerificationService.check(passed(false));
        assertThatThrownBy(() -> AiVerificationService.check(passed(false, "11번 세션", "518"))).hasMessageContaining("만든 사람");
        assertThatThrownBy(() -> AiVerificationService.check(passed(false, "12번 세션", null))).hasMessageContaining("빈 칸");
        assertThat(AiVerificationService.item(passed(false), "src", "cfg", false).limits()).containsAll(AiVerificationService.BLIND);
    }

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
        AiVerificationService.records().values().forEach(r -> {
            assertThat(r.real()).as(r.agentCd()).isNotEqualTo(Boolean.TRUE);   // 실제 AI로 검증한 날 이 줄을 근거와 함께 고친다
            if (!r.passed()) assertThat(AiVerificationService.item(r, "x", "y", false).state()).isEqualTo(State.UNVERIFIED);
            if (r.passed()) assertThat(r.commit()).matches("[0-9a-f]{9,40}");
        });
        assertThat(new AiVerificationService(catalog(), new AiProperties(new AiModelSettings(null, false, null, null, null), "t", null, null, null, "true", false)).all()).hasSize(15);
    }
}
