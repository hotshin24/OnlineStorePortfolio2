package com.shop.product.mapper;

import com.shop.product.domain.ProductCard;
import com.shop.product.domain.ProductDetail;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 고객 상품 조회. 보이는지는 SQL 조각 visibleStyle·visibleColor·visibleMedia가 판정한다 (IM-33 A). */
@Mapper
public interface ProductMapper {

    List<ProductCard> findCards(@Param("now") LocalDateTime now, @Param("channel") String channel, @Param("categoryPath") String categoryPath,
                                @Param("sort") String sort, @Param("afterTime") LocalDateTime afterTime, @Param("afterPrice") BigDecimal afterPrice,
                                @Param("afterId") Long afterId, @Param("limit") int limit);

    List<ProductCard.ColorChip> findColorChips(@Param("now") LocalDateTime now, @Param("styleIds") List<Long> styleIds);

    ProductDetail findDetail(@Param("now") LocalDateTime now, @Param("channel") String channel, @Param("styleNo") String styleNo);

    List<ProductDetail.Color> findColors(@Param("now") LocalDateTime now, @Param("styleId") long styleId);

    /** 카드 품절 판정용: 보이는 컬러의 보이는 SKU (스타일 ID, SKU ID) */
    List<Map<String, Long>> findCardSkus(@Param("now") LocalDateTime now, @Param("styleIds") List<Long> styleIds);

    List<ProductDetail.Sku> findSkus(@Param("styleColorIds") List<Long> styleColorIds);

    List<ProductDetail.Media> findMedia(@Param("now") LocalDateTime now, @Param("channel") String channel, @Param("styleId") long styleId);

    /** 주문할 SKU: 고객에게 보이는 스타일·컬러의 숨기지 않은 SKU만 (IM-33 A 조각을 그대로, OC-327 A). 가격은 행 ID와 금액을 함께 */
    List<com.shop.product.domain.OrderableSku> findOrderableSkus(@Param("now") LocalDateTime now, @Param("channel") String channel,
                                                                 @Param("skuIds") java.util.Collection<Long> skuIds);

    /** SKU → 스타일 판매 상세의 묶음 배송 가능 여부 (배송 DC-176 A) */
    List<com.shop.product.domain.SkuBundle> findSkuBundles(@Param("skuIds") java.util.Collection<Long> skuIds);

    /** 스타일·컬러·SKU 중 하나라도 판매 중지·단종이거나 스타일이 출시 전 취소인 SKU (결제 시작 다시 확인, 구현 IM-268 A) */
    List<Long> findBlockedSkus(@Param("skuIds") java.util.Collection<Long> skuIds);
}
