package com.shop.order.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 반품 환불의 나눔을 다시 계산할 원본 (구현 IM-981) */
@Mapper
public interface ReturnRefundMapper {

    /** 주문의 배송비 근거와 반품이 있는 주문 상품 */
    List<Map<String, Object>> findItems(@Param("orderId") long orderId);

    /** 그 주문 상품의 반품 원장: 순번, 수량, 확인한 때 */
    List<Map<String, Object>> findReturns(@Param("orderItemId") long orderItemId);

    /** 그 주문 상품에 걸린 환불 요청: 키, 금액, 요청한 때 */
    List<Map<String, Object>> findRefunds(@Param("orderItemId") long orderItemId);

    /** 배송비를 면제받은 주문의 결품 상품: 결품 수량과 그 결품으로 돌려준 금액. 면제가 아니면 비어 있다 */
    List<Map<String, Object>> findShortages(@Param("orderId") long orderId);

    /** since부터 반품 확인이나 결품 환불이 있던 반품 주문. 확인 중 다시 읽지 않게 번호 순 */
    List<Long> findOrdersReturnedSince(@Param("since") LocalDate since);
}
