package com.shop.ai.search;

import com.shop.ai.search.SearchState.Kind;
import com.shop.product.domain.CategoryNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 이미 정한 조건이 있을 때의 말 (STB-159, 조건철회-1 A). 문장은 13번이 지었다: 12번의 숨긴 문장이 아니다.
 * 앞의 조건: 코트, 검정, M, 울, 남성, 세일, 25만 원 이하. 기대는 "-종류"(바로 뺌), "?종류"(묻는다), ">종류=값"(그 값으로 바꾼다). 빈칸이면 아무것도 하지 않는다
 */
class StatedTurnTest {

    private static final SearchState NOW = SearchState.EMPTY.set(Kind.CATEGORY, List.of("OUTER/COAT"), true).set(Kind.COLOR, List.of("BLACK"), true).set(Kind.SIZE, List.of("M"), true).set(Kind.MATERIAL, List.of("WOOL"), true)
            .set(Kind.GENDER, List.of("MALE"), true).set(Kind.ON_SALE, List.of("Y"), true).set(Kind.MAX_PRICE, List.of("250000"), true);

    static String turn(String said, List<CategoryNode> tree) {
        Stated s = new Said(said, () -> tree).stated();
        List<String> out = new ArrayList<>();
        for (Kind k : Kind.values()) {
            List<String> now = NOW.values(k), told = s.values(k);
            if (!s.removed(k, now).isEmpty()) out.add("-" + k);
            else if (!told.isEmpty() && !told.equals(now) && s.replaces(k, NOW, told)) out.add(">" + k + "=" + String.join(",", told));
            else if (s.takesBack(k, now) || !told.isEmpty() && !told.equals(now) || !s.unclear(k).isEmpty() && !s.unclear(k).equals(now)) out.add("?" + k);
        }
        return String.join(" ", out);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("거두는 말, 바꾸는 말, 묻는 말")
    @CsvFileSource(resources = "/ai/stated_turns.csv", delimiter = '|', encoding = "UTF-8")
    void turns(String said, String expected) {
        assertThat(turn(said, StatedTest.TREE)).as(said).isEqualTo(expected == null ? "" : expected.strip());
    }
}
