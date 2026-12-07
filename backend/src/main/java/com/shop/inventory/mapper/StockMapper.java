package com.shop.inventory.mapper;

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

    /** 이 현재고의 확인 중 현장 발견 예외 (UK_INV_STOCK_EXCEPTION_CHECKING, 같은 대상에 하나) */
    StockExceptionRow lockCheckingFieldException(@Param("stockId") long stockId);

    void insertFieldException(StockExceptionRow row);

    /** 처리 내용 덧붙이기 (행 버전 조건) */
    int updateFieldException(StockExceptionRow row);

    // ---- 출고 차감 (IM-68 A)

    List<CommitmentPlace> findPlaces(@Param("orderItemIds") Collection<Long> orderItemIds);

    int shipCommitment(ShipmentStockChange change);

    int shipStock(ShipmentStockChange change);

    void insertLedger(LedgerRow row);
}
