package com.shop.product.mapper;

import com.shop.product.domain.PriceAudit;
import com.shop.product.domain.PriceHistInsert;
import com.shop.product.domain.PriceRequestRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 관리자 가격 변경 요청·결재 (IM-147 A~IM-157 A). 잠금은 PriceBatchMapper의 SKU → 스타일 → 가격 행 순서를 같이 쓴다 (IM-154 A) */
@Mapper
public interface PriceChangeMapper {

    String maxRequestNo(@Param("prefix") String prefix);

    int insertRequest(PriceRequestRow row);

    int insertHist(PriceHistInsert row);

    int completeRequest(@Param("r") PriceRequestRow r, @Param("a") PriceAudit a);

    PriceRequestRow findRequestByNo(@Param("no") String no);

    PriceRequestRow findRequestById(@Param("id") long id);

    List<Long> findRequestStyleIds(@Param("requestId") long requestId);

    Long findHistStyleId(@Param("priceHistId") long priceHistId);

    List<Long> findStyleBrandIds(@Param("styleIds") Collection<Long> styleIds);

    int maxMarkdownRound(@Param("styleId") long styleId);

    int approve(@Param("id") long id, @Param("adminId") long adminId, @Param("comment") String comment, @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    int reject(@Param("id") long id, @Param("adminId") long adminId, @Param("comment") String comment, @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    int withdrawRequest(@Param("id") long id, @Param("adminId") long adminId, @Param("reason") String reason, @Param("cn") String cn,
                        @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    /** 관리자가 하는 철회 (사유·관리자 필수, 대체면 대체 행) */
    int withdrawRowBy(@Param("id") long id, @Param("adminId") long adminId, @Param("reason") String reason, @Param("cn") String cn,
                      @Param("supersededBy") Long supersededBy, @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    int countPendingEndChanges(@Param("requestId") long requestId);

    int withdrawEndChangesBy(@Param("requestId") long requestId, @Param("adminId") long adminId, @Param("reason") String reason, @Param("cn") String cn,
                             @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    List<Map<String, Object>> findRequests(@Param("status") String status, @Param("approval") String approval,
                                           @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("limit") int limit);

    List<Map<String, Object>> findRequestHists(@Param("requestId") long requestId);
}
