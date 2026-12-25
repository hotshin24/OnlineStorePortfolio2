package com.shop.common.persistence;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Pattern;

/** 서버가 마이그레이션을 하지 않게 켰을 때(STB-117), DB가 이 서버의 판과 같은지 보고 아니면 켜지지 않는다. 옛 DB에 새 코드가 붙어 조용히 틀리는 일을 막는다 */
@Component
@ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "false")
class SchemaVersionCheck implements InitializingBean {

    private static final Pattern VERSION = Pattern.compile("V(\\d+)__.*\\.sql");
    private final JdbcTemplate jdbc;

    SchemaVersionCheck(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        int code = Arrays.stream(new PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/V*.sql")).map(r -> Objects.requireNonNull(r.getFilename()))
                .map(VERSION::matcher).filter(m -> m.matches()).mapToInt(m -> Integer.parseInt(m.group(1))).max().orElseThrow();
        Integer db = jdbc.queryForObject("SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success = 1 AND version IS NOT NULL", Integer.class);
        check(code, db == null ? 0 : db);
    }

    static void check(int code, int db) {
        if (code != db) throw new IllegalStateException("DB가 이 서버의 판이 아님: 서버 V" + code + ", DB V" + db + ". 먼저 DbMigrate를 실행한다");
    }
}
