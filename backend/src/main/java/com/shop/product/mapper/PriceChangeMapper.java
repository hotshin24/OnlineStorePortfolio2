package com.shop.product.mapper;

import com.shop.product.domain.PriceAudit;
import com.shop.product.domain.PriceApplyEndChangeRow;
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

    /** 관리자 09 목록 조건 (IM-627 A) */
    record RequestFilter(long adminUserId, LocalDateTime now, String status, String approval, Long waitingFor, LocalDateTime from, LocalDateTime to,
                         String styleNo, int size, int offset) {}

    String findStyleNo(@Param("styleId") long styleId);

    long countRequests(@Param("f") RequestFilter f);

    List<Map<String, Object>> findRequests(@Param("f") RequestFilter f);

    List<Map<String, Object>> findStylePrices(@Param("styleId") long styleId);

    @org.apache.ibatis.annotations.Select("SELECT ADMIN_NM FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = #{id}")
    String findAdminName(@Param("id") Long id);

    List<Map<String, Object>> findRequestHists(@Param("requestId") long requestId);

    // ---------------------------------------------------------------- 종료 변경 (IM-158 A~IM-164 A)

    int insertEndChange(PriceApplyEndChangeRow row);

    List<PriceApplyEndChangeRow> lockPendingEndChanges(@Param("requestId") long requestId);

    PriceApplyEndChangeRow findEndChange(@Param("id") long id);

    Long findEndChangeStyleId(@Param("id") long id);

    int markEndChangeApplied(@Param("id") long id, @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    int markEndChangeNotApplied(@Param("id") long id, @Param("reason") String reason, @Param("cn") String cn, @Param("observedEnd") LocalDateTime observedEnd,
                                @Param("observedReq") Long observedReq, @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    int withdrawEndChangeRow(@Param("id") long id, @Param("adminId") long adminId, @Param("reason") String reason, @Param("cn") String cn,
                             @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    int changeHistEnd(@Param("id") long id, @Param("newEnd") LocalDateTime newEnd, @Param("requestId") long requestId,
                      @Param("now") LocalDateTime now, @Param("a") PriceAudit a);

    int countWaitingHists(@Param("requestId") long requestId);

    List<Map<String, Object>> findRequestEndChanges(@Param("requestId") long requestId);

    // ---- 엑셀 업로드 (구현 IM-773 A~IM-781 A)

    /** 품번 → STYLE_ID, STYLE_NO */
    List<Map<String, Object>> findStylesByNo(@Param("nos") Collection<String> nos);

    /** 스타일들의 컬러: STYLE_COLOR_ID, STYLE_ID, COLOR_CD */
    List<Map<String, Object>> findStyleColorCodes(@Param("styleIds") Collection<Long> styleIds);

    /** SKU 코드 → SKU_ID, SKU_NO, STYLE_ID */
    List<Map<String, Object>> findSkusByNo(@Param("nos") Collection<String> nos);

    /** 원본 파일 경로·해시 (PC-73 A). 요청 행에 아직 없을 때만 */
    int updateUploadFile(@Param("requestNo") String requestNo, @Param("url") String url, @Param("hash") byte[] hash);

    Map<String, Object> findUploadFile(@Param("requestNo") String requestNo);
}
