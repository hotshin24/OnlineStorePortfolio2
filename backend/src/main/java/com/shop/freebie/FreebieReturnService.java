package com.shop.freebie;

import com.shop.claim.mapper.ReturnShippingFeeMapper;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.payment.service.RefundRequestService.WithdrawalQuote;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class FreebieReturnService {
    private final FreebieFulfillmentMapper gifts;
    private final FreebieReturnMapper mapper;
    private final FreebieStockMapper stocks;
    private final FreebieStockService ledger;
    private final ReturnShippingFeeMapper claims;
    @org.springframework.beans.factory.annotation.Autowired private com.shop.promotion.service.DiscountBudgetService budget;
    public FreebieReturnService(FreebieFulfillmentMapper gifts, FreebieReturnMapper mapper, FreebieStockMapper stocks, FreebieStockService ledger, ReturnShippingFeeMapper claims) {
        this.gifts = gifts; this.mapper = mapper; this.stocks = stocks; this.ledger = ledger; this.claims = claims;
    }
    public record Plan(int qty, int normal, int defective, long deduction) {}
    public Plan plan(long orderId, List<OrderShipmentItem> items, long itemId, int returned, Integer normal, Integer defective) {
        int n = normal == null ? 0 : normal, d = defective == null ? 0 : defective;
        if (n < 0 || d < 0) throw FreebieItemService.invalid("사은품 반품 수량은 음수일 수 없습니다.");
        boolean allEnded = items.stream().allMatch(i -> i.orderQty == i.canceledQty + i.returnedQty + (i.orderItemId == itemId ? returned : 0));
        var gift = gifts.findGift(orderId);
        if (!allEnded || gift == null || !"SHIPPED".equals(gift.freebieReservationStatusCd)) {
            if (n != 0 || d != 0) throw FreebieItemService.invalid("사은품은 발송된 주문의 전체 상품 반품 때 함께 확인하세요.");
            return new Plan(0, 0, 0, 0);
        }
        int left = gift.freebieQty - mapper.returnedQty(orderId);
        if ((long) n + d > left) throw FreebieItemService.invalid("사은품 반환 수량이 지급 수량을 넘습니다.");
        return new Plan(left, n, d, Math.multiplyExact((long) left - n - d, gift.freebieUnitValueAmt));
    }
    public WithdrawalQuote deduct(WithdrawalQuote q, Plan p) {
        if (p.deduction > q.refundAmt()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "사은품 미반환 가액 " + p.deduction + "원이 남은 환불액 " + q.refundAmt()
                + "원을 넘어 부족분 " + (p.deduction - q.refundAmt())
                + "원의 추가 결제가 필요합니다. 현재 추가 결제 접수가 연결되지 않아 반품 확인을 저장할 수 없습니다.");
        return new WithdrawalQuote(q.productRefundAmt(), q.waivedDeliveryFeeDeductedAmt(), q.deliveryFeeRefundedAmt(), q.refundAmt() - p.deduction,
                q.paidAmt(), q.alreadyRefundedAmt(), q.returnShippingFeeDeductedAmt(), q.points(), q.pointShortageDeductedAmt(), q.qty(), p.deduction);
    }
    /** 판매 상품 반품 재고 뒤에 사은품 재고를 처리한다. 주문 잠금으로 같은 최종 반품의 중복 저장을 막는다. */
    public void record(long orderId, long orderItemId, long warehouseId, Plan p, String refundKey, LocalDateTime now) {
        if (p.qty == 0) return;
        var gift = gifts.findGift(orderId);
        var row = new FreebieReturnMapper.Returned(); row.orderId = orderId; row.claimId = claims.findLastClaim(orderItemId);
        row.qty = p.qty; row.normal = p.normal; row.defective = p.defective; row.deduction = p.deduction; row.now = now;
        mapper.insertReturn(row); mapper.recordDeduction(row, refundKey);
        if (p.normal + p.defective == 0) return;
        if (gift.promotionId != null) budget.restore(gift.promotionId, orderId, orderItemId, p.normal + p.defective,
                Math.multiplyExact(gift.freebieUnitValueAmt, p.normal + p.defective), "ORDER_RETURNED", now);
        if (p.normal > 0) ledger.requireOpen(now.toLocalDate(), "RETURN_INBOUND_NORMAL");
        if (p.defective > 0) ledger.requireOpen(now.toLocalDate(), "RETURN_INBOUND_DEFECTIVE");
        Long stockId = mapper.receivingStock(gift.freebieItemId, warehouseId);
        if (stockId == null) throw FreebieItemService.invalid("반품 도착 창고에 사은품 현재고 행을 먼저 등록하세요.");
        if (stocks.usesShelf(stockId)) throw FreebieItemService.invalid("선반 재고 창고의 사은품 반품은 선반 입고 경로 연결이 필요합니다.");
        var stock = stocks.lockStock(stockId);
        if (p.normal > 0) post(stock, row, p.normal, 0, "RETURN_INBOUND_NORMAL");
        if (p.defective > 0) post(stock, row, 0, p.defective, "RETURN_INBOUND_DEFECTIVE");
    }
    private void post(FreebieStockMapper.Stock stock, FreebieReturnMapper.Returned source, int n, int d, String reason) {
        var row = new FreebieStockMapper.Ledger(); row.freebieStockId = stock.freebieStockId; row.claimItemId = source.claimItemId;
        row.freebieLedgerReasonCd = reason; row.ledgerKeyVal = "FREEBIE:RETURN:" + source.claimItemId + ":" + reason;
        row.businessDt = source.now.toLocalDate(); row.normalDeltaQty = n; row.defectiveDeltaQty = d;
        stock.lastInboundAt = source.now; ledger.post(stock, row, 0);
    }
}
