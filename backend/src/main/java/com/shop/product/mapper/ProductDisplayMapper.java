package com.shop.product.mapper;

import com.shop.product.domain.DisplayAudit;
import com.shop.product.domain.DisplayHistInsert;
import com.shop.product.domain.DisplaySource;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 공개 시작 배치·노출 전환·상품 매일 검증 (IM-169 A~IM-175 A) */
@Mapper
public interface ProductDisplayMapper {

    List<Long> findDisplayTargets(@Param("now") LocalDateTime now, @Param("after") long after, @Param("limit") int limit);

    /** 판매 시작 (구현 IM-715 A): 지금 판매 준비 → 판매 중으로 바꿀 행 */
    List<Long> findSaleStartStyles(@Param("styleId") long styleId, @Param("now") LocalDateTime now);

    List<Long> findSaleStartColors(@Param("styleId") long styleId, @Param("now") LocalDateTime now);

    List<Long> findSaleStartSkus(@Param("styleId") long styleId, @Param("now") LocalDateTime now);

    int startStyleSale(@Param("id") long id, @Param("at") LocalDateTime at, @Param("a") DisplayAudit a);

    int startColorSale(@Param("id") long id, @Param("at") LocalDateTime at, @Param("a") DisplayAudit a);

    int startSkuSale(@Param("id") long id, @Param("at") LocalDateTime at, @Param("a") DisplayAudit a);

    Long findStyleIdOfColor(@Param("styleColorId") long styleColorId);

    Long findStyleIdOfSku(@Param("skuId") long skuId);

    List<Long> lockStyleSkus(@Param("styleId") long styleId);

    DisplaySource.Style lockStyle(@Param("styleId") long styleId);

    List<DisplaySource.Color> lockColors(@Param("styleId") long styleId);

    List<DisplaySource.Sku> findSkus(@Param("styleId") long styleId);

    List<DisplaySource.Media> findVisibleMedia(@Param("styleId") long styleId, @Param("now") LocalDateTime now);

    int nextVersionNo(@Param("h") DisplayHistInsert h);

    int insertHist(DisplayHistInsert h);

    List<DisplaySource.OpenHist> findOpenHist(@Param("styleId") long styleId);

    /** 출고 예정일과 SKU 행까지 진행 중 행 전부 (STB-122) */
    List<DisplaySource.OpenHist> findAllOpenHist(@Param("styleId") long styleId);

    int closeHist(@Param("id") long id, @Param("reasonCd") String reasonCd, @Param("at") LocalDateTime at, @Param("retainUntil") LocalDateTime retainUntil, @Param("a") DisplayAudit a);

    int markReplaced(@Param("id") long id, @Param("nextId") long nextId, @Param("a") DisplayAudit a);

    int extendMediaRetain(@Param("ids") java.util.Collection<Long> ids, @Param("until") LocalDateTime until, @Param("a") DisplayAudit a);

    int markStyleDisplayed(@Param("styleId") long styleId, @Param("at") LocalDateTime at, @Param("a") DisplayAudit a);

    int markColorDisplayed(@Param("styleColorId") long styleColorId, @Param("at") LocalDateTime at, @Param("schedule") boolean schedule, @Param("a") DisplayAudit a);

    int markSkuSchedule(@Param("skuId") long skuId, @Param("at") LocalDateTime at, @Param("a") DisplayAudit a);

    int setColorDisplayYn(@Param("styleColorId") long styleColorId, @Param("yn") String yn, @Param("rowVer") long rowVer, @Param("a") DisplayAudit a);

    int setSkuDisplayYn(@Param("skuId") long skuId, @Param("yn") String yn, @Param("rowVer") long rowVer, @Param("a") DisplayAudit a);

    /** 매일 검증: 규칙 하나의 위반 행 ID (IM-175 A) */
    List<String> check(@Param("rule") String rule, @Param("limit") int limit);

    long countCheck(@Param("rule") String rule);

    /** 고객에게 보이는 SKU 가운데 사이즈 안내에 한글이 든 것: 품번, 컬러, 사이즈, 문구 (사이즈안내-1) */
    List<java.util.Map<String, Object>> findKoreanSizeNotices(@Param("now") LocalDateTime now, @Param("size") int size);
}
