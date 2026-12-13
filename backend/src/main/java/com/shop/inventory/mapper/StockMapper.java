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

    // ---- 재발송 확보 (IM-134 A)

    /** 사용 중인 출고 센터의 그 SKU 현재고 행 ID (잠그지 않음, 없으면 NULL) */
    Long findFulfillmentStockId(@Param("skuId") long skuId);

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
}
