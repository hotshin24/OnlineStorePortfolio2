package com.shop.inventory.mapper;

import com.shop.inventory.domain.LedgerRow;
import com.shop.inventory.domain.StockExceptionRow;
import com.shop.inventory.domain.TransferCommitment;
import com.shop.inventory.domain.TransferCommitmentChange;
import com.shop.inventory.domain.TransferEventRow;
import com.shop.inventory.domain.TransferPlanRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 창고 이동 입고 예정·원장·확보 전환 (구현 IM-283 A~IM-290 A) */
@Mapper
public interface TransferMapper {

    /** 도착 수량 정정 (구현 IM-895 A) */
    int correctPlanArrival(@Param("id") long id, @Param("receivedDelta") int receivedDelta, @Param("normalDelta") int normalDelta, @Param("defectiveDelta") int defectiveDelta,
                           @Param("now") LocalDateTime now, @Param("row") com.shop.common.persistence.IdRow row);

    int correctTransferStock(@Param("stockId") long stockId, @Param("normalDelta") int normalDelta, @Param("pendingDelta") int pendingDelta, @Param("defectiveDelta") int defectiveDelta,
                             @Param("now") LocalDateTime now, @Param("row") com.shop.common.persistence.IdRow row);

    /** 이 이동의 살아 있는 도착 원장 모두, 늦은 것부터 */
    List<LedgerRow> findLiveArrivalLedgers(@Param("id") long id);

    /** 검수 대기로 둔 수량을 모두 정상으로 (대기-58 B, STB-109) */
    int releaseHold(@Param("id") long id, @Param("held") int held, @Param("committedDelta") int committedDelta, @Param("now") LocalDateTime now,
                    @Param("row") com.shop.common.persistence.Audited audit);

    /** 고객 취소 뒤 다시 나눔: 검수 누계와 확보 수량을 한 문장으로 (STB-146) */
    int reassignPlan(@Param("id") long id, @Param("normalDelta") int normalDelta, @Param("committedDelta") int committedDelta, @Param("now") LocalDateTime now,
                    @Param("row") com.shop.common.persistence.Audited audit);

    LedgerRow findLiveArrivalLedger(@Param("id") long id, @Param("ledgerId") long ledgerId);

    Map<String, Object> findWarehouse(@Param("warehouseId") long warehouseId);

    int maxRoundNo(@Param("stockId") long stockId);

    boolean existsOpenTransfer(@Param("stockId") long stockId, @Param("fromStockId") long fromStockId);

    void insertPlan(TransferPlanRow row);

    TransferPlanRow findPlan(@Param("id") long id);

    TransferPlanRow lockPlan(@Param("id") long id);

    int updatePlanEdit(TransferPlanRow row);

    int updatePlanDispatch(TransferPlanRow row);

    int updatePlanArrival(@Param("id") long id, @Param("received") int received, @Param("good") int good, @Param("defective") int defective, @Param("committedDelta") int committedDelta,
                          @Param("now") LocalDateTime now, @Param("row") com.shop.common.persistence.Audited audit);

    int updatePlanClose(TransferPlanRow row);

    int updatePlanSettle(TransferPlanRow row);

    /** 출발 창고 행의 결제 끝난 주문 확보 (구현 IM-292 A) */
    List<TransferCommitment> findMovable(@Param("stockId") long stockId);

    /** 이 이동 입고 예정에 걸린 입고 대기 확보 */
    List<TransferCommitment> findWaiting(@Param("planId") long planId);

    /** 이 주문 상품들이 기다리는 이동 가운데 검수 대기로 둔 양품이 있는 이동의 기다리는 확보 전부 (자기 것도). 잠그지 않는다 (STB-146) */
    List<TransferCommitment> findWaitingOnHeld(@Param("orderItemIds") Collection<Long> orderItemIds);

    List<TransferCommitment> lockCommitments(@Param("ids") Collection<Long> ids);

    int transferOutStock(@Param("stockId") long stockId, @Param("shipped") int shipped, @Param("moved") int moved,
                         @Param("now") LocalDateTime now, @Param("row") com.shop.common.persistence.Audited audit);

    int transferInStock(@Param("stockId") long stockId, @Param("good") int good, @Param("pending") int pending, @Param("defective") int defective,
                        @Param("now") LocalDateTime now, @Param("row") com.shop.common.persistence.Audited audit);

    int closeByTransfer(TransferCommitmentChange c);

    void insertWaiting(TransferCommitmentChange c);

    int toOnHand(TransferCommitmentChange c);

    int releaseInbound(TransferCommitmentChange c);

    void insertEvent(TransferEventRow row);

    boolean existsEvent(@Param("commitmentId") long commitmentId, @Param("key") String key);

    /** 이 이동의 도착을 적거나 수량을 고친 관리자인가. 주문 몫을 다시 나누며 옮겨 적은 행은 세지 않는다 */
    boolean wroteArrival(@Param("planId") long planId, @Param("adminId") String adminId);

    int sumConverted(@Param("planId") long planId);

    int sellableQty(@Param("stockId") long stockId);

    LedgerRow findLedgerByKey(@Param("key") String key);

    void insertAdjustedException(StockExceptionRow row);

    List<Map<String, Object>> ledgersOf(@Param("planId") long planId);

    List<Map<String, Object>> eventsOf(@Param("planId") long planId);
}
