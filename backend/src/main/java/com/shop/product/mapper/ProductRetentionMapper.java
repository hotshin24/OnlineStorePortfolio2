package com.shop.product.mapper;

import com.shop.product.domain.DisplayAudit;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 상품 보관 정리 (구현 IM-746 A~IM-748 B) */
@Mapper
public interface ProductRetentionMapper {

    List<Long> findExpiredHists(@Param("now") LocalDateTime now, @Param("after") long after, @Param("limit") int limit);

    Map<String, Object> lockExpiredHist(@Param("id") long id, @Param("now") LocalDateTime now);

    int countHistReferrers(@Param("id") long id);

    int deleteHist(@Param("id") long id);

    int deleteHistStatus(@Param("id") long id);

    /** 번호가 큰 것부터 */
    List<Long> findExpiredMedia(@Param("now") LocalDateTime now, @Param("before") long before, @Param("limit") int limit);

    Map<String, Object> lockExpiredMedia(@Param("id") long id, @Param("now") LocalDateTime now);

    int countDerivatives(@Param("id") long id);

    int countOtherFileUsers(@Param("id") long id, @Param("path") String path);

    int clearReplaces(@Param("id") long id, @Param("a") DisplayAudit a);

    int clearSetPreviews(@Param("id") long id, @Param("a") DisplayAudit a);

    int deleteMedia(@Param("id") long id);
}
