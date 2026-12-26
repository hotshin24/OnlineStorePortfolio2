package com.shop.payment.point;

import com.shop.payment.mapper.PurchasePointMapper;
import com.shop.payment.mapper.PurchasePointMapper.Earn;
import com.shop.payment.point.PointLedgerService.Accrual;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * 구매 적립 (주문 6-8 A, 7-5 A, 결제 12-3 A). 금액은 주문할 때 주문 상품에 정해 둔 적립 예정 금액이다.
 * <ul>
 *   <li>결제가 끝나면 주문 상품마다 예정. 아직 쓸 수 없다. 회원에 연결된 비회원 주문은 적립하지 않는다 (OC-89 A).</li>
 *   <li>확정 전에 일부가 취소·반품되면 남은 수량의 금액으로 예정을 바꾼다. 모두 끝나면 취소한다.</li>
 *   <li>구매가 확정되면 쓸 수 있다.</li>
 *   <li>확정 뒤에 반품되면 그만큼 거둔다. 이미 써서 모자라면 도착한 반품의 환불에서 뺀다. 받지 못한 상품과 회수 중 분실은 고객 탓이 아니라 환불에서 빼지 않는다.</li>
 * </ul>
 * 적립을 켜지 않은 때에 결제한 주문에는 원장 행이 없고, 그 주문은 뒤에서도 아무 일도 하지 않는다.
 * 원장은 회원을 배타로 잡는다. 부르는 쪽은 재고와 알림보다 앞에서 부른다.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class PurchasePoints {

    private final PurchasePointMapper mapper;
    private final PointLedgerService points;
    private final Clock clock;
    private final boolean enabled;

    /** @param enabled 구매 적립. 고객 화면과 검증이 갖춰질 때까지 꺼 둔다 */
    public PurchasePoints(PurchasePointMapper mapper, PointLedgerService points, Clock clock, @Value("${shop.order.point-earn-enabled:false}") boolean enabled) {
        this.mapper = mapper;
        this.points = points;
        this.clock = clock;
        this.enabled = enabled;
    }

    /** 결제가 끝난 주문. 회원을 배타로 잡은 뒤, 재고보다 앞에서 */
    public void paid(long orderId) {
        if (!enabled) return;
        for (Earn e : mapper.findByOrder(orderId)) {
            long amt = e.keep(e.endedQty);
            if (amt == 0 || e.memberId == null || "Y".equals(e.guestOrderYn) || e.ledgerId != null) continue;
            points.schedule(new Accrual(e.memberId, "ACCRUAL:PURCHASE:" + e.orderItemId, "PURCHASE", "PURCHASE", amt, "구매 적립", orderId, e.orderItemId, null, null));
        }
    }

    /** 구매가 확정된 주문 상품. 회원에 이어 원장을 잡으므로 알림을 넣기 전에 부른다 */
    public void confirmed(Collection<Long> orderItemIds) {
        if (orderItemIds.isEmpty()) return;
        List<Earn> es = mapper.findByItems(orderItemIds).stream().filter(e -> e.ledgerId != null).toList();
        if (es.isEmpty()) return;
        points.lockMembers(Collections.singletonList(es.getFirst().memberId));
        LocalDate until = expires(LocalDate.now(clock));
        for (Earn e : es) points.confirm(e.ledgerId, until);
    }

    /** 유효기한: 확정한 날부터 1년이 되는 달의 말일. 확정할 때 저장하고 뒤에 정책이 바뀌어도 그대로다 (PYC-245 A) */
    static LocalDate expires(LocalDate confirmedOn) { return confirmedOn.plusYears(1).with(TemporalAdjusters.lastDayOfMonth()); }

    /**
     * 이 수량이 반품으로 도착하면 환불에서 뺄 금액: 거두지 못할 금액 가운데 도착한 반품의 몫. 함께 되돌리는 적립금도 거둘 수 있는 것으로 본다. 아무것도 바꾸지 않는다.
     * 받지 못한 상품과 회수 중 분실의 몫은 앞에서 환불에서 빼지 않기로 했으므로 여기에 얹지 않는다 (D23-65). 그 몫은 다른 적립금에서만 거두고, 있는 적립금은 도착한 반품의 몫부터 채운다.
     *
     * @param counted 이번 수량이 취소·반품 수량에 이미 더해졌음
     */
    public long shortage(long orderItemId, int qty, boolean counted, long restoring) {
        Earn e = mapper.findByItems(List.of(orderItemId)).getFirst();
        if (!"CONFIRMED".equals(e.ledgerStatusCd)) return 0;
        int before = counted ? e.endedQty - qty : e.endedQty;
        long deducted = mapper.sumDeducted(orderItemId);
        long shortage = points.previewClawbackTo(e.ledgerId, e.due(before + qty), deducted, restoring).shortageAmt();
        if (shortage == 0 || e.exemptQty == 0) return shortage;
        PointLedgerService.Clawback old = points.previewClawbackTo(e.ledgerId, e.due(before), deducted, 0);
        long exempt = Math.min(old.takenAmt() + old.shortageAmt(), e.expectedAmt - e.keep(e.exemptQty));   // 이번 반품 전부터 남아 있던 것 가운데 고객 탓이 아닌 몫
        return Math.max(0, shortage - exempt);
    }

    /** 취소·반품으로 수량이 끝났다. 수량이 이미 더해진 뒤에 부른다. @param cause 환불 요청 키처럼 이번 일을 가리키는 값. 같은 값으로 다시 오면 한 번만 거둔다 @return 거두지 못한 금액 */
    public long ended(long orderItemId, int qty, String cause, Long refundRequestId) {
        Earn e = mapper.findByItems(List.of(orderItemId)).getFirst();
        if (e.ledgerId == null) return 0;
        points.lockMembers(Collections.singletonList(e.memberId));
        if ("SCHEDULED".equals(points.statusOf(e.ledgerId))) {
            points.replaceScheduled(e.ledgerId, "ACCRUAL:PURCHASE:" + orderItemId + ":LEFT:" + (e.orderQty - e.endedQty), e.keep(e.endedQty));
            return 0;
        }
        // 이번 환불의 차감 이력은 호출자가 회수 직후 같은 트랜잭션에 남긴다.
        return points.clawbackTo(e.ledgerId, cause, e.due(e.endedQty),
                mapper.sumDeducted(orderItemId), null, refundRequestId).shortageAmt();
    }

    /** 주문 전체 취소. 구매 확정 전에만 있는 일이라 예정만 취소한다 */
    public void canceled(long orderId, String cause) {
        for (Earn e : mapper.findByOrder(orderId)) if (e.ledgerId != null) {
            if (e.endedQty != e.orderQty) throw new IllegalStateException("아직 끝나지 않은 주문 상품: " + e.orderItemId);
            points.lockMembers(Collections.singletonList(e.memberId));
            points.cancelScheduled(e.ledgerId);
        }
    }
}
