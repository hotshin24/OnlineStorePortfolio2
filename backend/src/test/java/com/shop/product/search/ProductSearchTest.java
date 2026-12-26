package com.shop.product.search;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** 상품 검색을 실제 MySQL과 HTTP로. 테스트 데이터: 1 울 블렌드 싱글 코트, 2 캐시미어 라운드 니트, 3~5 코튼 파자마. 2번과 4번의 이름은 영어로 바꿔 본다 */
@SpringBootTest(properties = "shop.search.preview-enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ProductSearchTest.FixedClock.class})
@ExtendWith(OutputCaptureExtension.class)
@Transactional
class ProductSearchTest {

    private static final String COAT = "MW26FWCT001", KNIT = "MW26FWKN002";
    private static int address;

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(ZonedDateTime.of(2026, 12, 6, 12, 0, 0, 0, kst).toInstant(), kst);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    private String ip;

    @BeforeEach
    void names() {
        ip = "10.9." + address / 250 + "." + (address++ % 250 + 1);   // 한도는 접속 주소마다라 시험마다 다른 주소로
        jdbc.update("UPDATE PRD_STYLE SET STYLE_NM = 'Cashmere Turtleneck Jumper' WHERE STYLE_NO = ?", KNIT);
    }

    @Test
    @DisplayName("이름, 분류, 컬러, 성별, 값으로 찾는다. 낱말이 모두 맞는 상품만. 이름이 한글이든 영어든 같은 말로 찾는다")
    void finds() throws Exception {
        for (String q : List.of("코트", "coat", "coats", "외투", "울 코트", "wool coat", "검정 코트", "black coat", "블랙코트", "여자 코트", "women's coat", "코트 40만원 이하", "MW26FWCT001", "mw26fwct001")) assertThat(found(q)).as(q).containsExactly(COAT);
        for (String q : List.of("니트", "jumper", "캐시미어 니트", "cashmere", "목폴라", "turtle neck", "네이비 니트")) assertThat(found(q)).as(q).containsExactly(KNIT);
        for (String q : List.of("남자 코트", "빨간 코트", "코트 10만원 이하", "실크 코트", "자동차", "MW26FWZZ999", "coat jumper")) assertThat(found(q)).as(q).isEmpty();
        assertThat(found("파자마")).hasSize(3);
        assertThat(found("여자")).as("성별만").hasSizeGreaterThan(2);
    }

    @Test
    @DisplayName("HX-81: 보이는 컬러가 없으면 상품명과 품번 검색에서도 빠진다")
    void stylesWithoutVisibleColorsAreNotFound() throws Exception {
        assertThat(found("코트")).containsExactly(COAT);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET DISPLAY_YN = 'N' WHERE STYLE_ID = 1");
        for (String q : List.of("코트", COAT)) assertThat(found(q)).as(q).isEmpty();
    }

    @Test
    @DisplayName("보이지 않는 상품은 어떤 말로도, 품번으로도 나오지 않는다. 숨긴 컬러로도 찾아지지 않는다")
    void hidden() throws Exception {
        jdbc.update("UPDATE PRD_STYLE_COLOR SET DISPLAY_YN = 'N' WHERE STYLE_ID = 1 AND COLOR_DISPLAY_NM = '블랙'");
        assertThat(found("검정 코트")).isEmpty();
        assertThat(found("코트")).containsExactly(COAT);
        jdbc.update("UPDATE PRD_STYLE SET PC_EXPOSURE_YN = 'N' WHERE STYLE_NO = ?", COAT);
        for (String q : List.of("코트", COAT)) assertThat(found(q)).as(q).isEmpty();
        assertThat(json(send(search("코트").header("X-Test", "1"), "APP"), 200)).contains(COAT);
    }

    @Test
    @DisplayName("하나도 없으면: 오타로 보이면 비슷한 말을 권하고, 아니면 모르는 낱말을 빼고 찾아 무엇을 뺐는지 알린다. 둘 다 아니면 빈 답이다")
    void nothing() throws Exception {
        String typo = json(send(search("맨투멘"), "PC"), 200);
        assertThat((String) JsonPath.read(typo, "$.suggestion")).isEqualTo("맨투맨");
        assertThat((List<?>) JsonPath.read(typo, "$.items")).isEmpty();
        String some = json(send(search("하객룩 코트"), "PC"), 200);
        assertThat((List<?>) JsonPath.read(some, "$.items[*].styleNo")).isEqualTo(List.of(COAT));
        assertThat((List<?>) JsonPath.read(some, "$.ignored")).isEqualTo(List.of("하객룩"));
        String none = json(send(search("냉장고"), "PC"), 200);
        assertThat((Object) JsonPath.read(none, "$.suggestion")).isNull();
        assertThat((Integer) JsonPath.read(none, "$.totalCnt")).isZero();
        assertThat((String) JsonPath.read(json(send(search("외투"), "PC"), 200), "$.expandedTo")).isEqualTo("코트");
    }

    @Test
    @DisplayName("세 가지 순서 모두 한 개씩 넘겨도 빠지거나 겹치지 않고, 전체 수는 첫 쪽에만 온다. 다른 순서의 커서는 400")
    void pages() throws Exception {
        for (String sort : List.of("RELEVANCE", "NEW", "PRICE_ASC")) {
            List<String> all = JsonPath.read(json(send(search("여자").queryParam("sort", sort), "PC"), 200), "$.items[*].styleNo"), seen = new ArrayList<>();
            String cursor = null;
            for (int i = 0; i <= all.size(); i++) {
                MockHttpServletRequestBuilder r = search("여자").queryParam("sort", sort).queryParam("size", "1");
                String b = json(send(cursor == null ? r : r.queryParam("cursor", cursor), "PC"), 200);
                assertThat((Integer) JsonPath.read(b, "$.totalCnt")).isEqualTo(cursor == null ? all.size() : null);
                seen.addAll(JsonPath.read(b, "$.items[*].styleNo"));
                String next = JsonPath.read(b, "$.nextCursor");
                if (next == null) break;
                cursor = next;
            }
            assertThat(seen).as(sort).isEqualTo(all).doesNotHaveDuplicates();
            if (sort.equals("NEW")) json(send(search("여자").queryParam("sort", "PRICE_ASC").queryParam("cursor", cursor), "PC"), 400);
        }
        json(send(search("여자").queryParam("cursor", "x"), "PC"), 400);
    }

    @Test
    @DisplayName("미리 보기: 5개까지, 다 적지 않은 영문도 찾고, 권하기는 없다. 기본은 꺼짐")
    void preview() throws Exception {
        assertThat((List<?>) JsonPath.read(json(send(preview("turtl"), "PC"), 200), "$.items[*].styleNo")).isEqualTo(List.of(KNIT));
        assertThat((List<?>) JsonPath.read(json(send(preview("여자"), "PC"), 200), "$.items")).hasSizeBetween(3, 5);
        assertThat((List<?>) JsonPath.read(json(send(preview("t"), "PC"), 200), "$.items")).isEmpty();
        assertThat(json(send(preview("맨투멘"), "PC"), 200)).doesNotContain("suggestion");
        assertThat(new SearchProperties(false, 1, 1).previewEnabled()).isFalse();
    }

    @Test
    @DisplayName("한도: 찾기는 1분 60번, 미리 보기는 120번, 따로 세고 접속 주소마다다. 긴 글은 400. 이상한 글도 오류를 내지 않고, 검색어는 로그에 남지 않는다")
    void limits(CapturedOutput log) throws Exception {
        for (String q : List.of("' OR 1=1 --", "%", "_", "\\", ".*", "(((", "[a-z]+", "☃", "a".repeat(100), "가".repeat(100), "코트 ".repeat(20), "null", "${x}", "#{x}")) json(send(search(q), "PC"), 200);
        assertThat(found("%%")).isEmpty();
        json(send(search("a".repeat(101)), "PC"), 400);
        json(send(get("/api/search"), "PC"), 400);
        ip = "10.8.0.1";
        for (int i = 0; i < 60; i++) json(send(search("zanzibarcoat"), "PC"), 200);
        assertThat(json(send(search("zanzibarcoat"), "PC"), 429)).contains("SEARCH_LIMIT_EXCEEDED");
        for (int i = 0; i < 120; i++) json(send(preview("zanzibarcoat"), "PC"), 200);
        json(send(preview("zanzibarcoat"), "PC"), 429);
        ip = "10.8.0.2";
        MockHttpServletResponse r = send(search("zanzibarcoat"), "PC");
        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(r.getHeader("Cache-Control")).contains("no-store");
        assertThat(log.getAll()).doesNotContain("zanzibarcoat");
    }

    private List<String> found(String q) throws Exception {
        ip = "10.7." + address / 250 + "." + (address++ % 250 + 1);
        String b = json(send(search(q), "PC"), 200);
        return ((List<?>) JsonPath.read(b, "$.ignored")).isEmpty() ? JsonPath.read(b, "$.items[*].styleNo") : List.of();
    }

    private static MockHttpServletRequestBuilder search(String q) { return get("/api/search").queryParam("q", q); }

    private static MockHttpServletRequestBuilder preview(String q) { return get("/api/search/preview").queryParam("q", q); }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder r, String channel) throws Exception {
        return mvc.perform(r.header("X-Sales-Channel", channel).with(x -> { x.setRemoteAddr(ip); return x; })).andReturn().getResponse();
    }

    private static String json(MockHttpServletResponse r, int status) throws Exception {
        String s = r.getContentAsString(StandardCharsets.UTF_8);
        assertThat(r.getStatus()).as(s).isEqualTo(status);
        return s;
    }
}
