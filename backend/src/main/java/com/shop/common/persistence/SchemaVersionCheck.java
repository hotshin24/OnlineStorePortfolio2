package com.shop.common.persistence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 서버가 마이그레이션을 하지 않게 켰을 때(STB-117), DB가 이 서버의 판과 같은지 보고 아니면 켜지지 않는다. 옛 DB에 새 코드가 붙어 조용히 틀리는 일을 막는다.
 * 서버가 켜질 때만 본다. 켜 둔 앞 판의 서버로 되돌리는 배포는 막지 못하므로, 앞 판이 새 DB에서 도는지는 배포 전 시험으로 확인한다. 앞 판의 서버로 되돌릴 때는 DB가 더 새것이다. 그때만 SHOP_DB_SCHEMA_CHECK=false로 켠다: 앞 판이 새 DB에서 도는지 배포 계획이 확인한 뒤에.
 */
@Component
@ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "false")
class SchemaVersionCheck implements InitializingBean {

    private static final Pattern VERSION = Pattern.compile("V(\\d+)__.*\\.sql");
    private static final Logger log = LoggerFactory.getLogger(SchemaVersionCheck.class);
    private final JdbcTemplate jdbc;
    private final boolean strict;

    SchemaVersionCheck(JdbcTemplate jdbc, @Value("${shop.db.schema-check:true}") boolean strict) {
        this.jdbc = jdbc;
        this.strict = strict;
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        int code = Arrays.stream(new PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/V*.sql")).map(r -> Objects.requireNonNull(r.getFilename()))
                .map(VERSION::matcher).filter(m -> m.matches()).mapToInt(m -> Integer.parseInt(m.group(1))).max().orElseThrow();
        Integer db = jdbc.queryForObject("SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success = 1 AND version IS NOT NULL", Integer.class);
        if (strict) check(code, db == null ? 0 : db);
        else log.warn("DB 판 검사를 끄고 켬(SHOP_DB_SCHEMA_CHECK=false): 서버 V{}, DB V{}. 되돌리기가 끝나면 설정을 지운다", code, db);
    }

    static void check(int code, int db) {
        if (code != db) throw new IllegalStateException("DB가 이 서버의 판이 아님: 서버 V" + code + ", DB V" + db + ". 먼저 DbMigrate를 실행한다");
    }
}
