package com.shop.payment.service;

import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.PaymentPolicy;
import com.shop.payment.domain.FailureCount;
import com.shop.payment.domain.PaymentRow;
import com.shop.payment.mapper.PaymentMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 반복 실패 제한 (결제 9-2 A, 구현 IM-873 A~IM-876 A). 최근 PAYMENT_FAIL_WINDOW 안의 실패가 기준 이상인 동안만 막고, 시간이 지나면 저절로 풀린다.
 * <ul>
 *   <li>세는 실패: 카드사·PG 거절, 본인 인증 실패, 저장 카드 사용 불가, 금액 불일치. 기준: 회원·카드 PAYMENT_FAIL_LIMIT, IP PAYMENT_FAILURE_IP_LIMIT.</li>
 *   <li>결제 시작과 승인 요청 직전에 본다. 시작만 보면 결제 여러 건을 미리 열어 두고 한꺼번에 승인을 보낼 수 있다.</li>
 *   <li>승인 직전에는 회원·카드마다 이름 잠금으로 줄을 세우고 결과를 기다리는 승인도 함께 센다. 남은 횟수보다 많은 승인이 PG로 나가지 않는다.
 *       이때는 결제를 실패로 만들지 않고 429로 돌려보내, 앞 승인이 끝난 뒤 같은 결제로 다시 요청할 수 있다.</li>
 * </ul>
 */
@Component
public class PaymentFailureGuard {

    /** 카드가 기준을 넘었는지 */
    enum Verdict { PASS, CARD_BLOCKED }

    private final PaymentMapper mapper;
    private final PaymentPolicy props;
    private final NamedLock locks;

    public PaymentFailureGuard(PaymentMapper mapper, PaymentPolicy props, NamedLock locks) {
        this.mapper = mapper;
        this.props = props;
        this.locks = locks;
    }

    /** 결제 시작: 회원·IP */
    void checkStart(long memberId, String ip, LocalDateTime now) {
        LocalDateTime since = now.minus(props.failWindow());
        if (mapper.countMemberFailures(memberId, since).failed >= props.failLimit()) throw limited();
        checkIp(ip, since);
    }

    /** 승인 요청 트랜잭션 맨 앞 (주문·결제 행을 잠그기 전): 같은 회원·카드의 승인 요청을 한 줄로 세운다 */
    void lockForClaim(Long memberId, String card) {
        List<String> names = new ArrayList<>();
        if (memberId != null) names.add("PAY_FAIL_MEMBER:" + memberId);
        if (card != null) names.add("PAY_FAIL_CARD:" + card);
        if (!names.isEmpty()) locks.lock(names);
    }

    /** 승인 요청 직전. 회원·IP가 기준을 넘었거나 결과를 기다리는 승인까지 세면 넘으면 429, 카드가 넘었으면 CARD_BLOCKED */
    Verdict checkClaim(PaymentRow p, String card, LocalDateTime now) {
        LocalDateTime since = now.minus(props.failWindow());
        int limit = props.failLimit();
        if (card != null && mapper.countCardFailures(card, since).failed >= limit) return Verdict.CARD_BLOCKED;
        if (p.memberId != null) check(mapper.countMemberFailures(p.memberId, since), limit);
        if (card != null) check(mapper.countCardFailures(card, since), limit);
        checkIp(p.paymentRequestIp, since);
        return Verdict.PASS;
    }

    private static void check(FailureCount c, int limit) {
        if (c.failed >= limit) throw limited();
        if (c.failed + c.inFlight >= limit)
            throw new BusinessException(ErrorCode.PAYMENT_FAIL_LIMIT_EXCEEDED, "먼저 요청한 결제의 결과를 기다리고 있습니다. 잠시 뒤 다시 시도하세요.");
    }

    private void checkIp(String ip, LocalDateTime since) {
        if (ip != null && mapper.countIpFailures(ip, since) >= props.failIpLimit()) throw limited();
    }

    private static BusinessException limited() {
        return new BusinessException(ErrorCode.PAYMENT_FAIL_LIMIT_EXCEEDED, "결제 실패가 여러 번 있어 잠시 결제할 수 없습니다. 시간이 지난 뒤 다시 시도하세요.");
    }
}
