package com.shop.pickup.rule;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** 박스 결과 → 회수 접수 상태 → 회수 요청 상태 (배송 DC-257 A, DC-258 A, 확정설계_배송.md 16-11·17-11·20-3) */
public final class PickupStateRules {

    public enum Booking { REQUESTED, IN_TRANSIT, FAILED, ARRIVED, LOST, MIXED_CLOSED, CANCELED }

    public enum Request {
        READY, BOOKED, FAILED, ARRIVAL_CHECKING, COMPLETED, CANCELED;

        /** 16-11 전이표에 있는 것만. 없는 전이는 409로 거절한다 */
        public boolean canMoveTo(Request next) {
            return switch (this) {
                case READY -> next == BOOKED || next == CANCELED;
                case BOOKED -> next == FAILED || next == ARRIVAL_CHECKING || next == READY || next == CANCELED;
                case FAILED -> next == BOOKED || next == CANCELED;
                case ARRIVAL_CHECKING -> next == BOOKED || next == COMPLETED;
                case COMPLETED, CANCELED -> false;
            };
        }
    }

    private PickupStateRules() {}

    /** 재발번한 박스는 새 송장만 넣는다(옛 송장은 송장 취소). 송장 취소는 결과에서 뺀다 */
    public static Booking booking(Collection<PickupWaybillState> boxes) {
        if (boxes.isEmpty()) throw new IllegalArgumentException("운송장이 없는 접수는 결과 확인 중이라 상태를 다시 구하지 않는다 (20-2)");
        List<PickupWaybillState> valid = boxes.stream().filter(b -> b != PickupWaybillState.CANCELED).toList();
        if (valid.isEmpty()) return Booking.CANCELED;
        if (valid.stream().anyMatch(PickupWaybillState::isOpen)) {
            // 문서는 "회수 접수나 배송 중"이라고만 적었다. 하나라도 기사가 가져갔으면 배송 중으로 본다 (구현 해석)
            boolean moved = valid.stream().anyMatch(b -> b != PickupWaybillState.ISSUED && b != PickupWaybillState.FAILED);
            return moved ? Booking.IN_TRANSIT : Booking.REQUESTED;
        }
        Set<PickupWaybillState> kinds = EnumSet.copyOf(valid);
        if (kinds.size() > 1) return Booking.MIXED_CLOSED;
        return switch (kinds.iterator().next()) {
            case ARRIVED -> Booking.ARRIVED;
            case LOST -> Booking.LOST;
            default -> Booking.FAILED;
        };
    }

    /**
     * 접수 상태가 바뀐 뒤의 회수 요청 상태.
     *
     * @param allItemsCanceled 요청 상품이 모두 취소됐는지
     * @param allItemsClosed   요청 상품이 모두 완료 또는 취소인지 (하나 이상 완료)
     */
    public static Request request(Booking booking, boolean allItemsCanceled, boolean allItemsClosed) {
        if (allItemsCanceled) return Request.CANCELED;
        return switch (booking) {
            case CANCELED -> Request.READY;
            case REQUESTED, IN_TRANSIT -> Request.BOOKED;
            case FAILED -> Request.FAILED;
            case ARRIVED, LOST, MIXED_CLOSED -> allItemsClosed ? Request.COMPLETED : Request.ARRIVAL_CHECKING;
        };
    }
}
