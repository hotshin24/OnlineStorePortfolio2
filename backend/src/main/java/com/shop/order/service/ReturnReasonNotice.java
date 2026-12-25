package com.shop.order.service;

import com.shop.claim.service.ReturnRequestService.Decision;
import com.shop.claim.service.ReturnRequestService.ReasonChange;
import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.payment.service.RefundRequestService.WithdrawalQuote;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 관리자가 반품 사유를 고객의 신청과 다르게 확정했을 때의 안내 CLM_REASON_CHANGED (클레임 대기-53 A, NS-126 A).
 * 바꾼 사유, 판단 근거, 환불 예정 금액과 뺀 내역, 이의를 내는 방법을 알린다. 이의가 있어도 환불은 그대로 진행된다.
 * 반품을 확인하는 트랜잭션 안에서 요청하므로 확인이 되돌아가면 안내도 나가지 않는다. 관리자가 적은 바꾼 까닭과 검수 증빙이 그대로 고객에게 간다.
 */
@Component
class ReturnReasonNotice {

    private final NotificationService notifications;
    private final CodeCache codes;
    private final boolean enabled;

    /** @param enabled 관리자가 적은 글이 고객에게 그대로 가므로, 그렇다고 알려 주는 관리자 화면이 오를 때까지 꺼 둔다 */
    ReturnReasonNotice(NotificationService notifications, CodeCache codes, @org.springframework.beans.factory.annotation.Value("${shop.claim.reason-change-notice-enabled:false}") boolean enabled) {
        this.enabled = enabled;
        this.notifications = notifications;
        this.codes = codes;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void request(OrderShipmentOrder o, long orderItemId, int seq, ReasonChange change, Decision d, WithdrawalQuote q) {
        if (!enabled) return;
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("주문번호", o.orderNo);
        vars.put("신청사유", change.requestedReasonCds().stream().map(this::name).collect(Collectors.joining(", ")));
        vars.put("확정사유", name(d.reasonCd()));
        vars.put("판단근거", oneLine(d.changeDesc()) + " (확인한 자료: " + oneLine(d.evidenceDesc()) + ")");
        vars.put("환불금액", won(q.refundAmt()) + (q.points().total() > 0 ? "원과 적립금 " + won(q.points().total()) : ""));
        vars.put("차감내역", deductions(q));
        notifications.request(NotificationType.CLM_REASON_CHANGED, Recipient.member(o.memberId), NotificationType.CLM_REASON_CHANGED.name() + ":" + orderItemId + ":" + seq, "CLM_CLAIM", change.claimId(), vars);
    }

    static String deductions(WithdrawalQuote q) {
        List<String> out = new ArrayList<>();
        if (q.returnShippingFeeDeductedAmt() > 0) out.add("반품 배송비 " + won(q.returnShippingFeeDeductedAmt()) + "원");
        if (q.waivedDeliveryFeeDeductedAmt() > 0) out.add("무료로 받은 처음 배송비 " + won(q.waivedDeliveryFeeDeductedAmt()) + "원");
        if (q.pointShortageDeductedAmt() > 0) out.add("이미 쓴 구매 적립금 " + won(q.pointShortageDeductedAmt()) + "원");
        return out.isEmpty() ? "없음" : String.join(", ", out);
    }

    private String name(String reasonCd) {
        CodeRows.Value v = codes.find("CLAIM_REASON", reasonCd);
        return v == null ? reasonCd : v.codeNm;
    }

    private static String oneLine(String s) { return s == null ? "" : s.strip().replaceAll("\\s+", " "); }

    private static String won(long amt) { return String.format("%,d", amt); }
}
