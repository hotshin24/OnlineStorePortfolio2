package com.shop.ai;

import com.shop.ai.engine.AiBodyText;
import com.shop.ai.run.AiProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 고객이 글로 묻는 도우미의 문 앞 (치수-글 A). 모양으로 알아보는 것이라 이것만으로 안 나간다고 보지 않는다 */
class AiBodyTextTest {

    @Test
    @DisplayName("몸 치수로 보이는 글은 거절하고, 가격, 날짜, 품번, 사이즈, 굽 높이, 나이는 거절하지 않는다")
    void measured() {
        for (String s : List.of("My chest is 97 cm", "chest 96", "96-64-92", "키 175/65", "1m75", "1.75 meters", "I'm 175 tall", "I'm 175", "175의 65", "175에 65 정도", "my measurements are 96, 64 and 92", "둘레 96", "thigh 58, arm 60", "5'9\" tall", "waist size 34", "９６cm", "my chest is ninety six", "가슴둘레 구십육", "키가 백칠십오예요", "몸무게 65키로", "I weigh 80", "a coat for a 96 cm chest", "저는 175", "90,60,90", "90 60 90", "96, 64 and 92", "175 65", "bra size 75B", "size 95 coat for 175", "waist thirty four", "ninety-six chest", "6 feet", "身高175", "胸围96", "chest 96 under 200,000 won", "coat under ₩200,000 for my 96cm chest")) assertThat(AiBodyText.measured(s)).as(s).isTrue();
        for (String s : List.of("A warm coat under 300,000 won", "코트 20만원 이하", "black wool coat in size M", "사이즈 95 니트", "size 34 jeans under 200000", "v-neck jumper", "waistcoat under 100", "2 coats and 3 bags", "MW26FWKN114 black", "chest pocket shirt", "heels under 5 cm", "굽 7cm 구두", "100% wool coat", "26FW 코트", "coat under $200", "니트 100000원에서 200000원", "a gift for my 20 years old brother", "30대 남자 선물", "팔토시", "키링", "발목 부츠", "high-waist trousers", "250 신발", "2026-12-24에 나온 코트", "wool coat under ₩200,000", "coat between 100,000 and 200,000 won", "waistcoat 100,000", "100-200달러 가방", "240mm 신발", "1.5m scarf", "스카프 180cm", "16 inch bag", "15인치 노트북 가방", "body lotion 300ml", "저는 학생입니다", "제 이름 새길 수 있어요?", "Call me maybe dress", "코트 100,000 ~ 200,000", "$90 to $120 knit", "top 5 coats", "coat 150000 200000", "coats under ₩2,000,000", "coat ₩700,000", "신발 250/255 있어요?", "size 38/40 dress", "a 50/50 cotton blend", "26-27 season knitwear", "I'm 30 and need a work coat", "a bag that fits a 13 inch laptop", "Bag about 30cm wide", "Coats between 100-200 thousand won", "95/100 사이즈")) {
            assertThat(AiBodyText.measured(s)).as(s).isFalse();
            assertThat(AiBodyText.named(s)).as(s).isFalse();
        }
    }

    @Test
    @DisplayName("4번과 12번의 공개 평가 질문과 보통 질문은 하나도 거절하지 않는다. 숫자만 적은 '95'나 '95 사이즈'는 치수인지 사이즈인지 가를 수 없어 사이즈로 보고 받는다. 몸 낱말이 붙은 '가슴 95'는 거절한다")
    void plainQuestions() throws Exception {
        List<String> all = new String(getClass().getResourceAsStream("/ai/plain_questions.txt").readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().toList();
        assertThat(all).hasSizeGreaterThan(100);
        assertThat(all.stream().filter(s -> AiBodyText.measured(s) || AiBodyText.named(s)).toList()).isEmpty();
        assertThat(AiBodyText.measured("가슴 95")).isTrue();
    }

    @Test
    @DisplayName("소개하는 말과 함께 적은 이름은 거절한다")
    void named() {
        for (String s : List.of("My name is Kim", "제 이름은 김하늘", "저는 김하늘입니다")) assertThat(AiBodyText.named(s)).as(s).isTrue();
    }

    @Test
    @DisplayName("실제 모델은 고객에게 닫혀 있다: 글자 그대로 true일 때만 열린다")
    void closedByDefault() {
        for (String v : new String[]{null, "", " ", "TRUE", "true ", "yes", "1", "false", "${X}"}) assertThat(new AiProperties(null, "t", null, null, null, v, false).openToCustomers()).as(v).isFalse();
        assertThat(new AiProperties(null, "t", null, null, null, "true", false).openToCustomers()).isTrue();
    }
}
