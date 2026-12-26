package com.shop.freebie;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;

@Mapper
public interface FreebieReturnMapper {
    class Returned extends Audited {
        public Long claimItemId;
        public long orderId, claimId, deduction;
        public int qty, normal, defective;
        public LocalDateTime now;
    }
    Long receivingStock(@Param("itemId") long itemId, @Param("warehouseId") long warehouseId);
    int returnedQty(@Param("orderId") long orderId);
    int insertReturn(Returned row);
    int recordDeduction(@Param("row") Returned row, @Param("refundKey") String refundKey);
}
