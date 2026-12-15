package com.shop.delivery.mapper;

import com.shop.delivery.domain.CustomerWaybillLine;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 고객 화면용 배송 조회 (구현 IM-511 A·IM-512 A). 읽기만 한다 */
@Mapper
public interface CustomerDeliveryMapper {

    /** 주문의 창고를 떠난 출고에 담긴 유효 운송장 줄 (운송장 × 출고 요청 상품) */
    List<CustomerWaybillLine> findWaybillLines(@Param("orderId") long orderId);

    /** 주문의 출고 요청 상태 (취소 포함) */
    List<String> findRequestStatuses(@Param("orderId") long orderId);
}
