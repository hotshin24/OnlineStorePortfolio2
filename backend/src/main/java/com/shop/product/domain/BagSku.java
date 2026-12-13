package com.shop.product.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 장바구니 한 줄의 상품 정보 (구현 IM-383 A, 주문 OC-369 A: 브라우저 장바구니는 SKU·수량만 담고 열 때마다 다시 읽는다).
 * 판정은 상품 상세와 같다 (ProductQueryService.judge).
 */
public class BagSku {
    public Long skuId;
    public String styleNo;
    public String styleNm;
    public String colorCd;
    public String colorDisplayNm;
    public String sizeCd;
    /** 그 컬러 썸네일, 없으면 스타일 썸네일 */
    public String thumbnailUrl;
    public Integer perOrderLimitQty;

    @JsonIgnore public Long styleColorId;
    @JsonIgnore public String styleSaleStatusCd;
    @JsonIgnore public LocalDateTime styleSaleStartAt;
    @JsonIgnore public LocalDateTime styleSaleEndAt;
    @JsonIgnore public String colorSaleStatusCd;
    @JsonIgnore public LocalDateTime colorSaleStartAt;
    @JsonIgnore public LocalDateTime colorSaleEndAt;
    @JsonIgnore public BigDecimal colorSalePriceAmt;
    @JsonIgnore public String skuSaleStatusCd;
    @JsonIgnore public LocalDateTime skuSaleStartAt;
    @JsonIgnore public LocalDateTime skuSaleEndAt;
    @JsonIgnore public BigDecimal extraPriceAmt;

    /** 컬러 판매가 + SKU 추가 금액 */
    public BigDecimal salePriceAmt;
    public String saleState;
    public boolean soldOut;
    public Integer remainingQty;
    public boolean purchasable;
    /** 같은 컬러의 보이는 사이즈 (장바구니 쪽에서 사이즈 바꾸기, 구현 IM-450 A). 판정은 상세와 같다 */
    public java.util.List<ProductCard.Size> sizes = new java.util.ArrayList<>();
}
