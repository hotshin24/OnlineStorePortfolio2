package com.shop.order.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.NotificationPolicy;
import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.service.NotificationQueryService;
import com.shop.order.domain.OrderPaymentState;
import com.shop.order.mapper.OrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 관리자 주문 알림 조회·계약 서면 다시 보내기 (구현 IM-234 A). 권한 (SYS_NOTIFICATION, READ | WRITE).
 * 조회는 주문(ORD_ORDER)과 그 주문 상품(ORD_ORDER_ITEM)을 업무 참조로 가진 발송 행 전부 (대체 행 포함). 수신처 원문은 돌려주지 않는다.
 */
@Service
public class OrderNoticeAdminService {

    /** 결제 완료 전 상태 (계약 서면 교부 대기 행이 아직 없는 주문) */
    private static final Set<String> NOT_PAID = Set.of("PAYMENT_PENDING", "PAYMENT_EXPIRED", "GIFT_ACCEPT_PENDING");

    private final OrderMapper mapper;
    private final OrderNotices notices;
    private final NotificationQueryService query;
    private final NotificationPolicy props;

    public OrderNoticeAdminService(OrderMapper mapper, OrderNotices notices, NotificationQueryService query, NotificationPolicy props) {
        this.mapper = mapper;
        this.notices = notices;
        this.query = query;
        this.props = props;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String orderNo) {
        Long orderId = mapper.findOrderIdByNo(orderNo);
        if (orderId == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문을 찾을 수 없습니다.");
        List<String> refs = new ArrayList<>();
        refs.add("ORD_ORDER:" + orderId);
        for (long id : mapper.findOrderItemIds(orderId)) refs.add("ORD_ORDER_ITEM:" + id);
        return query.byBusinessRefs(refs);
    }

    @Transactional
    public Map<String, Object> resendContract(String orderNo) {
        return resendContract(orderNo, null);
    }

    /**
     * 다시 보내기: 주문 행을 잠가 차수를 매긴다 (같은 주문 동시 요청이 같은 차수를 받지 않게).
     * seenCnt: 화면에서 본 지금까지 다시 보낸 수(자동 포함). 같은 요청이 두 번 오면 첫 요청이 수를 늘려 두어 거절된다 (STB-94). null이면 보지 않는다
     */
    @Transactional
    public Map<String, Object> resendContract(String orderNo, Integer seenCnt) {
        OrderPaymentState o = mapper.lockForPaymentByNo(orderNo);
        if (o == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문을 찾을 수 없습니다.");
        if (o.memberId == null || NOT_PAID.contains(o.orderStatusCd))
            throw new BusinessException(ErrorCode.CONTRACT_DOC_RESEND_NOT_ALLOWED, "결제가 끝난 회원 주문만 계약 서면을 다시 보낼 수 있습니다.");
        int sent = notices.contractResends(o.orderId);
        if (seenCnt != null && seenCnt != sent)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "화면을 연 뒤 계약 서면이 이미 다시 나갔습니다. 지금까지 " + sent + "번");
        Long id = notices.resendContract(o.orderId, o.orderNo, o.memberId);
        if (id == null)
            throw new BusinessException(ErrorCode.CONTRACT_DOC_RESEND_LIMIT, "계약 서면은 관리자가 " + props.contractDocResendMax() + "번까지 다시 보낼 수 있습니다.");
        NotificationSendRow r = query.find(id);
        return Map.of("notificationSendId", id, "sendKey", r.sendKeyVal, "channel", r.notificationChannelCd, "status", r.notificationSendStatusCd);
    }
}
