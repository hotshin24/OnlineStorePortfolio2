package com.shop.ai.agent;

import com.shop.ai.tool.AiTool;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 등록 목록에서 뽑은 도구·권한·범위·상한이 검토한 표(src/test/resources/ai/tool_permissions.tsv)와 같은지.
 * 등록을 바꾸면 여기서 멈춘다. build/ai-tool-permissions.tsv와 비교해 권한이 넓어지지 않았는지 보고 표를 고치고 보안 검증 준비물(저장소 밖)도 함께 고친다.
 */
class AiToolPermissionTest {

    @Test
    @DisplayName("등록 목록이 검토한 권한표와 같다: 시작 권한, 도구, 메뉴 권한, 담당 범위, 읽기 전용, 인자, 돌려주는 칸, 상한")
    void sameAsReviewed() throws Exception {
        List<String> now = new ArrayList<>();
        for (AiDefinition d : new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null).definitions("FAKE").values()) {
            now.add(String.join("\t", "AGENT", d.code(), d.forAdmin() ? "관리자" : "회원", d.startPermissions().isEmpty() ? "로그인" : String.join(" 또는 ", d.startPermissions()),
                    "모델 " + d.caps().modelCalls() + ", 도구 " + d.caps().toolCalls() + ", 자식 " + d.childLimit(), "입력 " + d.caps().inputTokens() + ", 출력 " + d.caps().outputTokens() + ", 요청 출력 " + d.caps().requestOutputTokens(),
                    "$" + d.caps().cost().toPlainString(), "호출 " + d.timing().modelTimeout().toSeconds() + "초, 전체 " + d.timing().total().toSeconds() + "초", "초안 " + new TreeSet<>(d.drafts().keySet())));
            d.tools().forEach(t -> now.add(line(d.code(), t)));
        }
        new AdReviewChecks(null, null, null, null, null).all().forEach(t -> now.add(line("(등록 전)", t)));
        Files.createDirectories(Path.of("build"));
        Path docs = Files.writeString(Path.of("build/ai-docs-one.jsonl"), "{\"id\":\"X-1\",\"kind\":\"decision\",\"title\":\"t\",\"text\":\"t\",\"source\":\"s\",\"line\":1}\n");
        new DocTools(docs, "SYS_AI").all().forEach(t -> now.add(line("(등록 전)", t)));
        Files.write(Path.of("build/ai-tool-permissions.tsv"), now);
        assertThat(now).containsExactlyElementsOf(Files.readAllLines(Path.of("src/test/resources/ai/tool_permissions.tsv")));
    }

    @Test
    @DisplayName("DB가 쓰기를 막아 주지 못하는(읽기 전용이 아닌) 도구는 임시 테이블을 만들 수 있는 매출·상품·가입 통계와 전체 매출 시뮬레이션뿐이다")
    void onlyThreeAreNotReadOnly() {
        assertThat(new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null).definitions("FAKE").values().stream().flatMap(d -> d.tools().stream())
                .filter(t -> !t.readOnly()).map(AiTool::name).collect(Collectors.toSet())).containsExactlyInAnyOrder("sales_stat", "product_stat", "member_stat", "simulate_sales");
    }

    private static String line(String agent, AiTool t) {
        return String.join("\t", "TOOL", agent, t.name(), t.menu() == null ? "없음" : t.menu() + ":READ", t.scope().name(), t.readOnly() ? "읽기 전용" : "읽기 전용 아님", String.valueOf(t.maxRows()),
                t.params().stream().map(p -> p.name() + (p.required() ? "*" : "") + " " + switch (p.type()) {
                    case CODE -> new TreeSet<>(p.values()).toString();
                    case NO -> p.values().iterator().next();
                    case INT, DECIMAL -> p.min() + "~" + p.max() + (p.type() == AiTool.Type.DECIMAL ? " 소수 1자리" : "");
                    case DATE -> "날짜";
                    case TEXT -> "글 " + p.min() + "~" + p.max() + "자";
                } + (p.kept() ? "" : " (기록 안 함)")).collect(Collectors.joining("; ")), String.join(",", new TreeSet<>(t.fields())));
    }
}
