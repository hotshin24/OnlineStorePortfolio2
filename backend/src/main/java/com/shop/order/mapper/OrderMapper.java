package com.shop.order.mapper;

import java.time.LocalDate;
import com.shop.order.domain.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

@Mapper
public interface OrderMapper {

    /** 회원 탈퇴 확정 미루기 (회원 C-297 A, 구현 IM-376 A) */
    int countOpenMemberItems(long memberId);


    /** 주문 요청 키로 기존 주문 찾기 (OC-66 B). 회원 행 잠금 뒤 읽어 같은 회원의 동시 요청은 줄을 선다 */
    OrderKey findByRequestKey(@Param("key") String key);

    /**
     * 회원이 스타일별로 이미 산 수량 (결제 기한 경과 주문 상품·취소 수량 제외, 8-1 A).
     * since가 null이면 전체 기간(1인 누적 한도), 아니면 그 시각 이후 주문(1일 한도). 결과 키: STYLE_ID, QTY
     */
    List<Map<String, Object>> sumMemberStyleQty(@Param("memberId") long memberId, @Param("styleIds") Collection<Long> styleIds,
                                                @Param("since") LocalDateTime since);

    int insertOrder(OrderRow row);

    int insertOrderDetail(OrderDetailRow row);

    int insertMemberOrderDetail(MemberOrderDetailRow row);

    int insertOrderItem(OrderItemRow row);

    int insertOrderItemDetail(OrderItemDetailRow row);

    /** 결제 수단 할인을 준 주문의 조건 (OC-392 B) */
    int insertPaymentCondition(@Param("orderId") long orderId, @Param("c") com.shop.order.discount.PaymentChoice condition, @Param("row") com.shop.common.persistence.Audited row);

    /** 결제 수단 할인의 조건. 받지 않은 주문이면 null */
    com.shop.order.domain.PaymentCondition findPaymentCondition(@Param("orderId") long orderId);

    int insertStatusHist(OrderItemStatusHistRow row);

    List<OrderSummary> findMemberOrders(@Param("memberId") long memberId, @Param("from") LocalDateTime from,
                                        @Param("to") LocalDateTime to, @Param("limit") int limit);

    OrderView findMemberOrder(@Param("memberId") long memberId, @Param("orderNo") String orderNo);

    /** 로그인 없는 주문 조회 (IM-954 A): 주문번호와 배송지 우편번호가 맞는 주문 */
    com.shop.order.domain.OrderLookupRow findForLookup(@Param("orderNo") String orderNo, @Param("postalCode") String postalCode);

    List<OrderView.Item> findOrderItems(@Param("orderId") long orderId);

    // ---------------- 결제 (IM-58 A)

    OrderPaymentState lockForPaymentByNo(@Param("orderNo") String orderNo);

    OrderPaymentState lockForPaymentById(@Param("orderId") long orderId);

    List<OrderItemState> lockItemDetails(@Param("orderId") long orderId);

    int updateOrderStatus(OrderStatusChange change);

    /** 결제 기한 다시 정함 (구현 IM-963 A). 행 버전이 다르면 0 */
    int updatePaymentDue(OrderPaymentState order);

    int updateItemStatus(OrderItemStatusChange change);

    // ---- 배송 반영 (IM-62 B)

    /** 공동현관 출입 방법과 암호문만 */
    com.shop.order.domain.OrderDetailRow findEntranceAccess(@Param("orderId") long orderId);

    /** 주문 상품의 주문 행을 잠근다. 주문 상품과 출고 요청을 함께 고치기 전에 */
    Long lockOrderOfItem(@Param("orderItemId") long orderItemId);

    com.shop.order.domain.OrderShipmentOrder lockForShipment(@Param("orderId") long orderId);

    List<com.shop.order.domain.OrderShipmentItem> lockShipmentItems(@Param("orderId") long orderId);

    int updateItemShipmentStatus(com.shop.order.domain.OrderItemShipmentChange change);

    int correctItemShippedAt(com.shop.order.domain.OrderItemShipmentChange change);

    /** 주문 상태만 다시 계산한 값으로 (결제 완료·만료 일시는 그대로) */
    int addItemShortage(OrderItemShortageChange change);

    /** 고객 출고 전 취소 (OC-370 A). qty = 남은 수량, afterStatusCd = CANCELED */
    int cancelItemByCustomer(OrderItemShortageChange change);

    boolean existsCustomerCancel(@Param("orderId") long orderId);

    /** 주문 상품들의 주문 ID, 작은 번호부터 (잠그지 않음) */
    List<Long> findOrderIdsOfItems(@Param("orderItemIds") java.util.Collection<Long> orderItemIds);

    /** 고객 철회 반품 확인 (OC-371 A). qty = 반품 수량 */
    int returnItemByAdmin(OrderItemShortageChange change);

    /** ORDER_ID, SKU_ID, SHIPMENT_ID(그 주문 상품을 담은 마지막 출고) */
    java.util.Map<String, Object> findWithdrawalTarget(@Param("orderItemId") long orderItemId);

    /** 면제 배송비 판정 (주문 OC-373 B, 구현 IM-460 A): 주문의 배송비 할인 사유·무료배송 기준·기본 배송비 */
    java.util.Map<String, Object> findFreeShippingBasis(@Param("orderId") long orderId);

    /** 면제 배송비 판정: 주문 상품마다 상품 금액·상품 할인 합계 (호출자가 주문 상품 상세를 잠근 뒤) */
    List<java.util.Map<String, Object>> findFreeShippingItems(@Param("orderId") long orderId);

    int updateOrderSummaryStatus(OrderStatusChange change);

    // ---- 배송 완료·구매 확정 (IM-101~IM-113)

    /** 상태·배송 완료 일시·구매 확정 칸을 한 번에. 이전 상태·행 버전·배송 완료 일시가 읽은 그대로일 때만 */
    int updateItemDelivery(OrderItemDeliveryChange change);

    /** 주문 상품의 마지막 상태 이력 행 (행 버전 순) */
    OrderItemStatusHistRow findLastItemHist(@Param("orderItemId") long orderItemId);

    java.time.LocalDateTime findDeliveryKnownAt(@Param("orderItemId") long orderItemId, @Param("deliveredAt") java.time.LocalDateTime deliveredAt);

    /** 자동 구매 확정 대상 주문: 배송 완료이고 확정에 쓰는 날(confirmDue)이 오늘이거나 지난 주문 상품이 있는 주문 (주문 ID 순) */
    List<Long> findAutoConfirmOrderIds(@Param("today") java.time.LocalDate today, @Param("afterId") long afterId, @Param("limit") int limit);
    List<Long> findItemsWithOpenClaim(@Param("orderId") long orderId);

    Long findMemberOrderId(@Param("memberId") long memberId, @Param("orderNo") String orderNo);

    List<Long> findOverduePaymentOrderIds(@Param("now") LocalDateTime now, @Param("afterId") long afterId, @Param("limit") int limit);
    int markReceiptNotified(@Param("orderId") long orderId, @Param("at") LocalDateTime at, @Param("audit") com.shop.common.persistence.Audited audit);

    int markContractIssued(@Param("orderId") long orderId, @Param("at") LocalDateTime at, @Param("channelCd") String channelCd,
                           @Param("templateVer") String templateVer, @Param("audit") com.shop.common.persistence.Audited audit);

    int markSupplyDifficultyNotified(@Param("orderItemId") long orderItemId, @Param("at") LocalDateTime at,
                                     @Param("audit") com.shop.common.persistence.Audited audit);

    java.util.Map<String, Object> findItemNames(@Param("orderItemId") long orderItemId);

    String findItemStyleNm(@Param("orderItemId") long orderItemId);

    Long findOrderIdByNo(@Param("orderNo") String orderNo);

    int holdOrder(@Param("orderId") long orderId, @Param("rowVer") long rowVer, @Param("reasonCd") String reasonCd,
                  @Param("row") com.shop.common.persistence.Audited row);

    int releaseOrderHold(@Param("orderId") long orderId, @Param("rowVer") long rowVer, @Param("reasonCd") String reasonCd,
                         @Param("adminId") long adminId, @Param("row") com.shop.common.persistence.Audited row);

    /** 푼 보류의 날수만큼 배송 완료 상품의 자동 구매 확정 예정일을 미룬다. 미룬 상품 수 (OC-400 A) */
    int extendConfirmDueByHold(@Param("orderId") long orderId, @Param("row") com.shop.common.persistence.Audited row);

    int touchOrder(@Param("orderId") long orderId, @Param("rowVer") long rowVer, @Param("row") com.shop.common.persistence.Audited row);

    OrderDetailRow findDeliveryAddress(@Param("orderId") long orderId);

    int updateDeliveryAddress(OrderDetailRow row);

    List<Long> findOrderItemIds(@Param("orderId") long orderId);

    /** 주문 상품 줄과 주문 때 복사한 값 (결제 시작 때 다시 확인, 구현 IM-268 A, STB-69) */
    List<com.shop.product.domain.OrderedLine> findOrderedLines(@Param("orderId") long orderId);

    /** 계약 서면이 교부됐는지 (구현 IM-602 A) */
    boolean existsContractIssued(@Param("orderId") long orderId);

    /** 서면 재발송 후보 (구현 IM-600 A): 결제 뒤 끝나지 않은 회원 주문이고 미교부, 마지막 계약 서면 발송이 실패로 끝남 */
    List<ContractResendTarget> findContractResendTargets(@Param("afterId") long afterId, @Param("limit") int limit);

    /** 주문 행을 잠근 뒤 다시 확인 */
    ContractResendTarget findContractResendTarget(@Param("orderId") long orderId);

    /** 공급 기한 감시 (OC-247 A, OC-257 A, 구현 IM-604 A·IM-606 A) */
    List<SupplyDeadlineItem> findSupplyDeadlineItems(@Param("today") LocalDate today, @Param("nextBusinessDay") LocalDate nextBusinessDay);

    /** 재판매 의심 합산 원본 (IM-852 A): 이 주문의 스타일을 같은 회원이나 같은 배송지로, 이 주문의 결제 시각까지 days일 안에 산 주문 */
    List<com.shop.order.domain.ResaleRow> findResaleRows(@Param("orderId") long orderId, @Param("days") int days);

    /** 재판매 의심으로 보류 중인 주문, 오래된 순 (IM-853 C) */
    List<com.shop.order.domain.ResaleHold> findResaleHolds();

    List<java.util.Map<String, Object>> findItemUnitPrices(@Param("orderItemIds") java.util.Collection<Long> orderItemIds);
}
