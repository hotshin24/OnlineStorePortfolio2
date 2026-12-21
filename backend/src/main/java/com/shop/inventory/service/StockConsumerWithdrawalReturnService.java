package com.shop.inventory.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.AdjustStockRow;
import com.shop.inventory.domain.LedgerRow;
import com.shop.inventory.mapper.StockMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 1차 고객 철회 반품의 재고 입고 (재고 IC-544 A, 주문 OC-371 A, 구현 IM-391 A). 호출자(관리자 반품 확인) 트랜잭션 안에서 부른다.
 * <ul>
 *   <li>넣을 현재고: 그 주문 상품을 내보낸 출고의 창고, 같은 SKU 행. 행이 없으면 409(현재고는 재고 쪽에서 만든다).</li>
 *   <li>원장 사유 CONSUMER_WITHDRAWAL_RETURN, 정상·불량 +, 처리 칸 출고 SHIPMENT_ID,
 *       키 WITHDRAW_RETURN:{주문 상품 ID}:{순번}:{현재고 ID}.</li>
 * </ul>
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class StockConsumerWithdrawalReturnService {

    private final StockMapper mapper;

    public StockConsumerWithdrawalReturnService(StockMapper mapper) {
        this.mapper = mapper;
    }

    /** 이번 반품 확인 순번 (앞 반품 원장 수 + 1). 호출자가 주문 상품 상세를 잠근 뒤 부른다 */
    public int nextSeq(long orderItemId) {
        return mapper.countWithdrawalReturns(orderItemId) + 1;
    }

    /** 원장 ID를 돌려준다 */
    public long returnWithdrawal(long orderItemId, int seq, long skuId, long warehouseId, long shipmentId,
                                 int normalQty, int defectiveQty, String note, LocalDateTime now) {
        Long stockId = mapper.findStockId(skuId, warehouseId);
        if (stockId == null)
            throw new BusinessException(ErrorCode.WITHDRAWAL_STOCK_ROW_MISSING, "창고 " + warehouseId + "에 SKU " + skuId + " 현재고 행이 없습니다.");
        mapper.lockStocks(List.of(stockId));
        AdjustStockRow s = new AdjustStockRow();
        s.stockId = stockId;
        s.normalDelta = normalQty;
        s.defectiveDelta = defectiveQty;
        s.now = now;
        mapper.addReturnedStock(s);
        LedgerRow r = new LedgerRow();
        r.stockId = stockId;
        r.stockLedgerReasonCd = "CONSUMER_WITHDRAWAL_RETURN";
        r.ledgerKeyVal = "WITHDRAW_RETURN:" + orderItemId + ":" + seq + ":" + stockId;
        r.businessDt = now.toLocalDate();
        r.normalDeltaQty = normalQty;
        r.defectiveDeltaQty = defectiveQty;
        r.shipmentId = shipmentId;
        r.reasonNoteCn = note;
        mapper.insertLedger(r);
        return r.stockLedgerId;
    }
}
