package com.shop.freebie;

import com.shop.common.persistence.Audited;
import com.shop.promotion.domain.PromotionRows.Policy;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface FreebieAwardMapper {
    class Award extends Audited {
        public long orderId, freebieItemId, freebieStockId, promotionId, freebieUnitValueAmt;
        public int freebieQty;
        public LocalDateTime at;
    }
    List<Policy> findOpen(@Param("now") LocalDateTime now);
    List<Long> stockIds(@Param("itemIds") List<Long> itemIds);
    int save(Award row);
}
