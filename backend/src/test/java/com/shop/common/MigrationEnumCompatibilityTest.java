package com.shop.common;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** 1차에서 저장한 유출 통지 행이 뒤 차수의 CHECK에서도 허용되어야 한다. DB 실행 검증은 별도다. */
class MigrationEnumCompatibilityTest {
    @Test
    void notificationChecksKeepFirstPhaseBreachKinds() throws Exception {
        for (String file : new String[]{"V221__clm_reason_changed_type.sql", "V300__clm_guest_privacy_alternative.sql", "V333__clm_loss_refund.sql"}) {
            try (var in = getClass().getClassLoader().getResourceAsStream("db/migration/" + file)) {
                assertThat(in).as(file).isNotNull();
                String sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                for (String table : new String[]{"SEND", "TEMPLATE"}) {
                    var match = Pattern.compile("ADD CONSTRAINT CK_SYS_NOTIFICATION_" + table
                            + "_NOTIFICATION_TYPE_CD CHECK \\(NOTIFICATION_TYPE_CD IN \\(([^)]*)\\)").matcher(sql);
                    assertThat(match.find()).as(file + ": " + table).isTrue();
                    assertThat(match.group(1)).as(file + ": " + table).contains(
                            "'SYS_PII_BREACH_SUSPECTED'", "'SYS_PII_BREACH_ADDITIONAL'", "'SYS_PII_BREACH_NOT_LEAKED'");
                }
            }
        }
    }
}
