package com.shop.pickup;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.pickup.service.PickupRequestService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PickupSwitchTest {

    @Test
    @DisplayName("회수가 꺼져 있으면 DB를 읽기 전에 새 회수 요청을 거절한다")
    void createIsRefusedWhenOff() {
        var off = new PickupRequestService(null, null, null, null, null, null, null, null, null, null, null, false);
        assertThatThrownBy(() -> off.create("C20261225-000001", null, null)).isInstanceOfSatisfying(BusinessException.class,
                e -> org.assertj.core.api.Assertions.assertThat(e.code()).isEqualTo(ErrorCode.PICKUP_DISABLED));
    }
}
