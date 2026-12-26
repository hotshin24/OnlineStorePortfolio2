package com.shop.importing;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.importing.service.ExchangeRateService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 환율 (WC-413 A, 확정_해외조달11표 시험 1·2·3). 시각 2026-12-06 12:00 고정. 테스트 데이터와 겹치지 않는 2025년 날짜를 쓴다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ExchangeRateTest.FixedClock.class})
class ExchangeRateTest {

    static final LocalDate D = LocalDate.of(2025, 3, 3);

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(LocalDateTime.of(2026, 12, 6, 12, 0).atZone(kst).toInstant(), kst);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired ExchangeRateService rates;
    long max;

    @BeforeEach
    void remember() { max = jdbc.queryForObject("SELECT COALESCE(MAX(EXCHANGE_RATE_ID), 0) FROM SCM_EXCHANGE_RATE", Long.class); }

    @AfterEach
    void restore() {
        for (Long id : jdbc.queryForList("SELECT EXCHANGE_RATE_ID FROM SCM_EXCHANGE_RATE WHERE EXCHANGE_RATE_ID > ? ORDER BY EXCHANGE_RATE_ID DESC", Long.class, max))
            jdbc.update("DELETE FROM SCM_EXCHANGE_RATE WHERE EXCHANGE_RATE_ID = ?", id);
    }

    @Test
    @DisplayName("1·2: 100엔 = 920.5원은 1엔 9.205원으로 복사돼 10만 엔이 920,500원, 100동 = 5.4321원은 0.054321원으로 1억 동이 5,432,100원. 1단위로 고시하는 달러는 그대로")
    void per100() {
        use(3, "JPY", "920.5");
        use(3, "VND", "5.4321");
        use(3, "USD", "1382.4");
        assertThat(krw("JPY", "100000")).isEqualByComparingTo("920500");
        assertThat(krw("VND", "100000000")).isEqualByComparingTo("5432100");
        assertThat(rates.require("JPY", "BASE_RATE", D).perUnit()).isEqualByComparingTo("9.205");
        assertThat(rates.require("VND", "BASE_RATE", D).perUnit()).isEqualByComparingTo("0.054321");
        assertThat(krw("USD", "10.5")).as("14515.2 → 반올림").isEqualByComparingTo("14515");
    }

    @Test
    @DisplayName("3: 확인하기 전에는 쓰지 않고, 넣은 사람은 확인하지 못한다. 정정도 확인해야 앞의 것을 대신하며 앞의 행은 그대로 남는다")
    void verifyAndCorrect() {
        long id = as(3, () -> rates.register("USD", "BASE_RATE", D, null, D, new BigDecimal("1382.4")));
        code(() -> rates.require("USD", "BASE_RATE", D), ErrorCode.EXCHANGE_RATE_NOT_READY);
        code(() -> as(3, () -> { rates.verify(3, id); return null; }), ErrorCode.EXCHANGE_RATE_STATE_CONFLICT);
        as(1, () -> { rates.verify(1, id); return null; });
        long fix = as(3, () -> rates.correct(id, new BigDecimal("1328.4"), null, " 숫자를 바꿔 적음 "));
        assertThat(rates.require("USD", "BASE_RATE", D).perUnit()).as("정정을 확인하기 전").isEqualByComparingTo("1382.4");
        as(1, () -> { rates.verify(1, fix); return null; });
        assertThat(rates.require("USD", "BASE_RATE", D).perUnit()).isEqualByComparingTo("1328.4");
        assertThat(jdbc.queryForObject("SELECT EXCHANGE_RATE_VAL FROM SCM_EXCHANGE_RATE WHERE EXCHANGE_RATE_ID = ?", BigDecimal.class, id)).isEqualByComparingTo("1382.4");
        code(() -> as(3, () -> rates.correct(id, new BigDecimal("1000"), null, "또")), ErrorCode.EXCHANGE_RATE_STATE_CONFLICT);
        code(() -> as(3, () -> rates.correct(fix, new BigDecimal("1000"), null, "   ")), ErrorCode.EXCHANGE_RATE_INPUT_INVALID);
        assertThat(rates.list("USD", null, D, D, false, 1, 50).items()).extracting(m -> m.get("stateCd")).containsExactly("IN_USE", "CORRECTED");
        assertThat(rates.list("USD", null, D, D, false, 1, 50).items()).extracting(m -> m.get("createdByAdminUserId")).as("넣은 사람").containsOnly(3L);
    }

    @Test
    @DisplayName("과세환율은 한 주. 하루라도 겹치면 거절하고, 겹치는 두 주를 동시에 넣으면 하나만 들어간다. 원화, 앞날 고시, 소수 다섯 자리는 거절")
    void overlap() throws Exception {
        as(3, () -> rates.register("EUR", "CUSTOMS_RATE", D, null, D.minusDays(3), new BigDecimal("1500")));
        code(() -> as(3, () -> rates.register("EUR", "CUSTOMS_RATE", D.plusDays(6), null, D, new BigDecimal("1510"))), ErrorCode.EXCHANGE_RATE_STATE_CONFLICT);
        as(3, () -> rates.register("EUR", "BASE_RATE", D, null, D, new BigDecimal("1505")));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Object>> fs = List.of(6, 9).stream().map(n -> pool.submit(() -> {
            go.await();
            try {
                return (Object) as(3, () -> rates.register("CNY", "CUSTOMS_RATE", D.plusDays(n), null, D, new BigDecimal("190.12")));
            } catch (BusinessException e) {
                return e.code();
            }
        })).toList();
        go.countDown();
        List<Object> got = new java.util.ArrayList<>();
        for (Future<Object> f : fs) got.add(f.get());
        pool.shutdown();
        assertThat(got).filteredOn(ErrorCode.EXCHANGE_RATE_STATE_CONFLICT::equals).hasSize(1);
        code(() -> as(3, () -> rates.register("KRW", "BASE_RATE", D, null, D, BigDecimal.ONE)), ErrorCode.EXCHANGE_RATE_INPUT_INVALID);
        code(() -> as(3, () -> rates.register("USD", "BASE_RATE", D, null, D, new BigDecimal("1.23456"))), ErrorCode.EXCHANGE_RATE_INPUT_INVALID);
        code(() -> as(3, () -> rates.register("USD", "BASE_RATE", LocalDate.of(2026, 12, 8), null, LocalDate.of(2026, 12, 7), BigDecimal.TEN)), ErrorCode.EXCHANGE_RATE_INPUT_INVALID);
    }

    private void use(long admin, String cur, String v) {
        long id = as(admin, () -> rates.register(cur, "BASE_RATE", D, null, D, new BigDecimal(v)));
        as(1, () -> { rates.verify(1, id); return null; });
    }

    private BigDecimal krw(String cur, String foreign) { return ExchangeRateService.krw(new BigDecimal(foreign), rates.require(cur, "BASE_RATE", D).perUnit()); }

    private static <T> T as(long admin, Callable<T> c) {
        return ActorContext.callAs(Actor.admin(admin), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static void code(Callable<?> c, ErrorCode code) {
        BusinessException e = catchThrowableOfType(BusinessException.class, c::call);
        assertThat(e).as("거절되어야 함").isNotNull();
        assertThat(e.code()).isEqualTo(code);
    }
}
