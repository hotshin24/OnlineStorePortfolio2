package com.shop.product.search;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.SalesChannel;
import com.shop.product.search.StyleFinder.Sort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 데모 상품 148개로 검색의 질을 잰다. 정답은 23번이 만들었다 (search/questions_23.tsv). 상위 10개를 본다.
 * 통과: 하나라도 나오고, 나오면 안 되는 상품이 없고, 꼭 나올 상품이 모두 있음. 묶음 "마"(팔지 않는 것)는 결과가 없음.
 */
@SpringBootTest(properties = "shop.search.preview-enabled=true")
@Import({TestcontainersConfiguration.class, SearchDemoTest.DemoClock.class})
class SearchDemoTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class DemoClock {
        @Bean
        @Primary
        Clock demoClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(ZonedDateTime.of(2026, 12, 20, 12, 0, 0, 0, kst).toInstant(), kst);
        }
    }

    /** 알려진 한계 (STB-131). 정답은 그대로 두고 통과로 세지 않는다: 글자로 찾는 검색은 "면접"의 뜻을 몰라, 그 말을 빼고 남자 자켓을 찾아 패딩과 데님도 보인다. 뺀 말은 화면에 알린다.
     * "맨투멘"은 저절로 바꿔 찾지 않고 "혹시 맨투맨?"으로만 보인다: "반지"를 "바지"로 바꿔 찾는 일이 생기기 때문이다 (상품검색_시험결과 4장) */
    private static final Set<String> KNOWN_LIMITS = Set.of("면접 볼 때 입을 남자 자켓", "맨투멘");

    @Autowired DataSource db;
    @Autowired ProductSearchService search;

    @Test
    @DisplayName("팔지 않는 것은 나오지 않고, 어떤 검색어에도 나오면 안 되는 상품이 없다. 검색어마다의 결과를 적는다")
    void questions() throws Exception {
        load();
        int no = 0, passed = 0, asked = 0;
        List<String> report = new ArrayList<>(), wrong = new ArrayList<>(), failed = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of("src/test/resources/search/questions_23.tsv"), StandardCharsets.UTF_8)) {
            if (line.startsWith("#") || line.isBlank()) continue;
            String[] f = line.split("\t", -1);
            var page = search.search(SalesChannel.PC, f[1], null, Sort.RELEVANCE, null, 10, "10.8.0." + ++no);
            List<String> got = page.items().stream().map(c -> c.styleNo).toList();
            Set<String> right = Set.of(f[2].split(",")), bad = Set.of(f[4].split(","));
            List<String> leaked = got.stream().filter(bad::contains).toList();
            long hits = got.stream().filter(right::contains).count();
            boolean none = f[2].isEmpty();   // 팔지 않는 것, 또는 데모에 맞는 상품이 없는 것: 비어 있어야 맞다
            boolean ok = none ? got.isEmpty() : !got.isEmpty() && leaked.isEmpty() && must(f[3], got, right, hits);
            asked++;
            if (ok) passed++;
            else failed.add(f[1]);
            if (none ? !got.isEmpty() : !leaked.isEmpty()) wrong.add(f[1] + " " + (none ? got : leaked));
            report.add("%s %s %s 맞음 %d/%d 권함 %s 뺀 말 %s".formatted(ok ? "통과" : "실패", f[0], f[1], hits, got.size(), page.suggestion(), page.ignored()));
        }
        System.out.println("검색 데모 시험: " + passed + "/" + asked);
        assertThat(wrong).as(String.join("\n", report)).filteredOn(w -> KNOWN_LIMITS.stream().noneMatch(w::startsWith)).isEmpty();
        assertThat(failed).as(String.join("\n", report)).filteredOn(q -> !KNOWN_LIMITS.contains(q)).isEmpty();
    }

    @Test
    @DisplayName("오타는 상품을 찾지 않고 가까운 말을 권한다")
    void typo() throws Exception {
        load();
        var page = search.search(SalesChannel.PC, "맨투멘", null, Sort.RELEVANCE, null, 10, "10.8.1.1");
        assertThat(page.items()).isEmpty();
        assertThat(page.suggestion()).isEqualTo("맨투맨");
        assertThat(search.search(SalesChannel.PC, page.suggestion(), null, Sort.RELEVANCE, null, 10, "10.8.1.1").items()).as("권한 말로는 찾아진다").hasSizeGreaterThanOrEqualTo(3);
    }

    private static boolean must(String rule, List<String> got, Set<String> right, long hits) {
        if (rule.equals("*")) return got.containsAll(right);
        if (rule.matches("[0-9]+")) return hits >= Integer.parseInt(rule);
        for (String one : rule.split(" ")) if (got.stream().noneMatch(Set.of(one.split("\\|"))::contains)) return false;
        return true;
    }

    /** 데모 SQL은 한 줄에 한 문장이다 */
    private void load() throws Exception {
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            try (var r = s.executeQuery("SELECT COUNT(*) FROM PRD_STYLE WHERE STYLE_NO = 'MW26FWSW101'")) {
                if (r.next() && r.getInt(1) > 0) return;   // 다른 시험이 이미 넣음
            }
            c.setAutoCommit(false);
            for (String line : Files.readAllLines(Path.of("../db/demo/demo.sql"), StandardCharsets.UTF_8)) {
                String t = line.strip();
                if (!t.isEmpty() && !t.startsWith("--")) s.execute(t.endsWith(";") ? t.substring(0, t.length() - 1) : t);
            }
            c.commit();
        }
    }
}
