package com.shop.fixtures;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

import java.nio.charset.StandardCharsets;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** 공유 회원의 상태·혜택을 바꾸지 않는 주문 경합용 성인 회원. 주문을 먼저 정리한 뒤 닫는다. */
public final class AdultMemberFixture implements AutoCloseable {
    private final JdbcTemplate jdbc;
    private final List<Long> ids = new ArrayList<>();

    public AdultMemberFixture(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<Long> create(int count, LocalDate today) {
        List<Long> created = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            var key = new GeneratedKeyHolder();
            String number = String.format(Locale.ROOT, "M%010d", ThreadLocalRandom.current().nextLong(10_000_000_000L));
            byte[] ci = UUID.randomUUID().toString().replace("-", "").getBytes(StandardCharsets.US_ASCII);
            jdbc.update(connection -> {
                var statement = connection.prepareStatement("""
                        INSERT INTO MBR_MEMBER
                          (MEMBER_NO, JOINED_AT, CI_HASH, MEMBER_NM, BIRTH_DT, GRADE_ID, CREATED_BY_TYPE_CD, CREATED_BY)
                        SELECT ?, ?, ?, '경합 시험 회원', ?, GRADE_ID, 'SYSTEM', 'C36-TEST'
                          FROM MBR_MEMBER WHERE MEMBER_ID=3 AND MEMBER_STATUS_CD='ACTIVE'
                        """, Statement.RETURN_GENERATED_KEYS);
                statement.setString(1, number);
                statement.setObject(2, today.minusYears(1).atStartOfDay());
                statement.setBytes(3, ci);
                statement.setObject(4, today.minusYears(30));
                return statement;
            }, key);
            long id = Objects.requireNonNull(key.getKey(), "기준 회원 3의 활성 등급이 필요함").longValue();
            ids.add(id);
            for (String table : List.of("MBR_MEMBER_DETAIL", "MBR_MEMBER_ELIGIBILITY", "MBR_MEMBER_SETTING")) {
                jdbc.update("INSERT INTO " + table + " (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'C36-TEST')", id);
            }
            created.add(id);
        }
        return List.copyOf(created);
    }

    @Override public void close() {
        for (long id : ids) {
            for (String table : List.of("MBR_MEMBER_SETTING", "MBR_MEMBER_ELIGIBILITY", "MBR_MEMBER_DETAIL", "MBR_MEMBER")) {
                jdbc.update("DELETE FROM " + table + " WHERE MEMBER_ID=?", id);
            }
        }
        ids.clear();
    }
}
