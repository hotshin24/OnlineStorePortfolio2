package com.shop.pickup.rule;

import com.shop.pickup.rule.PickupExpiryRules.Action;
import com.shop.pickup.rule.PickupExpiryRules.Facts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 회수 기한의 판정 (클레임 CL-216 A, 배송 DC-279 A). 12월 6일에 승인, 기한 14일, 안내 3일 전 */
class PickupExpiryRulesTest {

    static final LocalDateTime DUE = PickupExpiryRules.dueAt(LocalDate.of(2026, 12, 6), 14);

    static LocalDateTime at(int day, int hour) { return LocalDateTime.of(2026, 12, day, hour, 0); }
    static Action decide(LocalDateTime now, boolean moved, boolean waiting, boolean requested, boolean finished, LocalDateTime reached, String... failures) {
        return PickupExpiryRules.decide(new Facts(DUE, moved, waiting, Arrays.asList(failures), requested, finished, reached), now, 3);
    }

    @Test
    @DisplayName("기한은 승인한 날부터 달력으로 14일째 되는 날의 끝")
    void due() {
        assertThat(DUE).isEqualTo(LocalDateTime.of(2026, 12, 20, 23, 59, 59));
        assertThat(PickupExpiryRules.lastDay(DUE, LocalDate.of(2026, 12, 17), 3)).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(PickupExpiryRules.lastDay(DUE, LocalDate.of(2026, 12, 22), 3)).as("안내가 늦으면 더 준다").isEqualTo(LocalDate.of(2026, 12, 25));
    }

    @Test
    @DisplayName("안내는 기한 3일 전부터 한 번. 회사나 택배사 쪽 실패가 있으면 보내지 않는다")
    void notice() {
        assertThat(decide(at(16, 23), false, false, false, false, null, "CUSTOMER_ABSENT")).isEqualTo(Action.NONE);
        assertThat(decide(at(17, 0), false, false, false, false, null, "CUSTOMER_ABSENT")).isEqualTo(Action.NOTICE);
        assertThat(decide(at(17, 0), false, true, false, false, null)).as("기사가 갈 예정이어도 알린다").isEqualTo(Action.NOTICE);
        assertThat(decide(at(17, 1), false, false, true, false, null, "CUSTOMER_ABSENT")).as("이미 요청함").isEqualTo(Action.NONE);
        assertThat(decide(at(17, 0), false, false, false, false, null, "COURIER_MISSED")).isEqualTo(Action.NONE);
        assertThat(decide(at(22, 0), false, false, false, false, null, "CUSTOMER_ABSENT")).as("늦었으면 지금 알린다").isEqualTo(Action.NOTICE);
    }

    @Test
    @DisplayName("철회는 고객 책임이 확인되고, 안내가 닿은 날부터 3일이 지나고, 기한도 지난 때만")
    void withdraw() {
        assertThat(decide(at(20, 23), false, false, true, true, at(17, 1), "CUSTOMER_ABSENT")).isEqualTo(Action.NONE);
        for (String r : List.of("CUSTOMER_ABSENT", "CUSTOMER_REFUSED", "ITEM_NOT_READY", "ADDRESS_ERROR"))
            assertThat(decide(at(21, 0), false, false, true, true, at(17, 1), r)).as(r).isEqualTo(Action.WITHDRAW);
        assertThat(decide(at(21, 0), false, false, true, true, at(18, 1), "CUSTOMER_ABSENT")).as("안내가 늦게 닿음").isEqualTo(Action.NONE);
        assertThat(decide(at(22, 0), false, false, true, true, at(18, 1), "CUSTOMER_ABSENT")).isEqualTo(Action.WITHDRAW);
        assertThat(decide(at(21, 0), false, false, true, false, null, "CUSTOMER_ABSENT")).as("안내의 결과를 기다림").isEqualTo(Action.NONE);
    }

    @Test
    @DisplayName("하나라도 분명하지 않으면 사람이 본다: 미방문, 기타, 모르는 사유, 섞임, 기록 없음, 접수가 살아 있음, 안내가 닿지 않음")
    void check() {
        for (String r : new String[]{"COURIER_MISSED", "OTHER", "", null})
            assertThat(decide(at(21, 0), false, false, true, true, at(17, 1), r)).as(String.valueOf(r)).isEqualTo(Action.CHECK);
        assertThat(decide(at(21, 0), false, false, true, true, at(17, 1), "COURIER_MISSED", "CUSTOMER_ABSENT")).as("섞임").isEqualTo(Action.CHECK);
        assertThat(decide(at(21, 0), false, false, false, false, null)).as("한 번도 가지 않음").isEqualTo(Action.CHECK);
        assertThat(decide(at(21, 0), false, true, true, true, at(17, 1), "CUSTOMER_ABSENT")).as("기사가 다시 갈 예정").isEqualTo(Action.CHECK);
        assertThat(decide(at(21, 0), false, false, true, true, null, "CUSTOMER_ABSENT")).as("안내 실패").isEqualTo(Action.CHECK);
    }

    @Test
    @DisplayName("가져간 박스가 있으면 언제나 아무것도 하지 않는다")
    void moved() {
        assertThat(decide(at(17, 0), true, true, false, false, null)).isEqualTo(Action.NONE);
        assertThat(decide(at(30, 0), true, false, true, true, at(17, 1), "CUSTOMER_ABSENT", "COURIER_MISSED")).isEqualTo(Action.NONE);
    }
}
