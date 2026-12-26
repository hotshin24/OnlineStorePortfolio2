package com.shop.order.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 반품 환불의 나눔을 다시 계산할 원본 (구현 IM-981) */
@Mapper
public interface ReturnRefundMapper {

    /** 주문의 배송비 근거와 주문 상품 */
    List<Map<String, Object>> findItems(@Param("orderId") long orderId);

    /** 그 주문 상품의 반품 원장: 순번, 수량, 확인한 때 */
    List<Map<String, Object>> findReturns(@Param("orderItemId") long orderItemId);

    /** 회수 중 분실로 환불한 회차마다의 수량, 때, 환불 요청. 재고 원장에는 없다 */
    List<Map<String, Object>> findLostReturns(@Param("orderItemId") long orderItemId);

    /** 그 주문 상품에 걸린 환불 요청(결품, 미수령, 도착한 반품): 키, 금액, 요청한 때 */
    List<Map<String, Object>> findRefunds(@Param("orderItemId") long orderItemId);

    /** since부터 반품 확인이나, 결품과 못 받은 수량의 환불이 있던 반품 주문. 확인 중 다시 읽지 않게 번호 순 */
    List<Long> findOrdersReturnedSince(@Param("since") LocalDate since);

    long findReturnFee(@org.apache.ibatis.annotations.Param("refundKey") String refundKey);

    Long findFreebieDeduction(@org.apache.ibatis.annotations.Param("refundKey") String refundKey);
    Long findPointShortage(@org.apache.ibatis.annotations.Param("refundKey") String refundKey);
}
