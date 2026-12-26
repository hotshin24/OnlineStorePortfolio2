package com.shop.supply.mapper;

import com.shop.common.persistence.Audited;
import com.shop.supply.domain.SupplyItemRow;
import com.shop.supply.domain.SupplyLedgerRow;
import com.shop.supply.domain.SupplyStockRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 운영자재 품목, 현재고, 원장 (창고 WC-101~WC-128 A, 재고 IC-601 A, IC-602 A). 잠금 순서: 품목 → 현재고 → 원장 */
@Mapper
public interface SupplyMapper {

    class ExceptionRow extends Audited {
        public Long stockExceptionId;
        public long supplyStockId;
        public LocalDateTime at;
        public long adminUserId;
        public String note;
    }

    /** 하루에 출발한 박스 수: 창고, 박스 규격, 장수 */
    class BoxUse {
        public long warehouseId;
        public String boxSizeCd;
        public int cnt;
    }

    String maxItemCd();

    int insertItem(SupplyItemRow row);

    SupplyItemRow lockItem(@Param("id") long id);

    /** 새 현재고 행을 만드는 동안 품목이 중지되지 않게 */
    SupplyItemRow shareItem(@Param("id") long id);

    int updateItem(SupplyItemRow row);

    String findActiveBoxItem(@Param("boxSizeCd") String boxSizeCd, @Param("exceptId") long exceptId);

    boolean usableVendor(@Param("id") long id);

    boolean usableWarehouse(@Param("id") long id);

    boolean usableLocation(@Param("warehouseId") long warehouseId, @Param("locationId") long locationId);

    List<Map<String, Object>> findItems(@Param("typeCd") String typeCd, @Param("useYn") String useYn, @Param("q") String q);

    Map<String, Object> findItem(@Param("id") long id);

    int insertStock(SupplyStockRow row);

    Long findStockId(@Param("warehouseId") long warehouseId, @Param("itemId") long itemId);

    SupplyStockRow lockStock(@Param("id") long id);

    int updateSettings(SupplyStockRow row);

    /** 정상 수량 증감. 0보다 작아지면 0행 */
    int addQty(SupplyStockRow row);

    int touchCounted(SupplyStockRow row);

    List<Map<String, Object>> findStocks(@Param("warehouses") List<Long> warehouses, @Param("typeCd") String typeCd, @Param("lowOnly") boolean lowOnly);

    Long findWarehouseOfStock(@Param("id") long id);

    int insertLedger(SupplyLedgerRow row);

    boolean existsLedger(@Param("supplyStockId") long supplyStockId);

    boolean existsKey(@Param("key") String key);

    SupplyLedgerRow findLedger(@Param("id") long id);

    List<Map<String, Object>> findLedgers(@Param("supplyStockId") long supplyStockId, @Param("beforeId") Long beforeId, @Param("limit") int limit);

    int insertException(ExceptionRow row);

    List<BoxUse> findBoxUse(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    Long findActiveBoxItemId(@Param("boxSizeCd") String boxSizeCd);

    SupplyStockRow findStock(@Param("id") long id);

    String maxTransferNo(@Param("prefix") String prefix);

    SupplyLedgerRow lockTransferOut(@Param("transferNo") String transferNo);

    boolean existsReversal(@Param("ledgerId") long ledgerId);


    int sumReceived(@Param("transferNo") String transferNo);

    int findQtyByKey(@Param("key") String key);

    boolean usesShelf(@Param("a") long a, @Param("b") long b);

    List<Map<String, Object>> findTransfers(@Param("warehouses") List<Long> warehouses, @Param("openOnly") boolean openOnly);

    Map<String, Object> findTransfer(@Param("transferNo") String transferNo);

    List<Map<String, Object>> findTransferLines(@Param("transferNo") String transferNo);

    // ---------------------------------------------------------------- 구매 입고

    /** 입고 줄 1행 (SCM_RECEIPT_LINE). 센 수량과 받은 수량이 같다 */
    class SupplyReceiptLine extends Audited {
        public final long receiptId;
        public final long supplyItemId;
        public final long inboundPlanId;
        public final int plannedQty;
        public final int receivedQty;
        public int receiptLineSn = 1;
        /** 정정에서 되돌린 줄이면 원래 줄 */
        public Long reversedReceiptLineId;

        public SupplyReceiptLine(long receiptId, long supplyItemId, long inboundPlanId, int plannedQty, int receivedQty) {
            this.receiptId = receiptId;
            this.supplyItemId = supplyItemId;
            this.inboundPlanId = inboundPlanId;
            this.plannedQty = plannedQty;
            this.receivedQty = receivedQty;
        }
    }

    /** 정정으로 뒤집히지 않은 입고 줄과 그 원장 */
    class LiveReceipt {
        public long receiptLineId;
        public int receivedQty;
        public long supplyLedgerId;
        public Long originalReceiptId;
        public LocalDateTime arrivedAt;
    }

    /** 살아 있는 입고의 첫 도착과 마지막 도착. 하나도 없으면 둘 다 NULL */
    class ReceivedRange {
        public int receiptCnt;
        public LocalDateTime firstAt;
        public LocalDateTime lastAt;
    }

    ReceivedRange findReceivedRange(@Param("planId") long planId);

    LiveReceipt findLiveReceipt(@Param("planId") long planId, @Param("receiptId") long receiptId);

    boolean itemInUse(@Param("itemId") long itemId);

    boolean sameOpenPurchase(@Param("supplyStockId") long supplyStockId, @Param("qty") int qty, @Param("plannedDt") java.time.LocalDate plannedDt);

    int maxPurchaseRound(@Param("supplyStockId") long supplyStockId);

    int insertPurchase(com.shop.supply.domain.SupplyPurchaseRow row);

    com.shop.supply.domain.SupplyPurchaseRow lockPurchase(@Param("planId") long planId);

    int updatePurchase(com.shop.supply.domain.SupplyPurchaseRow row);

    int insertReceiptLine(SupplyReceiptLine row);

    List<Map<String, Object>> findPurchases(@Param("warehouses") List<Long> warehouses, @Param("openOnly") boolean openOnly, @Param("planId") Long planId);

    List<Map<String, Object>> findPurchaseReceipts(@Param("planId") long planId);

    Long findWarehouseOfPurchase(@Param("planId") long planId);

    long countCheck(@Param("rule") String rule, @Param("overdueBefore") LocalDateTime overdueBefore);

    List<String> check(@Param("rule") String rule, @Param("limit") int limit, @Param("overdueBefore") LocalDateTime overdueBefore);
}
