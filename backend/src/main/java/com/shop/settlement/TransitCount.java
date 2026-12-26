package com.shop.settlement;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 월말에 배송 중인 수량 (넘김_정산서버_할일차례.md의 자리 규칙을 월말의 상태로 바로 센 것).
 * 배송 중 = max(0, min(줄 벌 - 반품 - 매출, 떠난 수 - 분실 - 반송 - 반품 - 매출)). 추가로 보낸 상자는 처음 상자의 자리를 대신할 뿐 자리를 늘리지 않는다.
 * 매출은 필요한 수량이 다 왔을 때 한꺼번에 생기므로 상자가 어느 벌의 것인지 몰라도 수량은 정해진다. 확인: src/test/resources/settlement/slot_check.py, 23번이 따로 짠 모형과 240만 번 같음.
 */
final class TransitCount {

    private TransitCount() {}

    /** 주문 하나의 SKU 하나. owedQty는 줄 벌 = min(처음 떠난 벌, 주문 - 그때까지의 취소) */
    static final class Line { public long orderId, skuId; public int firstQty, sentQty, soldQty, returnedQty, owedQty, lostQty; int backQty; }

    /** 상자 하나에서 돌아온 SKU와, 그 상자에 든 주문 하나의 몫 */
    static final class BoxReturn { public long waybillId, skuId, orderId; public int backQty, boxQty; }

    private record Key(long orderId, long skuId) {}

    /** @return SKU마다 배송 중 수량. 0도 넣지 않는다 */
    static Map<Long, Integer> count(List<Line> lines, List<BoxReturn> returns, List<String> problems) {
        Map<Key, Line> open = new LinkedHashMap<>();
        for (Line l : lines) open.put(new Key(l.orderId, l.skuId), l);
        // 함께 포장한 상자의 일부만 돌아오면 아직 줄 것이 남은 주문의 것부터 뺀다. 매출이 된 주문의 것은 고객이 받았으니 돌아온 것이 아니다. 한 벌을 두 주문에서 빼지 않는다
        Map<Key, Integer> left = new HashMap<>();   // (상자, SKU)마다 아직 나누지 않은 수
        for (BoxReturn r : returns) {
            Line l = open.get(new Key(r.orderId, r.skuId));
            int rest = left.computeIfAbsent(new Key(r.waybillId, r.skuId), k -> r.backQty);
            if (l == null || rest <= 0) continue;
            int take = Math.min(rest, r.boxQty);
            l.backQty += take;
            left.put(new Key(r.waybillId, r.skuId), rest - take);
        }
        Map<Long, Integer> qty = new HashMap<>();
        for (Line l : open.values()) {
            int done = l.returnedQty + l.soldQty;
            if (l.owedQty <= done) continue;
            int t = Math.min(l.owedQty - done, l.sentQty - l.lostQty - l.backQty - done);
            if (l.sentQty > l.firstQty && l.soldQty != 0)   // 아직 줄 것이 남았는데 일부만 매출이고 추가로 보낸 상자까지 있다. 정상이면 나오지 않는다
                problems.add("SKU " + l.skuId + ": 주문 " + l.orderId + "은(는) 다시 보낸 상자가 어느 벌의 것인지 알 수 없습니다");
            if (t > 0) qty.merge(l.skuId, t, Integer::sum);
        }
        return qty;
    }
}
