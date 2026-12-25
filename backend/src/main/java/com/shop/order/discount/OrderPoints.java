package com.shop.order.discount;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.point.PointLedgerService;
import com.shop.payment.point.PointLedgerService.Used;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;

/**
 * 주문에서 쓰는 적립금 (선행 15, 주문 1-4 A, 6-4 A, OC-26 A). 원장은 {@link PointLedgerService}만 바꾸고 여기서는 주문의 때에 맞춰 부른다:
 * 주문 생성에서 예약, 결제 승인에서 확정, 만료에서 풀기. 취소·결품·반품의 되돌림은 환불 요청이 만들어질 때 같은 트랜잭션에서 한다(RefundRequestService).
 * <p>
 * 원장을 바꾸는 처리는 회원 행을 배타로 잡는다. 그래서 결제 승인, 만료, 취소, 결품, 반품은 재고보다 앞에서 회원을 공유가 아니라 배타로 잠근다({@link #lockMembers}).
 * 공유로 잡은 뒤 배타로 올리면 같은 회원의 두 처리가 서로를 기다린다 (28번과 정한 규칙).
 */
@Component
public class OrderPoints {

    private final PointLedgerService ledger;
    private final boolean enabled;

    /** @param enabled 적립금 쓰기. 검증과 화면이 끝날 때까지 꺼 둔다 */
    public OrderPoints(PointLedgerService ledger, @Value("${shop.order.point-use-enabled:false}") boolean enabled) {
        this.ledger = ledger;
        this.enabled = enabled;
    }

    public boolean enabled() { return enabled; }

    /** 재고보다 앞에서, 회원을 공유로 잡는 어떤 자리보다도 앞에서 부른다. 비회원(null)은 건너뛴다 */
    public void lockMembers(Collection<Long> memberIds) { ledger.lockMembers(memberIds); }
    public void lockMember(Long memberId) { ledger.lockMembers(Collections.singletonList(memberId)); }

    /** 요청한 사용 금액을 확인한다. 꺼져 있으면 0원만 받는다 */
    long requested(Long amt) {
        if (amt == null || amt == 0) return 0;
        if (!enabled) throw new BusinessException(ErrorCode.POINT_USE_DISABLED, "지금은 적립금을 쓸 수 없습니다.");
        if (amt < 0) throw new BusinessException(ErrorCode.INVALID_REQUEST, "적립금은 0원 이상입니다.");
        return amt;
    }

    /**
     * 쓸 금액을 주문 상품에 나눈다. 상품 금액의 비율로 나누고 남는 원은 금액이 큰 상품에 더한다(6-4 A, 6-5 A). 배송비에는 쓰지 않는다.
     *
     * @param before 할인까지 뺀, 적립금을 쓰기 전의 상품 결제 금액
     */
    public long[] share(Long amt, long[] saleAmts, long[] before) {
        long use = requested(amt), room = Arrays.stream(before).sum();
        if (use > room) throw new BusinessException(ErrorCode.POINT_USE_LIMIT, String.format("적립금은 상품 금액 %,d원까지 쓸 수 있습니다.", room), Map.of("maxPointAmt", room));
        return Allocation.allocate(use, saleAmts, before);
    }

    /** 지금 이 주문에서 가장 많이 쓸 수 있는 금액: 잔액, 할인 뒤 상품 금액, 최소 결제 금액을 남기는 금액 가운데 작은 것. 꺼져 있으면 0 */
    public long max(long memberId, long itemsAfterDiscount, long paymentBeforePoint, long minPayment) {
        if (!enabled) return 0;
        return Math.max(0, Math.min(ledger.balance(memberId), Math.min(itemsAfterDiscount, paymentBeforePoint - minPayment)));
    }

    /** 구매 적립분과 기타분을 상품마다 나눈 것. 합은 share와 같다 */
    public record Split(long[] purchase, long[] other) {}

    /** 주문 행을 넣은 뒤, 재고보다 앞에서 잡아 둔다. 모자라면 POINT_NOT_ENOUGH로 주문 전체가 되돌아간다 */
    public Split reserve(long memberId, long orderId, long[] shares) {
        long use = Arrays.stream(shares).sum();
        long[] purchase = new long[shares.length], other = new long[shares.length];
        if (use == 0) return new Split(purchase, other);
        Used u = ledger.reserveUse(memberId, orderId, use);
        if (u.purchaseAmt() + u.otherAmt() != use) throw new IllegalStateException("뺀 적립금의 합이 다르다: 주문 " + orderId);
        purchase = Allocation.allocate(u.purchaseAmt(), shares, shares);
        for (int i = 0; i < shares.length; i++) other[i] = shares[i] - purchase[i];
        return new Split(purchase, other);
    }

    public void paid(long orderId) { ledger.confirmUse(orderId); }

    public void expired(long orderId) { ledger.releaseUse(orderId); }
}
