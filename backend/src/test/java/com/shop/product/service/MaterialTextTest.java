package com.shop.product.service;

import com.shop.product.domain.FabricRows.StyleFabric;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.*;

/** 확인한 원단에서 만드는 소재 글 (원단 확정표 4장). DB 없음 */
class MaterialTextTest {

    static final Map<String, String> NAMES = Map.of("SHELL", "겉감", "LINING", "안감", "TRIM", "부자재", "WOOL", "울", "NYLON", "나일론", "COTTON", "면", "POLYESTER", "폴리에스터");
    static final Map<Integer, String> ONE = Map.of(1, "");

    private static StyleFabric row(Long color, int piece, String part, String composition) {
        StyleFabric r = new StyleFabric();
        r.styleColorId = color;
        r.pieceSn = piece;
        r.fabricPartCd = part;
        r.noticeIncludedYn = "Y";
        r.noticeCompositionJson = composition;
        return r;
    }

    private static String fiber(Object... v) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < v.length; i += 2) out.add("{\"fiber\":\"" + v[i] + "\",\"rate\":" + v[i + 1] + "}");
        return "[" + String.join(",", out) + "]";
    }

    private static String text(Map<Long, String> colors, Map<Integer, String> pieces, StyleFabric... rows) {
        return MaterialText.of(List.of(rows), colors, pieces, (g, c) -> NAMES.get(c));
    }

    private static Map<Long, String> colors() {
        Map<Long, String> m = new LinkedHashMap<>();
        m.put(1L, "블랙");
        m.put(2L, "크림");
        return m;
    }

    @Test
    @DisplayName("모든 컬러가 같으면 한 번만, 부위 순서대로. 컬러의 줄이 있는 자리는 그 줄만 쓴다")
    void colorsAndParts() {
        StyleFabric all = row(null, 1, "SHELL", fiber("WOOL", 70, "NYLON", 30)), lining = row(null, 1, "LINING", fiber("POLYESTER", 100));
        assertThat(text(colors(), ONE, lining, all)).isEqualTo("겉감 울 70%, 나일론 30% / 안감 폴리에스터 100%");
        assertThat(text(colors(), ONE, all, lining, row(2L, 1, "SHELL", fiber("COTTON", 100))))
                .isEqualTo("[블랙] 겉감 울 70%, 나일론 30% / 안감 폴리에스터 100% [크림] 겉감 면 100% / 안감 폴리에스터 100%");
    }

    @Test
    @DisplayName("겉감이 확인되지 않은 컬러나 구성품이 하나라도 있으면 만들지 않는다")
    void incomplete() {
        assertThat(text(colors(), ONE)).isNull();
        assertThat(text(Map.of(), ONE, row(null, 1, "SHELL", fiber("COTTON", 100)))).isNull();
        assertThat(text(colors(), ONE, row(1L, 1, "SHELL", fiber("COTTON", 100)))).isNull();
        assertThat(text(colors(), ONE, row(null, 1, "LINING", fiber("COTTON", 100)))).isNull();
        Map<Integer, String> set = new LinkedHashMap<>();
        set.put(1, "상의");
        set.put(2, "하의");
        assertThat(text(colors(), set, row(null, 1, "SHELL", fiber("COTTON", 100)))).isNull();
        assertThat(text(colors(), set, row(null, 1, "SHELL", fiber("COTTON", 100)), row(null, 2, "SHELL", fiber("WOOL", 100)))).isEqualTo("상의: 겉감 면 100%, 하의: 겉감 울 100%");
    }

    @Test
    @DisplayName("다시 만들며 원단이 바뀌면 두 소재를 제조 연월과 함께 보이고, 작은 부속은 뺀다")
    void manufacturedPeriod() {
        StyleFabric old = row(null, 1, "SHELL", fiber("WOOL", 100)), now = row(null, 1, "SHELL", fiber("COTTON", 100)), trim = row(null, 1, "TRIM", fiber("POLYESTER", 100));
        old.applyEndManufacturedYm = "202608";
        now.applyStartManufacturedYm = "202609";
        trim.noticeIncludedYn = "N";
        assertThat(text(colors(), ONE, old, now, trim)).isEqualTo("겉감 울 100% (2026-08 제조까지) / 겉감 면 100% (2026-09 제조부터)");
    }

    @Test
    @DisplayName("혼용률은 합이 100이고 같은 소재를 두 번 적지 않는다. 적은 순서는 비교에 상관없다")
    void compositions() {
        Set<String> known = Set.of("WOOL", "NYLON");
        assertThat(Compositions.write(List.of(new Compositions.Part("NYLON", 30), new Compositions.Part("WOOL", 70)), known)).isEqualTo(fiber("WOOL", 70, "NYLON", 30));
        assertThat(Compositions.same(fiber("WOOL", 70, "NYLON", 30), fiber("NYLON", 30, "WOOL", 70))).isTrue();
        assertThat(Compositions.same(fiber("WOOL", 70, "NYLON", 30), fiber("WOOL", 60, "NYLON", 40))).isFalse();
        for (List<Compositions.Part> bad : List.of(List.<Compositions.Part>of(), List.of(new Compositions.Part("WOOL", 99)), List.of(new Compositions.Part("WOOL", 50), new Compositions.Part("WOOL", 50)),
                List.of(new Compositions.Part("SILK", 100)), List.of(new Compositions.Part("WOOL", 110), new Compositions.Part("NYLON", -10))))
            assertThatThrownBy(() -> Compositions.write(bad, known)).isInstanceOf(com.shop.common.web.BusinessException.class);
    }
}
