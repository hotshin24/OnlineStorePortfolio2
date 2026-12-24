package com.shop.ai.agent;

import com.shop.ai.search.SearchState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** 개인정보일 수 있는 번호가 품번이나 광고 이름으로 AI에 가지 않는가 (DB 없음) */
class PrivateShapeTest {

    @Test
    @DisplayName("품번의 모양: 데모와 테스트 데이터의 품번은 모두 받고, 숫자만 있는 번호는 받지 않는다. 도구마다 같은 모양을 쓴다")
    void styleNo() throws Exception {
        Pattern p = SearchState.STYLE_NO;
        String demo = Files.readString(Path.of("../db/demo/demo.sql")) + Files.readString(Path.of("src/test/resources/db/testdata/afterMigrate.sql"));
        Set<String> all = Pattern.compile("'([A-Z]{2,3}[0-9]{2}(?:SS|FW)[A-Z]{2}[0-9]{3})'").matcher(demo).results().map(m -> m.group(1)).collect(Collectors.toSet());
        assertThat(all).hasSizeGreaterThan(140).allMatch(no -> p.matcher(no).matches());
        assertThat(java.util.List.of("12345678", "123456789012")).noneMatch(no -> p.matcher(no).matches());
        assertThat(ToolKit.STYLE_NO).isEqualTo(p.pattern());
    }

    @Test
    @DisplayName("가입 유입 이름: 이메일과 아홉 자리부터의 숫자를 가리고, 날짜가 든 광고 이름은 남긴다")
    void campaign() {
        assertThat(StatTools.shorten("winter_2026-12-24_sale")).isEqualTo("winter_2026-12-24_sale");
        assertThat(StatTools.shorten("20261224_kakao")).isEqualTo("20261224_kakao");
        assertThat(StatTools.shorten("news someone@example.com")).isEqualTo("news #");
        assertThat(StatTools.shorten("someone%40example.com")).isEqualTo("#");
        assertThat(StatTools.shorten("ad_000-0000-0000_x")).isEqualTo("ad_#_x");
        assertThat(StatTools.shorten("a".repeat(55) + "0000000000")).isEqualTo("a".repeat(55) + "#");
        assertThat(StatTools.shorten("b".repeat(80))).hasSize(60);
    }
}
