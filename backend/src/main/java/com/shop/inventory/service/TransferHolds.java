package com.shop.inventory.service;

import com.shop.common.persistence.IdRow;
import com.shop.inventory.domain.LedgerRow;
import com.shop.inventory.domain.TransferPlanRow;
import com.shop.inventory.mapper.StockMapper;
import com.shop.inventory.mapper.TransferMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 창고 이동으로 도착했지만 주문을 취소할지 나머지를 기다릴지 아직 정하지 않은 양품 (대기-58 B, 대기-61 A, STB-109).
 * 현재고의 검수 대기 수량으로 세므로 팔리지 않는다. 창고 이동과 고객 취소가 함께 쓴다.
 */
@Component
class TransferHolds {

    private final TransferMapper mapper;
    private final StockMapper stocks;

    TransferHolds(TransferMapper mapper, StockMapper stocks) {
        this.mapper = mapper;
        this.stocks = stocks;
    }

    /** 기다리던 주문이 취소된 뒤: 더는 둘 까닭이 없는 수량을 정상으로 돌린다. 현재고와 입고 예정을 잠근 뒤 부른다 */
    void afterCancel(long planId, LocalDateTime now) {
        TransferPlanRow p = mapper.lockPlan(planId);
        if (p == null || held(p) == 0) return;
        int lost = p.transferLostQty == null ? 0 : p.transferLostQty;
        int free = held(p) - Math.max(p.committedQty - (p.transferShippedQty - lost - p.receivedQty), 0);
        if (free <= 0) return;
        moveHold(p, held(p) - free, now, "기다리던 주문이 취소되어 검수 대기를 정상으로");
        if (mapper.correctTransferStock(p.stockId, free, -free, 0, now, new IdRow(p.stockId)) == 0 || mapper.correctPlanArrival(planId, 0, free, 0, now, new IdRow(planId)) == 0)
            throw new IllegalStateException("이동 " + planId + "의 검수 대기 수량이 맞지 않습니다.");
    }

    /** 도착했지만 아직 정하지 않은 양품. 이동의 입고 − 검수 누계 */
    static int held(TransferPlanRow p) {
        return p.receivedQty - p.inspectedNormalQty - p.inspectedDefectiveQty;
    }

    /** 더 올 물건과 두고 있는 양품으로도 못 채우는 주문 수량. 불량 때문에 생기고 주문 담당이 취소를 확정할 때까지 남는다 (이동불량 B) */
    static int missing(TransferPlanRow p) {
        int lost = p.transferLostQty == null ? 0 : p.transferLostQty;
        return Math.max(p.committedQty - (p.transferShippedQty - lost - p.receivedQty) - held(p), 0);
    }

    /** 이동의 살아 있는 도착 원장들의 검수 대기 합을 target으로 맞춘다. 원장은 고치지 않고 되돌린 뒤 다시 적는다. 수량 칸은 부르는 쪽이 한 번에 고친다. 마지막에 넣은 원장 ID, 바꾼 것이 없으면 null */
    Long moveHold(TransferPlanRow p, int target, LocalDateTime now, String note) {
        List<LedgerRow> live = mapper.findLiveArrivalLedgers(p.inboundPlanId);
        int diff = target - live.stream().mapToInt(l -> l.inspectionPendingDeltaQty).sum();
        Long last = null;
        for (LedgerRow l : live) {
            int x = diff > 0 ? Math.min(diff, l.normalDeltaQty) : -Math.min(-diff, l.inspectionPendingDeltaQty);
            if (x == 0) continue;
            last = repost(p, l, l.normalDeltaQty - x, l.inspectionPendingDeltaQty + x, l.defectiveDeltaQty, now, note)[1].stockLedgerId;
            diff -= x;
        }
        if (diff != 0) throw new IllegalStateException("이동 " + p.inboundPlanId + "의 도착 원장으로 검수 대기 " + target + "을 만들 수 없습니다.");
        return last;
    }

    /** 되돌리는 행과 다시 적는 행 (수량이 모두 0이면 다시 적지 않음) */
    LedgerRow[] repost(TransferPlanRow p, LedgerRow live, int normal, int pending, int defective, LocalDateTime now, String note) {
        LedgerRow rev = arrivalLedger(p, "REVERSAL:" + live.stockLedgerId, -live.normalDeltaQty, -live.inspectionPendingDeltaQty, -live.defectiveDeltaQty, now, note);
        rev.reversedStockLedgerId = live.stockLedgerId;
        stocks.insertLedger(rev);
        if (normal + pending + defective == 0) return new LedgerRow[]{rev, null};
        LedgerRow rep = arrivalLedger(p, "REPOST:" + live.stockLedgerId, normal, pending, defective, now, note);
        rep.repostedFromStockLedgerId = live.stockLedgerId;
        stocks.insertLedger(rep);
        return new LedgerRow[]{rev, rep};
    }

    static LedgerRow arrivalLedger(TransferPlanRow p, String key, int normal, int pending, int defective, LocalDateTime now, String note) {
        LedgerRow r = new LedgerRow();
        r.stockId = p.stockId;
        r.stockLedgerReasonCd = "TRANSFER_IN";
        r.ledgerKeyVal = key;
        r.businessDt = now.toLocalDate();
        r.normalDeltaQty = normal;
        r.inspectionPendingDeltaQty = pending;
        r.defectiveDeltaQty = defective;
        r.inboundPlanId = p.inboundPlanId;
        r.reasonNoteCn = note;
        return r;
    }
}
