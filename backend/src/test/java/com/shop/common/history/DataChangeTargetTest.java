package com.shop.common.history;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** 변경 로그에 남기는 대상의 테이블·칸 이름이 실제 테이블과 시스템 설계의 목록(시드)에 있는지. DB 없이 Flyway 파일만 읽는다 (STB-84) */
class DataChangeTargetTest {

    @Test
    @DisplayName("변경 대상은 모두 있는 칸이고, 시드의 대상 목록과 기록 방식이 같다")
    void targetsExist() throws Exception {
        Set<String> columns = new HashSet<>();
        Map<String, String> seed = new HashMap<>();
        Pattern table = Pattern.compile("(?ms)^CREATE TABLE (\\w+) \\((.*?)^\\)"), column = Pattern.compile("(?m)^  ([A-Z][A-Z_0-9]+) "),
                alter = Pattern.compile("(?ms)^ALTER TABLE (\\w+)\\s(.*?);\\s*$"), added = Pattern.compile("(?m)\\bADD COLUMN ([A-Z][A-Z_0-9]+) "),   // 뒤 파일이 더한 칸
                row = Pattern.compile("(?m)'DATA_CHANGE_TARGET', 'DCT_.*?, '([A-Z_]+)', '([A-Z_0-9]+)', '(FACT|VALUE)', '\\d차'");
        for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/V*.sql")) {
            String sql = r.getContentAsString(StandardCharsets.UTF_8);
            for (Matcher t = table.matcher(sql); t.find(); ) for (Matcher c = column.matcher(t.group(2)); c.find(); ) columns.add(t.group(1) + "." + c.group(1));
            for (Matcher t = alter.matcher(sql); t.find(); ) for (Matcher c = added.matcher(t.group(2)); c.find(); ) columns.add(t.group(1) + "." + c.group(1));
            for (Matcher m = row.matcher(sql); m.find(); ) seed.put(m.group(1) + "." + m.group(2), m.group(3));
        }
        assertThat(seed).isNotEmpty();
        assertThat(columns).containsAll(DataChangeLog.TARGETS.keySet());
        assertThat(seed).containsAllEntriesOf(DataChangeLog.TARGETS);
    }
}
