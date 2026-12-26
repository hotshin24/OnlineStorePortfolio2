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
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy
    private com.shop.claim.service.ReturnRequestService claimRequests;
    @org.springframework.beans.factory.annotation.Autowired private com.shop.promotion.service.DiscountBudgetService budget;
    public FreebieReturnService(FreebieFulfillmentMapper gifts, FreebieReturnMapper mapper, FreebieStockMapper stocks, FreebieStockService ledger, ReturnShippingFeeMapper claims) {
        this.gifts = gifts; this.mapper = mapper; this.stocks = stocks; this.ledger = ledger; this.claims = claims;
    }
    public record Plan(int qty, int normal, int defective, long deduction, Long reviewClaimId) {
        public Plan(int qty, int normal, int defective, long deduction) { this(qty, normal, defective, deduction, null); }
    }
    /** 본품 회수 분실에서 접수 수량 미기재는 미반환 확정이 아니다. 기존 심사 대상으로 보존한다. */
    public Plan planLost(long orderId, List<OrderShipmentItem> items, long itemId, int returned, long claimItemId) {
        long claimId = mapper.claimIdOf(claimItemId);
        Integer intake = mapper.intakeQty(claimId);
        if (Integer.valueOf(0).equals(intake)) return plan(orderId, items, itemId, returned, 0, 0);
        boolean allEnded = items.stream().allMatch(i -> i.orderQty == i.canceledQty + i.returnedQty + (i.orderItemId == itemId ? returned : 0));
        var gift = gifts.findGift(orderId);
        if (!allEnded || gift == null || !"SHIPPED".equals(gift.freebieReservationStatusCd)) return new Plan(0, 0, 0, 0);
        int left = gift.freebieQty - mapper.returnedQty(orderId);
        long notPacked = mapper.pickupReturns(orderId).stream().filter(r -> !"CANCELED".equals(r.pickupStatus))
                .mapToLong(r -> r.notPacked).sum();
        return new Plan(left, 0, 0, Math.multiplyExact(Math.min(left, notPacked), gift.freebieUnitValueAmt), claimId);
    }
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = BusinessException.class)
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
        var pickups = mapper.pickupReturns(orderId);
        long counted = 0, pickupOutstanding = 0;
        boolean hasPickup = false;
        for (var row : pickups) {
            if (row.pickupRequestId == null || "CANCELED".equals(row.pickupStatus)) continue;
            hasPickup = true;
            if (!"PICKUP_COMPLETED".equals(row.pickupStatus)) throw FreebieItemService.invalid("사은품 회수 수량을 먼저 확인하세요.");
            counted += row.arrived - row.normal - row.defective;
            pickupOutstanding += row.qty - row.confirmed - row.normal - row.defective;
        }
        if (hasPickup && ((long) n + d < counted || (long) n + d > counted + left - pickupOutstanding))
            throw FreebieItemService.invalid("사은품 검수 수량은 회수에서 센 미입고 수량과 직접 반송 가능한 나머지 수량 범위여야 합니다.");
        if ((long) n + d > left) throw FreebieItemService.invalid("사은품 반환 수량이 지급 수량을 넘습니다.");
        return new Plan(left, n, d, Math.multiplyExact((long) left - n - d, gift.freebieUnitValueAmt));
    }
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = BusinessException.class)
    public WithdrawalQuote deduct(WithdrawalQuote q, Plan p) {
        if (p.deduction > q.refundAmt()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "사은품 미반환 가액 " + p.deduction + "원이 남은 환불액 " + q.refundAmt()
                + "원을 넘어 부족분 " + (p.deduction - q.refundAmt())
                + "원의 추가 결제가 필요합니다. 현재 추가 결제 접수가 연결되지 않아 반품 확인을 저장할 수 없습니다.");
        return new WithdrawalQuote(q.productRefundAmt(), q.waivedDeliveryFeeDeductedAmt(), q.deliveryFeeRefundedAmt(), q.refundAmt() - p.deduction,
                q.paidAmt(), q.alreadyRefundedAmt(), q.returnShippingFeeDeductedAmt(), q.points(), q.pointShortageDeductedAmt(), q.qty(), p.deduction);
    }
    /** 판매 상품 반품 재고 뒤에 사은품 재고를 처리한다. 주문 잠금으로 같은 최종 반품의 중복 저장을 막는다. */
    public void record(long orderId, long orderItemId, long warehouseId, Plan p, String refundKey, LocalDateTime now) {
        record(orderId, orderItemId, warehouseId, p, refundKey, now, null);
    }
    /** 분실 처리 중인 신청은 승인 수량이 아직 없어도 그 신청 상품에서 직접 찾는다. */
    public void record(long orderId, long orderItemId, long warehouseId, Plan p, String refundKey, LocalDateTime now, Long claimItemId) {
        if (p.qty == 0) return;
        Long claimId = p.reviewClaimId != null ? p.reviewClaimId
                : claimItemId != null ? Long.valueOf(mapper.claimIdOf(claimItemId)) : claims.findLastClaim(orderItemId);
        if (claimId == null || claimId <= 0) throw FreebieItemService.invalid("사은품 반품을 기록할 반품 신청을 찾을 수 없습니다.");
        if (p.reviewClaimId != null) {
            var pending = new FreebieReturnMapper.Returned(); pending.orderId = orderId;
            pending.claimId = p.reviewClaimId; pending.now = now; pending.deduction = p.deduction;
            pending.qty = Math.max(0, p.qty - (mapper.allocatedQty(orderId) - mapper.returnedQty(orderId)));
            if (pending.qty > 0) mapper.insertRequested(pending);
            mapper.advanceClaim(pending); mapper.recordDeduction(pending, refundKey);
            return;
        }
        var gift = gifts.findGift(orderId);
        var rows = mapper.pickupReturns(orderId);
        int normalLeft = p.normal, defectiveLeft = p.defective, pending = 0;
        java.util.List<FreebieReturnMapper.Returned> inbound = new java.util.ArrayList<>();
        for (var source : rows) {
            int open = source.qty - source.confirmed - source.normal - source.defective;
            if (open <= 0) continue;
            int physical = source.pickupRequestId != null && !"CANCELED".equals(source.pickupStatus) ? source.arrived - source.normal - source.defective : open;
            var part = new FreebieReturnMapper.Returned(); part.claimItemId = source.claimItemId; part.orderId = orderId; part.claimId = source.claimId; part.now = now;
            int n = Math.min(normalLeft, physical), d = Math.min(defectiveLeft, physical - n);
            normalLeft -= n; defectiveLeft -= d; pending += open;
            part.normal = source.normal + n; part.defective = source.defective + d;
            if (mapper.finishRequested(part) != 1) throw FreebieItemService.invalid("사은품 접수 수량이 바뀌었습니다.");
            part.normal = n; part.defective = d; inbound.add(part);
            if (claimRequests != null) claimRequests.completeIfDone(source.claimId, now);
        }
        var row = new FreebieReturnMapper.Returned(); row.orderId = orderId; row.claimId = claimId;
        row.qty = p.qty - pending; row.normal = normalLeft; row.defective = defectiveLeft; row.deduction = p.deduction; row.now = now;
        if (row.qty < 0 || (long) row.normal + row.defective > row.qty)
            throw FreebieItemService.invalid("사은품 접수별 검수 수량을 다시 확인하세요.");
        if (row.qty > 0) { mapper.insertReturn(row); inbound.add(row); }
        mapper.advanceClaim(row); mapper.recordDeduction(row, refundKey);
        if (p.normal + p.defective == 0) return;
        if (gift.promotionId != null) budget.restore(gift.promotionId, orderId, orderItemId, p.normal + p.defective,
                Math.multiplyExact(gift.freebieUnitValueAmt, p.normal + p.defective), "ORDER_RETURNED", now);
        if (p.normal > 0) ledger.requireOpen(now.toLocalDate(), "RETURN_INBOUND_NORMAL");
        if (p.defective > 0) ledger.requireOpen(now.toLocalDate(), "RETURN_INBOUND_DEFECTIVE");
        Long stockId = mapper.receivingStock(gift.freebieItemId, warehouseId);
        if (stockId == null) throw FreebieItemService.invalid("반품 도착 창고에 사은품 현재고 행을 먼저 등록하세요.");
        if (stocks.usesShelf(stockId)) throw FreebieItemService.invalid("선반 재고 창고의 사은품 반품은 선반 입고 경로 연결이 필요합니다.");
        var stock = stocks.lockStock(stockId);
        for (var part : inbound) {
            if (part.normal > 0) post(stock, part, part.normal, 0, "RETURN_INBOUND_NORMAL");
            if (part.defective > 0) post(stock, part, 0, part.defective, "RETURN_INBOUND_DEFECTIVE");
        }
    }
    private void post(FreebieStockMapper.Stock stock, FreebieReturnMapper.Returned source, int n, int d, String reason) {
        var row = new FreebieStockMapper.Ledger(); row.freebieStockId = stock.freebieStockId; row.claimItemId = source.claimItemId;
        row.freebieLedgerReasonCd = reason; row.ledgerKeyVal = "FREEBIE:RETURN:" + source.claimItemId + ":" + reason;
        row.businessDt = source.now.toLocalDate(); row.normalDeltaQty = n; row.defectiveDeltaQty = d;
        stock.lastInboundAt = source.now; ledger.post(stock, row, 0);
    }
}
