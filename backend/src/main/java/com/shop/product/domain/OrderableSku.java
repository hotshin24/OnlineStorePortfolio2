package com.shop.product.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 주문이 고른 SKU 하나의 판매 조건·스냅샷 원천 (주문 OC-327 A·OC-329 A). 스타일·판매 상세는 PK 일반 읽기(잠그지 않음),
 * 가격 행 ID는 주문 일시에 유효한 행(컬러 판매가 먼저, OC-303 A·OC-308 A), 고시는 그 시각 진행 중 버전 (OC-328 A).
 */
public class OrderableSku {
    public Long skuId;
    public String skuNo;
    public String sizeCd;
    public String skuSaleStatusCd;
    public LocalDateTime skuSaleStartAt;
    public LocalDateTime skuSaleEndAt;
    public Integer skuPerOrderLimitQty;

    public Long styleColorId;
    public String colorCd;
    public String colorDisplayNm;
    public String colorSaleStatusCd;
    public LocalDateTime colorSaleStartAt;
    public LocalDateTime colorSaleEndAt;
    public String preorderYn;

    public Long styleId;
    public String styleNo;
    public String styleNm;
    public String brandNm;
    public String styleSaleStatusCd;
    public LocalDateTime styleSaleStartAt;
    public LocalDateTime styleSaleEndAt;
    public String taxationTypeCd;

    // 판매 상세 (PC-294 A)
    public String purchaseTargetCd;
    public String minPurchaseGradeCd;
    public Integer perOrderLimitQty;
    public Integer dailyLimitQty;
    public Integer perMemberTotalLimitQty;
    public String gradeDiscountExcludedYn;
    public String employeeDiscountExcludedYn;
    public String pointEarnExcludedYn;
    public String consumerWithdrawalRestrictionCd;
    public String consumerWithdrawalRestrictionNoticeCn;

    // 가격 (반영된 행, 화면 캐시와 같음, IM-142 A)
    public Long salePriceHistId;
    public BigDecimal salePriceAmt;
    public BigDecimal listPriceAmt;
    public BigDecimal extraPriceAmt;

    public Long itemNoticeHistId;
    public String productImageUrl;

    /** 판매 상태 표시(스타일 ∩ 컬러 ∩ SKU): COMING_SOON, ON_SALE, SUSPENDED, ENDED */
    public String saleState;
}
