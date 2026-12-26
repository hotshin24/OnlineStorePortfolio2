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
    class PickupReturn extends Returned {
        public int confirmed, confirmable, arrived, notPacked;
        public Long pickupRequestId, inspectedBy;
        public String pickupStatus, itemResultCd;
    }
    long claimIdOf(@Param("claimItemId") long claimItemId);
    int allocatedQty(@Param("orderId") long orderId);
    Integer intakeQty(@Param("claimId") long claimId);
    int recordIntake(@Param("claimId") long claimId, @Param("qty") int qty, @Param("now") LocalDateTime now, @Param("w") Audited w);
    int insertRequested(Returned row);
    java.util.List<PickupReturn> pickupReturns(@Param("orderId") long orderId);
    PickupReturn pickupReturn(@Param("claimItemId") long claimItemId);
    int acceptLoss(@Param("row") PickupReturn row, @Param("qty") int qty, @Param("now") LocalDateTime now);
    int finishRequested(Returned row);
    int advanceClaim(Returned row);
    long outstandingDeduction(@Param("orderId") long orderId);
    Long receivingStock(@Param("itemId") long itemId, @Param("warehouseId") long warehouseId);
    int returnedQty(@Param("orderId") long orderId);
    int insertReturn(Returned row);
    int recordDeduction(@Param("row") Returned row, @Param("refundKey") String refundKey);
}
