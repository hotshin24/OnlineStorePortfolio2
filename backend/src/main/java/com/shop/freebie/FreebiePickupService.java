package com.shop.freebie;

import com.shop.common.persistence.Audited;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.service.RefundRequestService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;

/** 주문 잠금을 가진 접수·회수·심사에서만 사용한다. 고객 차감 면제와 택배사 배상을 분리한다. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class FreebiePickupService {
    private final FreebieFulfillmentMapper gifts;
    private final FreebieReturnMapper mapper;
    private final RefundRequestService refunds;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy
    private com.shop.claim.service.ReturnRequestService claims;
    public FreebiePickupService(FreebieFulfillmentMapper gifts, FreebieReturnMapper mapper, RefundRequestService refunds) {
        this.gifts = gifts; this.mapper = mapper; this.refunds = refunds;
    }
    public record Notice(String name, int qty, long unitValueAmt, Integer returnQty, String notice) {}
    @Transactional(readOnly = true)
    public Notice notice(long orderId, long claimId) {
        var gift = gifts.findGift(orderId);
        if (gift == null || !"SHIPPED".equals(gift.freebieReservationStatusCd)) return null;
        return new Notice(gift.displayNm, gift.freebieQty, gift.freebieUnitValueAmt, mapper.intakeQty(claimId),
                "전체 상품 반품 시 사은품을 함께 보내지 않으면 가액을 뺍니다.");
    }
    public void request(long orderId, long claimId, Integer qty, LocalDateTime now) {
        if (qty == null) return;
        var gift = gifts.findGift(orderId);
        int available = gift == null || !"SHIPPED".equals(gift.freebieReservationStatusCd) ? 0 : gift.freebieQty - mapper.allocatedQty(orderId);
        if (qty < 0 || qty > available) throw invalid("함께 보내는 사은품 수량이 남은 지급 수량(" + available + ")을 넘습니다.");
        if (mapper.recordIntake(claimId, qty, now, new Audited() {}) != 1)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 접수 이력이 바뀌었습니다.");
        if (qty == 0) return;
        var row = new FreebieReturnMapper.Returned(); row.orderId = orderId; row.claimId = claimId; row.qty = qty; row.now = now;
        mapper.insertRequested(row);
    }
    /** null이면 택배사 확정분, 양수이면 다른 관리자가 기존 심사에서 승인한 수량. 재고·배상 원장은 건드리지 않는다. */
    public void settle(long claimItemId, Integer reviewedQty, LocalDateTime now) {
        var row = mapper.pickupReturn(claimItemId);
        if (row == null) return;
        int delta = reviewedQty == null ? Math.max(0, row.confirmable - row.confirmed) : reviewedQty;
        if (delta == 0) return;
        if (delta < 0 || delta > row.qty - row.normal - row.defective - row.confirmed - row.notPacked)
            throw invalid("사은품 분실 승인 수량을 확인하세요.");
        var actor = com.shop.common.actor.ActorContext.current();
        if (actor.type() == com.shop.common.actor.ActorType.ADMIN) row.inspectedBy = Long.valueOf(actor.id());
        if (row.inspectedBy == null) throw invalid("분실을 확인한 관리자 기록이 필요합니다.");
        if (mapper.acceptLoss(row, delta, now) != 1) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "사은품 분실 수량이 바뀌었습니다.");
        var gift = gifts.findGift(row.orderId);
        long adjustment = Math.min(mapper.outstandingDeduction(row.orderId), Math.multiplyExact((long) delta, gift.freebieUnitValueAmt));
        String key = "FREEBIE_LOST:" + claimItemId + ":" + (row.confirmed + delta);
        if (adjustment > 0) refunds.createFreebieLossRefund(row.orderId, key, adjustment, now);
        // 차감 전 확정이면 0원 이력, 차감 뒤 확정이면 실제 반환한 금액을 음수로 적어 다음 확정과 대조한다.
        row.now = now; row.deduction = -adjustment;
        mapper.advanceClaim(row);
        mapper.recordDeduction(row, key);
        if (claims != null) claims.completeIfDone(row.claimId, now);
    }
    private static BusinessException invalid(String message) { return new BusinessException(ErrorCode.INVALID_REQUEST, message); }
}
