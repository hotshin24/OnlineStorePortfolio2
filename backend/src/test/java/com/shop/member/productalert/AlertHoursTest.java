package com.shop.member.productalert;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

class AlertHoursTest {

    private static Clock at(String kst, ZoneId zone) { return Clock.fixed(Instant.parse(kst + "+09:00"), zone); }

    @Test
    @DisplayName("한국 시간 08시부터 21시 전까지만 보낸다. 시계가 UTC여도 같다")
    void boundaries() {
        for (ZoneId z : new ZoneId[] {ZoneId.of("Asia/Seoul"), ZoneOffset.UTC, ZoneId.of("America/New_York")}) {
            assertThat(AlertHours.open(at("2026-12-25T20:59:59.999999", z))).isTrue();
            assertThat(AlertHours.untilOpen(at("2026-12-25T21:00:00", z))).isEqualTo(Duration.ofHours(11));
            assertThat(AlertHours.untilOpen(at("2026-12-26T00:00:00", z))).isEqualTo(Duration.ofHours(8));
            assertThat(AlertHours.untilOpen(at("2026-12-26T07:59:59", z))).isEqualTo(Duration.ofSeconds(1));
            assertThat(AlertHours.open(at("2026-12-26T08:00:00", z))).isTrue();
        }
    }

    @Test
    @DisplayName("서버의 기본 시간대가 UTC여도 한국 시간으로 본다")
    void serverInUtc() {
        TimeZone saved = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        try {
            assertThat(AlertHours.open(Clock.fixed(Instant.parse("2026-12-25T11:59:00Z"), ZoneId.systemDefault()))).isTrue();    // 20시 59분
            assertThat(AlertHours.open(Clock.fixed(Instant.parse("2026-12-25T12:00:00Z"), ZoneId.systemDefault()))).isFalse();   // 21시
        } finally {
            TimeZone.setDefault(saved);
        }
    }
}
