package com.shop.warehouse.mapper;

import com.shop.warehouse.domain.WarehouseLocationRow;
import com.shop.warehouse.domain.WarehouseRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 창고·로케이션 마스터 (구현 IM-619 A) */
@Mapper
public interface WarehouseMapper {

    List<Map<String, Object>> findWarehouses(@Param("ids") Collection<Long> ids);

    Map<String, Object> lockWarehouse(@Param("id") long id);

    int updateWarehouse(WarehouseRow row);

    int updateWarehouseUse(WarehouseRow row);

    /** 중지를 막는 것들의 건수 (창고 WC-6 A) */
    Map<String, Object> countBlockers(@Param("id") long id);

    /** 담당 관리자로 고를 수 있는 사용 중 관리자 */
    List<Map<String, Object>> findActiveAdmins();

    List<Map<String, Object>> findLocations(@Param("warehouseId") long warehouseId, @Param("usageCd") String usageCd, @Param("useYn") String useYn,
                                            @Param("keyword") String keyword, @Param("offset") int offset, @Param("size") int size);

    long countLocations(@Param("warehouseId") long warehouseId, @Param("usageCd") String usageCd, @Param("useYn") String useYn, @Param("keyword") String keyword);

    Map<String, Object> findLocation(@Param("id") long id);

    Map<String, Object> lockLocation(@Param("id") long id);

    /** 그 창고의 로케이션 코드 (지운 행 포함, 코드는 다시 쓰지 않음) */
    List<String> findCodes(@Param("warehouseId") long warehouseId, @Param("codes") Collection<String> codes);

    void insertLocation(WarehouseLocationRow row);

    int updateLocation(WarehouseLocationRow row);

    long countStocksAt(@Param("warehouseLocationId") long warehouseLocationId);
}
