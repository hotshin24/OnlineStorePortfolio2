package com.shop.pickup.rule;

import java.util.EnumSet;
import java.util.Set;

/**
 * 회수 운송장 상태 7개 (배송 DC-91 A, DC-259 A)와 택배사 이벤트로 갈 수 있는 다음 상태 (DC-263 A, 확정설계_배송.md 26-3).
 * DB 코드 값과의 연결은 매퍼를 만들 때 둔다. 2차 칸 이름과 값(결정 대기 38번)이 아직 정해지지 않았다.
 */
public enum PickupWaybillState {
    ISSUED(0), FAILED(1), PICKED_UP(2), IN_TRANSIT(3), ARRIVED(4), LOST(5), CANCELED(-1);

    /** 같은 시각의 이벤트를 늘어놓는 상태 진행 순서 (26-3의 3번) */
    final int progress;

    PickupWaybillState(int progress) {
        this.progress = progress;
    }

    /** 도착과 분실은 택배사 이벤트로 바꾸지 않는다. 송장 취소도 끝이다 (20-4) */
    public boolean isFinal() {
        return this == ARRIVED || this == LOST || this == CANCELED;
    }

    /** 접수 결과를 정할 때 아직 끝나지 않은 박스인지. 회수 실패는 그 접수에서는 끝난 결과다 (17-11) */
    public boolean isOpen() {
        return this == ISSUED || this == PICKED_UP || this == IN_TRANSIT;
    }

    public boolean canMoveTo(PickupWaybillState next) {
        return nexts().contains(next);
    }

    private Set<PickupWaybillState> nexts() {
        return switch (this) {
            case ISSUED -> EnumSet.of(FAILED, PICKED_UP, IN_TRANSIT, ARRIVED, LOST);
            case FAILED -> EnumSet.of(PICKED_UP, IN_TRANSIT, ARRIVED);
            case PICKED_UP -> EnumSet.of(IN_TRANSIT, ARRIVED, LOST);
            case IN_TRANSIT -> EnumSet.of(ARRIVED, LOST);
            case ARRIVED, LOST, CANCELED -> EnumSet.noneOf(PickupWaybillState.class);
        };
    }
}
