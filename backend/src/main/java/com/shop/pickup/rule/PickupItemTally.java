package com.shop.pickup.rule;

import java.util.List;

/**
 * 회수 요청 상품 한 줄의 수량을 박스 줄에서 다시 합산한다 (배송 DC-244 A~DC-250 A, DC-268 A, 확정설계_배송.md 6·7·10·12장).
 * 요청 상품 행을 먼저 잠그고 박스 줄을 다시 읽은 값으로 불러야 한다. 잠그지 않으면 두 박스를 동시에 셀 때 합계가 틀린다(검증기록 12장).
 */
public final class PickupItemTally {

    public enum State { WAITING, COLLECTING, EXCEPTION, COMPLETED, CANCELED }

    /**
     * 박스 한 줄.
     *
     * @param live       회수 실패·송장 취소가 아닌 운송장인지. 아니면 수량에 넣지 않는다 (DC-154 A)
     * @param countedQty 센 수량. 아직 세지 않았으면 null, 박스 분실로 확정했으면 0
     * @param resolved   부족 원인을 확정했는지
     */
    public record Box(boolean live, int bookedQty, Integer countedQty, int courierLostQty, int notPackedQty, int otherBoxQty,
                      int courierDamagedQty, boolean resolved) {
        public Box {
            if (bookedQty < 1) throw new IllegalArgumentException("접수 수량은 1 이상이다");
            if (courierLostQty < 0 || notPackedQty < 0 || otherBoxQty < 0 || courierDamagedQty < 0) throw new IllegalArgumentException("수량은 0 이상이다");
            int shortage = countedQty == null ? 0 : Math.max(0, bookedQty - countedQty);
            int explained = courierLostQty + notPackedQty + otherBoxQty;
            if (explained > shortage) throw new IllegalArgumentException("원인을 나눈 수량이 부족 수량보다 많다");
            if (courierDamagedQty > (countedQty == null ? 0 : countedQty)) throw new IllegalArgumentException("훼손 수량이 센 수량보다 많다");
            if (resolved && (countedQty == null || explained != shortage)) throw new IllegalArgumentException("부족 수량을 모두 나눠야 차이를 확정한다");
        }
    }

    public record Result(State state, int bookedQty, int arrivedQty, int notArrivedQty, int excessQty, int courierLostQty, int courierDamagedQty) {
        /** 새로 접수하거나 취소할 수 있는 수량. 이미 도착한 상품은 다시 접수하지도 취소하지도 못한다 (DC-268 A) */
        public int openQty(int requestedQty, int canceledQty) {
            int need = requestedQty - canceledQty;
            return Math.min(need - bookedQty, need - arrivedQty);
        }
    }

    private PickupItemTally() {}

    /**
     * 완료: 모든 박스를 세고 차이를 나눴고, 요청한 수량이 다 왔거나 남은 수량이 모두 접수된 것이어야 한다 (DC-268 A).
     * 접수하지 않은 상품은 아직 고객에게 있을 수 있어 미도착으로 끝내지 않는다. 박스가 회수 실패나 송장 취소가 될 때도 다시 부른다.
     *
     * @param started       한 번이라도 접수했는지 (접수 대기로 되돌아가지 않는다, 12장)
     * @param excessHandled 초과 도착 상품을 반송이나 새 반품으로 처리했는지 (DC-249 A)
     */
    public static Result tally(int requestedQty, int canceledQty, boolean started, boolean excessHandled, List<Box> boxes) {
        if (requestedQty < 1 || canceledQty < 0 || canceledQty > requestedQty) throw new IllegalArgumentException("요청·취소 수량이 맞지 않는다");
        List<Box> live = boxes.stream().filter(Box::live).toList();
        // 모두 취소한 상품은 다른 반품과 함께 담은 박스에 남아 있어도 접수 수량에서 뺀다 (DC-271 A). 그 박스에 들어 있으면 더 온 상품이다
        int booked = canceledQty == requestedQty ? 0 : live.stream().mapToInt(Box::bookedQty).sum();
        if (canceledQty + booked > requestedQty) throw new IllegalArgumentException("취소와 접수의 합이 요청 수량보다 많다");
        int counted = live.stream().filter(b -> b.countedQty() != null).mapToInt(Box::countedQty).sum();
        int need = requestedQty - canceledQty;
        int arrived = Math.min(counted, need);
        int excess = counted - arrived;
        int lost = live.stream().mapToInt(Box::courierLostQty).sum();
        int notPacked = live.stream().mapToInt(Box::notPackedQty).sum();
        int damaged = live.stream().mapToInt(Box::courierDamagedQty).sum();

        State state;
        int notArrived = 0;
        if (need == 0) {
            state = State.CANCELED;
        } else if (live.isEmpty()) {
            state = started ? State.COLLECTING : State.WAITING;
        } else if (live.stream().anyMatch(b -> b.countedQty() == null)) {
            state = State.COLLECTING;
        } else if ((arrived == need || booked == need) && live.stream().allMatch(Box::resolved) && lost + notPacked == need - arrived && (excess == 0 || excessHandled)) {
            state = State.COMPLETED;
            notArrived = need - arrived;
        } else {
            state = State.EXCEPTION;
        }
        return new Result(state, booked, arrived, notArrived, excess, lost, damaged);
    }
}
