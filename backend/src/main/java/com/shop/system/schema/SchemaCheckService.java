package com.shop.system.schema;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/**
 * 이 서버가 쓰는 DB의 구조를 V 파일로 만든 기준과 견준다 (검토-3 A). 읽기만 하고 아무것도 저장하지 않는다.
 * 기준 파일 schema/baseline.tsv는 SchemaCheckTest가 빈 MySQL에서 만든다. 첫 줄이 기준 커밋이다.
 */
@Service
public class SchemaCheckService {

    static final String BASELINE = "schema/baseline.tsv";

    /** baselineCommit: 기준을 만든 커밋. notice는 화면에 늘 함께 보인다 */
    public record Report(String baselineCommit, SchemaComparison comparison, String notice) {}

    private final JdbcTemplate jdbc;

    public SchemaCheckService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(readOnly = true)
    public Report check() {
        Map<String, String> expected = new TreeMap<>();
        String commit = baseline(expected);
        return new Report(commit, SchemaComparison.of(expected, SchemaStructure.read(jdbc)), "표와 칸의 구조만 견줍니다. 여기에 없다고 설계가 안전하다는 뜻이 아닙니다.");
    }

    public static String baseline(Map<String, String> into) {
        try {
            String[] lines = new ClassPathResource(BASELINE).getContentAsString(StandardCharsets.UTF_8).split("\n");
            for (int i = 1; i < lines.length; i++) into.put(lines[i].substring(0, lines[i].indexOf('\t')), lines[i].substring(lines[i].indexOf('\t') + 1));
            return lines[0].substring(lines[0].indexOf(' ') + 1).strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
