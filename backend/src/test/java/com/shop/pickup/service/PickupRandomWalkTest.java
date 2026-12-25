package com.shop.pickup.service;

import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.pickup.domain.PickupRows.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 23번의 독립 시험 (DB 없음): 회수의 처리를 무작위로 섞는다. PickupEndingsTest의 메모리 저장소를 쓴다. 실패하면 씨앗과 지나온 처리를 그대로 보인다.
 * 거절(BusinessException, 행 버전)은 정상이고 그때는 저장한 것을 모두 되돌린다. 그 밖의 오류는 고객에게 500이다.
 */
class PickupRandomWalkTest {

    static final int RUNS = 20_000, STEPS = 14;
    static final List<String> DONE = List.of("PICKUP_COMPLETED", "CANCELED");

    @Test
    @DisplayName("처리를 어떤 순서로 섞어도: 500이 없고, 끝난 회수는 바뀌지 않고, 합계가 맞고, 끝까지 갈 수 있다")
    void anyOrder() {
        Map<String, List<String>> bad = new TreeMap<>();
        Map<String, Integer> ends = new TreeMap<>(), did = new TreeMap<>();
        for (int seed = 0; seed < RUNS; seed++) {
            Walk w = new Walk(seed);
            String why = w.run(did);
            if (why != null) bad.computeIfAbsent(why.split("\n")[0], k -> new ArrayList<>()).add(w.path());
            else w.h.requests.values().forEach(r -> ends.merge(r.pickupRequestStatusCd, 1, Integer::sum));
        }
        StringBuilder out = new StringBuilder("된 처리 " + did + "\n끝 상태 " + ends + "\n");
        bad.forEach((k, v) -> out.append(v.size()).append("번: ").append(k).append("\n   가장 짧은 예: ").append(v.stream().min(Comparator.comparingInt(String::length)).orElseThrow()).append('\n'));
        System.out.println(out);
        assertThat(bad).as(out.toString()).isEmpty();
    }

    static class Walk {
        final Random r;
        final int seed;
        final PickupEndingsTest h = new PickupEndingsTest();
        final List<String> trace = new ArrayList<>();
        final Map<Long, String> closedAs = new TreeMap<>();

        Walk(int seed) {
            this.seed = seed;
            r = new Random(seed);
            h.wire();
            Map<Long, Integer> qty = new TreeMap<>();
            for (long i = 1; i <= 1 + r.nextInt(2); i++) qty.put(i, 1 + r.nextInt(2));
            List<Map<Long, Integer>> boxes = new ArrayList<>();
            for (int b = 0; b < 1 + r.nextInt(3); b++) boxes.add(new TreeMap<>());
            qty.forEach((i, n) -> { for (int u = 0; u < n; u++) boxes.get(r.nextInt(boxes.size())).merge(i, 1, Integer::sum); });
            boxes.removeIf(Map::isEmpty);
            h.booked(qty, boxes);
            trace.add("반품 " + qty + " 박스 " + boxes);
        }

        String path() { return "씨앗 " + seed + ": " + String.join(" → ", trace); }

        String run(Map<String, Integer> did) {
            for (int s = 0; s < STEPS; s++) {
                h.at = h.at.plusHours(1 + r.nextInt(30));
                long box = pickKey(h.waybills), item = pickKey(h.items);
                String why = switch (r.nextInt(10)) {
                    case 0, 1, 2 -> {
                        String code = List.of("PICKUP", "PICKUP_FAIL", "IN_TRANSIT", "DELIVERED", "LOST").get(r.nextInt(5));
                        var when = h.at.minusHours(r.nextInt(3) == 0 ? 20 : 0);
                        yield step(did, "기록 " + code + " 박스" + box, true, () -> h.event(box, code, when, code.equals("PICKUP_FAIL") ? "CUSTOMER_ABSENT" : null));
                    }
                    case 3 -> step(did, "취소 반품" + item, false, () -> h.requestService.cancel(item, "까닭", h.requests.get(item).rowVer));
                    case 4, 5 -> step(did, "도착 박스" + box, false, () -> h.counts.arrive(box, h.at, "창고에서 봄", h.waybills.get(box).rowVer, 7));
                    case 6, 7 -> {
                        List<PickupCountService.CountLine> c = new ArrayList<>();
                        for (Line l : linesOf(box)) c.add(new PickupCountService.CountLine(l.pickupRequestItemId, Math.max(0, l.bookedQty + r.nextInt(3) - 1), 0));
                        yield step(did, "세기 박스" + box + " " + c.stream().map(x -> x.pickupRequestItemId() + "=" + x.countedQty()).toList(), false, () -> h.counts.count(box, "MANUAL_COUNT", c, h.waybills.get(box).rowVer, 7));
                    }
                    case 8 -> {
                        Line l = linesOf(box).get(0);
                        int n = r.nextInt(4);
                        yield step(did, "정정 박스" + box + " 상품" + l.pickupRequestItemId + "=" + n, false, () -> h.counts.correct(box, l.pickupRequestItemId, n, "다시 셈", l.rowVer, 7));
                    }
                    default -> {
                        Line l = linesOf(box).get(0);
                        int s1 = l.shortageQty(), a = r.nextInt(s1 + 1), b = r.nextInt(s1 - a + 1);
                        yield r.nextBoolean() ? step(did, "분실 확정 박스" + box, false, () -> h.counts.confirmLoss(box, h.waybills.get(box).rowVer, 7))
                                : step(did, "원인 박스" + box + " 분실" + a + " 안 넣음" + b + " 다른 박스" + (s1 - a - b), false, () -> h.counts.resolve(box, l.pickupRequestItemId, a, b, s1 - a - b, "근거", l.rowVer, 7));
                    }
                };
                if (why != null) return why;
            }
            return finish(did);
        }

        /** 남은 일을 사람이 차례로 한다: 도착, 분실 확정, 세기, 더 온 것 처리, 부족 나누기. 회수 실패 박스가 없으면 모두 끝나야 한다 */
        private String finish(Map<String, Integer> did) {
            trace.add("[마무리]");
            for (int round = 0; round < 3; round++) for (long b : new ArrayList<>(h.waybills.keySet())) {
                h.at = h.at.plusHours(1);
                String s = h.waybills.get(b).pickupWaybillStatusCd, why = null;
                if (List.of("INVOICE_ISSUED", "PICKED_UP", "IN_TRANSIT").contains(s)) why = step(did, "도착 박스" + b, false, () -> h.counts.arrive(b, h.at, "창고에서 봄", h.waybills.get(b).rowVer, 7));
                if (why == null && s.equals("LOST")) why = step(did, "분실 확정 박스" + b, false, () -> h.counts.confirmLoss(b, h.waybills.get(b).rowVer, 7));
                if (why == null && h.waybills.get(b).pickupWaybillStatusCd.equals("DELIVERED")) why = step(did, "세기 박스" + b, false, () -> h.counts.count(b, "MANUAL_COUNT",
                        linesOf(b).stream().map(l -> new PickupCountService.CountLine(l.pickupRequestItemId, l.bookedQty, 0)).toList(), h.waybills.get(b).rowVer, 7));
                if (why != null) return why;
            }
            for (Item i : new ArrayList<>(h.items.values())) {
                if (DONE.contains(h.status(i.pickupRequestId))) continue;
                if (i.excessArrivedQty > 0 && i.excessHandlingCd == null) {
                    String why = step(did, "더 온 것 반품" + i.pickupRequestId, false, () -> h.counts.handleExcess(i.pickupRequestItemId, "RETURN_TO_CUSTOMER", h.items.get(i.pickupRequestItemId).rowVer, 7));
                    if (why != null) return why;
                }
                int miss = i.requestQty - i.canceledQty - h.items.get(i.pickupRequestItemId).arrivedQty;
                for (Line l : new ArrayList<>(h.lines.values())) {
                    if (l.pickupRequestItemId != i.pickupRequestItemId || l.shortageQty() == 0) continue;
                    int np = Math.max(0, Math.min(miss, l.shortageQty()));
                    miss -= np;
                    int left = l.shortageQty() - np;
                    boolean gone = "BOX_LOST".equals(l.countMethodCd);   // 분실로 확정한 박스의 상품이 다른 박스에서 나왔으면 분실에서 빼야 한다
                    String why = step(did, "원인 박스" + l.pickupWaybillId + (gone ? " 분실" : " 안 넣음") + np + " 다른 박스" + left, false, () -> h.counts.resolve(l.pickupWaybillId, l.pickupRequestItemId, gone ? np : 0, gone ? 0 : np, left, "근거", h.lines.get(PickupEndingsTest.key(l.pickupWaybillId, l.pickupRequestItemId)).rowVer, 7));
                    if (why != null) return why;
                }
            }
            // 철회한 상품이 왔거나, 들어 있었는지 모르는 채 박스가 분실됐으면 예외 처리함에서 보여야 한다 (DC-271 A, 49번)
            for (Item i : h.items.values()) {
                if (!h.status(i.pickupRequestId).equals("CANCELED")) continue;
                boolean open = i.excessArrivedQty > 0 && i.excessHandlingCd == null
                        || h.lines.values().stream().anyMatch(l -> l.pickupRequestItemId == i.pickupRequestItemId && "BOX_LOST".equals(l.countMethodCd) && l.differenceResolvedAt == null);
                if (open && h.requests.get(i.pickupRequestId).pickupManualCheckReasonCd == null) return "철회한 상품에 할 일이 남았는데 아무도 모름: 반품" + i.pickupRequestId;
            }
            boolean failed = h.waybills.values().stream().anyMatch(w -> w.pickupWaybillStatusCd.equals("PICKUP_FAILED"));
            for (Request q : h.requests.values()) if (!failed && !DONE.contains(q.pickupRequestStatusCd)) return "끝낼 수 없음 (" + q.pickupRequestStatusCd + ")";
            return null;
        }

        private String step(Map<String, Integer> did, String what, boolean event, Runnable op) {
            var before = List.of(new TreeMap<>(h.requests), new TreeMap<>(h.items), new TreeMap<>(h.pickups), new TreeMap<>(h.waybills), new TreeMap<>(h.lines));
            int events = h.events.size();
            var at = h.at;
            trace.add(what);
            try {
                op.run();
                did.merge(what.split(" ")[0], 1, Integer::sum);
            } catch (BusinessException | RowVersionConflictException e) {
                restore(before, events);
                trace.set(trace.size() - 1, what + "(거절)");
                if (event) return "택배사 기록을 거절함: " + e.getMessage();
            } catch (RuntimeException e) {
                return "500: " + e.getClass().getSimpleName() + " " + e.getMessage();
            }
            if (h.at.isBefore(at)) h.at = at;
            return check();
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private void restore(List<? extends TreeMap> b, int events) {
            List<Map> now = List.of(h.requests, h.items, h.pickups, h.waybills, h.lines);
            for (int i = 0; i < 5; i++) { now.get(i).clear(); now.get(i).putAll(b.get(i)); }
            while (h.events.size() > events) h.events.removeLast();
        }

        private String check() {
            for (Request q : h.requests.values()) {
                Item i = h.items.get(q.pickupRequestId);
                String now = q.pickupRequestStatusCd + " " + i.pickupRequestItemStatusCd + " 도착 " + i.arrivedQty + " 미도착 " + i.notArrivedQty + " 취소 " + i.canceledQty + " 접수 " + i.bookedQty;
                if (closedAs.containsKey(q.pickupRequestId)) {
                    if (!closedAs.get(q.pickupRequestId).equals(now)) return "끝난 회수가 바뀜\n" + now;
                    continue;
                }
                int need = i.requestQty - i.canceledQty;   // 모두 철회한 상품은 함께 담은 박스에 남아 있어도 접수 수량에서 뺀다 (DC-271 A)
                int live = h.lines.values().stream().filter(l -> l.pickupRequestItemId == i.pickupRequestItemId && !List.of("PICKUP_FAILED", "INVOICE_CANCELED").contains(h.waybills.get(l.pickupWaybillId).pickupWaybillStatusCd)).mapToInt(l -> l.bookedQty).sum();
                int counted = h.lines.values().stream().filter(l -> l.pickupRequestItemId == i.pickupRequestItemId && l.countedQty != null && !List.of("PICKUP_FAILED", "INVOICE_CANCELED").contains(h.waybills.get(l.pickupWaybillId).pickupWaybillStatusCd)).mapToInt(l -> l.countedQty).sum();
                if (need > 0 && i.bookedQty != live) return "접수 수량이 박스 합과 다름";
                if (need > 0 && live + i.canceledQty > i.requestQty) return "접수가 요청보다 많음";
                if (i.arrivedQty != Math.min(counted, need) || i.excessArrivedQty != Math.max(0, counted - need)) return "도착 수량이 박스 합과 다름";
                if (DONE.contains(q.pickupRequestStatusCd)) {
                    if (q.pickupRequestStatusCd.equals("PICKUP_COMPLETED") && i.arrivedQty + i.notArrivedQty != need) return "완료인데 도착 + 미도착이 요청과 다름";
                    closedAs.put(q.pickupRequestId, now);
                }
            }
            for (Waybill w : h.waybills.values()) {
                boolean allClosed = linesOf(w.pickupWaybillId).stream().allMatch(l -> "CANCELED".equals(h.status(h.items.get(l.pickupRequestItemId).pickupRequestId)));
                if (allClosed && List.of("PICKED_UP", "IN_TRANSIT", "DELIVERED", "LOST").contains(w.pickupWaybillStatusCd) && (w.pickupWaybillManualCheckReasonCd == null || w.manualCheckResolvedAt != null)) return "취소한 회수의 박스가 오는데 예외 처리함에 없음";
            }
            return null;
        }

        private List<Line> linesOf(long box) { return h.lines.values().stream().filter(l -> l.pickupWaybillId == box).toList(); }
        private long pickKey(Map<Long, ?> m) { return new ArrayList<>(m.keySet()).get(r.nextInt(m.size())); }
    }
}
