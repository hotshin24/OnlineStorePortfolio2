package com.shop.order.mapper;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 탈퇴 회원 주문·결제 개인정보 분리 보관 (구현 IM-859 A~IM-865 A) */
@Mapper
public interface OrderPiiArchiveMapper {

    /** today: 오늘, withdrawalDays: 청약철회 기간 */
    List<Long> findTargets(@Param("after") long after, @Param("limit") int limit, @Param("today") LocalDate today, @Param("withdrawalDays") int withdrawalDays);

    Long lockOrder(@Param("orderId") long orderId);

    /** 잠근 뒤 다시 보는 대상 조건. 대상이 아니면 null */
    Map<String, Object> findTarget(@Param("orderId") long orderId, @Param("today") LocalDate today, @Param("withdrawalDays") int withdrawalDays);

    List<Map<String, Object>> findRecords(@Param("orderId") long orderId);

    List<Map<String, Object>> findPaymentMethods(@Param("orderId") long orderId);

    List<Map<String, Object>> findRefundAccounts(@Param("orderId") long orderId);

    int clearOrder(@Param("orderId") long orderId, @Param("row") Audited row);

    int clearRecords(@Param("orderId") long orderId, @Param("row") Audited row);

    int clearPaymentMethods(@Param("orderId") long orderId, @Param("row") Audited row);

    int clearRefundAccounts(@Param("orderId") long orderId, @Param("row") Audited row);

    /** 묶인 주문이 모두 분리 보관된 출고만 */
    int clearShipments(@Param("orderId") long orderId, @Param("row") Audited row);

    /** 결제 완료된 적이 있는 주문의 보유 기한 (BASE_DT, END_DT, ORDER_CNT) */
    Map<String, Object> findMemberRetention(@Param("memberId") long memberId);
}
