package com.shop.inventory.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.CommitmentPlace;
import com.shop.inventory.domain.LedgerRow;
import com.shop.inventory.domain.ShipmentStockChange;
import com.shop.inventory.mapper.StockMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 배송 출발 트랜잭션의 재고 출고 차감 (IM-68 A). 배송 모듈이 자기 트랜잭션 안에서 부른다(MANDATORY, IM-39 A와 같음).
 * <ul>
 *   <li>확보: 할당 상태 확보의 출고 수량을 늘리고, 남은 확보가 0이면 종결 (1-5 A, CK_INV_STOCK_COMMITMENT_SHIPPED_ALLOCATED).</li>
 *   <li>현재고: 정상·할당을 같이 줄이고 마지막 출고 일시·재고 수량 변경 일시를 고친다(IC-1 A, IC-24 A). 행은 ID 오름차순으로 잠근다(4-12 A).</li>
 *   <li>원장: (출고 요청, 현재고)마다 판매 출고(주문)·재발송 출고(출고 누락 재발송) 1행, 키 {사유}:{출고 ID}:{출고 요청 ID}:{현재고 ID} (2-5 A, IC-102 A, IC-106 A).</li>
 *   <li>월 마감 확인은 월 마감 테이블이 2차(1차-9 B)라 하지 않는다 [APP: 월 마감을 만들 때 원장 업무 일자의 달이 마감 전인지 FOR SHARE로 확인].</li>
 * </ul>
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class StockShipmentService {

    /**
     * 출고할 줄: 출고 요청, 출고 요청 상품, 주문 상품, SKU, 수량, 원장 사유.
     * 원장 사유가 판매 출고(주문 원인)면 확보를 주문 상품으로, 재발송 출고면 출고 요청 상품으로 찾는다 (IC-169 A, 4-9 A, IC-152 A).
     */
    public record ShipLine(long shipmentRequestId, long shipmentRequestItemId, Long orderItemId, long skuId, int qty, String ledgerReasonCd) {
        boolean byRequestItem() {
            return !"SALES_SHIPMENT".equals(ledgerReasonCd);
        }

        String placeKey() {
            return byRequestItem() ? "R" + shipmentRequestItemId : "O" + orderItemId;
        }

        String label() {
            return byRequestItem() ? "출고 요청 상품 " + shipmentRequestItemId : "주문 상품 " + orderItemId;
        }
    }

    private final StockMapper mapper;

    public StockShipmentService(StockMapper mapper) {
        this.mapper = mapper;
    }

    /** 주문 상품별 진행 중 확보의 현재고·창고 (잠그지 않음). 확보가 없는 주문 상품은 빠진다 */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public Map<Long, CommitmentPlace> places(Collection<Long> orderItemIds) {
        Map<Long, CommitmentPlace> out = new LinkedHashMap<>();
        if (orderItemIds.isEmpty()) return out;
        for (CommitmentPlace p : mapper.findPlaces(orderItemIds)) out.put(p.orderItemId, p);
        return out;
    }

    /** 줄마다 진행 중 확보 (키 = ShipLine.placeKey) */
    private Map<String, CommitmentPlace> placesOf(List<ShipLine> lines) {
        Map<String, CommitmentPlace> out = new LinkedHashMap<>();
        List<Long> orderItems = lines.stream().filter(l -> !l.byRequestItem()).map(ShipLine::orderItemId).distinct().toList();
        List<Long> requestItems = lines.stream().filter(ShipLine::byRequestItem).map(ShipLine::shipmentRequestItemId).distinct().toList();
        if (!orderItems.isEmpty()) for (CommitmentPlace p : mapper.findPlaces(orderItems)) out.put("O" + p.orderItemId, p);
        if (!requestItems.isEmpty()) for (CommitmentPlace p : mapper.findPlacesByRequestItems(requestItems)) out.put("R" + p.shipmentRequestItemId, p);
        return out;
    }

    /**
     * 출발 전 확인 (DC-76 B): 확보가 할당이고, 현재고의 창고가 출고 창고, SKU가 요청 상품 SKU와 같고, 남은 확보가 수량 이상인지.
     * 맞지 않으면 이유 문장, 맞으면 null. 예외를 던지지 않아 호출자가 출고를 예외 수동 처리로 표시하고 커밋할 수 있다.
     */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public String mismatch(long warehouseId, List<ShipLine> lines) {
        Map<String, CommitmentPlace> places = placesOf(lines);
        Map<String, Integer> need = new TreeMap<>();
        for (ShipLine l : lines) need.merge(l.placeKey(), l.qty(), Integer::sum);
        for (ShipLine l : lines) {
            CommitmentPlace p = places.get(l.placeKey());
            if (p == null) return l.label() + "의 진행 중 재고 확보가 없습니다.";
            if (!"ALLOCATED".equals(p.stockCommitmentStatusCd)) return l.label() + "의 확보 상태가 " + p.stockCommitmentStatusCd + "입니다.";
            if (p.warehouseId != warehouseId) return l.label() + "의 확보 창고가 출고 창고와 다릅니다.";
            if (p.skuId != l.skuId()) return l.label() + "의 확보 SKU가 요청 상품 SKU와 다릅니다.";
            if (p.remainingCommittedQty < need.get(l.placeKey())) return l.label() + "의 남은 확보 수량이 출고 수량보다 적습니다.";
        }
        return null;
    }

    /**
     * 출고 차감. 돌려주는 값은 출고 요청 상품 ID → 출고 수량을 줄인 확보 ID (배송이 운송장 상품에 남김, DC-75 A).
     * 원장 키는 {원장 사유}:{출고 ID}:{출고 요청 ID}:{현재고 ID} (IC-106 A): 판매 출고·재발송 출고가 한 박스에 있어도 요청마다 행이 갈린다.
     */
    public Map<Long, Long> ship(long shipmentId, long warehouseId, List<ShipLine> lines, LocalDateTime now) {
        String bad = mismatch(warehouseId, lines);
        if (bad != null) throw new BusinessException(ErrorCode.COMMITMENT_MISMATCH, bad);
        Map<String, CommitmentPlace> places = placesOf(lines);
        mapper.lockStocks(new TreeSet<>(places.values().stream().map(p -> p.stockId).toList()));

        Map<Long, Integer> qtyByCommitment = new TreeMap<>();
        Map<Long, Integer> qtyByStock = new TreeMap<>();
        Map<String, LedgerRow> ledger = new LinkedHashMap<>();
        Map<Long, Long> out = new LinkedHashMap<>();
        for (ShipLine l : lines) {
            CommitmentPlace p = places.get(l.placeKey());
            qtyByCommitment.merge(p.stockCommitmentId, l.qty(), Integer::sum);
            qtyByStock.merge(p.stockId, l.qty(), Integer::sum);
            String key = l.ledgerReasonCd() + ":" + shipmentId + ":" + l.shipmentRequestId() + ":" + p.stockId;
            LedgerRow r = ledger.computeIfAbsent(key, k -> {
                LedgerRow x = new LedgerRow();
                x.stockId = p.stockId;
                x.stockLedgerReasonCd = l.ledgerReasonCd();
                x.ledgerKeyVal = k;
                x.businessDt = now.toLocalDate();
                x.shipmentId = shipmentId;
                x.shipmentRequestId = l.shipmentRequestId();
                return x;
            });
            r.normalDeltaQty -= l.qty();
            out.put(l.shipmentRequestItemId(), p.stockCommitmentId);
        }
        qtyByCommitment.forEach((id, q) -> {
            if (mapper.shipCommitment(new ShipmentStockChange(id, q, now)) == 0)
                throw new BusinessException(ErrorCode.COMMITMENT_CHANGED, "확보 " + id + "이 다른 처리에서 바뀌었습니다.");
        });
        qtyByStock.forEach((id, q) -> mapper.shipStock(new ShipmentStockChange(id, q, now)));
        List<LedgerRow> rows = new ArrayList<>(ledger.values());
        rows.sort((a, b) -> Long.compare(a.stockId, b.stockId));
        for (LedgerRow r : rows) mapper.insertLedger(r);
        return out;
    }
}
