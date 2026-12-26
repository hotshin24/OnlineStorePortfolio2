package com.shop.freebie;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface FreebieStockMapper {
    class Stock extends Audited {
        public Long freebieStockId;
        public String freebieIssueStatusCd;
        public long warehouseId, freebieItemId;
        public int normalQty, defectiveQty, reservedQty, safetyStockQty;
        public int normalDelta, defectiveDelta, reservedDelta;
        public LocalDateTime lastInboundAt, lastOutboundAt;
    }
    class Ledger extends Audited {
        public Long freebieLedgerId;
        public Long reversedFreebieLedgerId;
        public long freebieStockId;
        public String freebieLedgerReasonCd, ledgerKeyVal, adjustmentDetailReasonCd, reasonNoteCn;
        public LocalDate businessDt;
        public int normalDeltaQty, defectiveDeltaQty;
        public Long stockExceptionId, requestedByAdminUserId, approvedByAdminUserId, shipmentId, waybillId, claimItemId, inboundPlanId, receiptId;
        public Integer approvalThresholdQty;
    }
    class ExceptionRow extends Audited {
        public Long stockExceptionId;
        public long freebieStockId, adminUserId;
        public LocalDateTime at;
        public String note;
    }
    boolean usesShelf(@Param("id") long id);
    Long findItemId(@Param("id") long id);
    int insertStock(Stock row);
    Stock lockStock(@Param("id") long id);
    List<Stock> findStocks(@Param("warehouses") List<Long> warehouses);
    Long warehouseOf(@Param("id") long id);
    int addQty(Stock row);
    int reserve(@Param("id") long id, @Param("qty") int qty, @Param("w") Audited w);
    int insertLedger(Ledger row);
    int insertException(ExceptionRow row);
}
