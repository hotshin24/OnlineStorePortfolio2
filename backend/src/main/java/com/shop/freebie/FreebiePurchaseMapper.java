package com.shop.freebie;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface FreebiePurchaseMapper {
    class Plan extends Audited {
        public Long inboundPlanId;
        public long freebieStockId;
        public int inboundRoundSn, plannedQty, receivedQty;
        public LocalDate plannedDt;
        public LocalDateTime firstReceivedAt, lastReceivedAt, closedAt;
        public String inboundPlanStatusCd;
    }
    class Line extends Audited {
        public long receiptId, freebieItemId, inboundPlanId;
        public int plannedQty, receivedQty;
    }
    int maxRound(@Param("stockId") long stockId);
    int insertPlan(Plan row);
    Plan lockPlan(@Param("id") long id);
    int updatePlan(Plan row);
    int insertReceiptLine(Line row);
    Long warehouseOfPlan(@Param("id") long id);
    boolean usesShelf(@Param("stockId") long stockId);
    List<Plan> findPlans(@Param("warehouses") List<Long> warehouses);
}
