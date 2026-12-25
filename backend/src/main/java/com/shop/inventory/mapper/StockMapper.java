package com.shop.inventory.mapper;

import com.shop.inventory.domain.AdjustStockRow;
import com.shop.inventory.domain.CommitmentChange;
import com.shop.inventory.domain.CommitmentEventRow;
import com.shop.inventory.domain.CommitmentPlace;
import com.shop.inventory.domain.CommitmentRow;
import com.shop.inventory.domain.LedgerRow;
import com.shop.inventory.domain.ShipmentStockChange;
import com.shop.inventory.domain.SkuStock;
import com.shop.inventory.domain.StockChange;
import com.shop.inventory.domain.StockExceptionRow;
import com.shop.inventory.domain.StockRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/** 현재고·확보·해제 이력. 잠그는 순서는 늘 현재고 ID 오름차순 (4-12 A). */
@Mapper
public interface StockMapper {

    List<SkuStock> sumOrderable(@Param("skuIds") Collection<Long> skuIds);

    /** 확보 후보: 사용 중인 창고의 현재고 행 ID (잠그지 않음) */
    List<Long> findCandidateStockIds(@Param("skuIds") Collection<Long> skuIds);

    /** 현재고 행을 PK 오름차순으로 잠그고 읽음 */
    List<StockRow> lockStocks(@Param("stockIds") Collection<Long> stockIds);

    int updateStock(StockChange change);

    CommitmentRow findActiveByOrderItem(@Param("orderItemId") long orderItemId);

    CommitmentRow findActiveByRequestItem(@Param("shipmentRequestItemId") long shipmentRequestItemId);

    void insertCommitment(CommitmentRow row);

    int allocate(CommitmentChange change);

    int release(CommitmentChange change);

    boolean existsEvent(@Param("orderItemId") long orderItemId, @Param("eventKeyVal") String eventKeyVal);

    void insertEvent(CommitmentEventRow row);

    /** 입고 대기 확보 해제만큼 입고 예정 확보 수량을 줄인다 (구현 IM-389 B) */
    int subtractInboundCommitted(@Param("planId") long planId, @Param("qty") int qty, @Param("row") com.shop.common.persistence.Audited row);

    /** 고객 철회 반품 정상·불량 + (IC-544 A) */
    int addReturnedStock(AdjustStockRow row);

    int countWithdrawalReturns(@Param("orderItemId") long orderItemId);

    /** 이 현재고의 확인 중 현장 발견 예외 (UK_INV_STOCK_EXCEPTION_CHECKING, 같은 대상에 하나) */
    StockExceptionRow lockCheckingFieldException(@Param("stockId") long stockId);

    void insertFieldException(StockExceptionRow row);

    /** 처리 내용 덧붙이기 (행 버전 조건) */
    int updateFieldException(StockExceptionRow row);

    // ---- 출고 차감 (IM-68 A)

    List<CommitmentPlace> findPlaces(@Param("orderItemIds") Collection<Long> orderItemIds);

    /** 출고 요청 상품 대상 확보(재발송)의 진행 중 확보 (IC-169 A, UK_INV_STOCK_COMMITMENT_ACTIVE_SHIPMENT_REQ_ITEM) */
    List<CommitmentPlace> findPlacesByRequestItems(@Param("requestItemIds") Collection<Long> requestItemIds);

    int shipCommitment(ShipmentStockChange change);

    int shipStock(ShipmentStockChange change);

    void insertLedger(LedgerRow row);

    // ---- 출고 되돌림 (구현 IM-825 A)

    /** 이 출고·출고 요청·현재고의 살아 있는 출고 원장 행(정정되지 않은 원래 행 또는 재기록 행) */
    LedgerRow findLiveShipmentLedger(@Param("shipmentId") long shipmentId, @Param("shipmentRequestId") long shipmentRequestId,
                                     @Param("stockId") long stockId, @Param("reasonCd") String reasonCd);

    /** 확보 1행 (잠그지 않음, 현재고를 먼저 잠그려고 어느 현재고인지 읽음) */
    CommitmentRow findCommitment(@Param("stockCommitmentId") long stockCommitmentId);

    CommitmentRow lockCommitment(@Param("stockCommitmentId") long stockCommitmentId);

    /** 정상·할당을 함께 늘린다 (shipStock의 반대) */
    int unshipStock(ShipmentStockChange change);

    /** 진행 중(할당) 확보의 출고 수량을 줄인다. 0이 되면 마지막 출고 일시를 비운다 (IC-235 A) */
    int unshipCommitment(ShipmentStockChange change);

    /** 종결된 확보의 되돌림을 같은 대상의 할당 확보에 담는다: 확보 수량 + (IC-244 A) */
    int addCommitted(ShipmentStockChange change);

    /** 종결된 확보의 되돌림을 담을 새 할당 확보 (IC-244 A) */
    void insertRestoredCommitment(CommitmentRow row);

    void insertReversalEvent(CommitmentEventRow row);

    // ---- 재발송 확보 (IM-134 A)

    /** 사용 중인 출고 센터의 그 SKU 현재고 행 ID (잠그지 않음, 없으면 NULL) */
    Long findFulfillmentStockId(@Param("skuId") long skuId);

    /** 출고 센터에서 재발송으로 바로 잡을 수 있는 수량. 행이 없으면 null */
    Integer findDirectlyAllocatableQty(@Param("skuId") long skuId);

    /** 할당을 n 늘린다. 조건 판매 가능(정상 − 예약 − 할당) ≥ n (5-1 B, 안전 재고까지 씀). 0행이면 실물 부족 */
    int allocateDirect(StockChange change);

    /** 갱신 후 값으로 안전 재고 사용 수량 = LEAST(n, GREATEST(안전 재고 − 판매 가능, 0)) (IC-190 A, IC-406 A) */
    int findSafetyStockUsed(@Param("stockId") long stockId, @Param("qty") int qty);

    void insertDirectCommitment(CommitmentRow row);

    // ---- 세트 풀기·되묶기 (구현 IM-277 A~IM-280 A)

    Long findStockId(@Param("skuId") long skuId, @Param("warehouseId") long warehouseId);

    /** 정상 수량 증감, 줄일 때는 판매 가능 수량 이내만 (IC-375 A). 0행이면 부족 */
    int changeNormalSellable(StockChange change);

    List<java.util.Map<String, Object>> findNormalQty(@Param("stockIds") Collection<Long> stockIds);

    List<java.util.Map<String, Object>> findSetLedgers(@Param("requestKey") String requestKey);

    java.time.LocalDateTime findLedgerCreatedAt(@org.apache.ibatis.annotations.Param("stockLedgerId") long stockLedgerId);
    java.util.List<com.shop.inventory.service.StockQueryService.Increase> findNormalIncreases(@Param("skuId") long skuId, @Param("after") java.time.LocalDateTime after);
}
