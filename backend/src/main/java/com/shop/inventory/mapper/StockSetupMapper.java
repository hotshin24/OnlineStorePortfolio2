package com.shop.inventory.mapper;

import com.shop.inventory.domain.NewStockRow;
import com.shop.inventory.domain.OpeningStockRow;
import com.shop.inventory.domain.StockLocationRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 현재고 행 만들기, 기초 재고, 대표 로케이션 (구현 IM-619 A~IM-623 A) */
@Mapper
public interface StockSetupMapper {

    int countNoneStandard(@Param("baseDt") LocalDate baseDt);

    /** 이미 있는 (SKU, 창고)는 그대로 둔다 */
    int insertRows(NewStockRow row);

    /** 최신 커밋을 읽도록 잠금 읽기 */
    Long lockStockId(@Param("skuId") long skuId, @Param("warehouseId") long warehouseId);

    int syncComposition(@Param("styleId") long styleId, @Param("row") com.shop.common.persistence.Audited row);

    int deleteUntouchedOfStyle(@Param("styleId") long styleId);

    List<Map<String, Object>> findWarehouses();

    List<Map<String, Object>> findSkusById(@Param("ids") Collection<Long> ids);

    List<Map<String, Object>> findSkusByNo(@Param("skuNos") Collection<String> skuNos);

    /** 원장이 있거나 수량이 0이 아닌 (SKU, 창고) */
    List<Map<String, Object>> findUsedStocks(@Param("skuIds") Collection<Long> skuIds);

    int applyOpening(OpeningStockRow row);

    Map<String, Object> findOpeningLedger(@Param("ledgerId") long ledgerId);

    boolean isReversed(@Param("ledgerId") long ledgerId);

    List<Map<String, Object>> findTargets(@Param("warehouseId") long warehouseId, @Param("keyword") String keyword, @Param("limit") int limit);

    List<Map<String, Object>> findOpenings(@Param("warehouseIds") Collection<Long> warehouseIds, @Param("from") LocalDate from, @Param("to") LocalDate to,
                                           @Param("keyword") String keyword, @Param("offset") int offset, @Param("size") int size);

    long countOpenings(@Param("warehouseIds") Collection<Long> warehouseIds, @Param("from") LocalDate from, @Param("to") LocalDate to, @Param("keyword") String keyword);

    Long findWarehouseOfStock(@Param("stockId") long stockId);

    Map<String, Object> lockStockLocation(@Param("stockId") long stockId);

    Map<String, Object> lockLocationShare(@Param("warehouseLocationId") long warehouseLocationId);

    int updateLocation(StockLocationRow row);
}
