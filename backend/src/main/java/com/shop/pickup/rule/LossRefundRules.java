package com.shop.pickup.rule;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;

/**
 * 우리 택배 기사가 가져간 뒤 창고에 오지 않은 상품을 회사가 먼저 환불할지 (클레임 CL-234 A).
 * 저절로 환불하는 것은 가져간 기록이 있고 보류할 까닭이 하나도 없을 때뿐이다. 하나라도 있으면 사람이 심사한다.
 * 상자 무게로 견주는 보류는 아직 없다(CL-235 답 대기). 켜기 전에 정한다. 무게는 회수 운송장과 출고 운송장의 WEIGHT_GRAM_VAL에 있다.
 */
public final class LossRefundRules {

    public enum Action { /** 아직 정할 때가 아님 */ WAIT, /** 보류하고 심사로 */ HOLD, /** 회사가 먼저 환불 */ REFUND }

    /** 보류하는 까닭 */
    public enum Hold {
        NO_PICKUP_RECORD("택배사가 가져갔다는 기록이 없음"),
        QTY_MISMATCH("택배사 기록으로 설명되는 수량과 오지 않은 수량이 다름"),
        COUNT_CORRECTED("창고에서 센 수량을 고친 적이 있음"),
        SPLIT_BY_ADMIN("담당자가 고객이 넣지 않았거나 다른 박스에 있다고 나눔"),
        REPEATED("같은 회원이나 주소에서 최근에 없어진 반품이 있음"),
        OVER_AMOUNT("없어진 상품의 합계가 기준 금액을 넘음");

        public final String label;

        Hold(String label) { this.label = label; }
    }

    /**
     * @param missingQty        신청했지만 오지 않은 수량 @param arrivedConfirmed 온 상품의 반품 확인이 끝났음
     * @param pickupCompleted   회수가 끝났음 @param openLines 아직 움직이거나 세지 않은 박스의 수
     * @param lostQty           창고에서 모자란 것으로 셌거나, 택배사가 분실로 알렸거나, 기록이 멈춘 박스에 든 수량
     * @param dueDt             환불할 날. 부족이나 멈춤을 안 날부터 센 영업일
     * @param priorLosses       같은 회원이나 주소의 다른 신청에서 이미 분실로 환불한 건수 @param lossAmt 이 신청에서 없어진 상품의 합계
     */
    public record Facts(int missingQty, boolean arrivedConfirmed, boolean pickupCompleted, int openLines, int lostQty, LocalDate dueDt,
                        boolean pickupRecorded, boolean countCorrected, boolean splitByAdmin, int priorLosses, long lossAmt) {}

    public record Decision(Action action, Set<Hold> holds) {}

    private static final Decision WAIT = new Decision(Action.WAIT, Set.of());

    private LossRefundRules() {}

    public static Decision decide(Facts f, LocalDate today, int holdCount, long maxAmt) {
        if (f.missingQty() <= 0 || !f.arrivedConfirmed()) return WAIT;
        boolean due = f.dueDt() != null && !today.isBefore(f.dueDt());
        if (!f.pickupCompleted() && (f.openLines() > 0 || f.lostQty() == 0 || (f.lostQty() != f.missingQty() && !due))) return WAIT;   // 나머지 박스가 아직 올 수 있다
        Set<Hold> h = EnumSet.noneOf(Hold.class);
        if (!f.pickupRecorded()) h.add(Hold.NO_PICKUP_RECORD);
        if (f.lostQty() != f.missingQty()) h.add(Hold.QTY_MISMATCH);
        if (f.countCorrected()) h.add(Hold.COUNT_CORRECTED);
        if (f.splitByAdmin()) h.add(Hold.SPLIT_BY_ADMIN);
        if (f.priorLosses() >= holdCount) h.add(Hold.REPEATED);
        if (f.lossAmt() > maxAmt) h.add(Hold.OVER_AMOUNT);
        if (!h.isEmpty()) return new Decision(Action.HOLD, h);   // 까닭이 있으면 기다리지 않고 바로 알린다
        return due ? new Decision(Action.REFUND, h) : WAIT;
    }
}
