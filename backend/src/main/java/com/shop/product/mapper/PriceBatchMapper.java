package com.shop.product.mapper;

import com.shop.product.domain.PendingApproval;
import com.shop.product.domain.PriceAudit;
import com.shop.product.domain.PriceRow;
import com.shop.product.domain.StylePriceLock;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 가격 반영·결재 기한 경과 배치 (IM-139 A~IM-143 A). 수정 행위자는 PriceAudit 인자로 채운다 */
@Mapper
public interface PriceBatchMapper {

    // ---------------------------------------------------------------- 가격 반영

    /** 반영할 일이 있는 스타일: 반영 전 행의 적용 시작이 지났거나 판매가 행의 적용 종료가 지남, 또는 반영된 컬러 특가의 종료가 지남 */
    List<Long> findApplyTargetStyles(@Param("now") LocalDateTime now, @Param("afterId") long afterId, @Param("limit") int limit);

    /** 스타일의 SKU 행을 ID 순으로 먼저 잠근다: 주문 상품 INSERT의 FK 공유 잠금 순서(SKU → 스타일 → 가격 이력)와 맞춰 교착을 막는다 */
    List<Long> lockStyleSkus(@Param("styleId") long styleId);

    StylePriceLock lockStyle(@Param("styleId") long styleId);

    /** 스타일의 가격 이력 행 전부와 요청 상태 (FOR UPDATE) */
    List<PriceRow> lockStyleRows(@Param("styleId") long styleId);

    int withdrawRow(@Param("id") long id, @Param("reason") String reason, @Param("cn") String cn, @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    int supersedeRestore(@Param("id") long id, @Param("by") long by, @Param("byRequestId") long byRequestId, @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    int markApplied(@Param("id") long id, @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    int markEnded(@Param("id") long id, @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    List<Long> findStyleColorIds(@Param("styleId") long styleId);

    List<Long> findSkuIds(@Param("styleId") long styleId);

    int updateStyleCache(@Param("p") Map<String, Object> p, @Param("a") PriceAudit a);

    int updateColorCache(@Param("p") Map<String, Object> p, @Param("a") PriceAudit a);

    int updateSkuCache(@Param("skuId") long skuId, @Param("amt") BigDecimal amt, @Param("histId") Long histId, @Param("nextAmt") BigDecimal nextAmt,
                       @Param("nextAt") LocalDateTime nextAt, @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    /** 종료 지연: 반영됐고 적용 종료가 지났는데 끝나지 않은 판매가 행 (PC-286 A, PC-289 A) */
    List<Map<String, Object>> findDelayedEnds(@Param("now") LocalDateTime now);

    // ---------------------------------------------------------------- 결재 기한 경과

    List<PendingApproval> findPendingApprovals(@Param("afterId") long afterId, @Param("limit") int limit);

    /** 요청이 건드리는 스타일 행을 ID 순으로 잠근다 (반영 배치와 같은 순서: 스타일 → 요청) */
    List<Long> lockRequestStyles(@Param("requestId") long requestId);

    PendingApproval lockPendingApproval(@Param("requestId") long requestId);

    int expireRequest(@Param("requestId") long requestId, @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    /** 요청의 반영 전 가격 행 ID */
    List<Long> findWaitingRowIds(@Param("requestId") long requestId);

    /** 그 특가들을 연장하는 다른 요청의 반영 전 복귀 행 ID (PC-291 A, PC-293 A) */
    List<Long> findExtensionRestoreIds(@Param("specialIds") List<Long> specialIds);

    int withdrawEndChanges(@Param("requestId") long requestId, @Param("now") LocalDateTime now, @Param("a") PriceAudit a);
}
