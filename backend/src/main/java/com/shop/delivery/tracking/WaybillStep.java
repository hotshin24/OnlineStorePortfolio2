package com.shop.delivery.tracking;

import java.util.EnumSet;
import java.util.Set;

/** 출고 운송장 상태와 택배사 기록으로 갈 수 있는 다음 상태 (배송 정책명세 부록 운송장 전이표, DC-182 A). 앞 단계 기록이 빠져도 앞으로만 가면 받는다 */
public enum WaybillStep {
    WAYBILL_ISSUED(0), PICKED_UP(1), IN_TRANSIT(2), OUT_FOR_DELIVERY(3), DELIVERY_FAILED(4), COURIER_RETURNING(5), DELIVERED(6), COURIER_RETURNED(7), LOST(8), WAYBILL_CANCELED(9);

    final int progress;

    WaybillStep(int progress) {
        this.progress = progress;
    }

    /** 배송이 끝난 상태. 택배사 기록이 뒤늦게 와도 자동으로 뒤집지 않는다 */
    public boolean isFinal() {
        return this == DELIVERED || this == COURIER_RETURNED || this == LOST || this == WAYBILL_CANCELED;
    }

    /** 배달하러 가는 중 (관리자가 배송 완료를 넣을 수 있는 상태) */
    public boolean isOnTheWay() {
        return progress <= DELIVERY_FAILED.progress;
    }

    Set<WaybillStep> next() {
        return switch (this) {
            case WAYBILL_ISSUED -> EnumSet.of(PICKED_UP, IN_TRANSIT, OUT_FOR_DELIVERY, DELIVERY_FAILED, DELIVERED, COURIER_RETURNING);
            case PICKED_UP -> EnumSet.of(IN_TRANSIT, OUT_FOR_DELIVERY, DELIVERY_FAILED, DELIVERED, COURIER_RETURNING, LOST);
            case IN_TRANSIT -> EnumSet.of(OUT_FOR_DELIVERY, DELIVERY_FAILED, DELIVERED, COURIER_RETURNING, LOST);
            case OUT_FOR_DELIVERY -> EnumSet.of(DELIVERY_FAILED, DELIVERED, COURIER_RETURNING, LOST);
            case DELIVERY_FAILED -> EnumSet.of(OUT_FOR_DELIVERY, DELIVERED, COURIER_RETURNING, LOST);
            case COURIER_RETURNING -> EnumSet.of(COURIER_RETURNED);
            default -> EnumSet.noneOf(WaybillStep.class);
        };
    }
}
