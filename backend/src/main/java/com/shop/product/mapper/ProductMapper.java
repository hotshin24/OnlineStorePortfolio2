package com.shop.product.mapper;

import com.shop.product.domain.ProductCard;
import com.shop.product.domain.ProductDetail;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 고객 상품 조회. 보이는지는 SQL 조각 visibleStyle·visibleColor·visibleMedia가 판정한다 (IM-33 A). */
@Mapper
public interface ProductMapper {

    int countCards(@Param("now") LocalDateTime now, @Param("channel") String channel, @Param("categoryPath") String categoryPath,
                   @Param("gender") String gender, @Param("styleIds") List<Long> styleIds);

    List<ProductCard> findCards(@Param("now") LocalDateTime now, @Param("channel") String channel, @Param("categoryPath") String categoryPath,
                                @Param("gender") String gender,
                                @Param("sort") String sort, @Param("afterTime") LocalDateTime afterTime, @Param("afterPrice") BigDecimal afterPrice,
                                @Param("afterId") Long afterId, @Param("limit") int limit,
                                @Param("styleNos") List<String> styleNos, @Param("styleIds") List<Long> styleIds);

    /** 자연어 찾기에 쓸 상품 글 (AI-103 B). 고시 JSON은 문자열 그대로 */
    List<StyleText> findStyleTexts(@Param("styleIds") List<Long> styleIds);

    record StyleText(Long styleId, String itemNoticeJson, String summaryDesc) {}

    /** 컬러 코드 → 표준 컬러 계열 */
    List<ColorFamily> findColorFamilies();

    /** 세트 상품의 품번 */
    List<String> findSetStyleNos();

    record ColorFamily(String colorCd, String colorFamilyCd) {}

    List<ProductCard.ColorChip> findColorChips(@Param("now") LocalDateTime now, @Param("channel") String channel, @Param("styleIds") List<Long> styleIds);

    /** 사용 중 관리 분류와 분류마다 지금 보이는 스타일 수 (하위 분류 포함, 보이는 컬러가 있는 스타일만, IM-350 A) */
    List<com.shop.product.domain.CategoryNode> findCategoryNodes(@Param("now") LocalDateTime now, @Param("channel") String channel);

    ProductDetail findDetail(@Param("now") LocalDateTime now, @Param("channel") String channel, @Param("styleNo") String styleNo);

    List<ProductDetail.Color> findColors(@Param("now") LocalDateTime now, @Param("styleId") long styleId);

    /** STYLE INFO 품번 → 보이는 상품 (구현 IM-439 B) */
    /** 세트 SKU의 확인된 구성품 (PC-109 A, PC-157 A) */
    List<ProductDetail.SetComponent> findSetComponents(@Param("now") LocalDateTime now, @Param("channel") String channel,
                                                       @Param("setSkuIds") java.util.Collection<Long> setSkuIds);

    /** 이 SKU들을 구성품으로 가진, 세트 구매 링크 Y이고 보이는 세트 (PC-157 A) */
    List<ProductDetail.StoryStyle> findPartOfSets(@Param("now") LocalDateTime now, @Param("channel") String channel,
                                                   @Param("skuIds") java.util.Collection<Long> skuIds);

    List<ProductDetail.StoryStyle> findStoryStyles(@Param("now") LocalDateTime now, @Param("channel") String channel,
                                                   @Param("styleNos") java.util.Collection<String> styleNos);

    /** 장바구니 줄: 보이는 스타일·컬러의 숨기지 않은 SKU (구현 IM-383 A) */
    List<com.shop.product.domain.BagSku> findBagSkus(@Param("now") LocalDateTime now, @Param("channel") String channel,
                                                     @Param("skuIds") java.util.Collection<Long> skuIds);

    List<ProductDetail.Sku> findSkus(@Param("styleColorIds") List<Long> styleColorIds);

    List<ProductDetail.Media> findMedia(@Param("now") LocalDateTime now, @Param("channel") String channel, @Param("styleId") long styleId);

    /** 주문할 SKU: 고객에게 보이는 스타일·컬러의 숨기지 않은 SKU만 (IM-33 A 조각을 그대로, OC-327 A). 가격은 행 ID와 금액을 함께 */
    List<com.shop.product.domain.OrderableSku> findOrderableSkus(@Param("now") LocalDateTime now, @Param("channel") String channel,
                                                                 @Param("skuIds") java.util.Collection<Long> skuIds);

    /** SKU → 지금 1개 값 (판매가 + 사이즈 추가 금액, 배송 DC-80 B) */
    List<java.util.Map<String, Object>> findSkuUnitPrices(@Param("skuIds") java.util.Collection<Long> skuIds);

    /** SKU → 스타일 판매 상세의 묶음 배송 가능 여부 (배송 DC-176 A) */
    List<com.shop.product.domain.SkuBundle> findSkuBundles(@Param("skuIds") java.util.Collection<Long> skuIds);

    /** 결제 시작 때 다시 볼 판매 조건 (구현 IM-268 A, STB-69) */
    List<com.shop.product.domain.PayCheckSku> findPayCheckSkus(@Param("skuIds") java.util.Collection<Long> skuIds);

    /** 주문 줄의 가격·고시 사본이 가리키는 원본과 같으면 1 (OC-303 A, OC-328 A, STB-69) */
    int countMatchingOrderLine(@Param("l") com.shop.product.domain.OrderedLine line, @Param("styleColorId") long styleColorId,
                               @Param("orderedAt") java.time.LocalDateTime orderedAt);

    /** 숨기지 않은 사이즈의 컬러 */
    Long findStyleColorIdOfSku(@Param("skuId") long skuId);

    List<com.shop.product.domain.ColorItem> findColorItems(@Param("now") LocalDateTime now, @Param("channel") String channel,
                                                           @Param("styleColorIds") java.util.Collection<Long> styleColorIds);
}
