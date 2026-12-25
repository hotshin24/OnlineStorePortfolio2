package com.shop.settlement;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 품목 월 원가의 원천 읽기와 쓰기 (WC-45 A, WC-46 A, WC-67 A) */
@Mapper
public interface ItemCostMapper {

    /** 미마감인 그 달을 잠근다. 가마감했으면 null */
    Long lockOpenClosing(@Param("ym") String ym);

    /** 정산을 처음 연 달 */
    String findFirstYm();

    List<OpeningRow> findPreviousOpenings(@Param("ym") String previousYm);

    /** 승인한 처음 값. 기준일은 처음 연 달의 1일이다 */
    List<OpeningRow> findOpeningBalances(@Param("day") LocalDate first);

    /** 단가를 아는 입고와 모르는 입고. 단가마다 묶는다 */
    List<InboundRow> findInbounds(@Param("first") LocalDate first, @Param("next") LocalDate next);

    List<MoveRow> findMoves(@Param("first") LocalDate first, @Param("next") LocalDate next);

    List<SaleRow> findSales(@Param("ym") String ym);

    /** @param from 이보다 먼저 떠난 상자는 보지 않는다. @param openedAt 정산을 연 때 */
    List<TransitCount.Line> findTransit(@Param("ym") String ym, @Param("from") LocalDate from, @Param("next") LocalDate next, @Param("openedAt") LocalDate openedAt);

    List<TransitCount.BoxReturn> findBoxReturns(@Param("from") LocalDate from, @Param("next") LocalDate next);

    /** 이 달에 재발송하지 않고 환불한 미수령 수량 */
    List<MoveRow> findMissingRefunds(@Param("first") LocalDate first, @Param("next") LocalDate next);

    /** 이 달에 잃어버린 상자의 수량 */
    List<MoveRow> findLost(@Param("first") LocalDate first, @Param("next") LocalDate next);

    /** 이 날 0시에 창고에 있던 수량. 원장을 처음부터 더하므로 정산을 처음 여는 달에만 쓴다 */
    List<InboundRow> findPhysicalBefore(@Param("first") LocalDate first);

    void deleteMonth(@Param("ym") String ym);

    void insert(CostRow r);

    void fillLedger(LedgerCost c);

    class OpeningRow { public long skuId; public int qty, inTransitQty; public Long amt; public BigDecimal unitCostAmt; public String statusCd, basisCd; }

    class InboundRow { public long skuId; public int qty; public BigDecimal unitCostAmt; }

    /** deltaQty 창고 수량의 변화, definiteQty 늘 기타인 것, backQty 돌아온 것, reshippedQty 다시 보낸 것 */
    class MoveRow { public long skuId; public int deltaQty, definiteQty, backQty, reshippedQty; }

    class SaleRow { public long skuId, revenueLedgerId; public int recognizedQty; public Long originalRevenueLedgerId; public String originalYm; public BigDecimal originalUnitCostAmt; }

    class CostRow extends Audited {
        public String costYm, openingBasisCd;
        public long skuId;
        public int inTransitQty;
        public AverageCost.Result r;
        public LocalDateTime calculatedAt;
    }

    class LedgerCost extends Audited { public long revenueLedgerId; public BigDecimal unitCostAmt; public Long costAmt; public LocalDateTime filledAt; }
}
