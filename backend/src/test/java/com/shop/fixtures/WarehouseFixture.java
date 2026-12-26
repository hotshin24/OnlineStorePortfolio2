package com.shop.fixtures;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/** 공유 창고의 선반 운영 상태를 바꾸지 않는 시험 전용 보관 창고. */
public final class WarehouseFixture {
    private WarehouseFixture() {}
    public static long create(org.springframework.jdbc.core.JdbcTemplate jdbc, java.time.Clock clock) {
        // 선반 관리 중인 공유 창고를 되돌리지 않고 활성 보관 창고를 새로 만든다.
        for (int attempt = 0; attempt < 10; attempt++) {
            int value = ThreadLocalRandom.current().nextInt(26 * 26 * 26 * 100);
            String code = "" + (char) ('A' + value / 67600) + (char) ('A' + value / 2600 % 26)
                    + (char) ('A' + value / 100 % 26) + String.format(Locale.ROOT, "%02d", value % 100);
            var key = new org.springframework.jdbc.support.GeneratedKeyHolder();
            try {
                jdbc.update(connection -> {
                    var statement = connection.prepareStatement("INSERT INTO SCM_WAREHOUSE "
                            + "(WAREHOUSE_CD, WAREHOUSE_NM, WAREHOUSE_ROLE_CD, CUSTOMER_SHIPMENT_YN, USE_YN, USE_STATUS_CHANGED_AT, "
                            + "WAYBILL_DISPLAY_NM, POSTAL_CODE_VAL, ROAD_ADDR, REPRESENTATIVE_PHONE_NO, CREATED_BY_TYPE_CD, CREATED_BY) "
                            + "VALUES (?, '사은품 경합 전용', 'STORAGE', 'N', 'Y', ?, '시험 창고', '00000', '시험 주소', '000-000-0000', 'SYSTEM', 'C36-TEST')",
                            java.sql.Statement.RETURN_GENERATED_KEYS);
                    statement.setString(1, code);
                    statement.setObject(2, LocalDateTime.now(clock));
                    return statement;
                }, key);
                return Objects.requireNonNull(key.getKey()).longValue();
            } catch (org.springframework.dao.DuplicateKeyException collision) {
                if (attempt == 9) throw collision;
            }
        }
        throw new AssertionError("시험 창고 코드 생성 실패");
    }
}
