package com.shop.product.search;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 검색어를 읽는 규칙. DB 없이 돈다 */
class SearchWordsTest {

    private final SearchDictionary d = new SearchDictionary();

    @Test
    @DisplayName("낱말: 두 낱말로 된 말을 먼저, 붙여 쓴 한글은 아는 말로 떼고, 영어 복수형은 같은 말로 본다")
    void split() {
        assertThat(d.split("Black Wool Coats")).containsExactly("black", "wool", "coat");
        assertThat(d.split("검정코트")).containsExactly("검정", "코트");
        assertThat(d.split("미니원피스블랙")).containsExactly("미니", "원피스", "블랙");
        assertThat(d.split("울코트")).containsExactly("울", "코트");
        assertThat(d.split("파자마")).as("마(린넨)를 떼지 않는다").containsExactly("파자마");
        assertThat(d.split("수면바지")).containsExactly("수면", "바지");
        assertThat(d.split("숄더 백")).containsExactly("숄더백");
        assertThat(d.split("  T-shirt!! ")).containsExactly("tshirt");
        assertThat(d.split("'; DROP TABLE x --")).doesNotContain("'", ";", "--");
        assertThat(d.split("☃︎ !!")).isEmpty();
        assertThat(d.gender("남자")).isEqualTo("MALE");
        assertThat(d.gender("women")).isEqualTo("FEMALE");
    }

    @Test
    @DisplayName("오타: 가까운 사전의 말을 권한다. 짧은 말과 먼 말은 권하지 않는다")
    void near() {
        assertThat(d.near("맨투멘")).isEqualTo("맨투맨");
        assertThat(d.near("jaket")).isEqualTo("jacket");
        assertThat(d.near("sweter")).isEqualTo("sweater");
        for (String s : List.of("냉장고", "ab", "하객룩", "x".repeat(100))) assertThat(d.near(s)).as(s).isNull();
    }

    @Test
    @DisplayName("값: 이하와 미만을 가르고, '만원대'는 다음 자리 앞까지. 사이즈나 품번처럼 작은 수는 값이 아니다")
    void price() {
        price("30만원 이하 목도리", null, "300000", null, "목도리");
        price("20만 원 미만 니트", null, null, "200000", "니트");
        price("coat under 300,000 won", null, null, "300000", "coat");
        price("bags up to ₩1,200,000", null, "1200000", null, "bags");
        price("10만원대 셔츠", "100000", null, "200000", "셔츠");
        price("15만원대 셔츠", "150000", null, "160000", "셔츠");
        price("10만원 이상 20만원 이하 바지", "100000", "200000", null, "바지");
        price("size 95 이하", null, null, null, "size 95 이하");
        price("under 30 days", null, null, null, "under 30 days");
        price("대학생 코트", null, null, null, "대학생 코트");
    }

    private static void price(String q, String min, String max, String below, String rest) {
        PriceWords p = PriceWords.read(q);
        assertThat(p.range()).as(q).isEqualTo(new StyleFinder.PriceRange(n(min), n(max), n(below)));
        assertThat(p.rest().strip().replaceAll("\\s+", " ")).as(q).isEqualTo(rest);
    }

    private static BigDecimal n(String s) { return s == null ? null : new BigDecimal(s); }
}
