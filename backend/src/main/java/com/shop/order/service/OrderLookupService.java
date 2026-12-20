package com.shop.order.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.service.MemberOrderSupport;
import com.shop.order.domain.OrderLookupRow;
import com.shop.order.domain.OrderView;
import com.shop.order.mapper.OrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * 로그인 없는 주문 조회 (고객 16 Track Your Order, 구현 IM-954 A): 주문번호, 배송지 우편번호, 회원 이메일이 모두 맞을 때만
 * 주문 상태와 송장을 보여 준다. 이름·주소·연락처·금액은 응답에 없다. 무엇이 틀렸는지 알려 주지 않고 언제나 같은 404로 답한다.
 */
@Service
public class OrderLookupService {

    /** 응답: 상태와 배송만. 주문 상품 사진은 주문 때 사본. 이름은 API 문서에서 다른 응답의 Item과 겹치지 않게 길게 둔다 */
    public record OrderLookupResult(String orderNo, String orderStatusCd, LocalDateTime orderedAt, List<OrderLookupItem> items, List<OrderView.Waybill> waybills) {}

    public record OrderLookupItem(String orderItemNo, String orderItemStatusCd, String styleNm, String colorDisplayNm, String sizeNm,
                       int orderQty, int canceledQty, LocalDateTime deliveredAt, String productImageUrl) {}

    private final OrderMapper mapper;
    private final MemberOrderSupport members;
    private final OrderQueryService orders;
    private final OrderLookupLimiter limiter;

    public OrderLookupService(OrderMapper mapper, MemberOrderSupport members, OrderQueryService orders, OrderLookupLimiter limiter) {
        this.mapper = mapper;
        this.members = members;
        this.orders = orders;
        this.limiter = limiter;
    }

    @Transactional(readOnly = true)
    public OrderLookupResult lookup(String orderNo, String postalCode, String email, String ip) {
        String no = orderNo.trim().toUpperCase(Locale.ROOT);
        // 먼저 한 번으로 세고 맞으면 돌려준다: 동시에 여러 번 보내도 상한을 넘지 못한다
        if (!limiter.acquire("IP:" + ip)) throw limited();
        if (!limiter.acquire("NO:" + no)) {
            limiter.release("IP:" + ip);
            throw limited();
        }
        OrderLookupRow o = mapper.findForLookup(no, postalCode.trim());
        if (o == null || o.memberId == null || !members.emailMatches(o.memberId, email))
            throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "입력한 정보와 맞는 주문을 찾을 수 없습니다.");
        limiter.release("IP:" + ip);
        limiter.release("NO:" + no);
        List<OrderView.Item> items = mapper.findOrderItems(o.orderId);
        return new OrderLookupResult(o.orderNo, o.orderStatusCd, o.orderedAt,
                items.stream().map(i -> new OrderLookupItem(i.orderItemNo, i.orderItemStatusCd, i.styleNm, i.colorDisplayNm, i.sizeNm,
                        i.orderQty, i.canceledQty, i.deliveredAt, i.productImageUrl)).toList(),
                orders.waybills(o.orderId, items));
    }

    private static BusinessException limited() {
        return new BusinessException(ErrorCode.ORDER_LOOKUP_LIMIT_EXCEEDED, "조회를 여러 번 실패했습니다. 잠시 뒤 다시 시도해 주세요.");
    }
}
