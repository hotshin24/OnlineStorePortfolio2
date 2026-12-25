package com.shop.product.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 스타일 컬러 하나의 지금 모습 (찜 목록, 상품 알림). 판정은 상품 상세와 같다 ({@code ProductQueryService.colorItems}) */
public class ColorItem {
    public Long styleColorId;
    public Long styleId;
    /** 고객에게 보이는 상품이고 컬러인가. 아니면 화면에는 이름만 준다 */
    public boolean visible;
    public String styleNo;
    public String styleNm;
    public String colorCd;
    public String colorDisplayNm;
    public String thumbnailUrl;
    public String hoverImageUrl;
    public BigDecimal salePriceAmt;
    public Long priceHistId;
    public BigDecimal comparisonBasePriceAmt;
    public BigDecimal discountRt;
    public String styleSaleStatusCd;
    public LocalDateTime styleSaleStartAt;
    public LocalDateTime styleSaleEndAt;
    public String colorSaleStatusCd;
    public LocalDateTime colorSaleStartAt;
    public LocalDateTime colorSaleEndAt;
    /** 컬러의 판매 상태 COMING_SOON, ON_SALE, SUSPENDED, ENDED */
    public String saleState;
    /** 스타일과 컬러 가운데 늦은 판매 시작. 정해지지 않았으면 null */
    public LocalDateTime saleStartAt;
    public boolean soldOut;
    /** 보이는 사이즈 */
    public List<ProductDetail.Sku> skus = new ArrayList<>();
}
