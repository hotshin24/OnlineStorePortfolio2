package com.shop.freebie;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;

@Mapper
public interface FreebieFulfillmentMapper {
    class Gift {
        public long orderId, freebieItemId, freebieStockId, warehouseId, freebieUnitValueAmt;
        public Long promotionId;
        public int freebieQty;
        public String freebieReservationStatusCd;
        public String displayNm;
    }
    boolean giftPacked(@Param("orderId") long orderId);
    boolean giftWorkStarted(@Param("orderId") long orderId);
    int cancelGiftLines(@Param("orderId") long orderId, @Param("now") LocalDateTime now, @Param("w") Audited w);
    int canceledGiftHistory(@Param("orderId") long orderId, @Param("now") LocalDateTime now, @Param("w") Audited w);
    int cancelGiftRequests(@Param("orderId") long orderId, @Param("now") LocalDateTime now, @Param("w") Audited w);
    boolean manualPackRequired(@Param("waybillId") long waybillId);
    Long originalLedger(@Param("stockId") long stockId, @Param("shipmentId") long shipmentId);
    int undoStatus(@Param("orderId") long orderId, @Param("now") LocalDateTime now, @Param("w") Audited w);
    int followUpHistory(@Param("requestId") long requestId, @Param("now") LocalDateTime now, @Param("w") Audited w);
    Gift findGift(@Param("orderId") long orderId);
    int changeStatus(@Param("orderId") long orderId, @Param("status") String status, @Param("now") LocalDateTime now, @Param("w") Audited w);
    boolean firstProductShipped(@Param("orderId") long orderId);
    Long findOpenGiftRequest(@Param("orderId") long orderId);
    int insertFollowUp(@Param("orderId") long orderId, @Param("key") String key, @Param("now") LocalDateTime now, @Param("w") Audited w);
    int insertGiftLine(@Param("orderId") long orderId, @Param("requestId") long requestId, @Param("w") Audited w);
    Long followUpId(@Param("key") String key);
    int markUnpackedShort(@Param("orderId") long orderId, @Param("now") LocalDateTime now, @Param("w") Audited w);
    boolean allEnded(@Param("orderId") long orderId);
}
