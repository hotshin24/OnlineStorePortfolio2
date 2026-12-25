package com.shop.order.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.persistence.Audited;
import com.shop.notification.NotificationPolicy;
import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationBusinessApplier;
import com.shop.notification.service.NotificationService;
import com.shop.order.mapper.OrderMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 주문 법정 통지 3종 (구현 IM-225 A, IM-230 A, 주문 OC-118 A·OC-324 A, 알림 정책명세 부록):
 * 청약 수신 확인 ORD_ORDER_RECEIPT·계약 서면 교부 ORD_CONTRACT_DOCUMENT는 결제 승인 트랜잭션에서, 공급 곤란 통지 ORD_SUPPLY_DIFFICULTY는 결품 트랜잭션에서 요청한다.
 * 결과는 알림 모듈이 이 클래스(업무 반영 처리기)로 돌려준다: 도달(이메일은 접수) 시각을 주문 행에 쓴다.
 * 1차는 회원 주문만 (비회원 주문은 1차 구현 밖, 수신 대상 GUEST_ORDERER는 그때).
 */
@Component
public class OrderNotices implements NotificationBusinessApplier {

    private static final Set<String> TYPES = Set.of(NotificationType.ORD_ORDER_RECEIPT.name(), NotificationType.ORD_CONTRACT_DOCUMENT.name(),
            NotificationType.ORD_SUPPLY_DIFFICULTY.name());

    private final NotificationService notifications;
    private final OrderMapper mapper;
    private final NotificationPolicy policy;
    private final com.shop.delivery.service.SupplyNoticeMarks requests;

    public OrderNotices(NotificationService notifications, OrderMapper mapper, NotificationPolicy policy, com.shop.delivery.service.SupplyNoticeMarks requests) {
        this.requests = requests;
        this.policy = policy;
        this.notifications = notifications;
        this.mapper = mapper;
    }

    /** 결제 승인 반영 때 (IM-230 A): 청약 수신 확인과 계약 서면 교부 대기 행 2개 [확인 필요: 법무, 두 통지를 결제 완료 시점에 함께 보내도 되는지] */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requestPaidNotices(long orderId, String orderNo, Long memberId, String productNm, long paymentAmt) {
        if (memberId == null) return;
        Map<String, String> receipt = new LinkedHashMap<>();
        receipt.put("주문번호", orderNo);
        receipt.put("상품명", productNm);
        receipt.put("결제금액", String.format("%,d", paymentAmt));
        notifications.request(NotificationType.ORD_ORDER_RECEIPT, Recipient.member(memberId),
                NotificationType.ORD_ORDER_RECEIPT.name() + ":" + orderId, "ORD_ORDER", orderId, receipt);
        notifications.request(NotificationType.ORD_CONTRACT_DOCUMENT, Recipient.member(memberId),
                NotificationType.ORD_CONTRACT_DOCUMENT.name() + ":" + orderId, "ORD_ORDER", orderId, Map.of("주문번호", orderNo));
    }

    /**
     * 계약 서면 다시 보내기. 발송 키 ORD_CONTRACT_DOCUMENT:{주문 ID}:{재발송 차수}, 차수는 자동·관리자를 통틀어 이어서 매긴다.
     * 한도는 부르는 쪽 행위자(배치 BATCH, 관리자 ADMIN)마다 따로 ORDER_POLICY.CONTRACT_DOC_RESEND_MAX (구현 IM-234 A, IM-601 A). 넘으면 null.
     * 호출자가 주문 행을 잠가 차수가 겹치지 않는다.
     * @return 새 발송 행 ID
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Long resendContract(long orderId, String orderNo, long memberId) {
        String prefix = contractPrefix(orderId);
        if (notifications.countRequestsBy(prefix, ActorContext.current().type().name()) >= policy.contractDocResendMax()) return null;
        return notifications.request(NotificationType.ORD_CONTRACT_DOCUMENT, Recipient.member(memberId), prefix + (notifications.countRequests(prefix) + 1),
                "ORD_ORDER", orderId, Map.of("주문번호", orderNo));
    }

    /** 지금까지 다시 보낸 수 (자동·관리자, 처음 교부는 빼고) */
    @Transactional(propagation = Propagation.MANDATORY)
    public int contractResends(long orderId) {
        return notifications.countRequests(contractPrefix(orderId));
    }

    /**
     * 계약 서면의 최종 실패 알림 (구현 IM-602 A, 주문 OC-118 A): 이미 교부됐거나 자동 재발송이 남아 있으면 보내지 않는다.
     * 자동 한도를 다 쓴 뒤의 실패와 관리자가 보낸 것의 실패만 알린다.
     */
    @Override
    public boolean alertOnFinalFailure(NotificationSendRow failed) {
        if (failed.type() != NotificationType.ORD_CONTRACT_DOCUMENT) return true;
        if (mapper.existsContractIssued(failed.businessRefId)) return false;
        if (ActorType.ADMIN.name().equals(notifications.requesterTypeCd(failed.sendKeyVal))) return true;
        return notifications.countRequestsBy(contractPrefix(failed.businessRefId), ActorType.BATCH.name()) >= policy.contractDocResendMax();
    }

    private static String contractPrefix(long orderId) {
        return NotificationType.ORD_CONTRACT_DOCUMENT.name() + ":" + orderId + ":";
    }

    /** 결품 트랜잭션에서 (OC-324 A): 통지 차수 = 그 주문 상품에 지금까지 요청한 수 + 1 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requestSupplyDifficulty(long orderItemId, String orderNo, Long memberId, int qty) {
        if (memberId == null) return;
        String prefix = NotificationType.ORD_SUPPLY_DIFFICULTY.name() + ":" + orderItemId + ":";
        int seq = notifications.countRequests(prefix) + 1;
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("주문번호", orderNo);
        vars.put("상품명", mapper.findItemStyleNm(orderItemId));
        vars.put("수량", Integer.toString(qty));
        notifications.request(NotificationType.ORD_SUPPLY_DIFFICULTY, Recipient.member(memberId), prefix + seq, "ORD_ORDER_ITEM", orderItemId, vars);
    }

    // ------------------------------------------------------------------ 업무 반영 (NT-19 A)

    @Override
    public boolean supports(String notificationTypeCd) {
        return TYPES.contains(notificationTypeCd);
    }

    @Override
    public void apply(NotificationSendRow row, LocalDateTime at) {
        Audited audit = new Audited() {};
        switch (row.type()) {
            case ORD_ORDER_RECEIPT -> mapper.markReceiptNotified(row.businessRefId, at, audit);
            case ORD_CONTRACT_DOCUMENT -> mapper.markContractIssued(row.businessRefId, at,
                    "LMS".equals(row.notificationChannelCd) ? "SMS" : row.notificationChannelCd, "v" + templateVersion(row), audit);
            case ORD_SUPPLY_DIFFICULTY -> {   // 결품 처리도 주문 행을 먼저 잠그므로 주문 상품과 출고 요청을 고치는 순서가 엇갈리지 않는다
                mapper.lockOrderOfItem(row.businessRefId);
                mapper.markSupplyDifficultyNotified(row.businessRefId, at, audit);
                requests.notified(row.businessRefId, at);
            }
            default -> throw new IllegalArgumentException(row.notificationTypeCd);
        }
    }

    private int templateVersion(NotificationSendRow row) {
        return notifications.templateVersion(row.notificationTemplateId);
    }
}
