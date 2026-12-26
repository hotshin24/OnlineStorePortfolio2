package com.shop.inventory.mapper;

import com.shop.common.persistence.IdRow;
import com.shop.inventory.domain.ProductionPlanRow;
import com.shop.inventory.domain.ReceiptLedgerRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/** 생산 입고: 입고 예정, 원장, 현재고 (4차 핵심). 부르는 쪽이 발주와 입고 작업을 먼저 잠근다 */
@Mapper
public interface ProductionInboundMapper {

    int maxRoundNo(@Param("stockId") long stockId);

    int insertPlan(ProductionPlanRow row);

    /** 번호 순으로 잠근다 */
    List<ProductionPlanRow> lockPlans(@Param("ids") Collection<Long> ids);

    List<Long> findPlanIdsOfLines(@Param("lineIds") Collection<Long> lineIds);

    /** 잠근 행의 값을 그대로 저장한다 (예정 수량·예정일·입고·검수 누계·종료) */
    int updatePlan(ProductionPlanRow row);

    int insertLedger(ReceiptLedgerRow row);

    ReceiptLedgerRow findLiveLedger(@Param("reasonCd") String reasonCd, @Param("inboundPlanId") long inboundPlanId, @Param("receiptId") Long receiptId,
                                    @Param("receiptInspectionId") Long receiptInspectionId);

    /** 0이면 줄일 수량이 모자람(검수 대기, 불량, 또는 주문에 잡히지 않은 정상) */
    int updateStock(@Param("stockId") long stockId, @Param("pending") int pending, @Param("normal") int normal, @Param("defective") int defective,
                    @Param("received") boolean received, @Param("now") LocalDateTime now, @Param("audit") IdRow audit);
}
