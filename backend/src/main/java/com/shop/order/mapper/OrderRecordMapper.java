package com.shop.order.mapper;

import com.shop.common.persistence.Audited;
import com.shop.order.domain.OrderRecordRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 주문 처리 기록(구현 IM-456 A)과 개인정보 보유 기산일·파기 예정일(구현 IM-457 A).
 * 보유 칸은 설계대로 주문 상세의 값을 그 주문의 결제·결제 취소와 출고에 복사한다(주문 10-2 A, 결제·배송 파기 규칙).
 */
@Mapper
public interface OrderRecordMapper {

    int insertRecord(OrderRecordRow r);

    /** 배송지 변경 행은 변경 이력 ID = 자기 행 번호 (OC-252 A) */
    int setSelfChangeHistId(@Param("orderRecordId") long orderRecordId);

    /** 해제 행이 아직 가리키지 않은 마지막 보류 행 */
    Long findOpenHoldRecordId(@Param("orderId") long orderId);

    /** 같은 주문의 마지막 배송지 변경 행 (새 행이 대체한 기록) */
    Long findLastAddressRecordId(@Param("orderId") long orderId);

    /** 결제 확인 보류의 원인 결제: 그 주문의 승인 결제 (OC-212 A) */
    Long findApprovedPaymentId(@Param("orderId") long orderId);

    /** 보류 중이면 보류 사유 (끝 상태 자동 해제·관리자 해제 전에 읽음) */
    String findActiveHoldReasonCd(@Param("orderId") long orderId);

    int setOrderRetention(@Param("orderId") long orderId, @Param("reasonCd") String reasonCd, @Param("baseDt") LocalDate baseDt,
                          @Param("endDt") LocalDate endDt, @Param("row") Audited row);

    int setRecordRetention(@Param("orderId") long orderId, @Param("reasonCd") String reasonCd, @Param("baseDt") LocalDate baseDt,
                           @Param("endDt") LocalDate endDt, @Param("row") Audited row);

    int setPaymentRetention(@Param("orderId") long orderId, @Param("baseDt") LocalDate baseDt, @Param("endDt") LocalDate endDt,
                            @Param("row") Audited row);

    /** 이미 분리 보관한 주문의 보유 기한이 바뀌면 보관 행도 같은 날로, 회원 이름·연락처 행은 더 늦은 날로 (구현 IM-863 A) */
    int setArchiveRetention(@Param("orderId") long orderId, @Param("baseDt") LocalDate baseDt, @Param("endDt") LocalDate endDt,
                            @Param("row") Audited row);

    /** 이 주문을 담은 출고마다 묶인 주문 수, 기산일이 비어 있는 주문 수, 가장 늦은 기산일·예정일 */
    List<Map<String, Object>> findShipmentRetention(@Param("orderId") long orderId);

    int setShipmentRetention(@Param("shipmentId") long shipmentId, @Param("baseDt") LocalDate baseDt, @Param("endDt") LocalDate endDt,
                             @Param("row") Audited row);

    /** 미성년 주문이면 min(성년 도달일 + 3년, 주문일 + 10년), 아니면 null */
    java.time.LocalDate findMinorRetentionEnd(@Param("orderId") long orderId);
}
