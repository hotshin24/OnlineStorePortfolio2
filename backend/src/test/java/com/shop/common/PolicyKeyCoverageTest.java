package com.shop.common;

import com.shop.common.code.PolicyKey;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 전체 정책 키 대조 (구현 IM-966 B): 공통코드 시드의 정책 키 = 앱 PolicyKey ∪ 프로시저 SYS_POLICY_TEXT·SYS_POLICY_INT 인자 ∪ 2차 표시 키.
 * 시드에 넣고 읽는 코드를 빠뜨리거나, 읽기 시작한 키를 2차 목록에 남겨 두면 실패한다. SQL 파일을 읽어 비교하므로 DB 없이 돈다.
 * 2차 표시 키의 단일 출처는 tools/pdfgen/util/policy_keys_later.tsv이고 ddl/verify.py도 같은 파일을 읽는다.
 */
class PolicyKeyCoverageTest {

    /** (CODE_ID, CODE_GROUP_ID, '..._POLICY', '키', ... : 공통코드 값 시드 행 */
    static final Pattern SEED = Pattern.compile("(?m)^\\(\\d+, \\d+, '([A-Z_]+_POLICY)', '([A-Z0-9_]+)',");
    static final Pattern CALL = Pattern.compile("CALL SYS_POLICY_(?:TEXT|INT)\\('([A-Z_]+)', '([A-Z0-9_]+)'");

    @Test
    @DisplayName("시드의 정책 키는 모두 앱이나 프로시저가 읽거나 2차 표시 목록에 있고, 읽는 키는 모두 시드에 있다")
    void everySeededPolicyKeyIsReadOrMarkedLater() throws IOException {
        String sql = migrations();
        Set<String> seed = find(SEED, sql), procedures = policies(find(CALL, sql)), later = later();
        Set<String> app = policies(Arrays.stream(PolicyKey.values()).map(k -> k.group + "." + k.code).collect(Collectors.toSet()));
        assertThat(seed).hasSizeGreaterThan(100);
        assertThat(procedures).isNotEmpty();
        assertThat(later).isNotEmpty();

        Set<String> read = new TreeSet<>(app);
        read.addAll(procedures);
        assertThat(minus(minus(seed, read), later)).as("시드에 있지만 아무도 읽지 않고 2차 목록에도 없는 키").isEmpty();
        assertThat(minus(read, seed)).as("읽지만 시드에 없는 키").isEmpty();
        assertThat(minus(later, seed)).as("2차 목록에 있지만 시드에 없는 키").isEmpty();
        assertThat(later.stream().filter(read::contains).toList()).as("이미 읽는데 2차 목록에 남은 키").isEmpty();
    }

    private static String migrations() throws IOException {
        StringBuilder b = new StringBuilder();
        for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/V*.sql"))
            b.append(r.getContentAsString(StandardCharsets.UTF_8)).append('\n');
        return b.toString();
    }

    private static Set<String> later() throws IOException {
        PathMatchingResourcePatternResolver r = new PathMatchingResourcePatternResolver();
        String tsv = r.getResource("classpath:policy/policy_keys_later.tsv").getContentAsString(StandardCharsets.UTF_8) + "\n"
                + r.getResource("classpath:policy/policy_keys_next.tsv").getContentAsString(StandardCharsets.UTF_8);   // 2~4차
        return tsv.lines().filter(l -> !l.isBlank() && !l.startsWith("#")).map(l -> l.split("\t")).map(c -> c[0] + "." + c[1])
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> find(Pattern p, String s) {
        Set<String> out = new TreeSet<>();
        for (Matcher m = p.matcher(s); m.find(); ) out.add(m.group(1) + "." + m.group(2));
        return out;
    }

    /** 정책 그룹이 아닌 코드의 추가 속성(보유 사유 개월 수 등)은 대조 밖 */
    private static Set<String> policies(Set<String> keys) {
        return keys.stream().filter(k -> k.substring(0, k.indexOf('.')).endsWith("_POLICY")).collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> minus(Set<String> a, Set<String> b) {
        Set<String> r = new TreeSet<>(a);
        r.removeAll(b);
        return r;
    }
}
