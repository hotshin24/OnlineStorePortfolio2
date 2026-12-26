package com.shop.settlement;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.settlement.AverageCost.Inbound;
import com.shop.settlement.AverageCost.Opening;
import com.shop.settlement.AverageCost.Result;
import com.shop.settlement.AverageCost.Sale;
import com.shop.settlement.ItemCostMapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 한 달의 품목 월 원가를 처음부터 다시 만들고, 매출 원장의 원가를 채운다. 미마감인 달만 한다. 몇 번을 돌려도 같다.
 * 언제나 창고 수량 = 월말 − 배송 중이다. 맞지 않거나 어디에 셀지 모르는 줄이 있으면 짐작해 넣지 않고 그 품목을 알리며 모두 되돌린다.
 */
@Service
public class ItemCostService {

    /** 배송 중을 찾을 때 거슬러 보는 날수. 이보다 오래 배송 중인 상자는 매일 검증이 찾는다 */
    private static final int TRANSIT_LOOKBACK_DAYS = 180;

    private final ItemCostMapper mapper;
    private final Clock clock;

    public ItemCostService(ItemCostMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    private static final class Item {
        OpeningRow opening;
        final List<Inbound> inbound = new ArrayList<>();
        final List<Sale> sales = new ArrayList<>();
        MoveRow move = new MoveRow();
        int lostQty, refundedQty, transitQty;
    }

    /** @return 만든 행 수 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int prepare(YearMonth month) {
        String ym = ym(month);
        if (mapper.lockOpenClosing(ym) == null) throw state("미마감인 달만 계산할 수 있습니다: " + month);
        LocalDate first = month.atDay(1), next = first.plusMonths(1);
        boolean firstMonth = ym.equals(mapper.findFirstYm());
        List<String> problems = new ArrayList<>();

        Map<Long, Item> items = new TreeMap<>();
        for (OpeningRow o : firstMonth ? mapper.findOpeningBalances(first) : mapper.findPreviousOpenings(ym(month.minusMonths(1)))) item(items, o.skuId).opening = o;
        for (InboundRow i : mapper.findInbounds(first, next)) item(items, i.skuId).inbound.add(new Inbound(i.qty, i.unitCostAmt));
        for (MoveRow m : mapper.findMoves(first, next)) item(items, m.skuId).move = m;
        for (MoveRow l : mapper.findLost(first, next)) item(items, l.skuId).lostQty = l.deltaQty;
        YearMonth opened = YearMonth.parse(mapper.findFirstYm(), java.time.format.DateTimeFormatter.ofPattern("yyyyMM"));
        LocalDate from = first.minusDays(TRANSIT_LOOKBACK_DAYS);
        TransitCount.count(mapper.findTransit(ym, from, next, opened.atDay(1)), mapper.findBoxReturns(from, next), problems).forEach((sku, q) -> item(items, sku).transitQty = q);
        for (MoveRow m : mapper.findMissingRefunds(first, next)) item(items, m.skuId).refundedQty = m.deltaQty;
        for (SaleRow s : mapper.findSales(ym)) {
            boolean earlier = s.originalYm != null && !ym.equals(s.originalYm);   // 같은 달에 판 것이 돌아오면 이번 달 평균이 곧 처음 단가다
            item(items, s.skuId).sales.add(new Sale(s.revenueLedgerId, s.recognizedQty, earlier, s.originalUnitCostAmt));
        }
        List<InboundRow> physical = mapper.findPhysicalBefore(first);
        if (firstMonth) {
            for (Item i : items.values()) if (i.opening != null) i.opening.inTransitQty = i.opening.qty;
            for (InboundRow p : physical) {
                Item i = p.qty == 0 && !items.containsKey(p.skuId) ? null : item(items, p.skuId);
                if (i == null) continue;
                if (i.opening == null) problems.add("SKU " + p.skuId + ": 승인된 처음 값이 없습니다(창고 " + p.qty + "개)");
                else i.opening.inTransitQty -= p.qty;
            }
        } else {
            // 뒤늦게 적힌 지난달 재고는 원가 행이 있어도 빠질 수 있다. 양쪽에만 있는 품목까지 견준다.
            Map<Long, Integer> warehouse = new TreeMap<>();
            for (InboundRow p : physical) if (p.qty != 0) warehouse.put(p.skuId, p.qty);
            items.forEach((sku, it) -> {
                OpeningRow o = it.opening;
                if (o == null) return;
                int expected = o.qty - o.inTransitQty;
                int actual = warehouse.getOrDefault(sku, 0);
                warehouse.remove(sku);
                if (expected != actual)
                    problems.add("SKU " + sku + ": 앞 달 월말에서 배송 중을 뺀 수량 " + expected + "개와 창고 " + actual + "개가 다릅니다");
            });
            warehouse.forEach((sku, qty) -> problems.add("SKU " + sku + ": 앞 달 원가가 없습니다(창고 " + qty + "개)"));
        }

        LocalDateTime now = LocalDateTime.now(clock);
        List<CostRow> rows = new ArrayList<>();
        items.forEach((sku, it) -> {
            OpeningRow o = it.opening;
            int before = o == null ? 0 : o.inTransitQty, sold = it.sales.stream().mapToInt(Sale::qty).sum(), returned = -it.sales.stream().mapToInt(Sale::qty).filter(q -> q < 0).sum();
            int other = before - sold - it.move.deltaQty - it.transitQty;   // 월말 = 창고 + 배송 중이 되게 하는 나머지
            // 나머지로 구한 값이 잘못을 숨기지 않게, 까닭이 있는 범위 안인지 본다
            int extra = other - it.move.definiteQty;
            if (before < 0 || extra < -it.move.backQty || extra > it.move.reshippedQty + it.lostQty + it.refundedQty + returned) {
                problems.add("SKU " + sku + ": 떠난 수, 판 수, 배송 중이 맞지 않습니다(까닭 없는 기타 " + extra + "개, 월초 배송 중 " + before + "개)");
                return;
            }
            Result r;
            try {
                r = AverageCost.calculate(o == null ? new Opening(0, 0L, null, AverageCost.CONFIRMED) : new Opening(o.qty, o.amt, o.unitCostAmt, o.statusCd), it.inbound, it.sales, other);
            } catch (IllegalStateException e) {
                problems.add("SKU " + sku + ": " + e.getMessage());
                return;
            }
            if (it.transitQty > r.closingQty()) {
                problems.add("SKU " + sku + ": 배송 중 " + it.transitQty + "개가 월말 " + r.closingQty() + "개보다 많습니다");
                return;
            }
            CostRow c = new CostRow();
            c.costYm = ym;
            c.skuId = sku;
            c.openingBasisCd = o == null ? "NEW_ITEM" : o.basisCd;
            c.inTransitQty = it.transitQty;
            c.r = r;
            c.calculatedAt = now;
            rows.add(c);
        });
        if (!problems.isEmpty()) throw state("원가를 계산할 수 없는 품목이 " + problems.size() + "건 있습니다. " + String.join(" / ", problems.subList(0, Math.min(5, problems.size()))));

        mapper.deleteMonth(ym);
        for (CostRow c : rows) {
            mapper.insert(c);
            for (AverageCost.SaleCost s : c.r.sales()) {
                LedgerCost l = new LedgerCost();
                l.revenueLedgerId = s.ledgerId();
                l.unitCostAmt = s.unitCost();
                l.costAmt = s.costAmt();
                l.filledAt = now;
                mapper.fillLedger(l);
            }
        }
        return rows.size();
    }

    private static Item item(Map<Long, Item> m, long sku) { return m.computeIfAbsent(sku, k -> new Item()); }

    static String ym(YearMonth m) { return String.format("%04d%02d", m.getYear(), m.getMonthValue()); }

    private static BusinessException state(String m) { return new BusinessException(ErrorCode.SETTLEMENT_STATE, m); }
}
