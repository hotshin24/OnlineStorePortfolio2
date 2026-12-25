package com.shop.ai;

import com.shop.ai.agent.AgentTexts;
import com.shop.ai.agent.AiCatalog;
import com.shop.ai.agent.BatchTools;
import com.shop.ai.agent.CopyCheck;
import com.shop.ai.agent.DocTools;
import com.shop.ai.agent.OperationsTools;
import com.shop.ai.tool.AiTool;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 지시문, 말뜻, 설계 문서 찾기, 문구 검사. DB와 모델을 쓰지 않는다 */
class AiAgentTextTest {

    private static final List<String> AGENTS = List.of("OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "DESIGN_DOC", "SALES_ANALYST", "BUSINESS_SIMULATOR", "PRODUCT_FINDER", "SIZE_HELPER", "VOICE_SHOPPING", "IMAGE_PRODUCT_FINDER", "STYLIST",
            "PRODUCT_DRAFT", "PRICE_REVIEW", "AD_LABEL_REVIEW", "OPERATIONS_MEETING", "VIRTUAL_CUSTOMER");

    @Test
    @DisplayName("에이전트 15개의 지시문이 있고, 부를 때마다 같고, 날짜가 들어 있지 않다")
    void systemTexts() {
        for (String a : AGENTS) assertThat(AgentTexts.system(a)).hasSizeGreaterThan(300).isEqualTo(AgentTexts.system(a)).doesNotContainPattern("20[0-9]{2}-[0-9]{2}");
        assertThat(AgentTexts.system("PRICE_REVIEW")).contains("너는 조회만 한다").contains("승인하라거나 반려하라고 권하지 않는다");
        assertThat(AgentTexts.system("SIZE_HELPER")).contains("MONOWAVE").doesNotContain("관리자");
        assertThat(AgentTexts.system("VIRTUAL_CUSTOMER")).startsWith("You are testing");
    }

    @Test
    @DisplayName("고객 도우미는 관리자 공통 지시문을 받지 않고, 저마다 답의 모양을 듣는다")
    void customersNeverGetAdminText() {
        String admin = AgentTexts.system("PRICE_REVIEW").lines().findFirst().orElseThrow(), customer = AgentTexts.system("PRODUCT_FINDER").lines().findFirst().orElseThrow();
        assertThat(admin).contains("관리자");
        new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null).definitions("FAKE").values().forEach(d -> {
            assertThat(d.instruction().contains(admin)).as(d.code()).isEqualTo(d.forAdmin());
            if (d.forAdmin()) return;
            assertThat(d.instruction()).as(d.code()).contains("JSON").contains("choices", "products");
            if (!d.voice()) assertThat(d.instruction()).as(d.code()).startsWith(customer);
            for (Object field : ((Map<?, ?>) d.resultSchema().get("properties")).keySet()) assertThat(d.instruction()).as(d.code() + " " + field).contains(field.toString());
        });
    }

    @Test
    @DisplayName("지금 있는 도구의 모든 칸에 이름표가 있다")
    void labels() {
        var labels = AgentTexts.labels();
        var tools = new java.util.ArrayList<>(new OperationsTools(null, null, null, null, null, null).all());
        tools.addAll(new BatchTools(null, null, Map.of(), null, null).all());
        for (AiTool t : tools) assertThat(labels.keySet()).as(t.name()).containsAll(t.fields());
        assertThat(labels.get("amount").unit()).isEqualTo("원");
        assertThat(labels.get("orderNo").unit()).isNull();
    }

    @Test
    @DisplayName("근거를 확인할 문구를 모두 찾고, 소재와 세탁 표기는 잡지 않는다")
    void copyCheck() {
        assertThat(CopyCheck.scan(Map.of("요약 설명", "The best 100% waterproof cardigan, guaranteed for life."))).extracting(m -> m.get("word"))
                .containsExactly("100% waterproof", "guaranteed", "for life", "The best");
        assertThat(CopyCheck.scan(Map.of("요약 설명", "100% Wool. Dry clean only. Best worn over a shirt.\n면 100%\nSupple from the first wear", "상세 이야기", List.of(Map.of("title", "First layer"))))).isEmpty();
        // 많아도 줄이지 않는다
        assertThat(CopyCheck.scan(Map.of("상세 이야기", List.of(Map.of("body", "Guaranteed. ".repeat(30)))))).hasSize(30);
    }

    @Test
    @DisplayName("결정 번호로 물으면 그 기록이 맨 위에 오고, 없는 번호는 0건이고, 바꾼 번호를 알려 준다")
    void docs(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("index.jsonl");
        Files.writeString(f, """
                {"id":"PC-355","kind":"decision","title":"상품 목록의 성별 조건","text":"공용 상품은 두 성별 모두에 보인다.\\n[변경] 같은 날 PC-356 B로 바뀜","source":"a.py","line":3}
                {"id":"PC-356","kind":"decision","title":"성별 조건 재확인","text":"공용은 성별을 고르지 않았을 때만","source":"a.py","line":9}
                {"id":"IM-787","kind":"decision","title":"앱의 DB 격리 수준","text":"READ COMMITTED로 바꾼다","source":"b.txt","line":null}
                """);
        List<AiTool> tools = new DocTools(f, "SYS_AI").all();
        AiTool search = tools.get(0), read = tools.get(1);
        assertThat(ids(search, "words", "PC-356 성별")).startsWith("PC-356");
        assertThat(ids(search, "words", "격리 수준은 뭐야")).startsWith("IM-787");
        assertThat(ids(search, "words", "zzz")).isEmpty();
        assertThat(ids(read, "id", "PC-999")).isEmpty();
        assertThat(read.query().run(new AiTool.Call(null, Map.of("id", "pc-355"), null)).rows().getFirst().get("changedBy")).isEqualTo(List.of("PC-356"));
    }

    private static List<Object> ids(AiTool t, String arg, String v) {
        return t.query().run(new AiTool.Call(null, Map.of(arg, v), null)).rows().stream().map(m -> m.get("id")).toList();
    }
}
