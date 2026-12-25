package com.shop.inventory.service;

import com.shop.inventory.InventoryPolicy;
import com.shop.inventory.domain.SkuStock;
import com.shop.inventory.mapper.StockMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * 고객 화면 재고 표시 (IM-41 A). 품절 = SKU의 모든 창고 현재고 행 일반 주문 가능 수량 합계가 0 (현재고 행이 없으면 0, 5-3 A, IC-355 B).
 * 남은 수량은 그 합계를 그대로, 임계값 이하일 때만 보여 준다 (5-4 A). 조회 때 계산하고 캐시하지 않는다.
 */
@Service
@Transactional(readOnly = true)
public class StockQueryService {

    public record Availability(int orderableQty, boolean soldOut, Integer remainingQty) {}

    private final StockMapper mapper;
    private final InventoryPolicy props;

    public StockQueryService(StockMapper mapper, InventoryPolicy props) {
        this.mapper = mapper;
        this.props = props;
    }

    /** SKU ID → 재고 표시. 넘긴 모든 SKU가 결과에 있다. */
    public Map<Long, Availability> availability(Collection<Long> skuIds) {
        Map<Long, Availability> out = new HashMap<>();
        if (skuIds.isEmpty()) return out;
        Map<Long, Integer> sum = new HashMap<>();
        for (SkuStock s : mapper.sumOrderable(skuIds)) sum.put(s.skuId, s.orderableQty);
        for (Long id : skuIds) {
            int q = sum.getOrDefault(id, 0);
            out.put(id, new Availability(q, q <= 0, q > 0 && q <= props.lowRemainingDisplayQty() ? q : null));
        }
        return out;
    }

    /** 정상 수량이 늘어난 원장 행 */
    public record Increase(long stockLedgerId, int qty, java.time.LocalDateTime createdAt) {}

    /** 이 사이즈의 정상 수량이 after 뒤에 늘어난 원장, 오래된 것부터. 정정 행과 나중에 정정된 행은 뺀다 (재입고 알림의 근거) */
    /** 원장이 만들어진 때 */
    @Transactional(readOnly = true)
    public java.time.LocalDateTime ledgerCreatedAt(long stockLedgerId) { return mapper.findLedgerCreatedAt(stockLedgerId); }

    public java.util.List<Increase> normalIncreases(long skuId, java.time.LocalDateTime after) { return mapper.findNormalIncreases(skuId, after); }
}
