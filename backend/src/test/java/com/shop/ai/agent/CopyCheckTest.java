package com.shop.ai.agent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 표시·광고 점검의 낱말 (HX-20). 근거를 확인할 말을 사람에게 알리는 것이고 판정이 아니다 */
class CopyCheckTest {

    private static List<Object> groups(String s) { return CopyCheck.scan(Map.of("요약 설명", s)).stream().map(m -> m.get("group")).distinct().toList(); }

    @ParameterizedTest
    @DisplayName("근거를 확인할 말은 붙임표와 띄어쓰기, 전각과 보이지 않는 글자가 달라도 찾는다")
    @CsvSource(delimiter = '|', value = {"A showerproof shell.|기능", "Water\u2011proof seams.|기능", "Water\u2010proof seams.|기능", "ＷＡＴＥＲＰＲＯＯＦ|기능", "water\u200Bproof|기능", "Keeps out the rain.|기능", "Warm down to \u221210°C.|기능", "Blocks most UV.|기능", "생활 방수 원단|기능",
            "Soothes tired shoulders.|효능", "Expert-approved comfort.|효능", "Kills odours.|효능", "피로를 덜어 줍니다|효능", "Won\u2019t shrink.|보증", "Certified wool.|보증", "정품 가죽|보증", "Loved by editors.|최상급", "판매 1등 코트|최상급", "세상에 하나뿐인 디자인|최상급",
            "The best price in town.|비교", "온라인 최저가|비교", "Kind to the planet.|환경", "Vegan leather.|환경", "비건 가죽|환경"})
    void found(String s, String group) {
        assertThat(groups(s)).as(s).contains(group);
    }

    @Test
    @DisplayName("모양, 소재, 입는 법만 적은 바른 문구에는 표시하지 않는다")
    void clean() {
        assertThat(List.of("A double-breasted wool coat with a notched lapel.", "Fully lined in cupro.", "Two patch pockets and a removable belt.", "Wear it over a knit on cooler days.", "The collar stands up when buttoned.", "Cut long to sit below the knee.", "A bulletin-board check in brown.", "Dry clean only.", "Tone-on-tone stitching.",
                "Pairs well with straight denim.", "Sizes run from XS to XL.", "A smooth finish on the inside.", "벨트가 달린 긴 코트", "안감은 면입니다", "브라운 체크 무늬", "12위치 단추", "넉넉한 품의 셔츠").stream().filter(s -> !groups(s).isEmpty()).toList()).isEmpty();
    }
}
